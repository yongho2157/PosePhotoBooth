package com.yongho.posephotobooth

import com.yongho.posephotobooth.TestPoses.frame
import com.yongho.posephotobooth.TestPoses.gesture
import com.yongho.posephotobooth.model.Gesture
import com.yongho.posephotobooth.model.Mission
import com.yongho.posephotobooth.model.PoseIndex
import com.yongho.posephotobooth.model.ReviewDecision
import com.yongho.posephotobooth.vision.MissionJudge
import com.yongho.posephotobooth.vision.primaryPerson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MissionJudgeTest {

    @Test
    fun manseMatches() {
        val j = MissionJudge.judge(Mission.MANSE, frame(TestPoses.manse()))
        assertTrue(j.match)
        assertTrue(j.evaluated)
        assertEquals(100, j.score)
    }

    @Test
    fun armsDownIsNotManse() {
        val j = MissionJudge.judge(Mission.MANSE, frame(TestPoses.person()))
        assertFalse(j.match)
        assertTrue(j.evaluated)
        assertEquals(0, j.score)
    }

    @Test
    fun oneArmUpIsPartialManse() {
        val p = TestPoses.person(
            joints = mapOf(
                PoseIndex.LEFT_ELBOW to (0.62f to 0.38f),
                PoseIndex.LEFT_WRIST to (0.66f to 0.15f),
            ),
        )
        val j = MissionJudge.judge(Mission.MANSE, frame(p))
        assertFalse(j.match)
        assertEquals(50, j.score)
    }

    @Test
    fun lowVisibilityIsNotEvaluated() {
        val j = MissionJudge.judge(Mission.MANSE, frame(TestPoses.person(visibility = 0.3f)))
        assertFalse(j.match)
        assertFalse(j.evaluated)
    }

    @Test
    fun noPersonIsNotEvaluated() {
        val j = MissionJudge.judge(Mission.HEART, frame())
        assertFalse(j.evaluated)
    }

    @Test
    fun heartMatches() {
        val j = MissionJudge.judge(Mission.HEART, frame(TestPoses.heart()))
        assertTrue(j.match, "score=${j.score}")
    }

    @Test
    fun manseIsNotHeartBecauseWristsAreApart() {
        val j = MissionJudge.judge(Mission.HEART, frame(TestPoses.manse()))
        assertFalse(j.match)
    }

    @Test
    fun heartWithElbowsInsideFails() {
        val p = TestPoses.person(
            joints = mapOf(
                PoseIndex.LEFT_ELBOW to (0.55f to 0.30f),
                PoseIndex.RIGHT_ELBOW to (0.45f to 0.30f),
                PoseIndex.LEFT_WRIST to (0.51f to 0.12f),
                PoseIndex.RIGHT_WRIST to (0.49f to 0.12f),
            ),
        )
        assertFalse(MissionJudge.judge(Mission.HEART, frame(p)).match)
    }

    @Test
    fun victoryNeedsGestureScore() {
        assertTrue(MissionJudge.judge(Mission.VICTORY, frame(gesture = gesture(Gesture.VICTORY, 0.7f))).match)
        assertFalse(MissionJudge.judge(Mission.VICTORY, frame(gesture = gesture(Gesture.VICTORY, 0.5f))).match)
        assertFalse(MissionJudge.judge(Mission.VICTORY, frame(gesture = gesture(Gesture.THUMB_UP, 0.9f))).match)
        assertFalse(MissionJudge.judge(Mission.VICTORY, frame()).evaluated)
    }

    @Test
    fun smileWithoutValueIsNotEvaluated() {
        assertFalse(MissionJudge.judge(Mission.SMILE, frame()).evaluated)
    }

    @Test
    fun reviewDecision() {
        assertEquals(ReviewDecision.PRINT, MissionJudge.judgeReview(frame(gesture = gesture(Gesture.THUMB_UP))))
        assertEquals(ReviewDecision.RETAKE, MissionJudge.judgeReview(frame(gesture = gesture(Gesture.OPEN_PALM))))
        assertEquals(ReviewDecision.NONE, MissionJudge.judgeReview(frame(gesture = gesture(Gesture.THUMB_UP, 0.4f))))
        assertEquals(ReviewDecision.NONE, MissionJudge.judgeReview(frame(gesture = gesture(Gesture.VICTORY))))
        assertEquals(ReviewDecision.NONE, MissionJudge.judgeReview(frame()))
    }

    @Test
    fun primaryPersonIsWidestShoulders() {
        val small = TestPoses.manse(centerX = 0.3f, w = 0.1f)
        val big = TestPoses.person(centerX = 0.6f, shoulderWidth = 0.25f)
        val f = frame(small, big)
        assertSame(big, f.primaryPerson())
        // 판정도 크게 보이는 사람(팔을 내린 사람) 기준이다.
        assertFalse(MissionJudge.judge(Mission.MANSE, f).match)
    }

    @Test
    fun mediaPipeLabels() {
        assertEquals(Gesture.THUMB_UP, Gesture.fromMediaPipeLabel("Thumb_Up"))
        assertEquals(Gesture.OPEN_PALM, Gesture.fromMediaPipeLabel("Open_Palm"))
        assertEquals(Gesture.VICTORY, Gesture.fromMediaPipeLabel("Victory"))
        assertEquals(Gesture.NONE, Gesture.fromMediaPipeLabel("None"))
        assertEquals(Gesture.NONE, Gesture.fromMediaPipeLabel(null))
    }
}
