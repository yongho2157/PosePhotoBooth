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
import com.yongho.posephotobooth.cloud.SupabaseUploader
import com.yongho.posephotobooth.cloud.UploadFile
import com.yongho.posephotobooth.log.CsvExperimentLogger
import com.yongho.posephotobooth.log.LogEvent
import com.yongho.posephotobooth.log.LogEventType
import com.yongho.posephotobooth.model.AppSettings
import com.yongho.posephotobooth.model.BoothConfig
import com.yongho.posephotobooth.model.BoothState
import com.yongho.posephotobooth.model.CapturedPhoto
import com.yongho.posephotobooth.model.EncodeOptions
import com.yongho.posephotobooth.model.Gesture
import com.yongho.posephotobooth.model.GestureResult
import com.yongho.posephotobooth.model.Guide
import com.yongho.posephotobooth.model.Judgement
import com.yongho.posephotobooth.model.Mission
import com.yongho.posephotobooth.model.PhotoFilter
import com.yongho.posephotobooth.model.RecommendMode
import com.yongho.posephotobooth.model.ReviewDecision
import com.yongho.posephotobooth.model.RgbaImage
import com.yongho.posephotobooth.model.StripFrame
import com.yongho.posephotobooth.model.VisionFrame
import com.yongho.posephotobooth.model.VisionMode
import com.yongho.posephotobooth.photo.Bmp
import com.yongho.posephotobooth.photo.PrintImage
import com.yongho.posephotobooth.photo.PrintImageEncoder
import com.yongho.posephotobooth.photo.ColorStripImage
import com.yongho.posephotobooth.photo.StripLayout
import com.yongho.posephotobooth.photo.boothDate
import com.yongho.posephotobooth.platform.AppStorage
import com.yongho.posephotobooth.platform.SettingsStore
import com.yongho.posephotobooth.recommend.LlmBench
import com.yongho.posephotobooth.recommend.LlmBenchReport
import com.yongho.posephotobooth.recommend.LivePick
import com.yongho.posephotobooth.recommend.LiveRecommender
import com.yongho.posephotobooth.recommend.MissionFit
import com.yongho.posephotobooth.recommend.MissionStatsStore
import com.yongho.posephotobooth.recommend.NoTextGenerator
import com.yongho.posephotobooth.recommend.PoseContext
import com.yongho.posephotobooth.recommend.TextGenerator
import com.yongho.posephotobooth.recommend.toLog
import com.yongho.posephotobooth.resources.Res
import com.yongho.posephotobooth.vision.MissionJudge
import com.yongho.posephotobooth.vision.PhotoCapturer
import com.yongho.posephotobooth.vision.PhotoDecoder
import com.yongho.posephotobooth.vision.NoTimelapseRecorder
import com.yongho.posephotobooth.vision.PositionGuide
import com.yongho.posephotobooth.vision.participants
import com.yongho.posephotobooth.vision.TimelapseOptions
import com.yongho.posephotobooth.vision.TimelapseRecorder
import com.yongho.posephotobooth.vision.VisionEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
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
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

/** 플랫폼이 넘겨주는 구현들. */
class BoothDeps(
    val vision: VisionEngine,
    val capturer: PhotoCapturer,
    val decoder: PhotoDecoder,
    val storage: AppStorage,
    /** null이면 설정 화면의 Supabase로 올린다. 테스트에서 바꿔 끼운다. */
    val cloud: CloudUploader? = null,
    val timelapse: TimelapseRecorder = NoTimelapseRecorder,
    /** 포즈 추천용 언어 모델(패드 안에서 돈다). 없는 플랫폼은 NoTextGenerator. */
    val llm: TextGenerator = NoTextGenerator,
)

/** QR(사진·타임랩스 받기) 준비 상태. */
enum class ShareState {
    /** 올리지 않음(설정이 비었거나 아직 출력 전). */
    OFF,
    UPLOADING,
    READY,
    FAILED,
}

/** 찍은 사진과 출력 이미지. 미리보기는 백그라운드에서 미리 만들어 둔다. */
class PhotoBundle(
    val jpeg: ByteArray,
    val source: RgbaImage?,
    val print: PrintImage?,
    val colorPreview: ImageBitmap?,
    val printPreview: ImageBitmap?,
)

/** 직접 넣은 PNG 프레임(StripFrame.OVERLAY). image는 QR 이미지에, bitmap은 화면에 쓴다. */
class FrameOverlay(val image: RgbaImage, val bitmap: ImageBitmap)

/** 고른 사진으로 만든 네컷 스트립(출력 이미지와 미리보기). picked는 만들 때의 선택이다. */
class StripBundle(val picked: List<Int>, val print: PrintImage, val preview: ImageBitmap?)

enum class TrialMark(val label: String) { START("start"), SUCCESS("success"), FAIL("fail") }

/** 설정 화면 "추천 모델 시험"의 진행 상황과 결과. */
data class LlmTestState(val running: Boolean = false, val lines: List<String> = emptyList())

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
    /** ESP32가 사진을 다 받았으면 true. 출력 화면이 "보내는 중"에서 "인쇄 중"으로 바뀐다. */
    val photoSent: Boolean = false,
    /** ESP32가 PRINT_PROGRESS로 알려준 인쇄 진행(0~1). v0.1 펌웨어처럼 알려주지 않으면 null. */
    val paperProgress: Float? = null,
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
    /** 마지막으로 만든 타임랩스 MP4 경로. 다음 촬영을 시작하면 지운다. */
    val timelapsePath: String? = null,
    val share: ShareState = ShareState.OFF,
    /** QR에 넣을 다운로드 페이지 주소. 다 올렸을 때만 있다. */
    val downloadUrl: String? = null,
    /** 지금 컷(1부터)과 한 판의 전체 컷 수. ESP32가 CUT을 안 보내면 한 장 모드(1)다. */
    val cut: Int = 0,
    val totalCuts: Int = 1,
    /** 여러 컷 모드에서 이번 판에 찍은 사진들(컷 순서). */
    val shots: List<PhotoBundle> = emptyList(),
    /** 여러 컷 모드의 REVIEW에서 고르는 중인 사진. */
    val selection: ShotSelection? = null,
    /** 다 고르면 만드는 네컷 스트립. */
    val strip: StripBundle? = null,
    /**
     * 촬영 전 프레임 고르기를 마쳤는가. ESP32가 GUIDE로 넘어온 뒤 이 값이 true가 될 때까지 패드는 프레임 고르기 화면을 보여 주고
     * 자리 안내 결과를 보내지 않는다(그래서 ESP32가 촬영을 시작하지 않는다).
     */
    val frameConfirmed: Boolean = false,
    /** 프레임 고르기 남은 시간(초). 0이 되면 지금 프레임으로 넘어간다. */
    val frameSecondsLeft: Int = 0,
    /** 사진을 다 고른 뒤의 필터 고르기 화면인가. */
    val filterStep: Boolean = false,
    /** 컬러 네컷에 입힐 필터. */
    val filter: PhotoFilter = PhotoFilter.ORIGINAL,
    /**
     * 사진 고르기 화면에서 리모컨이 가리키는 자리. 0부터는 사진, shots.size는 "다음" 버튼이다.
     * 리모컨을 쓰기 전에는 null이라 터치로만 쓰는 손님에게는 보이지 않는다.
     */
    val cursor: Int? = null,
    /** 자리 잡는 동안 보여 주는 추천 미션. 서 있는 모습에 따라 바뀐다. 추천을 안 쓰거나 아무도 안 보이면 null. */
    val livePick: LivePick? = null,
    /** 지금 미션을 추천으로 골랐을 때의 이유(상황에 잘 맞아서 고른 경우만). */
    val missionReason: String? = null,
    /** 부스에서 쌓은 추천 기록 요약(설정 화면). */
    val recommendStats: String = "",
    /** 후보별 점수와 지금 모습(디버그 오버레이). */
    val recommendDebug: String = "",
) {
    /** 지금 프레임 고르기 화면을 보여 줄 때다. */
    val choosingFrame: Boolean get() = state == BoothState.GUIDE && !frameConfirmed

    /** 여러 컷(지금은 4컷)을 찍어 네컷 스트립으로 뽑는 모드. 네 장보다 많이 찍으면 네 장을 고른다. */
    val multiCut: Boolean get() = totalCuts > 1
}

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
    /** 완료(QR) 화면을 띄워 둔 동안 ESP32가 넘어간 상태. "완료"를 누르면 따라간다. */
    private var stateAfterDone: BoothState? = null
    private var sendingPhoto = false
    private var printJobId: Int? = null
    private var seq = 0
    private val holdWindow = ArrayDeque<Boolean>()
    private var lastLoggedResult: ResultPacket? = null
    private var lastFrameAt: TimeMark? = null
    private val frameTimes = ArrayDeque<TimeMark>()
    private var captureAt: TimeMark? = null
    private var photoPending = false
    /** 진행 중인 판의 QR id. 첫 미션에서 만들고 출력을 시작하거나 처음 화면으로 돌아가면 지운다. */
    private var shareId: String? = null
    private var timelapseCount = 0
    private val uploader: CloudUploader by lazy { deps.cloud ?: SupabaseUploader({ _settings.value.cloud }) }

    private val _llmTest = MutableStateFlow(LlmTestState())
    val llmTest: StateFlow<LlmTestState> = _llmTest.asStateFlow()

    /** PNG 프레임. 파일이 없으면 null이고, 그때 PNG 프레임 설정은 컬러드로 그린다. */
    private val _frameOverlay = MutableStateFlow<FrameOverlay?>(null)
    val frameOverlay: StateFlow<FrameOverlay?> = _frameOverlay.asStateFlow()

    /** 고르기 화면에서 "출력하기"를 눌렀다. ESP32에 엄지 업을 보내 출력을 시작하게 한다. */
    private var printRequested = false

    /** 자리 안내 화면에서 리모컨 확인을 눌렀다. ESP32가 촬영을 시작할 때까지 자리가 맞는 것으로 보낸다. */
    private var guideSkip = false

    /** 한 장 모드의 REVIEW에서 리모컨으로 고른 손동작(확인 = 엄지 업, 뒤로 = 손바닥). */
    private var remoteGesture: Gesture? = null

    /** 프레임 고르기 화면에서 지난 tick 수(100ms 단위). */
    private var frameTicks = 0
    private var stripJob: Job? = null

    // ---- 포즈 추천(docs/pose-live-recommender.md) ----
    private val statsStore = MissionStatsStore(deps.storage)
    private val recommender = LiveRecommender(statsStore.load())

    /** 이번 판에 컷마다 낸 미션(컷 번호 → 미션). 추천할 때 이미 낸 미션은 뺀다. */
    private val missionsByCut = mutableMapOf<Int, Mission>()

    /** 운영자가 마지막으로 ESP32에 보낸 설정. 추천은 여기서 미션 번호만 바꿔 보낸다. */
    private var appliedConfig: BoothConfig? = null

    /** 패드가 ESP32에 알려 둔 미션(CONFIG의 missionMode). null이면 ESP32는 운영자 설정 그대로다. */
    private var toldMission: Mission? = null

    /** 지금 미션이 나왔을 때의 모습과 맞는 정도, 누가 골랐는지(recommend·random·fixed). 끝날 때 기록에 쓴다. */
    private var missionStart: LivePick? = null
    private var missionBy = ""
    private var missionAt: TimeMark? = null

    /** 지금 미션에서 유지 게이지가 한 번이라도 다 찼다(= ESP32가 성공으로 본다). */
    private var missionHeld = false

    /** 운영자가 리모컨으로 지금 미션을 건너뛰었다. */
    private var missionSkipped = false

    /** 이번 컷에서 미션을 이미 한 번 바꿨다. 컷마다 한 번만 바꾼다. */
    private var missionSwapped = false

    /** 3·2·1이 시작됐다. 다음 tick에서 다음 컷의 미션을 골라 ESP32에 알린다. */
    private var pickNextCut = false

    init {
        _ui.update { it.copy(recommendStats = statsSummary()) }
        log(LogEventType.SESSION_START, extra = "protocol=${Protocol.VERSION}")
        deps.vision.start(currentModes()) { _frame.value = it }
        viewModelScope.launch { _frame.collect { onFrame() } }
        switchLink(_settings.value.mockMode)
        loadFrameOverlay()
        viewModelScope.launch {
            while (isActive) {
                delay(RESULT_INTERVAL_MS)
                tick()
            }
        }
    }

    override fun onCleared() {
        if (shareId != null) deps.timelapse.cancel()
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
            // 완료(QR) 화면은 손님이 "완료"를 누를 때까지 둔다. 그사이 ESP32가 넘어간 상태는 기억했다가 그때 따라간다.
            is BoothCommand.State -> if (_ui.value.state == BoothState.DONE && cmd.state != BoothState.ERROR) {
                stateAfterDone = cmd.state
            } else {
                enterState(cmd.state)
            }
            is BoothCommand.Mission -> {
                val mission = Mission.fromId(cmd.missionId)
                // 미션 화면에서 미션이 바뀌면(다시 뽑기) 이전 미션의 유지 기록을 버린다.
                holdWindow.clear()
                _ui.update { it.copy(mission = mission, holdProgress = 0f, judgement = Judgement.NOT_EVALUATED) }
                log(LogEventType.MISSION, extra = "mission=${cmd.missionId}")
                enterState(BoothState.MISSION)
                updateVisionModes()
                onMissionStarted(mission)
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
            is BoothCommand.ConfigAck -> {
                val want = _settings.value.config
                // 추천을 쓰는 동안에는 패드가 미션 번호만 바꿔 보낸다. 그 답은 운영자 설정과 미션 번호가 달라도 된다.
                val padPick = recommending && cmd.config.copy(missionMode = 0) == appliedConfig?.copy(missionMode = 0)
                when {
                    cmd.config == want -> _ui.update { it.copy(configAck = true) }
                    padPick -> if (appliedConfig == want) _ui.update { it.copy(configAck = true) }
                    else -> _ui.update { it.copy(configAck = false) }
                }
            }
            is BoothCommand.Cut -> {
                if (cmd.index <= 1) missionsByCut.clear()
                missionSwapped = false
                // 첫 컷이면 새 판이다. 앞 판의 사진과 선택을 버린다.
                _ui.update {
                    it.copy(
                        cut = cmd.index,
                        totalCuts = cmd.total,
                        shots = if (cmd.index <= 1) emptyList() else it.shots,
                        selection = null,
                        strip = null,
                    )
                }
                log(LogEventType.CUT, extra = "cut=${cmd.index}/${cmd.total}")
            }
            is BoothCommand.PrintProgress -> if (_ui.value.state == BoothState.PRINTING && cmd.jobId == printJobId) {
                // 인쇄를 시작했다면 사진은 이미 다 받은 것이다.
                _ui.update { it.copy(photoSent = true, paperProgress = cmd.percent / 100f) }
            }
            is BoothCommand.Key -> {
                // 미션 중의 다음 키는 ESP32가 미션을 건너뛰고 3·2·1로 간다. 성공·실패 기록에서 뺀다.
                if (cmd.code == Protocol.KEY_NEXT && _ui.value.state == BoothState.MISSION) missionSkipped = true
                onRemoteKey(cmd.code)
            }
            is BoothCommand.Unknown -> Unit
        }
    }

    private fun enterState(next: BoothState, message: String? = null) {
        val prev = _ui.value.state
        if (prev == next) return
        if (prev == BoothState.REVIEW && next == BoothState.MISSION) log(LogEventType.RETAKE)
        // 미션 화면에서 3·2·1로 넘어간다 = 미션이 끝났다(성공했거나 시간이 다 됐다).
        if (prev == BoothState.MISSION && next == BoothState.COUNTDOWN) onMissionEnded()
        val dropPhoto = next == BoothState.IDLE || next == BoothState.MISSION
        _ui.update {
            it.copy(
                state = next,
                message = message,
                mission = if (next == BoothState.IDLE) null else it.mission,
                countdown = if (next == BoothState.COUNTDOWN) it.countdown else null,
                photo = if (dropPhoto) null else it.photo,
                printProgress = if (next == BoothState.PRINTING) 0f else it.printProgress,
                photoSent = if (next == BoothState.PRINTING) false else it.photoSent,
                paperProgress = if (next == BoothState.PRINTING) null else it.paperProgress,
                holdProgress = 0f,
                cut = if (next == BoothState.IDLE) 0 else it.cut,
                totalCuts = if (next == BoothState.IDLE) 1 else it.totalCuts,
                shots = if (next == BoothState.IDLE) emptyList() else it.shots,
                selection = when {
                    next == BoothState.IDLE -> null
                    next == BoothState.REVIEW && it.multiCut -> ShotSelection(it.shots.size)
                    else -> it.selection
                },
                strip = if (next == BoothState.IDLE || next == BoothState.REVIEW) null else it.strip,
                frameConfirmed = if (next == BoothState.IDLE) false else it.frameConfirmed,
                frameSecondsLeft = if (next == BoothState.GUIDE && !it.frameConfirmed) FRAME_STEP_SECONDS else it.frameSecondsLeft,
                filterStep = if (next == BoothState.IDLE || next == BoothState.REVIEW) false else it.filterStep,
                filter = if (next == BoothState.IDLE || next == BoothState.REVIEW) PhotoFilter.ORIGINAL else it.filter,
                cursor = null,
                livePick = if (next == BoothState.GUIDE) it.livePick else null,
                missionReason = if (next == BoothState.MISSION || next == BoothState.COUNTDOWN) it.missionReason else null,
            )
        }
        if (next == BoothState.GUIDE) {
            frameTicks = 0
            recommender.newDraw()
        }
        if (next == BoothState.IDLE) {
            missionsByCut.clear()
            missionStart = null
            missionSwapped = false
            pickNextCut = false
            recommender.reset()
        }
        printRequested = false
        guideSkip = false
        remoteGesture = null
        if (next == BoothState.REVIEW && _ui.value.multiCut) {
            // 고를 것이 없으면(찍은 사진이 네 장 이하) 찍은 순서대로 다 골라 두고 바로 "출력하기"를 보여준다.
            // 카메라 없이 흐름을 시험할 때도 앞에서부터 네 장을 바로 고른다.
            val nothingToPick = _ui.value.shots.size <= ShotSelection.NEED
            if (nothingToPick || (_settings.value.mockMode && _settings.value.mockAutoPass)) {
                var s = _ui.value.selection ?: ShotSelection(0)
                repeat(s.need) { s = s.toggle(it) }
                updateSelection(s)
            }
        }
        holdWindow.clear()
        updateVisionModes()
        log(LogEventType.STATE, extra = "from=${prev.name}")
        updateSession(next)
        if (next == BoothState.DONE) stateAfterDone = null
    }

    /** 완료 화면에서 "완료"를 눌렀다. 처음 화면으로 돌아가고, 그사이 ESP32가 자리 안내 등으로 넘어갔으면 따라간다. */
    fun finishDone() {
        if (_ui.value.state != BoothState.DONE) return
        val esp32 = stateAfterDone
        enterState(BoothState.IDLE)
        if (esp32 != null && esp32 != BoothState.IDLE && esp32 != BoothState.DONE) enterState(esp32)
    }

    // ---- 촬영 한 판: 타임랩스와 QR ----

    /**
     * 첫 미션부터 출력 시작까지가 한 판이다. 다시 찍기(REVIEW → MISSION)는 같은 판에 이어 담는다.
     * 출력을 시작하면 타임랩스를 마무리하고 사진과 함께 올린다. 출력 전에 처음 화면으로 돌아가면 버린다.
     */
    private fun updateSession(next: BoothState) {
        when {
            next == BoothState.MISSION && shareId == null -> startSession()
            next == BoothState.PRINTING && shareId != null -> finishSession()
            next == BoothState.IDLE && shareId != null -> {
                shareId = null
                deps.timelapse.cancel()
            }
        }
    }

    private fun startSession() {
        // QR 주소에 들어가는 id. 남의 사진을 짐작해서 열 수 없게 무작위 128비트를 쓴다.
        shareId = Uuid.random().toHexString()
        timelapseCount++
        val dir = Path(deps.storage.documentsDir, "timelapse")
        runCatching { SystemFileSystem.createDirectories(dir) }
        val path = Path(dir, "posebooth_${sessionId}_$timelapseCount.mp4").toString()
        _ui.update { it.copy(timelapsePath = null, share = ShareState.OFF, downloadUrl = null) }
        deps.timelapse.start(path, TimelapseOptions(mirror = _settings.value.encode.mirror))
    }

    private fun finishSession() {
        val id = shareId ?: return
        shareId = null
        val ui = _ui.value
        val mirror = _settings.value.encode.mirror
        val started = TimeSource.Monotonic.markNow()
        val video = CompletableDeferred<String?>()
        deps.timelapse.finish { video.complete(it) }
        viewModelScope.launch {
            val path = video.await()
            _ui.update { it.copy(timelapsePath = path) }
            val ms = started.elapsedNow().inWholeMilliseconds
            log(LogEventType.TIMELAPSE, extra = "ok=${if (path != null) 1 else 0};finishMs=$ms;path=${path ?: ""}")
            share(id, ui, mirror, path)
        }
    }

    /**
     * 올릴 컬러 사진. 여러 컷 모드는 고른 네 장을 인쇄와 같은 배치로 이어 붙인 네컷 한 장(strip.jpg),
     * 한 장 모드는 photo.jpg다. 다운로드 페이지가 이 이름들을 읽는다. 무거운 일이라 workDispatcher에서 부른다.
     * ui는 출력을 시작할 때의 상태다(올리는 동안 다음 판이 시작돼도 그 판의 사진을 쓴다).
     */
    private fun photosToShare(ui: BoothUiState, mirror: Boolean): List<Pair<String, ByteArray>> {
        if (!ui.multiCut) return listOfNotNull(ui.photo?.jpeg?.let { "photo.jpg" to it })
        val picked = ui.strip?.picked ?: ui.selection?.picked.orEmpty()
        val sources = picked.mapNotNull { ui.shots.getOrNull(it)?.source }
        if (sources.isEmpty()) return emptyList()
        // 출력 스트립처럼 네 장이 안 되면 마지막 사진을 되풀이해 채운다.
        val photos = List(StripLayout.CUTS) { i -> sources[minOf(i, sources.size - 1)] }
        @OptIn(ExperimentalTime::class)
        val caption = boothDate(Clock.System.now().toEpochMilliseconds())
        val strip = ColorStripImage.compose(photos, caption, mirror, _settings.value.frame, _frameOverlay.value?.image, ui.filter)
        return listOfNotNull(deps.decoder.encodeJpeg(strip, STRIP_JPEG_QUALITY)?.let { "strip.jpg" to it })
    }

    /** 인쇄하는 동안 사진과 타임랩스를 올린다. 설정이 비어 있으면 QR 없이 넘어간다. */
    private suspend fun share(id: String, ui: BoothUiState, mirror: Boolean, videoPath: String?) {
        val cloud = _settings.value.cloud
        if (!cloud.isConfigured) return
        _ui.update { it.copy(share = ShareState.UPLOADING) }
        val started = TimeSource.Monotonic.markNow()
        val photos = withContext(workDispatcher) { photosToShare(ui, mirror) }
        if (photos.isEmpty()) {
            _ui.update { it.copy(share = ShareState.FAILED) }
            log(LogEventType.UPLOAD, extra = "ok=0;reason=no_photo")
            return
        }
        val files = withContext(workDispatcher) {
            buildList {
                photos.forEach { (name, bytes) -> add(UploadFile(name, bytes, "image/jpeg")) }
                videoPath?.let(::readFileOrNull)?.let { add(UploadFile("timelapse.mp4", it, "video/mp4")) }
            }
        }
        val ok = withContext(workDispatcher) { uploader.upload(id, files) }
        _ui.update {
            it.copy(share = if (ok) ShareState.READY else ShareState.FAILED, downloadUrl = if (ok) cloud.downloadUrl(id) else null)
        }
        val ms = started.elapsedNow().inWholeMilliseconds
        val bytes = files.sumOf { it.bytes.size }
        log(
            LogEventType.UPLOAD,
            extra = "ok=${if (ok) 1 else 0};ms=$ms;files=${files.joinToString("+") { it.name }};bytes=$bytes;url=${cloud.downloadUrl(id)}",
        )
    }

    private fun readFileOrNull(path: String): ByteArray? =
        runCatching { SystemFileSystem.source(Path(path)).buffered().use { it.readByteArray() } }.getOrNull()

    /**
     * PNG 프레임을 읽는다. 문서 폴더의 frame.png가 먼저고(앱을 다시 빌드하지 않고 바꿀 수 있다),
     * 없으면 앱에 넣은 composeResources/files/frame.png를 쓴다. 둘 다 없거나 못 읽으면 null.
     */
    private fun loadFrameOverlay() {
        viewModelScope.launch {
            _frameOverlay.value = withContext(workDispatcher) {
                runCatching {
                    val bytes = readFileOrNull(Path(deps.storage.documentsDir, FRAME_FILE).toString())
                        ?: Res.readBytes("files/$FRAME_FILE")
                    val bitmap = bytes.decodeToImageBitmap()
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.readPixels(pixels)
                    FrameOverlay(RgbaImage(bitmap.width, bitmap.height, pixels), bitmap)
                }.getOrNull()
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
        val multi = _ui.value.multiCut
        if (photo == null) {
            val retry = if (multi) "다음 컷으로 넘어가요." else "손바닥을 보이면 다시 찍어요."
            _ui.update { it.copy(message = "사진을 찍지 못했어요. $retry") }
        } else {
            val options = _settings.value.encode
            // 여러 컷 모드는 컷마다 출력 이미지를 만들지 않는다(고른 뒤 스트립으로 한 번 만든다).
            val bundle = withContext(workDispatcher) { buildBundle(photo.jpeg, null, options, withPrint = !multi) }
            _ui.update { it.copy(photo = bundle, shots = if (multi) it.shots + bundle else it.shots) }
        }
        photoPending = false
        val ui = _ui.value
        // 여러 컷 모드는 마지막 컷을 찍은 뒤에만 고르기(REVIEW)로 간다. 그 전에는 ESP32의 다음 CUT을 기다린다.
        if (ui.state == BoothState.CAPTURE && (!multi || ui.cut >= ui.totalCuts)) enterState(BoothState.REVIEW)
    }

    private fun buildBundle(jpeg: ByteArray, decoded: RgbaImage?, options: EncodeOptions, withPrint: Boolean = true): PhotoBundle {
        val source = decoded ?: deps.decoder.decode(jpeg, DECODE_MAX_SIDE)
        val print = if (withPrint) source?.let { PrintImageEncoder.encode(it, options) } else null
        val color = source?.scaledDown(PREVIEW_MAX_SIDE)?.let { bitmapOrNull(it.pixels, it.width, it.height) }
        val printPreview = print?.let { bitmapOrNull(it.toArgb(), it.width, it.height) }
        return PhotoBundle(jpeg, source, print, color, printPreview)
    }

    /** 미리보기를 못 만들어도 출력은 계속할 수 있게 실패를 삼킨다. */
    private fun bitmapOrNull(argb: IntArray, width: Int, height: Int): ImageBitmap? =
        runCatching { Bmp.encode(argb, width, height).decodeToImageBitmap() }.getOrNull()

    private fun reencode() {
        _ui.value.selection?.let { if (it.complete) composeStrip(it) }
        val current = _ui.value.photo ?: return
        if (_ui.value.multiCut) return
        val options = _settings.value.encode
        viewModelScope.launch {
            val bundle = withContext(workDispatcher) { buildBundle(current.jpeg, current.source, options) }
            if (_ui.value.photo === current) _ui.update { it.copy(photo = bundle) }
        }
    }

    // ---- 사진 고르기(여러 컷 모드, 터치) ----

    /** 고르기 화면에서 사진을 눌렀다. 안 고른 사진이면 고르고, 고른 사진이면 뺀다. */
    fun togglePhoto(index: Int) {
        val ui = _ui.value
        if (ui.state != BoothState.REVIEW || !ui.multiCut) return
        val sel = ui.selection ?: return
        val next = sel.toggle(index)
        if (next == sel) return
        updateSelection(next)
        log(LogEventType.SELECT, extra = "touch=${index + 1};picked=${next.picked.joinToString("+") { "${it + 1}" }}")
    }

    /** 고른 사진을 모두 뺀다("다시 고르기"). */
    /** 프레임 고르기 화면에서 "다음"을 눌렀다(또는 시간이 다 됐다). 이제 자리 안내로 넘어간다. */
    fun confirmFrame() {
        if (!_ui.value.choosingFrame) return
        _ui.update { it.copy(frameConfirmed = true, frameSecondsLeft = 0) }
        holdWindow.clear()
        log(LogEventType.SELECT, extra = "frame=${_settings.value.frame.name}")
    }

    /** 사진을 다 고르고 "다음"을 눌렀다. 필터 고르기로 넘어간다. */
    fun goToFilter() {
        val ui = _ui.value
        if (ui.state != BoothState.REVIEW || ui.selection?.complete != true) return
        _ui.update { it.copy(filterStep = true) }
    }

    /** 필터 고르기에서 사진 고르기로 돌아간다. */
    fun backToSelect() {
        if (_ui.value.state != BoothState.REVIEW) return
        printRequested = false
        _ui.update { it.copy(filterStep = false) }
    }

    fun selectFilter(filter: PhotoFilter) {
        val ui = _ui.value
        if (ui.state != BoothState.REVIEW || !ui.filterStep || ui.filter == filter) return
        _ui.update { it.copy(filter = filter) }
        log(LogEventType.SELECT, extra = "filter=${filter.name}")
    }

    fun clearSelection() {
        val sel = _ui.value.selection ?: return
        if (_ui.value.state == BoothState.REVIEW && sel.picked.isNotEmpty()) updateSelection(sel.clear())
    }

    /**
     * "출력하기"를 눌렀다. 다 골라서 스트립이 준비됐을 때만 받는다.
     * ESP32 펌웨어는 REVIEW에서 엄지 업 N/K로 출력을 시작하므로, 이후 RESULT의 손동작을 엄지 업으로 보낸다.
     */
    fun confirmPrint() {
        val ui = _ui.value
        if (ui.state != BoothState.REVIEW || ui.selection?.complete != true || ui.strip == null) return
        printRequested = true
        log(LogEventType.SELECT, extra = "print;picked=${ui.selection.picked.joinToString("+") { "${it + 1}" }}")
    }

    /**
     * 고르기 화면에서 ESP32로 보낼 손동작. 다 고르기 전에는 아무것도 안 보낸다(출력이나 다시 찍기가 시작되지 않게).
     * 다 고른 뒤에는 "출력하기"를 눌렀거나 필터 고르기 화면에서 실제로 엄지 업을 들었을 때만 엄지 업을 보낸다.
     */
    private fun selectGestureForEsp32(seen: Gesture): Gesture {
        val ui = _ui.value
        if (ui.selection?.complete != true || ui.strip == null) return Gesture.NONE
        // 엄지 업은 필터 고르기 화면에서만 받는다(사진을 고르다가 필터를 건너뛰고 출력되지 않게).
        return if (printRequested || (ui.filterStep && seen == Gesture.THUMB_UP)) Gesture.THUMB_UP else Gesture.NONE
    }

    // ---- 리모컨 ----

    /**
     * 리모컨 키를 지금 화면의 터치 동작으로 바꾼다. 이전·다음으로 옮기고 확인으로 고르며, 화면에 맞는 동작이 없으면 무시한다.
     * 대기 화면의 확인(자리 안내로)과 미션 중의 다음(바로 3·2·1)은 ESP32가 직접 한다.
     */
    private fun onRemoteKey(code: Int) {
        val ui = _ui.value
        when {
            ui.choosingFrame -> when (code) {
                Protocol.KEY_PREV -> stepFrame(-1)
                Protocol.KEY_NEXT -> stepFrame(1)
                Protocol.KEY_OK -> confirmFrame()
            }
            // 자리 안내: 자리가 안 맞아도 바로 찍는다(포즈 인식이 잘 안 될 때).
            ui.state == BoothState.GUIDE -> if (code == Protocol.KEY_OK) guideSkip = true
            ui.state == BoothState.REVIEW && !ui.multiCut -> when (code) {
                Protocol.KEY_OK -> remoteGesture = Gesture.THUMB_UP
                Protocol.KEY_BACK -> remoteGesture = Gesture.OPEN_PALM
            }
            ui.state == BoothState.REVIEW && ui.filterStep -> when (code) {
                Protocol.KEY_PREV -> stepFilter(-1)
                Protocol.KEY_NEXT -> stepFilter(1)
                Protocol.KEY_OK -> confirmPrint()
                Protocol.KEY_BACK -> backToSelect()
            }
            ui.state == BoothState.REVIEW -> selectByRemote(code)
            ui.state == BoothState.DONE -> if (code == Protocol.KEY_OK) finishDone()
        }
        log(LogEventType.SELECT, extra = "key=$code")
    }

    private fun stepFrame(step: Int) {
        val frames = StripFrame.available(hasOverlay = _frameOverlay.value != null)
        // 파일이 없는 PNG 프레임이 설정돼 있으면 화면처럼 컬러드(첫 칸)에서 시작한다.
        val at = frames.indexOf(_settings.value.frame).coerceAtLeast(0)
        selectFrame(frames[(at + step).mod(frames.size)])
    }

    private fun stepFilter(step: Int) {
        val filters = PhotoFilter.entries
        selectFilter(filters[(_ui.value.filter.ordinal + step).mod(filters.size)])
    }

    /**
     * 사진 고르기: 이전·다음으로 사진을 옮겨 다니고 확인으로 고르거나 뺀다. 숫자 키는 그 번호 사진을 바로 고르거나 뺀다.
     * 다 고르면 "다음" 버튼으로 옮겨 가서 확인을 한 번 더 누르면 필터 고르기로 간다. 뒤로는 "다시 고르기"다.
     */
    private fun selectByRemote(code: Int) {
        val ui = _ui.value
        val sel = ui.selection ?: return
        val count = ui.shots.size
        if (count == 0) return
        // "다음" 버튼(count)은 다 골랐을 때만 갈 수 있다.
        val places = if (sel.complete) count + 1 else count
        when (code) {
            Protocol.KEY_PREV, Protocol.KEY_NEXT -> {
                val step = if (code == Protocol.KEY_NEXT) 1 else -1
                val from = ui.cursor ?: if (step > 0) -1 else 0
                _ui.update { it.copy(cursor = (from + step).mod(places)) }
            }
            Protocol.KEY_OK -> when (val at = ui.cursor) {
                // 처음 누를 때: 이미 다 골라져 있으면(4컷) 바로 다음으로, 아니면 첫 사진부터 가리킨다.
                null -> if (sel.complete) goToFilter() else _ui.update { it.copy(cursor = 0) }
                count -> goToFilter()
                else -> toggleByRemote(at)
            }
            Protocol.KEY_BACK -> {
                clearSelection()
                _ui.update { it.copy(cursor = 0) }
            }
            in Protocol.KEY_DIGIT_0 + 1..Protocol.KEY_DIGIT_0 + 9 -> toggleByRemote(code - Protocol.KEY_DIGIT_0 - 1)
        }
    }

    private fun toggleByRemote(index: Int) {
        if (index !in _ui.value.shots.indices) return
        togglePhoto(index)
        _ui.update { it.copy(cursor = if (it.selection?.complete == true) it.shots.size else index) }
    }

    private fun updateSelection(sel: ShotSelection) {
        printRequested = false
        _ui.update { it.copy(selection = sel, strip = if (sel.complete) it.strip else null, filterStep = it.filterStep && sel.complete) }
        if (sel.complete) composeStrip(sel) else stripJob?.cancel()
    }

    /** 고른 사진으로 스트립을 만든다. 네 장이 안 되면(사진을 못 찍은 컷) 마지막 사진을 되풀이해 채운다. */
    private fun composeStrip(sel: ShotSelection) {
        val shots = _ui.value.shots
        val sources = sel.picked.mapNotNull { shots.getOrNull(it)?.source }
        if (sources.isEmpty()) return
        val photos = List(StripLayout.CUTS) { i -> sources[minOf(i, sources.size - 1)] }
        val options = _settings.value.encode
        @OptIn(ExperimentalTime::class)
        val caption = boothDate(Clock.System.now().toEpochMilliseconds())
        stripJob?.cancel()
        stripJob = viewModelScope.launch {
            val strip = withContext(workDispatcher) {
                val print = PrintImageEncoder.encodeStrip(photos, caption, options)
                StripBundle(sel.picked, print, bitmapOrNull(print.toArgb(), print.width, print.height))
            }
            if (_ui.value.selection?.picked == sel.picked) _ui.update { it.copy(strip = strip) }
        }
    }

    private suspend fun sendPhoto(jobId: Int) {
        enterState(BoothState.PRINTING)
        printJobId = jobId
        val link = link ?: return
        // 사진(여러 컷 모드는 스트립) 처리가 끝나기 전에 SEND_PHOTO가 오면 잠깐 기다린다.
        val print = if (_ui.value.multiCut) {
            _ui.value.strip?.print
                ?: if (_ui.value.selection?.complete == true) {
                    withTimeoutOrNull(PHOTO_WAIT_MS) { _ui.first { it.strip != null }.strip?.print }
                } else {
                    null
                }
        } else {
            _ui.value.photo?.print
                ?: if (photoPending) withTimeoutOrNull(PHOTO_WAIT_MS) { _ui.first { it.photo?.print != null }.photo?.print } else null
        }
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
        _ui.update {
            it.copy(photoSpeed = speed, photoSent = it.photoSent || ok, message = if (ok) null else "사진을 보내지 못했어요")
        }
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

    /** 프레임 고르기의 남은 시간을 줄이고, 다 되면(또는 자동 성공 시험이면) 지금 프레임으로 넘어간다. */
    private fun tickFrameStep(s: AppSettings) {
        frameTicks++
        val left = FRAME_STEP_SECONDS - (frameTicks * RESULT_INTERVAL_MS / 1000).toInt()
        if (left <= 0 || (s.mockMode && s.mockAutoPass)) {
            confirmFrame()
        } else if (left != _ui.value.frameSecondsLeft) {
            _ui.update { it.copy(frameSecondsLeft = left) }
        }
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
        // 프레임을 고르는 동안은 자리 안내 결과를 보내지 않는다(ESP32가 촬영을 시작하지 않게).
        val choosingFrame = ui.choosingFrame
        if (choosingFrame) tickFrameStep(s)
        val guide = when {
            choosingFrame -> Guide.NO_PERSON
            guideSkip && ui.state == BoothState.GUIDE -> Guide.OK
            else -> PositionGuide.guide(frame, mirrored = false, t = s.thresholds)
        }
        // 촬영 중에는 손동작을 보내지 않는다(ESP32가 REVIEW 판정을 미리 시작하지 않게).
        val seen = if (ui.state == BoothState.CAPTURE) Gesture.NONE else MissionJudge.reportedGesture(frame, s.thresholds)
        // 여러 컷 모드의 REVIEW는 터치로 사진 고르기다. 다 고른 뒤 "출력하기"(또는 엄지 업)만 ESP32로 보낸다.
        val selecting = ui.state == BoothState.REVIEW && ui.multiCut
        val gesture = if (selecting) selectGestureForEsp32(seen) else remoteGesture ?: seen
        val review = if (ui.state == BoothState.REVIEW) MissionJudge.judgeReview(frame, s.thresholds) else ReviewDecision.NONE
        // 지나가는 사람을 뺀 참여자 수. ESP32는 이 값으로 혼자·둘이·여럿이 미션을 고른다.
        val people = frame.participants(s.thresholds).size

        val success = when (ui.state) {
            BoothState.GUIDE -> guide == Guide.OK
            BoothState.MISSION -> judgement.match
            BoothState.REVIEW -> if (selecting) gesture == Gesture.THUMB_UP else review == ReviewDecision.PRINT
            else -> false
        }
        holdWindow.addLast(success)
        while (holdWindow.size > s.config.windowN) holdWindow.removeFirst()
        val progress = when {
            s.config.holdRule -> (holdWindow.count { it }.toFloat() / s.config.needK.coerceAtLeast(1)).coerceAtMost(1f)
            else -> if (success) 1f else 0f
        }

        if (ui.state == BoothState.MISSION && progress >= 1f) missionHeld = true
        // 추천이 고른 미션(CONFIG)을 RESULT보다 먼저 보낸다. ESP32가 이 RESULT로 촬영을 시작하더라도 고른 미션으로 내게.
        tickRecommend(frame, ui, s)

        val packet = ResultPacket(
            seq = seq,
            missionId = if (judging) mission.id else 0,
            match = judgement.match,
            score = judgement.score,
            gesture = gesture.code,
            smile = frame.smile?.let { (it * 100).roundToInt() } ?: 0,
            guide = guide.code,
            people = people,
        )
        _ui.update {
            it.copy(
                guide = guide,
                judgement = judgement,
                holdProgress = progress,
                reviewDecision = review,
                gesture = frame.gesture,
                smile = frame.smile,
                people = people,
            )
        }

        val link = link
        // 사진을 전송하는 동안에는 RESULT를 보내지 않는다.
        // 완료(QR) 화면에서도 보내지 않는다. QR을 찍는 손님을 보고 ESP32가 새 판을 시작하지 않게.
        if (link != null && ui.linkState == LinkState.CONNECTED && !sendingPhoto && ui.state != BoothState.DONE) {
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

    /** 대기 화면에서 손님이 프레임을 골랐다. 다음 손님에게도 그대로 남는다. */
    fun selectFrame(frame: StripFrame) = updateSettings { it.copy(frame = frame) }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val old = _settings.value
        val new = transform(old)
        if (new == old) return
        _settings.value = new
        store.save(new)
        if (new.mockMode != old.mockMode) switchLink(new.mockMode)
        if (new.encode != old.encode) reencode()
        // PNG 프레임을 고를 때마다 파일을 다시 읽는다(문서 폴더의 파일을 바꾼 뒤 다시 고르면 반영된다).
        if (new.frame != old.frame && new.frame == StripFrame.OVERLAY) loadFrameOverlay()
        if (new.debugOverlay != old.debugOverlay) updateVisionModes()
        if (new.config != old.config) _ui.update { it.copy(configAck = null) }
    }

    /** 실험 조건(CONFIG)을 ESP32에 보낸다. */
    fun sendConfig() {
        val link = link ?: return
        val config = _settings.value.config
        // 운영자 설정을 그대로 보낸다. 추천이 알려 둔 미션은 지워지고, 필요하면 다음 tick에서 다시 알린다.
        appliedConfig = config
        toldMission = null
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

    fun exportTimelapse() {
        _ui.value.timelapsePath?.let(deps.storage::share)
    }

    /** Mock 모드에서 리모컨 RESET을 누른 것처럼 한다. */
    fun mockReset() {
        val mock = link as? MockBoothLink ?: return
        viewModelScope.launch { mock.simulateReset() }
    }

    /** Mock 모드에서 리모컨 키(Protocol.KEY_*)를 누른 것처럼 한다. */
    fun mockKey(code: Int) {
        val mock = link as? MockBoothLink ?: return
        viewModelScope.launch { mock.simulateKey(code) }
    }

    // ---- 포즈 추천(실시간) ----

    /** 패드가 미션을 고르는 중인가. 운영자가 미션을 고정해 두면 그쪽이 먼저다. */
    private val recommending: Boolean
        get() = _settings.value.recommend == RecommendMode.LIVE && _settings.value.config.missionMode == 0

    /** 이번 판에 이미 낸 미션. exceptCut의 미션은 뺀다(그 컷의 미션을 바꿀 때). */
    private fun usedMissions(exceptCut: Int? = null): List<Mission> =
        missionsByCut.filterKeys { it != exceptCut }.values.toList()

    /**
     * 100ms마다: 서 있는 모습을 추천기에 넣고, 화면 상태에 맞게 추천을 고쳐 ESP32에 알린다.
     * - 자리 안내: 추천을 계속 고쳐 보여 주고 알려 둔다. ESP32가 촬영을 시작하는 순간의 추천이 첫 컷 미션이 된다.
     * - 미션: 지금 미션을 할 수 없는 모습이 2초 이어지면 한 번만 다른 미션으로 바꾼다.
     * - 3·2·1: 다음 컷의 미션을 골라 알려 둔다.
     * - 그 밖(고르기, 출력, 완료, 대기): ESP32를 운영자 설정으로 되돌린다.
     */
    private suspend fun tickRecommend(frame: VisionFrame, ui: BoothUiState, s: AppSettings) {
        recommender.observe(PoseContext.from(frame, s.thresholds))
        if (!recommending) {
            // 미션 화면에서는 되돌리지 않는다(ESP32는 설정을 받으면 미션을 다시 고른다).
            if (ui.state != BoothState.MISSION) releaseEsp32()
            if (ui.livePick != null || ui.recommendDebug.isNotEmpty()) _ui.update { it.copy(livePick = null, recommendDebug = "") }
            return
        }
        when (ui.state) {
            BoothState.GUIDE -> if (!ui.choosingFrame) {
                val pick = recommender.live()
                if (pick?.mission != ui.livePick?.mission || pick?.reason != ui.livePick?.reason) _ui.update { it.copy(livePick = pick) }
                if (pick != null && pick.mission != toldMission) tellEsp32(pick, "live")
            }
            BoothState.MISSION -> {
                val mission = ui.mission
                // 한 번이라도 포즈가 맞았으면 하려는 중이니 바꾸지 않는다.
                if (mission != null && !missionSwapped && !missionHeld && holdWindow.none { it }) {
                    val used = usedMissions(exceptCut = ui.cut)
                    if (recommender.blocked(mission, used)) {
                        recommender.swapFor(mission, used)?.let {
                            missionSwapped = true
                            tellEsp32(it, "swap")
                        }
                    }
                }
            }
            BoothState.COUNTDOWN -> if (pickNextCut) {
                pickNextCut = false
                // 마지막 컷 뒤에는 미션이 없다. 한 장 모드는 다시 찍을 수 있어 골라 둔다.
                if (!ui.multiCut || ui.cut < ui.totalCuts) {
                    recommender.newDraw()
                    recommender.pickNow(recommender.situation(usedMissions()))?.let { tellEsp32(it, "next") }
                }
            }
            BoothState.REVIEW -> if (ui.multiCut) releaseEsp32()
            BoothState.PRINTING, BoothState.DONE, BoothState.IDLE, BoothState.ERROR -> releaseEsp32()
            BoothState.CAPTURE -> Unit
        }
        if (s.debugOverlay) {
            val debug = recommendDebug(ui)
            if (debug != ui.recommendDebug) _ui.update { it.copy(recommendDebug = debug) }
        } else if (ui.recommendDebug.isNotEmpty()) {
            _ui.update { it.copy(recommendDebug = "") }
        }
    }

    /** 고른 미션을 ESP32에 알린다. ESP32는 다음 미션을 이 번호로 내고, 미션 화면에서 받으면 바로 이 미션으로 바꾼다. */
    private suspend fun tellEsp32(pick: LivePick, why: String) {
        val link = link ?: return
        val base = appliedConfig ?: return
        if (_ui.value.linkState != LinkState.CONNECTED || sendingPhoto) return
        toldMission = pick.mission
        link.sendConfig(base.copy(missionMode = pick.mission.id))
        log(LogEventType.RECOMMEND, extra = "why=$why;cut=${_ui.value.cut};${pick.toLog()}")
    }

    /** ESP32를 운영자 설정으로 되돌린다(패드가 꺼지거나 추천을 꺼도 ESP32가 스스로 미션을 고르게). */
    private suspend fun releaseEsp32() {
        if (toldMission == null || sendingPhoto) return
        val link = link
        val base = appliedConfig
        toldMission = null
        if (link != null && base != null && _ui.value.linkState == LinkState.CONNECTED) link.sendConfig(base)
    }

    /** 미션이 나왔다(ESP32가 MISSION을 보냈다). 누가 골랐는지와 그때의 모습을 적어 둔다. */
    private fun onMissionStarted(mission: Mission?) {
        missionAt = TimeSource.Monotonic.markNow()
        missionHeld = false
        missionSkipped = false
        if (mission == null) {
            missionStart = null
            return
        }
        val cut = _ui.value.cut
        missionsByCut[cut] = mission
        val ctx = recommender.situation(usedMissions(exceptCut = cut))
        val fit = MissionFit.of(mission, ctx)
        val start = LivePick(mission, fit, recommender.stats.estimate(mission, fit), ctx)
        val byPad = recommending && mission == toldMission
        missionStart = start
        missionBy = when {
            _settings.value.config.missionMode != 0 -> "fixed"
            byPad -> "recommend"
            else -> "random"
        }
        _ui.update { it.copy(missionReason = if (byPad) start.reason else null) }
    }

    /**
     * 미션이 끝났다. 성공 여부를 부스 기록에 더하고(추천이 이 기록으로 고쳐진다) 로그에 남긴다.
     * 무작위로 고른 미션도 기록한다. 무작위와 추천의 성공률을 로그(MISSION_END의 by)로 비교할 수 있다.
     */
    private fun onMissionEnded() {
        val start = missionStart ?: return
        missionStart = null
        val ui = _ui.value
        val s = _settings.value
        val ms = missionAt?.elapsedNow()?.inWholeMilliseconds ?: 0
        // 건너뛴 미션과 "인식 없이 자동 성공" 시험은 실제로 했는지 알 수 없어 기록에 넣지 않는다.
        val counted = !missionSkipped && !(s.mockMode && s.mockAutoPass)
        if (counted) {
            recommender.stats.record(start.mission, start.fit.tier, missionHeld)
            statsStore.save(recommender.stats)
            _ui.update { it.copy(recommendStats = statsSummary()) }
        }
        log(
            LogEventType.MISSION_END,
            extra = "cut=${ui.cut};ok=${if (missionHeld) 1 else 0};ms=$ms;by=$missionBy;counted=${if (counted) 1 else 0};" +
                "swapped=${if (missionSwapped) 1 else 0};${start.toLog()}",
        )
        missionSwapped = false
        pickNextCut = true
    }

    private fun statsSummary(): String {
        val stats = recommender.stats
        return if (stats.trials == 0) "아직 부스 기록이 없어요" else "부스 기록 ${stats.trials}번 (성공 ${stats.successes}번)"
    }

    /** 부스에서 쌓은 추천 기록을 지운다(연습 때 쌓인 기록을 버리고 새로 시작할 때). */
    fun clearRecommendStats() {
        recommender.stats.clear()
        statsStore.save(recommender.stats)
        _ui.update { it.copy(recommendStats = statsSummary()) }
    }

    private fun recommendDebug(ui: BoothUiState): String {
        val ctx = recommender.situation(usedMissions(exceptCut = if (ui.state == BoothState.MISSION) ui.cut else null))
        if (ctx.people == 0) return ""
        val scores = recommender.scores(ctx).joinToString("  ") { "${it.mission.title.removeSuffix("!")} ${(it.score * 100).roundToInt()}" }
        return "추천 $scores | ${ctx.toLog().replace(';', ' ')}"
    }

    // ---- 포즈 추천 모델 시험 ----

    /**
     * 문서 폴더에 넣어 둔 추천 모델(.litertlm)을 불러와 몇 번 추천시켜 보고, 걸린 시간·메모리·포즈 인식 속도를 잰다.
     * 결과는 설정 화면과 로그(LLM_TEST)에 남는다. 아직 촬영 흐름에는 쓰지 않는다(docs/pose-recommender.md).
     */
    fun runLlmTest(useGpu: Boolean) {
        if (_llmTest.value.running) return
        val llm = deps.llm
        if (!llm.available) {
            _llmTest.value = LlmTestState(
                lines = listOf("이 앱에는 모델 실행 라이브러리(LiteRTLM)가 없어요.", "docs/pose-recommender.md의 1번을 먼저 해 주세요."),
            )
            return
        }
        val model = findModelFile()
        if (model == null) {
            _llmTest.value = LlmTestState(
                lines = listOf("문서 폴더에 $MODEL_EXTENSION 파일이 없어요.", "파일 앱 > 나의 iPad > 포즈부스에 모델 파일을 넣어 주세요."),
            )
            return
        }
        _llmTest.value = LlmTestState(running = true, lines = listOf("시험을 준비하는 중…"))
        viewModelScope.launch {
            // 포즈 인식이 꺼진 화면(대기)에서도 인식 속도가 얼마나 떨어지는지 보려고, 시험하는 동안 켜 둔다.
            if (currentModes().isEmpty()) deps.vision.setModes(setOf(VisionMode.POSE))
            delay(LLM_TEST_WARMUP_MS)
            val report = try {
                LlmBench.run(
                    llm = llm,
                    modelPath = model.toString(),
                    modelName = model.name,
                    useGpu = useGpu,
                    live = PoseContext.from(freshFrame(), _settings.value.thresholds),
                    fps = { _ui.value.fps },
                    onProgress = { step -> _llmTest.value = LlmTestState(running = true, lines = listOf(step)) },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LlmBenchReport(ok = false, lines = listOf("시험 중 오류: ${e.message ?: e::class.simpleName}"), csv = "ok=0;error=exception")
            } finally {
                updateVisionModes()
            }
            _llmTest.value = LlmTestState(lines = report.lines)
            log(LogEventType.LLM_TEST, extra = report.csv)
        }
    }

    /** 문서 폴더 바로 아래의 .litertlm 파일. 여러 개면 이름순으로 첫 번째를 쓴다. */
    private fun findModelFile(): Path? = runCatching {
        SystemFileSystem.list(Path(deps.storage.documentsDir))
            .filter { it.name.endsWith(MODEL_EXTENSION, ignoreCase = true) }
            .minByOrNull { it.name }
    }.getOrNull()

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
        const val PHOTO_WAIT_MS = 15_000L
        const val DECODE_MAX_SIDE = 1280
        const val PREVIEW_MAX_SIDE = 640
        const val STRIP_JPEG_QUALITY = 90

        /** 프레임 고르기 제한 시간. 지나면 지금 고른 프레임으로 넘어간다. */
        const val FRAME_STEP_SECONDS = 30

        /** PNG 프레임 파일 이름(문서 폴더 또는 composeResources/files). */
        const val FRAME_FILE = "frame.png"
        const val FPS_WINDOW = 30

        /** 추천 모델 시험 전에 포즈 인식 FPS가 자리 잡을 때까지 기다리는 시간. */
        const val LLM_TEST_WARMUP_MS = 1_500L
        const val MODEL_EXTENSION = ".litertlm"

        /** UTC 기준 yyyyMMdd-HHmmss. */
        @OptIn(ExperimentalTime::class)
        fun newSessionId(): String {
            val iso = Clock.System.now().toString() // 2026-11-29T03:12:45.123Z
            return iso.substring(0, 19).replace("-", "").replace(":", "").replace("T", "-")
        }
    }
}
