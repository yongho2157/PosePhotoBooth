package com.yongho.posephotobooth

import androidx.lifecycle.viewModelScope
import com.yongho.posephotobooth.booth.BoothDeps
import com.yongho.posephotobooth.booth.BoothViewModel
import com.yongho.posephotobooth.model.BoothState
import com.yongho.posephotobooth.model.CapturedPhoto
import com.yongho.posephotobooth.model.Gesture
import com.yongho.posephotobooth.model.RgbaImage
import com.yongho.posephotobooth.model.VisionFrame
import com.yongho.posephotobooth.model.VisionMode
import com.yongho.posephotobooth.platform.AppStorage
import com.yongho.posephotobooth.vision.NoVisionEngine
import com.yongho.posephotobooth.vision.PhotoCapturer
import com.yongho.posephotobooth.vision.PhotoDecoder
import com.yongho.posephotobooth.vision.VisionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** Mock 모드에서 부스 흐름이 끝까지 도는지 ViewModel 단위로 확인한다(완료 조건 2). */
@OptIn(ExperimentalCoroutinesApi::class)
class BoothFlowTest {
    private val dispatcher = StandardTestDispatcher()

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

    private fun assertSubsequence(expected: List<BoothState>, actual: List<BoothState>) {
        var i = 0
        for (s in actual) if (i < expected.size && s == expected[i]) i++
        assertTrue(i == expected.size, "expected $expected in order, got $actual")
    }

    @Test
    fun mockAutoPassRunsWholeCycle() = runTest(dispatcher) {
        val vm = BoothViewModel(BoothDeps(NoVisionEngine, FakeCapturer, FakeDecoder, TempStorage()), dispatcher)
        vm.updateSettings { it.copy(mockMode = true, mockAutoPass = true) }
        val states = recordStates(vm)

        advanceTimeBy(30_000)

        assertSubsequence(
            listOf(
                BoothState.IDLE, BoothState.GUIDE, BoothState.MISSION, BoothState.COUNTDOWN, BoothState.CAPTURE,
                BoothState.REVIEW, BoothState.PRINTING, BoothState.DONE, BoothState.IDLE,
            ),
            states,
        )
        assertTrue(vm.ui.value.photoSpeed.startsWith("23040B"), vm.ui.value.photoSpeed)
        vm.viewModelScope.cancel()
    }

    @Test
    fun openPalmRetakesThenThumbUpPrints() = runTest(dispatcher) {
        lateinit var vm: BoothViewModel
        var reviews = 0
        var lastState = BoothState.IDLE
        val vision = ScriptedVision(backgroundScope) {
            val state = vm.ui.value.state
            if (state == BoothState.REVIEW && lastState != BoothState.REVIEW) reviews++
            lastState = state
            when (state) {
                // 첫 REVIEW는 손바닥(다시 찍기), 두 번째는 엄지 업(출력)
                BoothState.REVIEW -> TestPoses.frame(
                    gesture = TestPoses.gesture(if (reviews == 1) Gesture.OPEN_PALM else Gesture.THUMB_UP),
                )
                else -> TestPoses.frame(TestPoses.manse())
            }
        }
        vm = BoothViewModel(BoothDeps(vision, FakeCapturer, FakeDecoder, TempStorage()), dispatcher)
        vm.updateSettings { it.copy(mockMode = true, mockAutoPass = false, config = it.config.copy(missionMode = 1)) }
        vm.sendConfig()
        val states = recordStates(vm)

        advanceTimeBy(45_000)

        assertSubsequence(
            listOf(
                BoothState.GUIDE, BoothState.MISSION, BoothState.COUNTDOWN, BoothState.CAPTURE, BoothState.REVIEW,
                BoothState.MISSION, BoothState.COUNTDOWN, BoothState.CAPTURE, BoothState.REVIEW,
                BoothState.PRINTING, BoothState.DONE, BoothState.IDLE,
            ),
            states,
        )
        vm.viewModelScope.cancel()
    }
}
