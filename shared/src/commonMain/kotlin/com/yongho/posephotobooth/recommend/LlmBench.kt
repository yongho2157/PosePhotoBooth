package com.yongho.posephotobooth.recommend

import kotlin.math.roundToInt

/** 설정 화면 "추천 모델 시험"의 결과. lines는 화면에 보여 주고 csv는 로그의 extra 칸에 남긴다. */
data class LlmBenchReport(val ok: Boolean, val lines: List<String>, val csv: String)

/**
 * 추천 모델을 이 패드에서 쓸 수 있는지 재 본다: 불러오는 시간, 메모리, 추천 한 번에 걸리는 시간,
 * 모델이 후보 안의 번호를 답한 비율, 그리고 돌리는 동안 포즈 인식 속도가 얼마나 떨어지는지.
 */
object LlmBench {

    /** 추천 한 번의 평균 시간이 이보다 길면 컷 사이(1.5초)에 끼워 넣기 어렵다. */
    const val MAX_AVG_MS = 2000

    /** 포즈 인식이 이보다 느려지면 1초 유지 판정(초당 10번)이 흔들린다. */
    const val MIN_FPS = 15f

    /** 앱이 더 쓸 수 있는 메모리가 이보다 적으면 촬영 중에 앱이 꺼질 수 있다. */
    const val MIN_AVAILABLE_MB = 300

    /** 시험에 쓰는 상황들. 실제 화면에 사람이 있으면 그 상황도 뒤에 붙인다. */
    val SAMPLES: List<Pair<String, PoseContext>> = listOf(
        "혼자·가까이" to PoseContext(1, spacing = null, heightDiff = null, size = 0.26f, headroom = 0.35f),
        "혼자·멀리·머리 위 좁음" to PoseContext(1, spacing = null, heightDiff = null, size = 0.13f, headroom = 0.12f),
        "둘이·붙어서" to PoseContext(2, spacing = 1.1f, heightDiff = 0.1f, size = 0.20f, headroom = 0.30f),
        "둘이·떨어져서" to PoseContext(2, spacing = 2.8f, heightDiff = 0.1f, size = 0.18f, headroom = 0.30f),
        "셋이" to PoseContext(3, spacing = 1.3f, heightDiff = 0.2f, size = 0.16f, headroom = 0.30f),
    )

    /**
     * @param live 지금 화면의 상황(사람이 없으면 null).
     * @param fps 지금 포즈 인식 속도. 인식이 꺼져 있으면 0.
     */
    suspend fun run(
        llm: TextGenerator,
        modelPath: String,
        modelName: String,
        useGpu: Boolean,
        live: PoseContext?,
        fps: () -> Float,
        onProgress: (String) -> Unit = {},
    ): LlmBenchReport {
        val backend = if (useGpu) "GPU" else "CPU"
        val fpsBefore = fps()
        onProgress("모델을 불러오는 중… ($modelName, $backend)")
        val load = llm.load(modelPath, useGpu)
        if (!load.ok) {
            return LlmBenchReport(
                ok = false,
                lines = listOf("모델: $modelName ($backend)", "불러오기 실패: ${load.error}"),
                csv = "model=$modelName;backend=$backend;ok=0;error=${load.error.orEmpty().take(120)}",
            )
        }

        val cases = SAMPLES + listOfNotNull(live?.takeIf { it.people > 0 }?.let { "지금 화면(${it.people}명)" to it })
        val recommender = LlmMissionRecommender(llm)
        val results = ArrayList<Pair<String, Recommendation>>(cases.size)
        val fpsDuring = ArrayList<Float>(cases.size)
        try {
            cases.forEachIndexed { i, (name, ctx) ->
                onProgress("추천 ${i + 1}/${cases.size}…")
                results += name to recommender.recommend(ctx)
                fpsDuring += fps()
            }
        } finally {
            llm.unload()
        }

        val times = results.map { it.second.reply.ms }
        val avgMs = times.average().roundToInt()
        val byModel = results.count { it.second.byModel }
        // 인식이 꺼져 있으면 0이 온다. 그런 값은 빼고 본다.
        val fpsMin = fpsDuring.filter { it > 0f }.minOrNull()
        val availableMin = (results.map { it.second.reply.availableMb } + load.availableMb).filter { it > 0 }.minOrNull()
        val memoryMax = (results.map { it.second.reply.memoryMb } + load.memoryMb).max()

        val problems = buildList {
            if (avgMs > MAX_AVG_MS) add("추천이 느림")
            if (fpsMin != null && fpsMin < MIN_FPS) add("포즈 인식이 느려짐")
            if (availableMin != null && availableMin < MIN_AVAILABLE_MB) add("남은 메모리가 적음")
            if (byModel == 0) add("모델 답을 읽지 못함")
        }

        val lines = buildList {
            add("모델: $modelName ($backend)")
            add("불러오기 ${sec(load.loadMs)}초 · 메모리 ${load.memoryBeforeMb}MB → ${load.memoryMb}MB (최고 ${memoryMax}MB)")
            add("앱이 더 쓸 수 있는 메모리: ${availableMin?.let { "최저 ${it}MB" } ?: "알 수 없음"}")
            add("추천 한 번: 평균 ${sec(avgMs)}초 (${sec(times.min())}~${sec(times.max())}초)")
            add("모델이 고른 횟수: $byModel/${results.size} (나머지는 무작위로 대신함)")
            add("포즈 인식 FPS: 시험 전 ${one(fpsBefore)} → 시험 중 최저 ${fpsMin?.let(::one) ?: "측정 안 됨"}")
            results.forEach { (name, r) ->
                val how = if (r.byModel) "" else " ← 무작위 (모델 답: ${r.reply.text?.take(24) ?: r.reply.error?.take(40) ?: "없음"})"
                add("· $name → ${r.mission.title.removeSuffix("!")} (${sec(r.reply.ms)}초)$how")
            }
            add(if (problems.isEmpty()) "판정: 이 패드에서 쓸 수 있어요" else "판정: 그대로는 어려워요 (${problems.joinToString(", ")})")
        }
        val csv = listOf(
            "model=$modelName", "backend=$backend", "ok=${if (problems.isEmpty()) 1 else 0}",
            "loadMs=${load.loadMs}", "memBeforeMb=${load.memoryBeforeMb}", "memAfterMb=${load.memoryMb}", "memMaxMb=$memoryMax",
            "availMinMb=${availableMin ?: ""}", "avgMs=$avgMs", "minMs=${times.min()}", "maxMs=${times.max()}",
            "byModel=$byModel/${results.size}", "fpsBefore=${one(fpsBefore)}", "fpsMin=${fpsMin?.let(::one) ?: ""}",
            "picks=${results.joinToString("+") { it.second.mission.id.toString() }}",
        ).joinToString(";")
        return LlmBenchReport(ok = problems.isEmpty(), lines = lines, csv = csv)
    }

    private fun sec(ms: Int): Double = (ms / 100.0).roundToInt() / 10.0

    private fun one(v: Float): Double = (v * 10).roundToInt() / 10.0
}
