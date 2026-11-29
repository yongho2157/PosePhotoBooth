package com.yongho.posephotobooth.booth

import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yongho.posephotobooth.ble.BoothCommand
import com.yongho.posephotobooth.ble.BoothLink
import com.yongho.posephotobooth.ble.KableBoothLink
import com.yongho.posephotobooth.ble.LinkState
import com.yongho.posephotobooth.ble.MockBoothLink
import com.yongho.posephotobooth.ble.Protocol
import com.yongho.posephotobooth.ble.ResultPacket
import com.yongho.posephotobooth.cloud.CloudUploader
import com.yongho.posephotobooth.cloud.NoopCloudUploader
import com.yongho.posephotobooth.log.CsvExperimentLogger
import com.yongho.posephotobooth.log.LogEvent
import com.yongho.posephotobooth.log.LogEventType
import com.yongho.posephotobooth.model.AppSettings
import com.yongho.posephotobooth.model.BoothState
import com.yongho.posephotobooth.model.CapturedPhoto
import com.yongho.posephotobooth.model.EncodeOptions
import com.yongho.posephotobooth.model.Gesture
import com.yongho.posephotobooth.model.GestureResult
import com.yongho.posephotobooth.model.Guide
import com.yongho.posephotobooth.model.Judgement
import com.yongho.posephotobooth.model.Mission
import com.yongho.posephotobooth.model.ReviewDecision
import com.yongho.posephotobooth.model.RgbaImage
import com.yongho.posephotobooth.model.VisionFrame
import com.yongho.posephotobooth.photo.Bmp
import com.yongho.posephotobooth.photo.PrintImage
import com.yongho.posephotobooth.photo.PrintImageEncoder
import com.yongho.posephotobooth.platform.AppStorage
import com.yongho.posephotobooth.platform.SettingsStore
import com.yongho.posephotobooth.vision.MissionJudge
import com.yongho.posephotobooth.vision.PhotoCapturer
import com.yongho.posephotobooth.vision.PhotoDecoder
import com.yongho.posephotobooth.vision.PositionGuide
import com.yongho.posephotobooth.vision.VisionEngine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** 플랫폼이 넘겨주는 구현들. */
class BoothDeps(
    val vision: VisionEngine,
    val capturer: PhotoCapturer,
    val decoder: PhotoDecoder,
    val storage: AppStorage,
    val cloud: CloudUploader = NoopCloudUploader,
)

/** 찍은 사진과 출력 이미지. 미리보기는 백그라운드에서 미리 만들어 둔다. */
class PhotoBundle(
    val jpeg: ByteArray,
    val source: RgbaImage?,
    val print: PrintImage?,
    val colorPreview: ImageBitmap?,
    val printPreview: ImageBitmap?,
)

enum class TrialMark(val label: String) { START("start"), SUCCESS("success"), FAIL("fail") }

data class BoothUiState(
    val state: BoothState = BoothState.ERROR,
    val mission: Mission? = null,
    val countdown: Int? = null,
    val guide: Guide = Guide.NO_PERSON,
    val judgement: Judgement = Judgement.NOT_EVALUATED,
    /** 최근 N개 중 성공 비율을 K로 나눈 값(0~1). 미션 게이지에 쓴다. */
    val holdProgress: Float = 0f,
    val reviewDecision: ReviewDecision = ReviewDecision.NONE,
    val gesture: GestureResult? = null,
    val smile: Float? = null,
    val people: Int = 0,
    val linkState: LinkState = LinkState.DISCONNECTED,
    val mockMode: Boolean = true,
    val photo: PhotoBundle? = null,
    val printProgress: Float = 0f,
    val lastCommand: String = "",
    val photoSpeed: String = "",
    val fps: Float = 0f,
    val message: String? = null,
    /** CONFIG_ACK가 보낸 값과 같으면 true, 다르면 false, 아직 모르면 null. */
    val configAck: Boolean? = null,
    val distanceCm: Int? = null,
    val trialNo: Int = 0,
    val sessionId: String = "",
    val logFile: String? = null,
)

/**
 * 진행은 ESP32가 정한다. 이 클래스는 ESP32 명령을 받아 화면 상태를 바꾸고,
 * 상태별로 인식 모드를 정하고, 100ms마다 RESULT를 보낸다.
 */
class BoothViewModel(
    private val deps: BoothDeps,
    /** 사진 디코딩과 인코딩처럼 무거운 일을 돌리는 곳. 테스트에서 바꿔 끼운다. */
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val store = SettingsStore(deps.storage)
    private val _settings = MutableStateFlow(store.load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val sessionId = newSessionId()
    private val logger = CsvExperimentLogger(deps.storage, sessionId, viewModelScope)

    private val _ui = MutableStateFlow(
        BoothUiState(mockMode = _settings.value.mockMode, sessionId = sessionId, logFile = logger.currentFile),
    )
    val ui: StateFlow<BoothUiState> = _ui.asStateFlow()

    /** 가장 최근 인식 결과(오버레이용). 아무 스레드에서나 갱신된다. */
    private val _frame = MutableStateFlow(VisionFrame.EMPTY)
    val frame: StateFlow<VisionFrame> = _frame.asStateFlow()

    private var link: BoothLink? = null
    private var linkJob: Job? = null
    private var doneTimeout: Job? = null
    private var sendingPhoto = false
    private var seq = 0
    private val holdWindow = ArrayDeque<Boolean>()
    private var lastLoggedResult: ResultPacket? = null
    private var lastFrameAt: TimeMark? = null
    private val frameTimes = ArrayDeque<TimeMark>()
    private var captureAt: TimeMark? = null
    private var photoPending = false

    init {
        log(LogEventType.SESSION_START, extra = "protocol=${Protocol.VERSION}")
        deps.vision.start(currentModes()) { _frame.value = it }
        viewModelScope.launch { _frame.collect { onFrame() } }
        switchLink(_settings.value.mockMode)
        viewModelScope.launch {
            while (isActive) {
                delay(RESULT_INTERVAL_MS)
                tick()
            }
        }
    }

    override fun onCleared() {
        deps.vision.stop()
    }

    // ---- 연결 ----

    private fun switchLink(mock: Boolean) {
        linkJob?.cancel()
        link?.let { old -> viewModelScope.launch { old.disconnect() } }
        val next: BoothLink = if (mock) {
            MockBoothLink(viewModelScope, autoPass = { _settings.value.mockAutoPass })
        } else {
            KableBoothLink(viewModelScope)
        }
        link = next
        _ui.update { it.copy(mockMode = mock, linkState = LinkState.DISCONNECTED, configAck = null) }
        linkJob = viewModelScope.launch {
            launch { next.commands.collect { handle(it) } }
            launch { next.linkState.collect { onLinkState(it) } }
            next.connect()
        }
    }

    private fun onLinkState(s: LinkState) {
        _ui.update { it.copy(linkState = s) }
        if (s == LinkState.CONNECTED) {
            sendConfig()
            if (_ui.value.state == BoothState.ERROR) enterState(BoothState.IDLE)
        } else {
            enterState(BoothState.ERROR, "부스와 연결하는 중이에요 (${s.label})")
        }
    }

    // ---- ESP32 명령 ----

    private fun handle(cmd: BoothCommand) {
        _ui.update { it.copy(lastCommand = cmd.toString()) }
        when (cmd) {
            is BoothCommand.State -> enterState(cmd.state)
            is BoothCommand.Mission -> {
                val mission = Mission.fromId(cmd.missionId)
                _ui.update { it.copy(mission = mission) }
                log(LogEventType.MISSION, extra = "mission=${cmd.missionId}")
                enterState(BoothState.MISSION)
                updateVisionModes()
            }
            is BoothCommand.Countdown -> {
                enterState(BoothState.COUNTDOWN)
                _ui.update { it.copy(countdown = cmd.n) }
                log(LogEventType.COUNTDOWN, extra = "n=${cmd.n}")
            }
            BoothCommand.Capture -> capture()
            is BoothCommand.SendPhoto -> viewModelScope.launch { sendPhoto(cmd.jobId) }
            is BoothCommand.PhotoResult -> Unit // KableBoothLink.sendPhoto가 기다렸다가 처리한다.
            is BoothCommand.PrintDone -> {
                val ms = captureAt?.elapsedNow()?.inWholeMilliseconds
                log(LogEventType.PRINT_DONE, extra = "job=${cmd.jobId};captureToPrintMs=${ms ?: ""}")
                enterState(BoothState.DONE)
            }
            is BoothCommand.Distance -> _ui.update { it.copy(distanceCm = cmd.cm) }
            BoothCommand.Reset -> enterState(BoothState.IDLE)
            is BoothCommand.ConfigAck -> _ui.update { it.copy(configAck = cmd.config == _settings.value.config) }
            is BoothCommand.Unknown -> Unit
        }
    }

    private fun enterState(next: BoothState, message: String? = null) {
        val prev = _ui.value.state
        if (prev == next) return
        if (prev == BoothState.REVIEW && next == BoothState.MISSION) log(LogEventType.RETAKE)
        val dropPhoto = next == BoothState.IDLE || next == BoothState.MISSION
        _ui.update {
            it.copy(
                state = next,
                message = message,
                mission = if (next == BoothState.IDLE) null else it.mission,
                countdown = if (next == BoothState.COUNTDOWN) it.countdown else null,
                photo = if (dropPhoto) null else it.photo,
                printProgress = if (next == BoothState.PRINTING) 0f else it.printProgress,
                holdProgress = 0f,
            )
        }
        holdWindow.clear()
        updateVisionModes()
        log(LogEventType.STATE, extra = "from=${prev.name}")

        doneTimeout?.cancel()
        if (next == BoothState.DONE) {
            // ESP32가 IDLE을 보내지 않을 때를 대비한 안전장치.
            doneTimeout = viewModelScope.launch {
                delay(DONE_TIMEOUT_MS)
                enterState(BoothState.IDLE)
            }
        }
    }

    // ---- 촬영과 출력 ----

    private fun capture() {
        enterState(BoothState.CAPTURE)
        captureAt = TimeSource.Monotonic.markNow()
        log(LogEventType.CAPTURE)
        photoPending = true
        deps.capturer.capture { photo -> viewModelScope.launch { onCaptured(photo) } }
    }

    private suspend fun onCaptured(photo: CapturedPhoto?) {
        if (photo == null) {
            _ui.update { it.copy(message = "사진을 찍지 못했어요. 손바닥을 보이면 다시 찍어요.") }
        } else {
            val options = _settings.value.encode
            val bundle = withContext(workDispatcher) { buildBundle(photo.jpeg, null, options) }
            _ui.update { it.copy(photo = bundle) }
        }
        photoPending = false
        if (_ui.value.state == BoothState.CAPTURE) enterState(BoothState.REVIEW)
    }

    private fun buildBundle(jpeg: ByteArray, decoded: RgbaImage?, options: EncodeOptions): PhotoBundle {
        val source = decoded ?: deps.decoder.decode(jpeg, DECODE_MAX_SIDE)
        val print = source?.let { PrintImageEncoder.encode(it, options) }
        val color = source?.scaledDown(PREVIEW_MAX_SIDE)?.let { bitmapOrNull(it.pixels, it.width, it.height) }
        val printPreview = print?.let { bitmapOrNull(it.toArgb(), it.width, it.height) }
        return PhotoBundle(jpeg, source, print, color, printPreview)
    }

    /** 미리보기를 못 만들어도 출력은 계속할 수 있게 실패를 삼킨다. */
    private fun bitmapOrNull(argb: IntArray, width: Int, height: Int): ImageBitmap? =
        runCatching { Bmp.encode(argb, width, height).decodeToImageBitmap() }.getOrNull()

    private fun reencode() {
        val current = _ui.value.photo ?: return
        val options = _settings.value.encode
        viewModelScope.launch {
            val bundle = withContext(workDispatcher) { buildBundle(current.jpeg, current.source, options) }
            if (_ui.value.photo === current) _ui.update { it.copy(photo = bundle) }
        }
    }

    private suspend fun sendPhoto(jobId: Int) {
        enterState(BoothState.PRINTING)
        val link = link ?: return
        // 사진 처리가 끝나기 전에 SEND_PHOTO가 오면 잠깐 기다린다.
        val print = _ui.value.photo?.print
            ?: if (photoPending) withTimeoutOrNull(PHOTO_WAIT_MS) { _ui.first { it.photo?.print != null }.photo?.print } else null
        if (print == null) {
            log(LogEventType.PHOTO_END, extra = "job=$jobId;ok=0;reason=no_photo")
            _ui.update { it.copy(message = "보낼 사진이 없어요") }
            return
        }
        log(LogEventType.PHOTO_START, extra = "job=$jobId;bytes=${print.data.size}")
        sendingPhoto = true
        val started = TimeSource.Monotonic.markNow()
        val ok = try {
            link.sendPhoto(print, jobId) { p -> _ui.update { it.copy(printProgress = p) } }
        } finally {
            sendingPhoto = false
        }
        val ms = started.elapsedNow().inWholeMilliseconds.coerceAtLeast(1)
        val kbps = print.data.size * 1000.0 / ms / 1024.0
        val speed = "${print.data.size}B / ${ms}ms (${(kbps * 10).roundToInt() / 10.0} KB/s)"
        _ui.update { it.copy(photoSpeed = speed, message = if (ok) null else "사진을 보내지 못했어요") }
        log(LogEventType.PHOTO_END, extra = "job=$jobId;ok=${if (ok) 1 else 0};bytes=${print.data.size};ms=$ms")
    }

    // ---- 인식 결과와 RESULT 송신 ----

    private fun onFrame() {
        val now = TimeSource.Monotonic.markNow()
        lastFrameAt = now
        frameTimes.addLast(now)
        while (frameTimes.size > FPS_WINDOW) frameTimes.removeFirst()
        if (frameTimes.size >= 2) {
            val seconds = frameTimes.first().elapsedNow().inWholeMilliseconds / 1000f
            if (seconds > 0f) _ui.update { it.copy(fps = (frameTimes.size - 1) / seconds) }
        }
    }

    /** 오래된 인식 결과는 버린다(인식이 꺼졌거나 멈춘 경우). */
    private fun freshFrame(): VisionFrame {
        val at = lastFrameAt ?: return VisionFrame.EMPTY
        return if (at.elapsedNow().inWholeMilliseconds > STALE_FRAME_MS) VisionFrame.EMPTY else _frame.value
    }

    private suspend fun tick() {
        val s = _settings.value
        val ui = _ui.value
        if (lastFrameAt?.let { it.elapsedNow().inWholeMilliseconds > STALE_FRAME_MS } == true && ui.fps != 0f) {
            _ui.update { it.copy(fps = 0f) }
        }
        val frame = freshFrame()
        val mission = ui.mission
        val judging = mission != null && (ui.state == BoothState.MISSION || ui.state == BoothState.COUNTDOWN)
        val judgement = if (judging) MissionJudge.judge(mission, frame, s.thresholds) else Judgement.NOT_EVALUATED
        val guide = PositionGuide.guide(frame, mirrored = false, t = s.thresholds)
        // 촬영 중에는 손동작을 보내지 않는다(ESP32가 REVIEW 판정을 미리 시작하지 않게).
        val gesture = if (ui.state == BoothState.CAPTURE) Gesture.NONE else MissionJudge.reportedGesture(frame, s.thresholds)
        val review = if (ui.state == BoothState.REVIEW) MissionJudge.judgeReview(frame, s.thresholds) else ReviewDecision.NONE

        val success = when (ui.state) {
            BoothState.GUIDE -> guide == Guide.OK
            BoothState.MISSION -> judgement.match
            BoothState.REVIEW -> review == ReviewDecision.PRINT
            else -> false
        }
        holdWindow.addLast(success)
        while (holdWindow.size > s.config.windowN) holdWindow.removeFirst()
        val progress = if (s.config.holdRule) {
            (holdWindow.count { it }.toFloat() / s.config.needK.coerceAtLeast(1)).coerceAtMost(1f)
        } else {
            if (success) 1f else 0f
        }

        val packet = ResultPacket(
            seq = seq,
            missionId = if (judging) mission.id else 0,
            match = judgement.match,
            score = judgement.score,
            gesture = gesture.code,
            smile = frame.smile?.let { (it * 100).roundToInt() } ?: 0,
            guide = guide.code,
            people = frame.people.size,
        )
        _ui.update {
            it.copy(
                guide = guide,
                judgement = judgement,
                holdProgress = progress,
                reviewDecision = review,
                gesture = frame.gesture,
                smile = frame.smile,
                people = frame.people.size,
            )
        }

        val link = link
        // 사진을 전송하는 동안에는 RESULT를 보내지 않는다.
        if (link != null && ui.linkState == LinkState.CONNECTED && !sendingPhoto) {
            link.sendResult(packet)
            seq = (seq + 1) and 0xFF
            val comparable = packet.copy(seq = 0)
            if (s.logAllResults || comparable != lastLoggedResult) {
                log(LogEventType.RESULT, packet = packet, extra = judgement.detail)
                lastLoggedResult = comparable
            }
        }
    }

    private fun currentModes() = VisionModes.forState(_ui.value.state, _ui.value.mission, _settings.value.debugOverlay)

    private fun updateVisionModes() = deps.vision.setModes(currentModes())

    // ---- 설정 화면 ----

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val old = _settings.value
        val new = transform(old)
        if (new == old) return
        _settings.value = new
        store.save(new)
        if (new.mockMode != old.mockMode) switchLink(new.mockMode)
        if (new.encode != old.encode) reencode()
        if (new.debugOverlay != old.debugOverlay) updateVisionModes()
        if (new.config != old.config) _ui.update { it.copy(configAck = null) }
    }

    /** 실험 조건(CONFIG)을 ESP32에 보낸다. */
    fun sendConfig() {
        val link = link ?: return
        val config = _settings.value.config
        _ui.update { it.copy(configAck = null) }
        viewModelScope.launch {
            link.sendConfig(config)
            log(LogEventType.CONFIG, extra = Protocol.encodeConfig(config).joinToString(" ") { (it.toInt() and 0xFF).toString() })
        }
    }

    fun markTrial(mark: TrialMark) {
        if (mark == TrialMark.START) _ui.update { it.copy(trialNo = it.trialNo + 1) }
        log(LogEventType.TRIAL_MARK, extra = mark.label)
    }

    fun exportLog() {
        logger.currentFile.let(deps.storage::share)
    }

    /** Mock 모드에서 리모컨 RESET을 누른 것처럼 한다. */
    fun mockReset() {
        val mock = link as? MockBoothLink ?: return
        viewModelScope.launch { mock.simulateReset() }
    }

    // ---- 로그 ----

    @OptIn(ExperimentalTime::class)
    private fun log(type: LogEventType, extra: String = "", packet: ResultPacket? = null) {
        val ui = _ui.value
        val s = _settings.value
        logger.log(
            LogEvent(
                timestamp = Clock.System.now().toString(),
                sessionId = sessionId,
                trialNo = ui.trialNo,
                event = type,
                state = ui.state.name,
                missionId = packet?.missionId ?: ui.mission?.id ?: 0,
                match = packet?.match ?: false,
                score = packet?.score ?: 0,
                gesture = packet?.gesture ?: Gesture.NONE.code,
                smile = packet?.smile ?: 0,
                guide = packet?.guide ?: Guide.NO_PERSON.code,
                people = packet?.people ?: 0,
                holdRule = s.config.holdRule,
                guideOn = s.config.guideOn,
                ledOn = s.config.ledOn,
                dither = s.encode.dither.name,
                extra = extra,
            ),
        )
    }

    private companion object {
        const val RESULT_INTERVAL_MS = 100L
        const val STALE_FRAME_MS = 500L
        const val DONE_TIMEOUT_MS = 15_000L
        const val PHOTO_WAIT_MS = 15_000L
        const val DECODE_MAX_SIDE = 1280
        const val PREVIEW_MAX_SIDE = 640
        const val FPS_WINDOW = 30

        /** UTC 기준 yyyyMMdd-HHmmss. */
        @OptIn(ExperimentalTime::class)
        fun newSessionId(): String {
            val iso = Clock.System.now().toString() // 2026-11-29T03:12:45.123Z
            return iso.substring(0, 19).replace("-", "").replace(":", "").replace("T", "-")
        }
    }
}
