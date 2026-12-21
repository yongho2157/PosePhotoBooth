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
import kotlin.math.hypot
import kotlin.math.roundToInt

/** 판정은 가장 크게 보이는 사람(어깨너비가 가장 큰 사람)을 기준으로 한다. */
fun VisionFrame.primaryPerson(): Person? =
    people.filter { it.landmarks.size >= PoseIndex.COUNT }.maxByOrNull { it.shoulderWidth }

/**
 * 사진에 함께 찍히는 사람들. 어깨가 보이고, 가장 크게 보이는 사람의 participantRatio배 이상 크게 보여야 한다
 * (멀리 지나가는 사람은 뺀다). 카메라 원본 x가 작은 쪽부터 정렬한다. 인원수(RESULT people)도 이것으로 센다.
 */
fun VisionFrame.participants(t: Thresholds = Thresholds()): List<Person> {
    val visible = people.filter { p ->
        p.landmarks.size >= PoseIndex.COUNT &&
            p.landmarks[PoseIndex.LEFT_SHOULDER].visibility >= t.minVisibility &&
            p.landmarks[PoseIndex.RIGHT_SHOULDER].visibility >= t.minVisibility
    }
    val largest = visible.maxOfOrNull { it.shoulderWidth } ?: return emptyList()
    return visible.filter { it.shoulderWidth >= largest * t.participantRatio }.sortedBy { it.centerX }
}

/** 어깨 가운데 x. */
val Person.centerX: Float
    get() = (landmarks[PoseIndex.LEFT_SHOULDER].x + landmarks[PoseIndex.RIGHT_SHOULDER].x) / 2f

object MissionJudge {

    fun judge(mission: Mission, frame: VisionFrame, t: Thresholds = Thresholds()): Judgement = when (mission) {
        Mission.MANSE -> solo(frame) { judgeManse(it, t) }
        Mission.VICTORY -> judgeGesture(frame, Gesture.VICTORY, t)
        Mission.SMILE -> judgeSmile(frame, t)
        Mission.THUMBS_UP -> judgeGesture(frame, Gesture.THUMB_UP, t)
        Mission.HELLO -> solo(frame) { judgeHello(it, t) }
        Mission.COVER_MOUTH -> solo(frame) { judgeCoverMouth(it, t) }
        Mission.DUO_MANSE -> duo(frame, t) { a, b -> everyone(listOf(a, b)) { judgeManse(it, t) } }
        Mission.HIGH_FIVE -> duo(frame, t) { a, b -> judgeHighFive(a, b, t) }
        Mission.SHOULDER_HUG -> duo(frame, t) { a, b -> judgeShoulderHug(a, b, t) }
        Mission.SIT_STAND -> duo(frame, t) { a, b -> judgeSitStand(a, b, t) }
        Mission.MIRROR -> duo(frame, t) { a, b -> judgeMirror(a, b, t) }
        Mission.ALL_MANSE -> group(frame, t) { ps -> everyone(ps) { judgeManse(it, t) } }
        Mission.ONE_MANSE -> group(frame, t) { ps -> judgeOneManse(ps, t) }
        Mission.WAVE -> group(frame, t) { ps -> judgeWave(ps, t) }
        Mission.POINT_CENTER -> group(frame, t) { ps -> judgePointCenter(ps, t) }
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

    // ---- 누구를 판정할지 ----

    private fun solo(frame: VisionFrame, judge: (Person) -> Judgement): Judgement =
        frame.primaryPerson()?.let(judge) ?: Judgement.NOT_EVALUATED

    /** 가장 크게 보이는 두 사람을 왼쪽(원본 x가 작은 쪽)부터 a, b로 넘긴다. 둘이 안 보이면 판정하지 않는다. */
    private fun duo(frame: VisionFrame, t: Thresholds, judge: (Person, Person) -> Judgement): Judgement {
        val two = frame.participants(t).sortedByDescending { it.shoulderWidth }.take(2).sortedBy { it.centerX }
        return if (two.size == 2) judge(two[0], two[1]) else Judgement.NOT_EVALUATED
    }

    /** 세 명 이상이 보여야 판정한다. 넷까지만 본다(포즈 인식이 최대 4명). */
    private fun group(frame: VisionFrame, t: Thresholds, judge: (List<Person>) -> Judgement): Judgement {
        val people = frame.participants(t)
        return if (people.size >= 3) judge(people.take(4)) else Judgement.NOT_EVALUATED
    }

    /** 사람마다 같은 규칙. 한 명이라도 판정할 수 없으면 판정하지 않는다. 점수는 통과한 사람 비율. */
    private fun everyone(people: List<Person>, judge: (Person) -> Judgement): Judgement {
        val results = people.map(judge)
        if (results.any { !it.evaluated }) return Judgement.NOT_EVALUATED
        val passed = results.count { it.match }
        val detail = results.mapIndexed { i, r -> "${i + 1}:${if (r.match) "O" else "X"}" }.joinToString(" ")
        return Judgement(match = passed == people.size, score = passed * 100 / people.size, evaluated = true, detail = detail)
    }

    // ---- 혼자 ----

    /** 만세: 두 손목이 코보다 위, 두 팔꿈치가 어깨보다 위. */
    private fun judgeManse(p: Person, t: Thresholds): Judgement {
        val lm = p.landmarks
        missing(lm, t.minVisibility, NOSE, LS, RS, LE, RE, LW, RW)?.let { return it }
        return fromChecks(
            listOf(
                "왼손목↑" to (lm[LW].y < lm[NOSE].y),
                "오른손목↑" to (lm[RW].y < lm[NOSE].y),
                "왼팔꿈치↑" to (lm[LE].y < lm[LS].y),
                "오른팔꿈치↑" to (lm[RE].y < lm[RS].y),
            ),
        )
    }

    /** 손 인사: 한 손만 얼굴 높이 이상으로 들고 다른 손은 어깨 아래로 내린다(두 손을 다 들면 만세). */
    private fun judgeHello(p: Person, t: Thresholds): Judgement {
        val lm = p.landmarks
        missing(lm, t.minVisibility, NOSE, LS, RS, LW, RW)?.let { return it }
        val s = p.shoulderWidth * t.poseTolerance
        val shoulderY = (lm[LS].y + lm[RS].y) / 2
        fun raised(w: Landmark) = w.y < lm[NOSE].y + 0.2f * s
        fun down(w: Landmark) = w.y > shoulderY
        return fromChecks(
            listOf(
                "한 손 들기" to (raised(lm[LW]) != raised(lm[RW])),
                "다른 손 내림" to ((raised(lm[LW]) && down(lm[RW])) || (raised(lm[RW]) && down(lm[LW]))),
            ),
        )
    }

    /**
     * 입 가리기: 한 손 검지 끝이 입 근처. 손바닥이 입을 덮으면 손목은 턱 아래로 내려가서 검지 끝(19, 20)을 쓴다.
     * 입 관절은 손에 가려지기 쉬워 코 조금 아래를 입 자리로 본다.
     */
    private fun judgeCoverMouth(p: Person, t: Thresholds): Judgement {
        val lm = p.landmarks
        missing(lm, t.minVisibility, NOSE, LS, RS)?.let { return it }
        val s = p.shoulderWidth * t.poseTolerance
        val mouthX = lm[NOSE].x
        val mouthY = lm[NOSE].y + 0.12f * p.shoulderWidth
        val near = listOf(LI, RI).any { i ->
            lm[i].visibility >= t.minVisibility * HAND_NEAR_FACE && hypot(lm[i].x - mouthX, lm[i].y - mouthY) < 0.35f * s
        }
        return fromChecks(listOf("손이 입에" to near))
    }

    // ---- 둘이 (a가 원본 x가 작은 쪽) ----

    /** 하이파이브: 두 사람의 안쪽 손목이 각자 어깨보다 위에 있고 서로 맞닿는다. */
    private fun judgeHighFive(a: Person, b: Person, t: Thresholds): Judgement {
        if (!visible(a.landmarks, t, LS, RS, LW, RW) || !visible(b.landmarks, t, LS, RS, LW, RW)) return Judgement.NOT_EVALUATED
        val aInner = a.innerWrist(towardRight = true)
        val bInner = b.innerWrist(towardRight = false)
        val s = (a.shoulderWidth + b.shoulderWidth) / 2 * t.poseTolerance
        fun shoulderY(p: Person) = (p.landmarks[LS].y + p.landmarks[RS].y) / 2
        return fromChecks(
            listOf(
                "1번 손 위로" to (aInner.y < shoulderY(a)),
                "2번 손 위로" to (bInner.y < shoulderY(b)),
                "손 맞닿기" to (dist(aInner, bInner) < 0.6f * s),
            ),
        )
    }

    /** 어깨동무: 한 사람의 손목이 상대 어깨 위에 있다. 둘 중 한 명만 해도 된다. */
    private fun judgeShoulderHug(a: Person, b: Person, t: Thresholds): Judgement {
        if (!visible(a.landmarks, t, LS, RS) || !visible(b.landmarks, t, LS, RS)) return Judgement.NOT_EVALUATED
        fun wristOnShoulder(hugger: Person, partner: Person): Boolean {
            val s = partner.shoulderWidth * t.poseTolerance
            return listOf(LW, RW).any { w ->
                val wrist = hugger.landmarks[w]
                wrist.visibility >= t.minVisibility &&
                    listOf(LS, RS).any { sh -> dist(wrist, partner.landmarks[sh]) < 0.7f * s }
            }
        }
        return fromChecks(listOf("어깨에 팔" to (wristOnShoulder(a, b) || wristOnShoulder(b, a))))
    }

    /** 앉고 서고: 두 사람의 코 높이 차이가 크다(파도 타기의 두 사람판). */
    private fun judgeSitStand(a: Person, b: Person, t: Thresholds): Judgement {
        if (!visible(a.landmarks, t, NOSE) || !visible(b.landmarks, t, NOSE)) return Judgement.NOT_EVALUATED
        val s = (a.shoulderWidth + b.shoulderWidth) / 2
        val diff = abs(a.landmarks[NOSE].y - b.landmarks[NOSE].y)
        return fromChecks(listOf("높이 차이" to (diff >= 0.6f * s / t.poseTolerance)))
    }

    /** 거울 포즈: 두 사람 모두 바깥쪽 손목만 코보다 위, 안쪽 손목은 어깨보다 아래. */
    private fun judgeMirror(a: Person, b: Person, t: Thresholds): Judgement {
        if (!visible(a.landmarks, t, NOSE, LS, RS, LW, RW) || !visible(b.landmarks, t, NOSE, LS, RS, LW, RW)) {
            return Judgement.NOT_EVALUATED
        }
        fun checks(p: Person, n: Int, innerToRight: Boolean): List<Pair<String, Boolean>> {
            val shoulderY = (p.landmarks[LS].y + p.landmarks[RS].y) / 2
            return listOf(
                "${n}번 바깥 팔↑" to (p.outerWrist(innerToRight).y < p.landmarks[NOSE].y),
                "${n}번 안쪽 팔↓" to (p.innerWrist(innerToRight).y > shoulderY),
            )
        }
        return fromChecks(checks(a, 1, innerToRight = true) + checks(b, 2, innerToRight = false))
    }

    // ---- 여럿이 (왼쪽부터 정렬) ----

    /** 한 명만 만세: 만세가 딱 한 명, 나머지는 두 손목이 어깨보다 아래. */
    private fun judgeOneManse(people: List<Person>, t: Thresholds): Judgement {
        val manse = people.map { judgeManse(it, t) }
        if (manse.any { !it.evaluated }) return Judgement.NOT_EVALUATED
        val up = manse.count { it.match }
        val othersDown = people.filterIndexed { i, _ -> !manse[i].match }.all { p ->
            val shoulderY = (p.landmarks[LS].y + p.landmarks[RS].y) / 2
            p.landmarks[LW].y > shoulderY && p.landmarks[RW].y > shoulderY
        }
        return fromChecks(listOf("만세 한 명" to (up == 1), "나머지 팔 내림" to othersDown))
    }

    /** 파도 타기: 왼쪽부터 코 높이가 높-낮-높 또는 낮-높-낮으로 번갈아 바뀐다. */
    private fun judgeWave(people: List<Person>, t: Thresholds): Judgement {
        if (people.any { !visible(it.landmarks, t, NOSE) }) return Judgement.NOT_EVALUATED
        val s = people.map { it.shoulderWidth }.average().toFloat()
        val need = 0.6f * s / t.poseTolerance
        val diffs = people.zipWithNext { p, q -> q.landmarks[NOSE].y - p.landmarks[NOSE].y }
        val bigEnough = diffs.all { abs(it) >= need }
        val alternating = diffs.zipWithNext().all { (d1, d2) -> d1 * d2 < 0f }
        return fromChecks(listOf("높이 차이" to bigEnough, "번갈아" to alternating))
    }

    /** 가운데 가리키기: 양 끝 사람이 어깨 높이에서 팔을 무리 가운데 쪽으로 뻗는다. */
    private fun judgePointCenter(people: List<Person>, t: Thresholds): Judgement {
        val left = people.first()
        val right = people.last()
        if (!visible(left.landmarks, t, LS, RS, LW, RW) || !visible(right.landmarks, t, LS, RS, LW, RW)) {
            return Judgement.NOT_EVALUATED
        }
        fun points(p: Person, towardRight: Boolean): Boolean {
            val s = p.shoulderWidth
            val shoulderY = (p.landmarks[LS].y + p.landmarks[RS].y) / 2
            val wrist = p.innerWrist(towardRight)
            val reach = if (towardRight) wrist.x - p.centerX else p.centerX - wrist.x
            return reach > 0.9f * s / t.poseTolerance && abs(wrist.y - shoulderY) < 0.5f * s * t.poseTolerance
        }
        return fromChecks(listOf("왼쪽 끝 사람" to points(left, true), "오른쪽 끝 사람" to points(right, false)))
    }

    // ---- 손동작·표정 ----

    private fun judgeGesture(frame: VisionFrame, target: Gesture, t: Thresholds): Judgement {
        val g = frame.gesture ?: return Judgement.NOT_EVALUATED
        val score = if (g.category == target) g.score else 0f
        return Judgement(match = score >= t.minGestureScore, score = (score * 100).roundToInt(), evaluated = true)
    }

    private fun judgeSmile(frame: VisionFrame, t: Thresholds): Judgement {
        val smile = frame.smile ?: return Judgement.NOT_EVALUATED
        return Judgement(match = smile >= t.minSmile, score = (smile * 100).roundToInt(), evaluated = true)
    }

    // ---- 도움 함수 ----

    /** note는 디버그 화면과 로그에 같이 남기는 측정값(문턱값을 맞출 때 본다). */
    private fun fromChecks(checks: List<Pair<String, Boolean>>, note: String = ""): Judgement {
        val passed = checks.count { it.second }
        val detail = checks.joinToString(" ") { (name, ok) -> "${if (ok) "O" else "X"}$name" } +
            if (note.isEmpty()) "" else " | $note"
        return Judgement(match = passed == checks.size, score = passed * 100 / checks.size, evaluated = true, detail = detail)
    }

    private fun visible(lm: List<Landmark>, t: Thresholds, vararg indices: Int): Boolean =
        indices.all { lm[it].visibility >= t.minVisibility }

    /** 신뢰도가 min보다 낮은 관절이 있으면 판정하지 않음 결과를 돌려준다. 어느 관절이 몇이었는지 detail에 남긴다. */
    private fun missing(lm: List<Landmark>, min: Float, vararg indices: Int): Judgement? {
        val low = indices.filter { lm[it].visibility < min }
        if (low.isEmpty()) return null
        val detail = "안 보임 " + low.joinToString(" ") { "${JOINT_NAMES[it] ?: it}(${fmt(lm[it].visibility)})" }
        return Judgement(match = false, score = 0, evaluated = false, detail = detail)
    }

    private fun fmt(v: Float): String {
        val r = (v * 100).roundToInt() / 100.0
        return if (r > 0) "+$r" else r.toString()
    }

    /**
     * 손이 얼굴에 닿는 포즈(입 가리기)에서 손 관절 신뢰도 기준에 곱하는 값.
     * 두 손이 맞닿거나 얼굴 앞에 오면 MediaPipe가 가려졌다고 보고 신뢰도를 낮추지만, 위치는 대개 맞다.
     */
    private const val HAND_NEAR_FACE = 0.5f

    private val JOINT_NAMES = mapOf(
        PoseIndex.NOSE to "코",
        PoseIndex.LEFT_SHOULDER to "왼어깨",
        PoseIndex.RIGHT_SHOULDER to "오른어깨",
        PoseIndex.LEFT_ELBOW to "왼팔꿈치",
        PoseIndex.RIGHT_ELBOW to "오른팔꿈치",
        PoseIndex.LEFT_WRIST to "왼손목",
        PoseIndex.RIGHT_WRIST to "오른손목",
        PoseIndex.LEFT_INDEX to "왼검지",
        PoseIndex.RIGHT_INDEX to "오른검지",
    )

    private fun dist(a: Landmark, b: Landmark): Float = hypot(a.x - b.x, a.y - b.y)

    /**
     * 옆 사람 쪽 손목. 왼쪽·오른쪽 관절 이름 대신 x로 고른다(옆 사람 쪽이 x가 큰지 작은지).
     * @param towardRight 옆 사람이 원본 x가 큰 쪽에 있으면 true.
     */
    private fun Person.innerWrist(towardRight: Boolean): Landmark {
        val l = landmarks[LW]
        val r = landmarks[RW]
        return if ((l.x > r.x) == towardRight) l else r
    }

    private fun Person.outerWrist(innerToRight: Boolean): Landmark {
        val inner = innerWrist(innerToRight)
        return if (inner === landmarks[LW]) landmarks[RW] else landmarks[LW]
    }

    private const val NOSE = PoseIndex.NOSE
    private const val LS = PoseIndex.LEFT_SHOULDER
    private const val RS = PoseIndex.RIGHT_SHOULDER
    private const val LE = PoseIndex.LEFT_ELBOW
    private const val RE = PoseIndex.RIGHT_ELBOW
    private const val LW = PoseIndex.LEFT_WRIST
    private const val RW = PoseIndex.RIGHT_WRIST
    private const val LI = PoseIndex.LEFT_INDEX
    private const val RI = PoseIndex.RIGHT_INDEX
}
