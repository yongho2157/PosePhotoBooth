package com.yongho.posephotobooth.recommend

import com.yongho.posephotobooth.model.Mission
import kotlin.random.Random

/**
 * 패드 안에서 도는 언어 모델. 플랫폼이 구현한다(iPad: LiteRT-LM, iosApp의 LlmService.swift).
 * 영상은 넘기지 않는다. 글로 된 상황 요약(RecommendPrompt)만 넣고 미션 번호를 받는다.
 */
interface TextGenerator {
    /** 이 빌드에 모델 실행 라이브러리가 들어 있는가. */
    val available: Boolean

    /** 모델 파일(.litertlm)을 불러온다. 이미 불러온 모델이 있으면 내리고 다시 불러온다. */
    suspend fun load(modelPath: String, useGpu: Boolean): LlmLoad

    /**
     * 답을 만든다. choices가 있으면 그중 하나만 나오도록 출력을 제한한다(모델이 지원할 때).
     * 실패하면 text가 null이고 error에 이유가 들어 있다.
     */
    suspend fun generate(prompt: String, choices: List<String>, maxTokens: Int): LlmReply

    fun unload()
}

/** 메모리 값은 앱이 쓰는 양(MB)이고, availableMb는 앱이 더 쓸 수 있는 양이다. 플랫폼이 모르면 0. */
data class LlmLoad(
    val error: String?,
    val loadMs: Int = 0,
    val memoryBeforeMb: Int = 0,
    val memoryMb: Int = 0,
    val availableMb: Int = 0,
) {
    val ok: Boolean get() = error == null
}

data class LlmReply(
    val text: String?,
    val error: String? = null,
    /** 요청부터 답까지 걸린 전체 시간. */
    val ms: Int = 0,
    /** 그중 모델에 묻기 전 준비(대화 만들기, 출력 제한 준비)에 든 시간. 플랫폼이 모르면 0. */
    val setupMs: Int = 0,
    val memoryMb: Int = 0,
    val availableMb: Int = 0,
)

/** 모델 실행이 없는 플랫폼(Android, 테스트)에서 쓰는 빈 구현. */
object NoTextGenerator : TextGenerator {
    override val available: Boolean = false
    override suspend fun load(modelPath: String, useGpu: Boolean) = LlmLoad(error = "이 기기에서는 추천 모델을 돌릴 수 없어요")
    override suspend fun generate(prompt: String, choices: List<String>, maxTokens: Int) = LlmReply(text = null, error = "모델 없음")
    override fun unload() = Unit
}

/**
 * 모델에 넣는 글과, 모델이 낸 글에서 미션을 읽어 내는 규칙.
 * 작은 모델은 영어 지시를 더 잘 따라서 프롬프트는 영어로 쓴다. 손님에게 보이는 글은 지금처럼 Mission.title을 쓴다.
 */
object RecommendPrompt {

    /** 답은 숫자 하나면 되지만, 모델이 앞뒤에 말을 붙여도 읽을 수 있게 조금 넉넉히 둔다. */
    const val MAX_TOKENS = 16

    fun build(ctx: PoseContext, candidates: List<Mission> = ctx.candidates): String = buildString {
        appendLine("You choose one pose for a photo booth. Pick the pose that is easiest to do in this situation.")
        appendLine()
        appendLine("Situation:")
        appendLine("- people: ${ctx.people.coerceAtLeast(1)}")
        ctx.spacing?.let { appendLine("- distance between people: ${spacingWord(it)}") }
        ctx.heightDiff?.let { appendLine("- height difference: ${if (it < HEIGHT_DIFF_LARGE) "small" else "large"}") }
        appendLine("- distance from camera: ${sizeWord(ctx.size)}")
        appendLine("- space above heads: ${if (ctx.headroom < HEADROOM_LITTLE) "little" else "enough"}")
        appendLine()
        appendLine("Poses:")
        candidates.forEach { appendLine("${it.id} = ${describe(it)}") }
        appendLine()
        append("Answer with the pose number only.")
    }

    /** 모델이 낸 글에서 후보에 있는 첫 번째 번호를 찾는다. 1과 10을 헷갈리지 않게 숫자 덩어리 단위로 본다. */
    fun parse(text: String, candidates: List<Mission>): Mission? {
        val byId = candidates.associateBy { it.id }
        return NUMBER.findAll(text).firstNotNullOfOrNull { m -> m.value.toIntOrNull()?.let(byId::get) }
    }

    private fun spacingWord(v: Float) = when {
        v < SPACING_CLOSE -> "close together"
        v < SPACING_FAR -> "a little apart"
        else -> "far apart"
    }

    private fun sizeWord(v: Float) = when {
        v >= SIZE_NEAR -> "near"
        v >= SIZE_FAR -> "medium"
        else -> "far"
    }

    /** 미션 설명과 그 포즈가 잘 되는 조건. 조건은 MissionJudge의 판정 규칙에서 온 것이다. */
    private fun describe(m: Mission): String = when (m) {
        Mission.MANSE -> "raise both arms above the head (needs space above the head)"
        Mission.VICTORY -> "V sign with the fingers (works best near the camera)"
        Mission.SMILE -> "big smile"
        Mission.THUMBS_UP -> "thumbs up (works best near the camera)"
        Mission.HELLO -> "wave one hand next to the face"
        Mission.COVER_MOUTH -> "cover the mouth with one hand"
        Mission.DUO_MANSE -> "both people raise both arms (needs space above heads)"
        Mission.HIGH_FIVE -> "high five with the inner hands (people must be close together)"
        Mission.SHOULDER_HUG -> "put an arm around the other person's shoulder (people must be close together)"
        Mission.SIT_STAND -> "one person stands and the other crouches"
        Mission.MIRROR -> "each person raises only the outer arm (works when people are apart)"
        Mission.ALL_MANSE -> "everyone raises both arms (needs space above heads)"
        Mission.ONE_MANSE -> "only one person raises both arms, the others keep arms down"
        Mission.WAVE -> "stand and crouch alternately like a wave"
        Mission.POINT_CENTER -> "the two people at the ends point to the center (needs space at the sides)"
    }

    private val NUMBER = Regex("""\d+""")

    // 어깨를 맞대고 서면 간격이 어깨너비의 1배쯤이다.
    private const val SPACING_CLOSE = 1.3f
    private const val SPACING_FAR = 2.2f
    private const val HEIGHT_DIFF_LARGE = 0.3f

    // 자리 안내의 기준(어깨너비 0.15~0.30)과 같은 눈금이다.
    private const val SIZE_NEAR = 0.22f
    private const val SIZE_FAR = 0.15f
    private const val HEADROOM_LITTLE = 0.22f
}

/** 추천 결과. byModel이 false면 모델 답을 못 읽어서 후보 중 무작위로 고른 것이다. */
data class Recommendation(val mission: Mission, val byModel: Boolean, val reply: LlmReply)

/**
 * 언어 모델에 상황을 주고 미션 하나를 받는다. 모델이 실패하거나 엉뚱한 답을 내면 지금처럼 무작위로 고르므로
 * 추천 때문에 촬영이 멈추지 않는다.
 */
class LlmMissionRecommender(private val llm: TextGenerator, private val random: Random = Random.Default) {

    /**
     * @param candidates 고를 수 있는 미션. 프롬프트에 이 순서로 적힌다.
     * @param constrain false면 출력 제한 없이 묻고 답에서 번호를 찾는다(시험에서 둘을 비교한다).
     */
    suspend fun recommend(
        ctx: PoseContext,
        candidates: List<Mission> = ctx.candidates,
        constrain: Boolean = true,
    ): Recommendation {
        val choices = if (constrain) candidates.map { it.id.toString() } else emptyList()
        val reply = llm.generate(RecommendPrompt.build(ctx, candidates), choices, RecommendPrompt.MAX_TOKENS)
        val picked = reply.text?.let { RecommendPrompt.parse(it, candidates) }
        return Recommendation(mission = picked ?: candidates.random(random), byModel = picked != null, reply = reply)
    }
}
