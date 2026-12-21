package com.yongho.posephotobooth.recommend

import com.yongho.posephotobooth.model.Mission
import kotlin.math.exp
import kotlin.math.ln

/** 미션 조건을 어디서 가져왔는가. */
enum class FitSource(val label: String) {
    /** COCO 사진에서 학습한 식. */
    COCO("COCO 학습"),

    /** 만세가 들어가는 포즈라 COCO에서 배운 만세 식을 같이 쓴다(이 포즈 자체는 COCO에 예가 없다). */
    SHARED("만세 식을 같이 씀"),

    /** MissionJudge의 판정 규칙에서 나온 조건. */
    RULE("판정 규칙"),
}

/**
 * 미션이 지금 서 있는 모습에 얼마나 맞는가(0~1). 상황과 상관없는 미션은 NEUTRAL(0.7)이다.
 * reason은 상황 덕분에 보통보다 잘 맞을 때 손님에게 보여 주는 한 줄이다(없으면 보여 주지 않는다).
 */
data class Fit(val value: Float, val source: FitSource, val reason: String? = null) {
    val tier: FitTier get() = FitTier.of(value)

    /** 상황 덕분에 보통보다 잘 맞는가. 이때만 이유를 보여 준다. */
    val favored: Boolean get() = value >= FAVORED

    companion object {
        const val NEUTRAL = 0.7f
        const val FAVORED = 0.8f
    }
}

/** 부스 기록을 나눠 담는 칸. 같은 미션이라도 잘 맞는 상황과 안 맞는 상황의 성공률을 따로 센다. */
enum class FitTier(val code: String) {
    LOW("L"),
    MID("M"),
    HIGH("H"),
    ;

    companion object {
        fun of(value: Float): FitTier = when {
            value >= 0.66f -> HIGH
            value >= 0.33f -> MID
            else -> LOW
        }

        fun fromCode(code: String): FitTier? = entries.firstOrNull { it.code == code }
    }
}

/**
 * 서 있는 모습(PoseContext)에서 미션별 맞는 정도를 구한다.
 *
 * 어깨동무와 만세는 COCO Keypoints 2017 사진에 이 앱의 판정 코드(MissionJudge)를 돌려 얻은 정답으로 학습한
 * 로지스틱 회귀다(어깨너비가 화면 폭의 10% 이상인 사진만 씀. docs/pose-recommender.md).
 * COCO는 일상 사진이라 포즈가 나올 확률 자체는 낮다(어깨동무 8%, 만세 1%). 그래서 확률을 그대로 쓰지 않고
 * 가장 잘 맞는 상황의 확률로 나눈 상대값(0~1)을 쓴다.
 * 나머지 미션은 COCO에 예가 없거나(0~4개) 상황과 무관해서 판정 규칙에서 나온 조건을 쓴다.
 * 규칙은 "이 상황에서는 하기 어렵다"고 낮추는 데만 쓴다. 보통(NEUTRAL)보다 올려 주는 것은 데이터에서 나온 식과
 * 부스 기록(MissionStats)뿐이다.
 */
object MissionFit {

    fun of(mission: Mission, ctx: PoseContext): Fit = when (mission) {
        Mission.MANSE -> Fit(manse(ctx), FitSource.COCO, ROOM_REASON)
        Mission.DUO_MANSE, Mission.ALL_MANSE, Mission.ONE_MANSE, Mission.MIRROR ->
            Fit(manse(ctx), FitSource.SHARED, ROOM_REASON)

        Mission.SHOULDER_HUG -> ctx.spacing?.let { Fit(hug(it), FitSource.COCO, "가까이 서 있어서 골랐어요") } ?: NEUTRAL_FIT
        // 안쪽 손을 뻗어 맞대야 한다. 팔 길이 때문에 어깨너비의 2.5배 넘게 떨어지면 닿기 어렵다.
        Mission.HIGH_FIVE -> ctx.spacing?.let {
            Fit(NEUTRAL * falling(it, from = HIGH_FIVE_REACH, to = HIGH_FIVE_TOO_FAR), FitSource.RULE)
        } ?: NEUTRAL_FIT

        // 키 차이만 보는 포즈다. 이미 키 차이가 크면 아무것도 안 해도 통과돼서 미션이 되지 않는다
        // (COCO 두 사람 사진의 42%, 세 사람 이상 사진의 20%가 그냥 통과).
        Mission.SIT_STAND, Mission.WAVE ->
            Fit(if ((ctx.heightDiff ?: 0f) >= ALREADY_UNEVEN) ALREADY_DONE else NEUTRAL, FitSource.RULE)

        // 손 모양은 손이 크게 보여야 읽힌다. 자리 안내가 "한 걸음 앞으로"라고 하는 거리보다 멀면 낮춘다.
        Mission.VICTORY, Mission.THUMBS_UP -> Fit(if (ctx.size >= SIZE_FAR) NEUTRAL else HAND_TOO_SMALL, FitSource.RULE)

        // 손 인사는 COCO에서 상황과 관계없이 나왔다(검증 AUC 0.54). 나머지도 서 있는 자리에 매이지 않는다.
        Mission.HELLO, Mission.COVER_MOUTH, Mission.SMILE, Mission.POINT_CENTER -> NEUTRAL_FIT
    }

    /** 어깨동무: 옆 사람과의 간격(어깨너비 배수)이 좁을수록 잘 된다. COCO 두 사람 사진 4,306장(어깨동무 359장). */
    fun hug(spacing: Float): Float {
        val x = ln(1f + spacing.coerceIn(0f, 8f))
        return relative(sigmoid(HUG_B0 + HUG_SPACING * x), HUG_BEST)
    }

    /** 만세: 머리 위 여백이 넉넉하고 너무 가깝지 않을수록 잘 된다. COCO 한 사람 사진 6,602장(만세 88장). */
    fun manse(ctx: PoseContext): Float {
        val headroom = ctx.headroom.coerceIn(0f, 0.6f)
        val size = ctx.size.coerceIn(0.05f, 0.5f)
        return relative(sigmoid(MANSE_B0 + MANSE_HEADROOM * headroom + MANSE_SIZE * size), MANSE_BEST)
    }

    private fun sigmoid(z: Float): Float = 1f / (1f + exp(-z))

    private fun relative(p: Float, best: Float): Float = (p / best).coerceIn(FLOOR, 1f)

    /** from까지는 1, to부터는 0.1, 그 사이는 곧게 내려간다. */
    private fun falling(v: Float, from: Float, to: Float): Float =
        (1f - (v - from) / (to - from)).coerceIn(0.1f, 1f)

    // 로지스틱 회귀 계수(scikit-learn, C=10). 입력: ln(1 + 간격).
    private const val HUG_B0 = 0.3938f
    private const val HUG_SPACING = -2.6996f

    // 입력: 머리 위 여백(가장 높은 코의 y), 어깨너비(화면 폭 대비).
    private const val MANSE_B0 = -5.5939f
    private const val MANSE_HEADROOM = 5.4438f
    private const val MANSE_SIZE = -2.6361f

    /** 어깨를 맞대고 섰을 때(간격 1.0)의 어깨동무 확률. 이것을 1로 본다. */
    private val HUG_BEST = sigmoid(HUG_B0 + HUG_SPACING * ln(2f))

    /** 머리가 화면 가운데쯤(여백 0.45)이고 조금 멀리(어깨너비 0.15) 섰을 때의 만세 확률. 이것을 1로 본다. */
    private val MANSE_BEST = sigmoid(MANSE_B0 + MANSE_HEADROOM * 0.45f + MANSE_SIZE * 0.15f)

    /** 0이 되면 부스 기록으로도 되살릴 수 없으니 바닥을 둔다. */
    private const val FLOOR = 0.05f
    private const val NEUTRAL = Fit.NEUTRAL
    private const val ALREADY_DONE = 0.4f
    private const val HAND_TOO_SMALL = 0.4f
    private val NEUTRAL_FIT = Fit(NEUTRAL, FitSource.RULE)
    private const val ROOM_REASON = "머리 위 자리가 넉넉해서 골랐어요"

    private const val HIGH_FIVE_REACH = 2.5f
    private const val HIGH_FIVE_TOO_FAR = 3.5f

    /** 앉고 서고·파도 타기의 판정 기준(어깨너비의 0.6배)과 같다. */
    private const val ALREADY_UNEVEN = 0.6f
    private const val SIZE_FAR = 0.15f
}
