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

/** 판정은 가장 크게 보이는 사람(어깨너비가 가장 큰 사람)을 기준으로 한다. */
fun VisionFrame.primaryPerson(): Person? =
    people.filter { it.landmarks.size >= PoseIndex.COUNT }.maxByOrNull { it.shoulderWidth }

object MissionJudge {

    fun judge(mission: Mission, frame: VisionFrame, t: Thresholds = Thresholds()): Judgement = when (mission) {
        Mission.MANSE -> frame.primaryPerson()?.let { judgeManse(it, t) } ?: Judgement.NOT_EVALUATED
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
            "왼손목↑" to (lm[LW].y < lm[NOSE].y),
            "오른손목↑" to (lm[RW].y < lm[NOSE].y),
            "왼팔꿈치↑" to (lm[LE].y < lm[LS].y),
            "오른팔꿈치↑" to (lm[RE].y < lm[RS].y),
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

    private fun fromChecks(checks: List<Pair<String, Boolean>>): Judgement {
        val passed = checks.count { it.second }
        val detail = checks.joinToString(" ") { (name, ok) -> "${if (ok) "O" else "X"}$name" }
        return Judgement(match = passed == checks.size, score = passed * 100 / checks.size, evaluated = true, detail = detail)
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
