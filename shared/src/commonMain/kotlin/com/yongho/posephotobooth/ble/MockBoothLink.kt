package com.yongho.posephotobooth.ble

import com.yongho.posephotobooth.model.BoothConfig
import com.yongho.posephotobooth.model.BoothState
import com.yongho.posephotobooth.model.Gesture
import com.yongho.posephotobooth.model.Guide
import com.yongho.posephotobooth.model.Mission
import com.yongho.posephotobooth.photo.PrintImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

/** Mock 동작 시간(밀리초). 테스트에서 줄여 쓴다. */
data class MockTiming(
    val connectMs: Long = 300,
    val personArrivesMs: Long = 3_000,
    val countdownStepMs: Long = 1_000,
    val captureToReviewMs: Long = 2_000,
    val photoFrameMs: Long = 15,
    val printMs: Long = 2_000,
    val doneToIdleMs: Long = 5_000,
)

/**
 * ESP32 없이 개발할 수 있게 ESP32 상태 머신을 흉내 낸다.
 * 사람 감지(시간이 지나면 감지된 것으로 봄) → 설 자리 안내 → 무작위 미션 → N/K 판정 → 3·2·1 → CAPTURE
 * → 손동작 판정 → SEND_PHOTO → PRINT_DONE → IDLE.
 *
 * 1단계에서는 웃음 인식이 없으니 무작위 미션에서 SMILE은 고르지 않는다(missionMode로 고정하면 고를 수 있음).
 */
class MockBoothLink(
    private val scope: CoroutineScope,
    /** true면 인식 결과와 상관없이 매 판정을 성공으로 본다. */
    private val autoPass: () -> Boolean = { false },
    private val timing: MockTiming = MockTiming(),
    private val random: Random = Random.Default,
) : BoothLink {

    private val _linkState = MutableStateFlow(LinkState.DISCONNECTED)
    override val linkState: StateFlow<LinkState> = _linkState.asStateFlow()

    private val _commands = MutableSharedFlow<BoothCommand>(extraBufferCapacity = 64)
    override val commands: Flow<BoothCommand> = _commands.asSharedFlow()

    private val mutex = Mutex()
    private var config = BoothConfig()
    private var state = BoothState.IDLE
    private var mission = Mission.MANSE
    private var jobId = 0
    private val window = ArrayDeque<Boolean>()
    private val palmWindow = ArrayDeque<Boolean>()
    private var timer: Job? = null

    /** 지금 흉내 내는 ESP32 상태(디버그 표시용). */
    val mockState: BoothState get() = state

    override suspend fun connect() {
        if (_linkState.value == LinkState.CONNECTED) return
        _linkState.value = LinkState.CONNECTING
        delay(timing.connectMs)
        _linkState.value = LinkState.CONNECTED
        mutex.withLock { enterIdle() }
    }

    override suspend fun disconnect() {
        timer?.cancel()
        _linkState.value = LinkState.DISCONNECTED
    }

    /** 리모컨 RESET 버튼을 누른 것처럼 처리한다. */
    suspend fun simulateReset() = mutex.withLock {
        emit(BoothCommand.Reset)
        enterIdle()
    }

    override suspend fun sendConfig(config: BoothConfig) {
        mutex.withLock { this.config = config }
        emit(BoothCommand.ConfigAck(config))
    }

    override suspend fun sendResult(packet: ResultPacket) = mutex.withLock {
        if (_linkState.value != LinkState.CONNECTED) return@withLock
        when (state) {
            BoothState.GUIDE -> {
                if (!config.guideOn || hold(window, pass(packet.guide == Guide.OK.code))) startMission()
            }
            BoothState.MISSION -> {
                if (hold(window, pass(packet.missionId == mission.id && packet.match))) startCountdown()
            }
            BoothState.REVIEW -> {
                val thumb = hold(window, pass(packet.gesture == Gesture.THUMB_UP.code))
                val palm = hold(palmWindow, !autoPass() && packet.gesture == Gesture.OPEN_PALM.code)
                when {
                    thumb -> startPrinting()
                    palm -> startMission()
                }
            }
            else -> Unit
        }
    }

    override suspend fun sendPhoto(image: PrintImage, jobId: Int, onProgress: (Float) -> Unit): Boolean {
        if (_linkState.value != LinkState.CONNECTED) return false
        val frames = Protocol.photoFrames(jobId, image.width, image.height, image.data, Protocol.PHOTO_MAX_PAYLOAD)
        val receiver = PhotoReceiver()
        var code: PhotoResultCode? = null
        frames.forEachIndexed { i, f ->
            delay(timing.photoFrameMs)
            receiver.feed(f)?.let { code = it }
            onProgress((i + 1).toFloat() / frames.size)
        }
        val result = code ?: PhotoResultCode.TIMEOUT
        emit(BoothCommand.PhotoResult(jobId, result))
        if (result == PhotoResultCode.OK) {
            schedule {
                delay(timing.printMs)
                mutex.withLock {
                    state = BoothState.DONE
                    emit(BoothCommand.PrintDone(jobId))
                    emit(BoothCommand.State(BoothState.DONE))
                }
                delay(timing.doneToIdleMs)
                mutex.withLock { enterIdle() }
            }
        }
        return result == PhotoResultCode.OK
    }

    // ---- 아래는 mutex를 잡은 상태에서 부른다 ----

    private suspend fun enterIdle() {
        state = BoothState.IDLE
        window.clear()
        emit(BoothCommand.State(BoothState.IDLE))
        schedule {
            delay(timing.personArrivesMs)
            mutex.withLock {
                if (state == BoothState.IDLE) {
                    emit(BoothCommand.Distance(80))
                    state = BoothState.GUIDE
                    window.clear()
                    emit(BoothCommand.State(BoothState.GUIDE))
                }
            }
        }
    }

    private suspend fun startMission() {
        mission = pickMission()
        state = BoothState.MISSION
        window.clear()
        palmWindow.clear()
        emit(BoothCommand.Mission(mission.id))
        emit(BoothCommand.State(BoothState.MISSION))
    }

    private suspend fun startCountdown() {
        state = BoothState.COUNTDOWN
        emit(BoothCommand.State(BoothState.COUNTDOWN))
        schedule {
            for (n in 3 downTo 1) {
                emit(BoothCommand.Countdown(n))
                delay(timing.countdownStepMs)
            }
            mutex.withLock {
                state = BoothState.CAPTURE
                emit(BoothCommand.Capture)
            }
            // 패드가 사진을 찍고 REVIEW 화면으로 넘어갈 시간을 준다.
            delay(timing.captureToReviewMs)
            mutex.withLock {
                state = BoothState.REVIEW
                window.clear()
                palmWindow.clear()
            }
        }
    }

    private suspend fun startPrinting() {
        state = BoothState.PRINTING
        jobId = (jobId + 1) and 0xFF
        emit(BoothCommand.State(BoothState.PRINTING))
        emit(BoothCommand.SendPhoto(jobId))
    }

    private fun pickMission(): Mission {
        Mission.fromId(config.missionMode)?.let { return it }
        val candidates = listOf(Mission.MANSE, Mission.HEART, Mission.VICTORY)
        return candidates[random.nextInt(candidates.size)]
    }

    /** "최근 N개 중 K개" 규칙. holdRule이 꺼져 있으면 첫 성공에 바로 진행. */
    private fun hold(w: ArrayDeque<Boolean>, ok: Boolean): Boolean {
        if (!config.holdRule) return ok
        w.addLast(ok)
        while (w.size > config.windowN) w.removeFirst()
        return w.count { it } >= config.needK
    }

    private fun pass(ok: Boolean): Boolean = ok || autoPass()

    private fun schedule(block: suspend () -> Unit) {
        timer?.cancel()
        timer = scope.launch { block() }
    }

    private suspend fun emit(c: BoothCommand) = _commands.emit(c)
}
