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
    /** 한 판의 컷 수. 1이면 예전 한 장 모드. 네 컷이면 고를 것 없이 찍은 네 장이 그대로 나간다. */
    val cuts: Int = 4,
    /** 찰칵 뒤 다음 컷 미션까지. */
    val betweenCutsMs: Long = 1_500,
    /** 미션을 이 시간 안에 못 하면 그냥 3·2·1을 시작한다(여러 컷이 한 미션에서 멈추지 않게). */
    val missionTimeoutMs: Long = 10_000,
)

/**
 * ESP32 없이 개발할 수 있게 ESP32 상태 머신을 흉내 낸다.
 * 사람 감지(시간이 지나면 감지된 것으로 봄) → 설 자리 안내 → [CUT n/4 → 미션 → N/K 판정(또는 시간 초과) → 3·2·1 → CAPTURE] × 4
 * → REVIEW(패드가 네 장을 다 골라 둔 채 "출력하기" 또는 엄지 업) → SEND_PHOTO → PRINT_DONE → IDLE.
 *
 * 미션은 최근 RESULT의 참여자 수로 혼자·둘이·여럿이 묶음을 정해 그 안에서 무작위로 고르고, 한 판 안에서는 되도록 겹치지 않게 한다.
 * 웃음 인식이 아직 없어 SMILE은 무작위로 고르지 않는다(missionMode로 고정하면 고를 수 있음).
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
    /** 최근 RESULT의 참여자 수. 미션을 고를 때 가장 많이 나온 값을 쓴다(한두 프레임 튀는 값 무시). */
    private val peopleWindow = ArrayDeque<Int>()
    private var timer: Job? = null
    private var cut = 0
    private val usedMissions = mutableSetOf<Mission>()
    /** 미션 시간 초과가 이전 미션에 걸리지 않게 미션마다 늘린다. */
    private var missionToken = 0
    /** 패드가 완료(QR) 화면에 있다(RESULT가 다시 올 때까지). 이때 확인 키는 패드의 "완료"일 뿐 새 판을 시작하지 않는다. */
    private var padOnDone = false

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

    /**
     * 리모컨 키를 누른 것처럼 처리한다. 키는 패드로 넘기고, ESP32가 직접 하는 두 가지만 여기서 한다:
     * 대기 화면의 확인 = 자리 안내(프레임 고르기)로, 미션 중의 다음 = 미션을 건너뛰고 3·2·1.
     */
    suspend fun simulateKey(code: Int) = mutex.withLock {
        if (_linkState.value != LinkState.CONNECTED) return@withLock
        emit(BoothCommand.Key(code))
        when {
            code == Protocol.KEY_OK && state == BoothState.IDLE && !padOnDone -> enterGuide()
            code == Protocol.KEY_NEXT && state == BoothState.MISSION -> startCountdown()
        }
    }

    override suspend fun sendConfig(config: BoothConfig) {
        mutex.withLock {
            this.config = config
            // 미션 화면에서 설정을 받으면 바뀐 설정(고정 미션, 인원수)으로 미션을 다시 고른다(운영자 "미션 다시 뽑기").
            if (state == BoothState.MISSION) startMission()
        }
        emit(BoothCommand.ConfigAck(config))
    }

    override suspend fun sendResult(packet: ResultPacket) = mutex.withLock {
        if (_linkState.value != LinkState.CONNECTED) return@withLock
        padOnDone = false
        peopleWindow.addLast(packet.people)
        while (peopleWindow.size > PEOPLE_WINDOW) peopleWindow.removeFirst()
        when (state) {
            BoothState.GUIDE -> {
                if (!config.guideOn || hold(window, pass(packet.guide == Guide.OK.code))) startRound()
            }
            BoothState.MISSION -> {
                if (hold(window, pass(packet.missionId == mission.id && packet.match))) startCountdown()
            }
            BoothState.REVIEW -> {
                val thumb = hold(window, pass(packet.gesture == Gesture.THUMB_UP.code))
                val palm = hold(palmWindow, !autoPass() && packet.gesture == Gesture.OPEN_PALM.code)
                when {
                    thumb -> startPrinting()
                    // 처음부터 다시 찍는다(여러 컷 모드에서는 패드가 고르는 동안 손바닥을 보내지 않는다).
                    palm -> startRound()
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
                // 실제 ESP32처럼 프린터로 넘긴 줄 수를 5%마다 알린다.
                for (percent in 5..100 step 5) {
                    delay(timing.printMs / 20)
                    emit(BoothCommand.PrintProgress(jobId, percent))
                }
                mutex.withLock {
                    state = BoothState.DONE
                    padOnDone = true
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
                    enterGuide()
                }
            }
        }
    }

    private suspend fun enterGuide() {
        state = BoothState.GUIDE
        window.clear()
        emit(BoothCommand.State(BoothState.GUIDE))
    }

    /** 한 판을 첫 컷부터 시작한다. */
    private suspend fun startRound() {
        cut = 1
        usedMissions.clear()
        emit(BoothCommand.Cut(cut, timing.cuts))
        startMission()
    }

    private suspend fun startMission() {
        mission = pickMission()
        state = BoothState.MISSION
        window.clear()
        palmWindow.clear()
        emit(BoothCommand.Mission(mission.id))
        emit(BoothCommand.State(BoothState.MISSION))
        val token = ++missionToken
        schedule {
            delay(timing.missionTimeoutMs)
            mutex.withLock { if (state == BoothState.MISSION && missionToken == token) startCountdown() }
        }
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
            if (cut < timing.cuts) {
                // 패드가 사진을 찍을 시간을 주고 다음 컷으로.
                delay(timing.betweenCutsMs)
                mutex.withLock {
                    if (state == BoothState.CAPTURE) {
                        cut++
                        emit(BoothCommand.Cut(cut, timing.cuts))
                        startMission()
                    }
                }
            } else {
                // 패드가 마지막 사진을 찍고 REVIEW(고르기) 화면으로 넘어갈 시간을 준다.
                delay(timing.captureToReviewMs)
                mutex.withLock {
                    state = BoothState.REVIEW
                    window.clear()
                    palmWindow.clear()
                }
            }
        }
    }

    private suspend fun startPrinting() {
        state = BoothState.PRINTING
        jobId = (jobId + 1) and 0xFF
        emit(BoothCommand.State(BoothState.PRINTING))
        emit(BoothCommand.SendPhoto(jobId))
    }

    /**
     * 고정 미션이 없으면 최근 인원수로 혼자·둘이·여럿이 묶음을 정하고 그 안에서 무작위로 고른다.
     * 한 판 안에서 이미 낸 미션은 묶음을 다 쓸 때까지 다시 내지 않는다.
     */
    private fun pickMission(): Mission {
        Mission.fromId(config.missionMode)?.let { return it }
        val pool = Mission.randomPool(recentPeople())
        val fresh = pool.filter { it !in usedMissions }.ifEmpty {
            usedMissions.removeAll(pool.toSet())
            pool
        }
        return fresh[random.nextInt(fresh.size)].also { usedMissions += it }
    }

    /** 최근 창에서 가장 많이 나온 인원수. 같으면 큰 쪽. */
    private fun recentPeople(): Int =
        peopleWindow.groupingBy { it }.eachCount().maxWithOrNull(compareBy({ it.value }, { it.key }))?.key ?: 0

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

    private companion object {
        /** RESULT 10Hz 기준 1초. */
        const val PEOPLE_WINDOW = 10
    }
}
