package com.yongho.posephotobooth.vision

import com.yongho.posephotobooth.model.Gesture
import com.yongho.posephotobooth.model.Judgement
import com.yongho.posephotobooth.model.Landmark
import com.yongho.posephotobooth.model.Mission
import com.yongho.posephotobooth.model.Person
import com.yongho.posephotobooth.model.PoseIndex
import com.yongho.posephotobooth.model.ReviewDecision
import com.yongho.posephotobooth.model.Thresholds
import com.yongho.posephotobooth.model.VisionFrame
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 판정은 가장 크게 보이는 사람(어깨너비가 가장 큰 사람)을 기준으로 한다. */
fun VisionFrame.primaryPerson(): Person? =
    people.filter { it.landmarks.size >= PoseIndex.COUNT }.maxByOrNull { it.shoulderWidth }

object MissionJudge {

    fun judge(mission: Mission, frame: VisionFrame, t: Thresholds = Thresholds()): Judgement = when (mission) {
        Mission.MANSE -> frame.primaryPerson()?.let { judgeManse(it, t) } ?: Judgement.NOT_EVALUATED
        Mission.HEART -> frame.primaryPerson()?.let { judgeHeart(it, frame, t) } ?: Judgement.NOT_EVALUATED
        Mission.VICTORY -> judgeGesture(frame, Gesture.VICTORY, t)
        Mission.SMILE -> judgeSmile(frame, t)
    }

    /** REVIEW 화면: 엄지 업이면 출력, 손바닥이면 다시 찍기. */
    fun judgeReview(frame: VisionFrame, t: Thresholds = Thresholds()): ReviewDecision {
        val g = frame.gesture ?: return ReviewDecision.NONE
        if (g.score < t.minGestureScore) return ReviewDecision.NONE
        return when (g.category) {
            Gesture.THUMB_UP -> ReviewDecision.PRINT
            Gesture.OPEN_PALM -> ReviewDecision.RETAKE
            else -> ReviewDecision.NONE
        }
    }

    /** BLE로 보낼 손동작 값. 점수가 문턱값보다 낮으면 NONE. */
    fun reportedGesture(frame: VisionFrame, t: Thresholds = Thresholds()): Gesture {
        val g = frame.gesture ?: return Gesture.NONE
        return if (g.score >= t.minGestureScore) g.category else Gesture.NONE
    }

    /** 만세: 두 손목이 코보다 위, 두 팔꿈치가 어깨보다 위. */
    private fun judgeManse(p: Person, t: Thresholds): Judgement {
        val lm = p.landmarks
        if (!visible(lm, t, NOSE, LS, RS, LE, RE, LW, RW)) return Judgement.NOT_EVALUATED
        val checks = listOf(
            lm[LW].y < lm[NOSE].y,
            lm[RW].y < lm[NOSE].y,
            lm[LE].y < lm[LS].y,
            lm[RE].y < lm[RS].y,
        )
        return fromChecks(checks)
    }

    /**
     * 머리 위 하트: 두 손목이 코보다 위, 두 손목 사이 거리 < 어깨너비 × 0.5, 두 팔꿈치가 어깨보다 바깥쪽.
     * 거리는 영상 크기를 알면 픽셀 비율로 맞춰서 잰다(가로세로 비율이 달라 정규화 좌표끼리 바로 비교하면 틀어진다).
     */
    private fun judgeHeart(p: Person, frame: VisionFrame, t: Thresholds): Judgement {
        val lm = p.landmarks
        if (!visible(lm, t, NOSE, LS, RS, LE, RE, LW, RW)) return Judgement.NOT_EVALUATED
        val aspect = if (frame.imageWidth > 0 && frame.imageHeight > 0) {
            frame.imageHeight.toFloat() / frame.imageWidth
        } else {
            1f
        }
        val shoulderWidth = abs(lm[LS].x - lm[RS].x)
        val dx = lm[LW].x - lm[RW].x
        val dy = (lm[LW].y - lm[RW].y) * aspect
        val wristDistance = sqrt(dx * dx + dy * dy)
        val centerX = (lm[LS].x + lm[RS].x) / 2f
        val checks = listOf(
            lm[LW].y < lm[NOSE].y && lm[RW].y < lm[NOSE].y,
            wristDistance < shoulderWidth * t.heartWristRatio,
            abs(lm[LE].x - centerX) > abs(lm[LS].x - centerX),
            abs(lm[RE].x - centerX) > abs(lm[RS].x - centerX),
        )
        return fromChecks(checks)
    }

    private fun judgeGesture(frame: VisionFrame, target: Gesture, t: Thresholds): Judgement {
        val g = frame.gesture ?: return Judgement.NOT_EVALUATED
        val score = if (g.category == target) g.score else 0f
        return Judgement(match = score >= t.minGestureScore, score = (score * 100).roundToInt(), evaluated = true)
    }

    private fun judgeSmile(frame: VisionFrame, t: Thresholds): Judgement {
        val smile = frame.smile ?: return Judgement.NOT_EVALUATED
        return Judgement(match = smile >= t.minSmile, score = (smile * 100).roundToInt(), evaluated = true)
    }

    private fun fromChecks(checks: List<Boolean>): Judgement {
        val passed = checks.count { it }
        return Judgement(match = passed == checks.size, score = passed * 100 / checks.size, evaluated = true)
    }

    private fun visible(lm: List<Landmark>, t: Thresholds, vararg indices: Int): Boolean =
        indices.all { lm[it].visibility >= t.minVisibility }

    private const val NOSE = PoseIndex.NOSE
    private const val LS = PoseIndex.LEFT_SHOULDER
    private const val RS = PoseIndex.RIGHT_SHOULDER
    private const val LE = PoseIndex.LEFT_ELBOW
    private const val RE = PoseIndex.RIGHT_ELBOW
    private const val LW = PoseIndex.LEFT_WRIST
    private const val RW = PoseIndex.RIGHT_WRIST
}
