package com.yongho.posephotobooth

import androidx.lifecycle.viewModelScope
import com.yongho.posephotobooth.booth.BoothDeps
import com.yongho.posephotobooth.booth.BoothViewModel
import com.yongho.posephotobooth.booth.ShareState
import com.yongho.posephotobooth.ble.Protocol
import com.yongho.posephotobooth.cloud.CloudUploader
import com.yongho.posephotobooth.cloud.NoopCloudUploader
import com.yongho.posephotobooth.cloud.UploadFile
import com.yongho.posephotobooth.model.CloudSettings
import com.yongho.posephotobooth.model.Mission
import com.yongho.posephotobooth.model.BoothState
import com.yongho.posephotobooth.model.CapturedPhoto
import com.yongho.posephotobooth.model.RgbaImage
import com.yongho.posephotobooth.model.StripFrame
import com.yongho.posephotobooth.model.PhotoFilter
import com.yongho.posephotobooth.model.VisionFrame
import com.yongho.posephotobooth.model.VisionMode
import com.yongho.posephotobooth.platform.AppStorage
import com.yongho.posephotobooth.vision.NoVisionEngine
import com.yongho.posephotobooth.vision.PhotoCapturer
import com.yongho.posephotobooth.vision.PhotoDecoder
import com.yongho.posephotobooth.vision.TimelapseOptions
import com.yongho.posephotobooth.vision.TimelapseRecorder
import com.yongho.posephotobooth.vision.VisionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Mock 모드에서 부스 흐름이 끝까지 도는지 ViewModel 단위로 확인한다(완료 조건 2). */
@OptIn(ExperimentalCoroutinesApi::class)
class BoothFlowTest {
    private val dispatcher = StandardTestDispatcher()

    private companion object {
        /** Mock 한 판(4컷 → 고르기 → 출력 → 완료 → 대기)이 넉넉히 끝나는 시간. */
        const val ROUND_MS = 90_000L
    }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private class TempStorage : AppStorage {
        override val documentsDir: String =
            Path(SystemTemporaryDirectory, "posebooth-test-${Random.nextLong().toULong()}")
                .also { SystemFileSystem.createDirectories(it) }
                .toString()

        override fun share(path: String) = Unit
    }

    private object FakeCapturer : PhotoCapturer {
        override fun capture(onResult: (CapturedPhoto?) -> Unit) = onResult(CapturedPhoto(ByteArray(16), 640, 480))
    }

    private object FakeDecoder : PhotoDecoder {
        override fun decode(jpeg: ByteArray, maxSide: Int) =
            RgbaImage(640, 480, IntArray(640 * 480) { 0xFF808080.toInt() })

        /** 진짜 JPEG 대신 가로·세로만 담는다(올린 사진이 네컷 한 장인지 확인용). */
        override fun encodeJpeg(image: RgbaImage, quality: Int) = "${image.width}x${image.height}".encodeToByteArray()
    }

    /** 테스트가 정한 인식 결과를 50ms마다 내보낸다. */
    private class ScriptedVision(private val scope: CoroutineScope, private val script: () -> VisionFrame) : VisionEngine {
        override fun start(modes: Set<VisionMode>, onFrame: (VisionFrame) -> Unit) {
            scope.launch {
                var ts = 0L
                while (true) {
                    delay(50)
                    ts += 50
                    onFrame(script().copy(timestampMs = ts))
                }
            }
        }
        override fun setModes(modes: Set<VisionMode>) = Unit
        override fun stop() = Unit
    }

    private fun TestScope.recordStates(vm: BoothViewModel): MutableList<BoothState> {
        val states = mutableListOf<BoothState>()
        backgroundScope.launch { vm.ui.map { it.state }.distinctUntilChanged().collect { states += it } }
        return states
    }

    /** 완료(QR) 화면이 뜰 때마다 손님처럼 잠시 뒤 "완료"를 누른다. */
    private fun TestScope.pressFinishOnDone(vm: BoothViewModel) {
        backgroundScope.launch {
            vm.ui.map { it.state }.distinctUntilChanged().collect {
                if (it == BoothState.DONE) {
                    delay(2_000)
                    vm.finishDone()
                }
            }
        }
    }

    private fun assertSubsequence(expected: List<BoothState>, actual: List<BoothState>) {
        var i = 0
        for (s in actual) if (i < expected.size && s == expected[i]) i++
        assertTrue(i == expected.size, "expected $expected in order, got $actual")
    }

    @Test
    fun mockAutoPassRunsWholeCycle() = runTest(dispatcher) {
        val vm = BoothViewModel(BoothDeps(NoVisionEngine, FakeCapturer, FakeDecoder, TempStorage(), cloud = NoopCloudUploader), dispatcher)
        vm.updateSettings { it.copy(mockMode = true, mockAutoPass = true) }
        val states = recordStates(vm)
        pressFinishOnDone(vm)

        try {
            advanceTimeBy(ROUND_MS)

            assertSubsequence(
                listOf(BoothState.IDLE, BoothState.GUIDE) + fourCuts() +
                    listOf(BoothState.REVIEW, BoothState.PRINTING, BoothState.DONE, BoothState.IDLE),
                states,
            )
            // 네컷 스트립(384×1216 1비트)을 보냈다.
            assertTrue(vm.ui.value.photoSpeed.startsWith("58368B"), vm.ui.value.photoSpeed)
        } finally {
            // 단언이 실패해도 ViewModel 루프를 멈춰야 runTest가 끝없이 돌지 않는다.
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun printingShowsSendThenPaperProgress() = runTest(dispatcher) {
        val vm = BoothViewModel(BoothDeps(NoVisionEngine, FakeCapturer, FakeDecoder, TempStorage(), cloud = NoopCloudUploader), dispatcher)
        vm.updateSettings { it.copy(mockMode = true, mockAutoPass = true) }
        // 첫 출력 화면에서 (보냈는지, 인쇄 진행) 쌍이 바뀌는 순서를 모은다. 다음 판이 또 출력할 수 있어 첫 DONE에서 멈춘다.
        val stages = mutableListOf<Pair<Boolean, Float?>>()
        backgroundScope.launch {
            var done = false
            vm.ui.collect {
                if (it.state == BoothState.DONE) done = true
                if (!done && it.state == BoothState.PRINTING) stages += it.photoSent to it.paperProgress
            }
        }

        try {
            advanceTimeBy(ROUND_MS)

            assertTrue(stages.isNotEmpty(), "PRINTING was never shown")
            assertEquals(false to null, stages.first())
            val sentAt = stages.indexOfFirst { it.first }
            assertTrue(sentAt > 0, "photoSent never became true: $stages")
            assertTrue(stages.drop(sentAt).all { it.first }, "photoSent went back to false: $stages")
            val paper = stages.mapNotNull { it.second }
            assertTrue(paper.zipWithNext().all { (a, b) -> b >= a }, "paper progress went backwards: $paper")
            // 100%와 PRINT_DONE은 연달아 와서 화면에는 DONE으로 바로 넘어갈 수 있다.
            assertTrue(paper.last() >= 0.95f, "paper progress stopped at ${paper.last()}")
        } finally {
            // 단언이 실패해도 ViewModel 루프를 멈춰야 runTest가 끝없이 돌지 않는다.
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun doneScreenStaysUntilFinishPressed() = runTest(dispatcher) {
        val vm = BoothViewModel(BoothDeps(NoVisionEngine, FakeCapturer, FakeDecoder, TempStorage(), cloud = NoopCloudUploader), dispatcher)
        vm.updateSettings { it.copy(mockMode = true, mockAutoPass = true) }
        val states = recordStates(vm)

        try {
            advanceTimeBy(ROUND_MS)
            // Mock ESP32는 5초 뒤 IDLE, 다시 3초 뒤 GUIDE로 넘어가지만 앱은 완료 화면에 머물고 새 판도 시작되지 않는다.
            assertEquals(BoothState.DONE, vm.ui.value.state)
            assertEquals(BoothState.DONE, states.last())

            vm.finishDone()
            runCurrent()
            // 처음 화면을 거쳐(앞 판의 사진을 버리고) ESP32가 가 있는 자리 안내로 간다.
            assertEquals(BoothState.GUIDE, vm.ui.value.state)
            assertTrue(vm.ui.value.shots.isEmpty())
            advanceTimeBy(5_000)
            assertTrue(BoothState.MISSION in states.takeLast(4), states.toString())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    /** 4컷: 컷마다 미션 → 3·2·1 → 찰칵. */
    private fun fourCuts() = List(4) { listOf(BoothState.MISSION, BoothState.COUNTDOWN, BoothState.CAPTURE) }.flatten()

    @Test
    fun frameThenShootThenSelectThenFilterThenPrint() = runTest(dispatcher) {
        lateinit var vm: BoothViewModel
        val vision = ScriptedVision(backgroundScope) {
            if (vm.ui.value.state == BoothState.REVIEW) TestPoses.frame() else TestPoses.frame(TestPoses.manse())
        }
        vm = BoothViewModel(BoothDeps(vision, FakeCapturer, FakeDecoder, TempStorage(), cloud = NoopCloudUploader), dispatcher)
        vm.updateSettings { it.copy(mockMode = true, mockAutoPass = false, frame = StripFrame.COLORED, config = it.config.copy(missionMode = 1)) }
        vm.sendConfig()
        val states = recordStates(vm)
        try {
            // 1단계: 사람이 서 있어도(자리 OK) 프레임을 고르는 동안은 촬영이 시작되지 않는다.
            advanceTimeBy(12_000)
            assertEquals(BoothState.GUIDE, vm.ui.value.state)
            assertTrue(vm.ui.value.choosingFrame)
            assertTrue(vm.ui.value.frameSecondsLeft in 1 until 30, "left ${vm.ui.value.frameSecondsLeft}")
            vm.selectFrame(StripFrame.CLOUD)
            vm.confirmFrame()
            assertEquals(StripFrame.CLOUD, vm.settings.value.frame)
            // 2단계: "다음"을 누르면 자리 안내를 거쳐 촬영한다.
            advanceTimeBy(60_000)
            assertEquals(BoothState.REVIEW, vm.ui.value.state)
            // 3단계: 네 장이 골라져 있고 "다음"으로 필터 고르기로 간다. 필터는 그 화면에서만 바뀐다.
            vm.selectFilter(PhotoFilter.MONO)
            assertEquals(PhotoFilter.ORIGINAL, vm.ui.value.filter)
            vm.goToFilter()
            assertTrue(vm.ui.value.filterStep)
            // 4단계: 필터를 고르고, 사진을 다시 고르러 갔다 와도 필터는 남는다.
            vm.selectFilter(PhotoFilter.MONO)
            vm.backToSelect()
            assertTrue(!vm.ui.value.filterStep)
            vm.goToFilter()
            assertEquals(PhotoFilter.MONO, vm.ui.value.filter)
            vm.ui.first { it.strip != null }
            vm.confirmPrint()
            // 5단계: 출력.
            advanceTimeBy(20_000)
            assertSubsequence(listOf(BoothState.GUIDE) + fourCuts() + listOf(BoothState.REVIEW, BoothState.PRINTING, BoothState.DONE), states)
            assertEquals(PhotoFilter.MONO, vm.ui.value.filter)
            // 다음 판은 프레임 고르기부터 다시, 필터는 원본으로.
            vm.finishDone()
            advanceTimeBy(15_000)
            assertTrue(vm.ui.value.choosingFrame)
            assertEquals(PhotoFilter.ORIGINAL, vm.ui.value.filter)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun remoteKeysDriveWholeRound() = runTest(dispatcher) {
        lateinit var vm: BoothViewModel
        val vision = ScriptedVision(backgroundScope) {
            if (vm.ui.value.state == BoothState.REVIEW) TestPoses.frame() else TestPoses.frame(TestPoses.manse())
        }
        vm = BoothViewModel(BoothDeps(vision, FakeCapturer, FakeDecoder, TempStorage(), cloud = NoopCloudUploader), dispatcher)
        vm.updateSettings { it.copy(mockMode = true, mockAutoPass = false, frame = StripFrame.COLORED, config = it.config.copy(missionMode = 1)) }
        vm.sendConfig()
        fun press(vararg keys: Int) = keys.forEach {
            vm.mockKey(it)
            runCurrent()
        }
        fun digit(n: Int) = Protocol.KEY_DIGIT_0 + n
        try {
            // 대기 화면에서 확인: 사람 감지(3초)를 기다리지 않고 프레임 고르기로 간다.
            advanceTimeBy(1_000)
            assertEquals(BoothState.IDLE, vm.ui.value.state)
            press(Protocol.KEY_OK)
            assertTrue(vm.ui.value.choosingFrame)
            // 프레임: 다음 두 번, 이전 한 번이면 두 번째 프레임. 이전으로 처음을 넘어가면 끝으로 돈다.
            press(Protocol.KEY_NEXT, Protocol.KEY_NEXT, Protocol.KEY_PREV)
            assertEquals(StripFrame.CLOUD, vm.settings.value.frame)
            press(Protocol.KEY_PREV, Protocol.KEY_PREV)
            assertEquals(StripFrame.available(hasOverlay = vm.frameOverlay.value != null).last(), vm.settings.value.frame)
            press(Protocol.KEY_NEXT, Protocol.KEY_NEXT, Protocol.KEY_OK)
            assertEquals(StripFrame.CLOUD, vm.settings.value.frame)
            assertTrue(!vm.ui.value.choosingFrame)

            advanceTimeBy(60_000)
            assertEquals(BoothState.REVIEW, vm.ui.value.state)
            // 사진: 네 장이 골라져 있다. 뒤로(다시 고르기) → 숫자 4, 2 → 이전·확인으로 1번 → 다음 두 번·확인으로 3번.
            press(Protocol.KEY_BACK, digit(4), digit(2))
            assertEquals(listOf(3, 1), vm.ui.value.selection?.picked)
            assertEquals(1, vm.ui.value.cursor)
            press(Protocol.KEY_PREV, Protocol.KEY_OK, Protocol.KEY_NEXT, Protocol.KEY_NEXT, Protocol.KEY_OK)
            assertEquals(listOf(3, 1, 0, 2), vm.ui.value.selection?.picked)
            // 다 고르면 "다음" 버튼을 가리키고, 확인을 한 번 더 누르면 필터 고르기로 간다.
            assertEquals(4, vm.ui.value.cursor)
            press(Protocol.KEY_OK)
            assertTrue(vm.ui.value.filterStep)
            // 필터: 이전으로 돌면 마지막 필터. 뒤로 갔다가 다시 와도 남는다.
            press(Protocol.KEY_PREV)
            assertEquals(PhotoFilter.entries.last(), vm.ui.value.filter)
            press(Protocol.KEY_BACK)
            assertTrue(!vm.ui.value.filterStep)
            press(Protocol.KEY_OK)
            assertTrue(vm.ui.value.filterStep)
            vm.ui.first { it.strip != null }
            press(Protocol.KEY_OK)
            // 출력이 끝나고 ESP32가 대기로 돌아간 뒤의 확인은 "완료"일 뿐이고 새 판을 시작하지 않는다.
            advanceTimeBy(13_000)
            assertEquals(BoothState.DONE, vm.ui.value.state)
            assertEquals(listOf(3, 1, 0, 2), vm.ui.value.strip?.picked)
            press(Protocol.KEY_OK)
            assertEquals(BoothState.IDLE, vm.ui.value.state)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun remoteOkSkipsPositionGuide() = runTest(dispatcher) {
        // 카메라에 아무도 안 보여서 자리 안내가 끝나지 않는 상황.
        val vm = BoothViewModel(BoothDeps(NoVisionEngine, FakeCapturer, FakeDecoder, TempStorage(), cloud = NoopCloudUploader), dispatcher)
        vm.updateSettings { it.copy(mockMode = true, mockAutoPass = false) }
        vm.sendConfig()
        fun pressOk() {
            vm.mockKey(Protocol.KEY_OK)
            runCurrent()
        }
        try {
            advanceTimeBy(1_000)
            pressOk() // 대기 → 프레임 고르기
            pressOk() // 프레임 확정 → 자리 안내
            advanceTimeBy(3_000)
            assertEquals(BoothState.GUIDE, vm.ui.value.state)
            pressOk() // 자리 안내 건너뛰기
            advanceTimeBy(2_000)
            assertEquals(BoothState.MISSION, vm.ui.value.state)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun fourCutsArePickedThenReorderedThenPrint() = runTest(dispatcher) {
        // 미션은 만세로 고정하고 사람은 계속 만세를 한다. 고르기 화면에서는 손을 내린다.
        lateinit var vm: BoothViewModel
        val vision = ScriptedVision(backgroundScope) {
            if (vm.ui.value.state == BoothState.REVIEW) TestPoses.frame() else TestPoses.frame(TestPoses.manse())
        }
        val timelapse = FakeTimelapse()
        vm = BoothViewModel(BoothDeps(vision, FakeCapturer, FakeDecoder, TempStorage(), cloud = NoopCloudUploader, timelapse = timelapse), dispatcher)
        // 고르기 화면이 뜨면 네 장이 찍은 순서대로 골라져 있다. "다시 고르기"로 비우고 4, 2, 1번을 누르고
        // (1번은 한 번 뺐다 다시), 다 고르기 전에 "출력하기"를 눌러 본 뒤, 3번을 마저 고르고 스트립이 준비되면 "출력하기"를 누른다.
        val autoPicked = mutableListOf<Int>()
        backgroundScope.launch {
            vm.ui.first { it.state == BoothState.REVIEW && it.selection != null }
            delay(500)
            autoPicked += vm.ui.value.selection?.picked.orEmpty()
            vm.clearSelection()
            listOf(3, 1, 0, 0, 0).forEach { vm.togglePhoto(it); delay(300) }
            vm.confirmPrint() // 세 장뿐이라 무시된다.
            delay(3_000)
            vm.togglePhoto(2)
            vm.ui.first { it.strip != null }
            delay(1_000)
            vm.confirmPrint()
        }
        vm.updateSettings { it.copy(mockMode = true, mockAutoPass = false, config = it.config.copy(missionMode = 1)) }
        vm.sendConfig()
        val states = recordStates(vm)
        pressFinishOnDone(vm)
        val timelapsePaths = mutableListOf<String>()
        backgroundScope.launch { vm.ui.collect { ui -> ui.timelapsePath?.let { timelapsePaths += it } } }
        // 출력을 시작할 때의 선택을 기록한다. 다 고르기 전에 출력이 시작되면 안 된다.
        val pickedAtPrint = mutableListOf<List<Int>>()
        backgroundScope.launch {
            var prev = BoothState.IDLE
            vm.ui.collect { ui ->
                if (ui.state == BoothState.PRINTING && prev != BoothState.PRINTING) pickedAtPrint += ui.selection?.picked.orEmpty()
                prev = ui.state
            }
        }

        try {
            advanceTimeBy(ROUND_MS + 20_000)

            assertSubsequence(
                listOf(BoothState.GUIDE) + fourCuts() + listOf(BoothState.REVIEW, BoothState.PRINTING, BoothState.DONE, BoothState.IDLE),
                states,
            )
            // 처음에는 찍은 순서대로 네 장이 골라져 있었다.
            assertEquals(listOf(0, 1, 2, 3), autoPicked)
            // 다시 고른 순서(4·2·1·3번)대로 나갔고, 다 고르기 전의 "출력하기"로는 출력이 시작되지 않았다.
            assertEquals(listOf(3, 1, 0, 2), pickedAtPrint.firstOrNull())
            assertTrue(vm.ui.value.photoSpeed.startsWith("58368B"), vm.ui.value.photoSpeed)
            // 네 컷 동안 영상은 하나로 이어지고, 출력을 시작할 때 마무리된다.
            assertEquals(listOf("start", "finish"), timelapse.calls.take(2))
            assertTrue(timelapse.paths.first().endsWith("_1.mp4"), timelapse.paths.first())
            assertEquals(timelapse.paths.first(), timelapsePaths.firstOrNull())
        } finally {
            // 단언이 실패해도 ViewModel 루프를 멈춰야 runTest가 끝없이 돌지 않는다.
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun timelapseIsDroppedWhenSessionResetsBeforePrinting() = runTest(dispatcher) {
        val timelapse = FakeTimelapse()
        val vm = BoothViewModel(
            BoothDeps(NoVisionEngine, FakeCapturer, FakeDecoder, TempStorage(), cloud = NoopCloudUploader, timelapse = timelapse),
            dispatcher,
        )
        // 카메라가 없으니 자리 안내는 끄고, 미션은 통과하지 못하게 둔다.
        vm.updateSettings { it.copy(mockMode = true, mockAutoPass = false, config = it.config.copy(guideOn = false)) }
        vm.sendConfig()
        backgroundScope.launch {
            vm.ui.first { it.state == BoothState.MISSION }
            vm.mockReset()
        }

        try {
            advanceTimeBy(10_000)

            assertEquals("start", timelapse.calls.first())
            assertEquals("cancel", timelapse.calls.getOrNull(1))
            assertTrue("finish" !in timelapse.calls, timelapse.calls.toString())
        } finally {
            // 단언이 실패해도 ViewModel 루프를 멈춰야 runTest가 끝없이 돌지 않는다.
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun reloadMissionPicksAgainWithCurrentSettings() = runTest(dispatcher) {
        val vm = BoothViewModel(BoothDeps(NoVisionEngine, FakeCapturer, FakeDecoder, TempStorage(), cloud = NoopCloudUploader), dispatcher)
        // 카메라가 없으니 자리 안내는 끄고, 미션은 통과하지 못하게 둔다(미션 화면에 머문다).
        vm.updateSettings { it.copy(mockMode = true, mockAutoPass = false, config = it.config.copy(guideOn = false)) }
        vm.sendConfig()
        try {
            advanceTimeBy(5_000)
            assertEquals(BoothState.MISSION, vm.ui.value.state)

            // 운영자가 파도 타기로 고정하고 "미션 다시 뽑기"
            vm.updateSettings { it.copy(config = it.config.copy(missionMode = Mission.WAVE.id)) }
            vm.sendConfig()
            advanceTimeBy(500)

            assertEquals(BoothState.MISSION, vm.ui.value.state)
            assertEquals(Mission.WAVE, vm.ui.value.mission)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun printingUploadsPhotoAndTimelapseThenShowsQr() = runTest(dispatcher) {
        val uploads = mutableListOf<Pair<String, List<String>>>()
        val stripJpeg = mutableListOf<String>()
        val cloud = object : CloudUploader {
            override suspend fun upload(shareId: String, files: List<UploadFile>): Boolean {
                uploads += shareId to files.map { "${it.name}:${it.bytes.size}" }
                files.filter { it.name == "strip.jpg" }.forEach { stripJpeg += it.bytes.decodeToString() }
                return true
            }
        }
        val vm = BoothViewModel(
            BoothDeps(
                NoVisionEngine, FakeCapturer, FakeDecoder, TempStorage(),
                cloud = cloud, timelapse = FakeTimelapse(writeFile = true),
            ),
            dispatcher,
        )
        val page = "https://me.github.io/PosePhotoBooth/download/"
        vm.updateSettings {
            it.copy(
                mockMode = true,
                mockAutoPass = true,
                cloud = CloudSettings("https://abcd.supabase.co", "key", "booth", page),
            )
        }
        val doneScreens = mutableListOf<Pair<ShareState, String?>>()
        backgroundScope.launch {
            vm.ui.collect { if (it.state == BoothState.DONE) doneScreens += it.share to it.downloadUrl }
        }

        try {
            advanceTimeBy(ROUND_MS)

            val (id, files) = uploads.first()
            assertTrue(Regex("[0-9a-f]{32}").matches(id), id)
            // 고른 네 장을 이어 붙인 컬러 네컷 한 장과 타임랩스. FakeDecoder의 JPEG은 "가로x세로", FakeTimelapse는 3바이트 영상이다.
            assertEquals(listOf("strip.jpg:9", "timelapse.mp4:3"), files)
            assertEquals("1152x3648", stripJpeg.first())
            assertEquals(ShareState.READY to "$page?id=$id", doneScreens.last())
        } finally {
            // 단언이 실패해도 ViewModel 루프를 멈춰야 runTest가 끝없이 돌지 않는다.
            vm.viewModelScope.cancel()
        }
    }

    /** 부른 순서만 기록하고 finish에는 start에 받은 경로를 돌려준다. writeFile이면 그 경로에 3바이트를 쓴다. */
    private class FakeTimelapse(private val writeFile: Boolean = false) : TimelapseRecorder {
        val calls = mutableListOf<String>()
        val paths = mutableListOf<String>()

        override fun start(path: String, options: TimelapseOptions) {
            calls += "start"
            paths += path
        }

        override fun finish(onResult: (String?) -> Unit) {
            calls += "finish"
            val path = paths.lastOrNull()
            if (writeFile && path != null) {
                SystemFileSystem.sink(Path(path)).buffered().use { it.write(byteArrayOf(1, 2, 3)) }
            }
            onResult(path)
        }

        override fun cancel() {
            calls += "cancel"
        }
    }
}
