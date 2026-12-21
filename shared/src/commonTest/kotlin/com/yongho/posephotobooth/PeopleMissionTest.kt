package com.yongho.posephotobooth

import com.yongho.posephotobooth.TestPoses.frame
import com.yongho.posephotobooth.TestPoses.manse
import com.yongho.posephotobooth.TestPoses.person
import com.yongho.posephotobooth.ble.BoothCommand
import com.yongho.posephotobooth.ble.MockBoothLink
import com.yongho.posephotobooth.ble.MockTiming
import com.yongho.posephotobooth.ble.Protocol
import com.yongho.posephotobooth.ble.ResultPacket
import com.yongho.posephotobooth.model.BoothConfig
import com.yongho.posephotobooth.model.Gesture
import com.yongho.posephotobooth.model.Judgement
import com.yongho.posephotobooth.model.Mission
import com.yongho.posephotobooth.model.PeopleGroup
import com.yongho.posephotobooth.model.Person
import com.yongho.posephotobooth.model.PoseIndex.LEFT_WRIST
import com.yongho.posephotobooth.model.PoseIndex.NOSE
import com.yongho.posephotobooth.model.PoseIndex.RIGHT_INDEX
import com.yongho.posephotobooth.model.PoseIndex.RIGHT_WRIST
import com.yongho.posephotobooth.vision.MissionJudge
import com.yongho.posephotobooth.vision.participants
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 인원수로 미션 묶음 고르기와 2인·단체·1인 포즈 판정. 좌표는 카메라 원본 기준(사람의 왼쪽 관절이 x가 큼). */
class PeopleMissionTest {

    private fun judge(m: Mission, vararg people: Person): Judgement = MissionJudge.judge(m, frame(*people))

    private fun assertPass(m: Mission, vararg people: Person) {
        val j = judge(m, *people)
        assertTrue(j.evaluated && j.match, "$m should pass: ${j.detail}")
    }

    private fun assertFail(m: Mission, vararg people: Person) {
        val j = judge(m, *people)
        assertTrue(j.evaluated, "$m should be judged")
        assertFalse(j.match, "$m should fail: ${j.detail}")
    }

    // ---- 인원수와 묶음 ----

    @Test
    fun groupByPeople() {
        assertEquals(PeopleGroup.SOLO, PeopleGroup.of(0))
        assertEquals(PeopleGroup.SOLO, PeopleGroup.of(1))
        assertEquals(PeopleGroup.DUO, PeopleGroup.of(2))
        assertEquals(PeopleGroup.GROUP, PeopleGroup.of(3))
        assertEquals(PeopleGroup.GROUP, PeopleGroup.of(4))
        assertTrue(Mission.randomPool(2).all { it.group == PeopleGroup.DUO })
        assertTrue(Mission.randomPool(4).all { it.group == PeopleGroup.GROUP })
        assertFalse(Mission.SMILE in Mission.randomPool(1), "smile has no recognition yet")
        PeopleGroup.entries.forEach { g -> assertTrue(Mission.randomPool(g.minPeople).isNotEmpty(), "$g pool") }
    }

    @Test
    fun missionIdsAreUnique() {
        assertEquals(Mission.entries.size, Mission.entries.map { it.id }.toSet().size)
        // 2(머리 위 하트)와 8(팔짱)은 뺀 미션이라 비워 둔다.
        assertTrue(Mission.entries.all { it.id in 1..255 && it.id != 2 && it.id != 8 })
        assertEquals(null, Mission.fromId(8))
    }

    @Test
    fun participantsSkipPassersByAndSortByX() {
        val right = person(centerX = 0.7f, shoulderWidth = 0.2f)
        val left = person(centerX = 0.3f, shoulderWidth = 0.18f)
        val farAway = person(centerX = 0.95f, shoulderWidth = 0.05f)
        val ps = frame(right, farAway, left).participants()
        assertEquals(listOf(left, right), ps)
    }

    // ---- 혼자 ----

    @Test
    fun thumbsUp() {
        assertTrue(MissionJudge.judge(Mission.THUMBS_UP, frame(gesture = TestPoses.gesture(Gesture.THUMB_UP))).match)
        assertFalse(MissionJudge.judge(Mission.THUMBS_UP, frame(gesture = TestPoses.gesture(Gesture.VICTORY))).match)
    }

    @Test
    fun hello() {
        // 오른손만 얼굴 옆으로 들었다.
        assertPass(Mission.HELLO, person(joints = mapOf(RIGHT_WRIST to (0.36f to 0.25f))))
        assertPass(Mission.HELLO, person(joints = mapOf(LEFT_WRIST to (0.64f to 0.32f))))
        // 두 손을 다 들면 만세, 다 내리면 차렷.
        assertFail(Mission.HELLO, manse())
        assertFail(Mission.HELLO, person())
        // 입 가리기처럼 손이 얼굴 아래에 있으면 든 것이 아니다.
        assertFail(Mission.HELLO, person(joints = mapOf(RIGHT_INDEX to (0.50f to 0.33f), RIGHT_WRIST to (0.48f to 0.45f))))
    }

    @Test
    fun coverMouth() {
        assertPass(Mission.COVER_MOUTH, person(joints = mapOf(RIGHT_INDEX to (0.50f to 0.33f), RIGHT_WRIST to (0.48f to 0.45f))))
        assertFail(Mission.COVER_MOUTH, person())
    }

    // ---- 둘이: a는 x 0.3, b는 x 0.7 ----

    @Test
    fun duoNeedsTwoPeople() {
        assertFalse(judge(Mission.DUO_MANSE, manse()).evaluated)
        assertFalse(judge(Mission.HIGH_FIVE, person()).evaluated)
    }

    @Test
    fun duoManse() {
        assertPass(Mission.DUO_MANSE, manse(0.3f), manse(0.7f))
        val j = judge(Mission.DUO_MANSE, manse(0.3f), person(0.7f))
        assertFalse(j.match)
        assertEquals(50, j.score)
    }

    @Test
    fun highFive() {
        // a의 안쪽(b 쪽, x가 큰) 손목은 왼손목, b의 안쪽 손목은 오른손목. 어깨(0.5)보다 위에서 맞닿는다.
        val a = person(0.3f, joints = mapOf(LEFT_WRIST to (0.49f to 0.40f)))
        val b = person(0.7f, joints = mapOf(RIGHT_WRIST to (0.51f to 0.40f)))
        assertPass(Mission.HIGH_FIVE, a, b)
        assertFail(Mission.HIGH_FIVE, person(0.3f), person(0.7f))
        // 손을 맞대도 어깨 아래면 하이파이브가 아니다.
        val low = person(0.3f, joints = mapOf(LEFT_WRIST to (0.49f to 0.60f)))
        assertFail(Mission.HIGH_FIVE, low, person(0.7f, joints = mapOf(RIGHT_WRIST to (0.51f to 0.60f))))
    }

    @Test
    fun shoulderHug() {
        // a의 왼손목이 b의 오른어깨(0.6, 0.5) 위에
        assertPass(Mission.SHOULDER_HUG, person(0.3f, joints = mapOf(LEFT_WRIST to (0.61f to 0.49f))), person(0.7f))
        assertFail(Mission.SHOULDER_HUG, person(0.3f), person(0.7f))
    }

    @Test
    fun sitStand() {
        assertPass(Mission.SIT_STAND, person(0.3f, joints = mapOf(NOSE to (0.3f to 0.20f))), person(0.7f, joints = mapOf(NOSE to (0.7f to 0.40f))))
        // 나란히 서기만 하면 높이가 같다.
        assertFail(Mission.SIT_STAND, person(0.3f), person(0.7f))
    }

    @Test
    fun mirror() {
        // 바깥쪽: a는 x가 작은 오른손목, b는 x가 큰 왼손목.
        val a = person(0.3f, joints = mapOf(RIGHT_WRIST to (0.18f to 0.15f)))
        val b = person(0.7f, joints = mapOf(LEFT_WRIST to (0.82f to 0.15f)))
        assertPass(Mission.MIRROR, a, b)
        // 안쪽 팔을 들면 안 된다.
        val wrong = person(0.3f, joints = mapOf(LEFT_WRIST to (0.42f to 0.15f)))
        assertFail(Mission.MIRROR, wrong, b)
    }

    @Test
    fun duoUsesTwoLargestPeople() {
        val small = person(0.95f, shoulderWidth = 0.12f)
        assertPass(Mission.DUO_MANSE, manse(0.3f), manse(0.7f), small)
    }

    // ---- 여럿이: 0.2, 0.5, 0.8에 어깨너비 0.15 ----

    private val w = 0.15f

    @Test
    fun groupNeedsThreePeople() {
        assertFalse(judge(Mission.ALL_MANSE, manse(0.3f), manse(0.7f)).evaluated)
    }

    @Test
    fun allManse() {
        assertPass(Mission.ALL_MANSE, manse(0.2f, w), manse(0.5f, w), manse(0.8f, w))
        val j = judge(Mission.ALL_MANSE, manse(0.2f, w), person(0.5f, w), manse(0.8f, w))
        assertFalse(j.match)
        assertEquals(66, j.score)
    }

    @Test
    fun oneManse() {
        assertPass(Mission.ONE_MANSE, person(0.2f, w), manse(0.5f, w), person(0.8f, w))
        assertFail(Mission.ONE_MANSE, manse(0.2f, w), manse(0.5f, w), person(0.8f, w))
        assertFail(Mission.ONE_MANSE, person(0.2f, w), person(0.5f, w), person(0.8f, w))
    }

    @Test
    fun wave() {
        fun at(x: Float, noseY: Float) = person(x, w, mapOf(NOSE to (x to noseY)))
        assertPass(Mission.WAVE, at(0.2f, 0.20f), at(0.5f, 0.40f), at(0.8f, 0.20f))
        assertPass(Mission.WAVE, at(0.15f, 0.40f), at(0.4f, 0.20f), at(0.6f, 0.40f), at(0.85f, 0.20f))
        // 계단처럼 한쪽으로만 내려가면 파도가 아니다.
        assertFail(Mission.WAVE, at(0.2f, 0.10f), at(0.5f, 0.25f), at(0.8f, 0.40f))
        // 모두 같은 높이
        assertFail(Mission.WAVE, at(0.2f, 0.30f), at(0.5f, 0.30f), at(0.8f, 0.30f))
    }

    @Test
    fun pointCenter() {
        // 왼쪽 끝 사람은 x가 큰 쪽(왼손목)으로, 오른쪽 끝 사람은 x가 작은 쪽(오른손목)으로 어깨 높이에서 뻗는다.
        val left = person(0.2f, w, mapOf(LEFT_WRIST to (0.36f to 0.50f)))
        val right = person(0.8f, w, mapOf(RIGHT_WRIST to (0.64f to 0.50f)))
        assertPass(Mission.POINT_CENTER, left, person(0.5f, w), right)
        assertFail(Mission.POINT_CENTER, person(0.2f, w), person(0.5f, w), right)
    }

    @Test
    fun toleranceMakesItEasier() {
        // 손목 사이 0.15: 기본(0.6 × 0.2 = 0.12)으로는 멀고, 여유 1.5배면 맞닿은 것으로 본다.
        val a = person(0.3f, joints = mapOf(LEFT_WRIST to (0.425f to 0.40f)))
        val b = person(0.7f, joints = mapOf(RIGHT_WRIST to (0.575f to 0.40f)))
        assertFalse(MissionJudge.judge(Mission.HIGH_FIVE, frame(a, b)).match)
        val loose = com.yongho.posephotobooth.model.Thresholds(poseTolerance = 1.5f)
        assertTrue(MissionJudge.judge(Mission.HIGH_FIVE, frame(a, b), loose).match)
    }

    // ---- 통신 ----

    @Test
    fun configCarriesAnyMissionId() {
        val c = BoothConfig(missionMode = Mission.WAVE.id)
        assertEquals(c, Protocol.decodeConfig(Protocol.encodeConfig(c)))
    }

    // ---- Mock이 인원수로 미션을 고른다 ----

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun missionPickedFor(peopleSeen: List<Int>): Mission = run {
        var picked: Mission? = null
        runTest {
            val link = MockBoothLink(backgroundScope, timing = MockTiming(connectMs = 1, personArrivesMs = 1), random = Random(7))
            val commands = mutableListOf<BoothCommand>()
            backgroundScope.launch { link.commands.collect { commands += it } }
            runCurrent()
            link.connect()
            // 자리 안내를 끄면 GUIDE에서 첫 RESULT에 바로 미션을 낸다.
            link.sendConfig(BoothConfig(guideOn = false))
            advanceTimeBy(10)
            peopleSeen.forEach { n -> link.sendResult(ResultPacket(0, 0, false, 0, 0, 0, 0, people = n)) }
            runCurrent()
            picked = commands.filterIsInstance<BoothCommand.Mission>().first().let { Mission.fromId(it.missionId) }
        }
        picked!!
    }

    @Test
    fun mockPicksMissionByPeople() {
        assertEquals(PeopleGroup.SOLO, missionPickedFor(listOf(1)).group)
        assertEquals(PeopleGroup.DUO, missionPickedFor(listOf(2)).group)
        assertEquals(PeopleGroup.GROUP, missionPickedFor(listOf(4)).group)
    }
}
