package com.yongho.posephotobooth.recommend

import com.yongho.posephotobooth.model.Mission
import com.yongho.posephotobooth.platform.AppStorage
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.io.writeString
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 부스에서 쌓는 미션 성공 기록. 미션과 맞는 정도(FitTier)마다 낸 횟수와 성공한 횟수를 센다.
 * COCO에 예가 없는 포즈는 여기서만 배울 수 있다.
 */
class MissionStats {
    private val cells = mutableMapOf<Pair<Mission, FitTier>, IntArray>()

    val trials: Int get() = cells.values.sumOf { it[0] }
    val successes: Int get() = cells.values.sumOf { it[1] }

    fun record(mission: Mission, tier: FitTier, success: Boolean) {
        val cell = cells.getOrPut(mission to tier) { IntArray(2) }
        cell[0]++
        if (success) cell[1]++
    }

    /**
     * 이 미션이 될 것 같은 정도(0~1). 기록이 없으면 fit 그대로이고, 기록이 쌓일수록 실제 성공률에 가까워진다
     * (fit을 PRIOR_WEIGHT번 본 것으로 치고 실제 기록과 평균한다).
     */
    fun estimate(mission: Mission, fit: Fit): Float {
        val cell = cells[mission to fit.tier] ?: return fit.value
        return (PRIOR_WEIGHT * fit.value + cell[1]) / (PRIOR_WEIGHT + cell[0])
    }

    fun clear() = cells.clear()

    fun toCsv(): String = buildString {
        appendLine(HEADER)
        cells.entries.sortedWith(compareBy({ it.key.first.id }, { it.key.second.ordinal })).forEach { (key, cell) ->
            appendLine("${key.first.id},${key.second.code},${cell[0]},${cell[1]}")
        }
    }

    companion object {
        const val HEADER = "mission,fit,trials,successes"

        /** fit을 몇 번 본 것으로 칠지. 클수록 부스 기록이 천천히 반영된다. */
        const val PRIOR_WEIGHT = 6f

        /** 읽을 수 없는 줄은 건너뛴다. */
        fun parse(text: String): MissionStats {
            val stats = MissionStats()
            text.lineSequence().drop(1).forEach { line ->
                val p = line.trim().split(',')
                if (p.size < 4) return@forEach
                val mission = p[0].toIntOrNull()?.let(Mission::fromId) ?: return@forEach
                val tier = FitTier.fromCode(p[1]) ?: return@forEach
                val trials = p[2].toIntOrNull() ?: return@forEach
                val successes = p[3].toIntOrNull() ?: return@forEach
                if (trials < 0 || successes !in 0..trials) return@forEach
                stats.cells[mission to tier] = intArrayOf(trials, successes)
            }
            return stats
        }
    }
}

/** 부스 기록을 문서 폴더의 recommend_stats.csv에 둔다. 패드마다 따로 쌓인다. */
class MissionStatsStore(storage: AppStorage) {
    private val file = Path(storage.documentsDir, "recommend_stats.csv")

    fun load(): MissionStats = runCatching {
        if (!SystemFileSystem.exists(file)) return MissionStats()
        MissionStats.parse(SystemFileSystem.source(file).buffered().use { it.readString() })
    }.getOrDefault(MissionStats())

    fun save(stats: MissionStats) {
        runCatching { SystemFileSystem.sink(file).buffered().use { it.writeString(stats.toCsv()) } }
    }
}

/** 추천 하나: 고른 미션, 맞는 정도, 부스 기록까지 넣은 점수, 그때의 모습. */
data class LivePick(val mission: Mission, val fit: Fit, val score: Float, val ctx: PoseContext) {
    /** 손님에게 보여 줄 이유. 상황 덕분에 보통보다 잘 맞아서 고른 것일 때만 있다. */
    val reason: String? get() = fit.reason?.takeIf { fit.favored }

    /** 로그에 남기는 값. */
    fun toLog(): String = "pick=${mission.id};fit=${fmt(fit.value)};score=${fmt(score)};src=${fit.source.name};${ctx.toLog()}"
}

fun PoseContext.toLog(): String =
    "people=$people;spacing=${spacing?.let(::fmt) ?: ""};hdiff=${heightDiff?.let(::fmt) ?: ""};size=${fmt(size)};headroom=${fmt(headroom)}"

private fun fmt(v: Float): String = ((v * 100).roundToInt() / 100.0).toString()

/**
 * 서 있는 모습을 계속 보면서 다음 컷의 미션을 고른다. 언어 모델 없이 식 몇 개만 계산하므로 100ms마다 돌려도 된다.
 *
 * 점수 = 맞는 정도(MissionFit: COCO에서 배운 식 + 판정 규칙)를 부스 기록(MissionStats)으로 고친 값.
 * 점수가 높은 미션이 더 자주 뽑히되 늘 같은 미션만 나오지 않도록 컷마다 무작위 성분을 한 번 뽑아 더한다.
 * 무작위 성분은 컷 안에서는 그대로라서, 추천이 바뀌는 것은 서 있는 모습이 바뀌었을 때뿐이다.
 */
class LiveRecommender(val stats: MissionStats = MissionStats(), private val random: Random = Random.Default) {
    private val window = ArrayDeque<PoseContext>()
    private val noise = mutableMapOf<Mission, Float>()
    private var shown: Mission? = null
    private var challenger: Mission? = null
    private var challengerTicks = 0
    private var blockedTicks = 0

    /** 100ms마다 지금 모습을 넣는다. */
    fun observe(ctx: PoseContext) {
        window.addLast(ctx)
        while (window.size > WINDOW) window.removeFirst()
    }

    /** 처음 화면으로 돌아갔다. 앞 손님의 모습을 버린다. */
    fun reset() {
        window.clear()
        newDraw()
    }

    /** 다음 컷을 고르기 시작한다. 무작위 성분을 새로 뽑고 화면에 보이던 추천을 비운다. */
    fun newDraw() {
        noise.clear()
        shown = null
        challenger = null
        challengerTicks = 0
        blockedTicks = 0
    }

    /**
     * 최근 1초를 고르게 편 모습. 인원수는 가장 많이 나온 값, 나머지는 그 인원수였던 순간들의 가운데 값이다
     * (관절이 한두 번 튀어도 추천이 흔들리지 않게).
     */
    fun situation(used: List<Mission> = emptyList()): PoseContext {
        if (window.isEmpty()) return PoseContext.EMPTY.copy(used = used)
        val counts = window.groupingBy { it.people }.eachCount()
        val top = counts.values.max()
        // 같은 횟수면 더 최근에 본 인원수를 쓴다.
        val people = window.last { counts[it.people] == top }.people
        if (people == 0) return PoseContext.EMPTY.copy(used = used)
        val same = window.filter { it.people == people }
        return PoseContext(
            people = people,
            spacing = median(same.mapNotNull { it.spacing }),
            heightDiff = median(same.mapNotNull { it.heightDiff }),
            size = median(same.map { it.size }) ?: 0f,
            headroom = median(same.map { it.headroom }) ?: 1f,
            used = used,
        )
    }

    /** 후보마다의 맞는 정도와 점수(높은 순서). 디버그 화면과 시험에서 본다. */
    fun scores(ctx: PoseContext, candidates: List<Mission> = ctx.candidates): List<LivePick> =
        candidates.map { m ->
            val fit = MissionFit.of(m, ctx)
            LivePick(m, fit, stats.estimate(m, fit), ctx)
        }.sortedByDescending { it.score }

    /** 지금 바로 하나를 고른다(다음 컷 정하기, 컷 도중 바꾸기). 후보가 없으면 null. */
    fun pickNow(ctx: PoseContext, candidates: List<Mission> = ctx.candidates): LivePick? =
        scores(ctx, candidates).maxByOrNull(::value)

    /**
     * 자리 잡는 동안 화면에 보여 줄 추천. 100ms마다 부른다. 아무도 안 보이면 null.
     * 다른 후보가 지금 추천을 SWITCH_MARGIN 넘게 앞서는 일이 SWITCH_TICKS번 이어져야 바꾼다
     * (두 후보가 비슷할 때 관절이 조금 떨리는 것만으로 화면이 깜빡이지 않게).
     */
    fun live(used: List<Mission> = emptyList()): LivePick? {
        val ctx = situation(used)
        if (ctx.people == 0) {
            shown = null
            challenger = null
            return null
        }
        val scored = scores(ctx)
        val best = scored.maxByOrNull(::value) ?: return null
        val current = scored.firstOrNull { it.mission == shown }
        when {
            current == null -> show(best.mission)
            best.mission == current.mission || value(best) - value(current) <= SWITCH_MARGIN -> challenger = null
            best.mission == challenger -> if (++challengerTicks >= SWITCH_TICKS) show(best.mission)
            else -> {
                challenger = best.mission
                challengerTicks = 1
            }
        }
        return scored.firstOrNull { it.mission == shown }
    }

    /**
     * 미션 화면에서 100ms마다 부른다. 지금 미션을 할 수 없는 모습이 BLOCK_TICKS(2초) 동안 이어지면 true.
     * 할 수 없다 = 인원 묶음이 달라졌거나(둘이 미션인데 한 명이 나감), 맞는 정도가 BLOCKED_FIT보다 낮다.
     */
    fun blocked(mission: Mission, used: List<Mission> = emptyList()): Boolean {
        val ctx = situation(used)
        val now = ctx.people > 0 && (mission.group != ctx.group || MissionFit.of(mission, ctx).value < BLOCKED_FIT)
        blockedTicks = if (now) blockedTicks + 1 else 0
        return blockedTicks >= BLOCK_TICKS
    }

    /**
     * 컷 도중에 바꿀 미션. 이번 판에 아직 안 낸 것 중에서만 고른다. 지금 미션보다 점수가 높고
     * 그 미션은 할 수 있는 상황일 때만 바꾼다(둘 다 어려우면 바꿔 봐야 시간만 더 쓴다). 바꿀 것이 없으면 null.
     */
    fun swapFor(mission: Mission, used: List<Mission>): LivePick? {
        val ctx = situation(used)
        val pool = Mission.randomPool(ctx.people).filter { it != mission && it !in used }
        val pick = pickNow(ctx, pool) ?: return null
        val current = if (mission.group == ctx.group) stats.estimate(mission, MissionFit.of(mission, ctx)) else 0f
        blockedTicks = 0
        return pick.takeIf { it.score > current && it.fit.value >= BLOCKED_FIT }
    }

    private fun show(mission: Mission) {
        shown = mission
        challenger = null
        challengerTicks = 0
    }

    /** 고를 때 견주는 값: 점수에 컷마다 한 번 뽑는 무작위 성분을 더한다. 가장 큰 미션을 고른다. */
    private fun value(pick: LivePick): Float = SHARPNESS * ln(pick.score.coerceAtLeast(MIN_SCORE)) + noiseOf(pick.mission)

    /** 굼벨 잡음. 이 값을 더해 가장 큰 것을 고르면 점수^SHARPNESS에 비례하는 확률로 뽑는 것과 같다. */
    private fun noiseOf(mission: Mission): Float = noise.getOrPut(mission) {
        val u = random.nextFloat().coerceIn(1e-6f, 1f - 1e-6f)
        -ln(-ln(u))
    }

    private fun median(values: List<Float>): Float? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2f
    }

    companion object {
        /** 모습을 고르게 펴는 구간(100ms 단위). */
        const val WINDOW = 10

        /** 화면의 추천을 바꾸기 전에 새 후보가 이어서 이겨야 하는 횟수(100ms 단위). */
        const val SWITCH_TICKS = 5

        /** 새 후보가 이만큼은 앞서야 바꾼다. 0.3은 점수로 치면 10%쯤이다(SHARPNESS × ln 1.1). */
        const val SWITCH_MARGIN = 0.3f

        /** 컷 도중 미션을 바꾸기 전에 기다리는 시간(100ms 단위). */
        const val BLOCK_TICKS = 20
        const val BLOCKED_FIT = 0.2f

        /** 클수록 점수가 높은 미션만 고른다. 0이면 무작위와 같다. */
        const val SHARPNESS = 3f
        private const val MIN_SCORE = 0.01f
    }
}
