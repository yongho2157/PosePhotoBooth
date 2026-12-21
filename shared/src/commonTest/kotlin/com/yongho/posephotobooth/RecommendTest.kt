package com.yongho.posephotobooth

import com.yongho.posephotobooth.TestPoses.frame
import com.yongho.posephotobooth.TestPoses.person
import com.yongho.posephotobooth.model.Mission
import com.yongho.posephotobooth.model.PeopleGroup
import com.yongho.posephotobooth.model.PoseIndex
import com.yongho.posephotobooth.recommend.LlmBench
import com.yongho.posephotobooth.recommend.LlmLoad
import com.yongho.posephotobooth.recommend.LlmMissionRecommender
import com.yongho.posephotobooth.recommend.LlmReply
import com.yongho.posephotobooth.recommend.PoseContext
import com.yongho.posephotobooth.recommend.RecommendPrompt
import com.yongho.posephotobooth.recommend.TextGenerator
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 포즈 추천: 상황 요약, 프롬프트, 모델 답 읽기, 실패했을 때 무작위로 대신하기. */
class RecommendTest {

    /** 정해 둔 글을 답하는 가짜 모델. 받은 프롬프트와 후보를 기억한다. */
    private class FakeLlm(private val answer: (List<String>) -> String?, private val loadError: String? = null) : TextGenerator {
        val prompts = mutableListOf<String>()
        var lastChoices: List<String> = emptyList()
        var unloaded = false
        override val available = true
        override suspend fun load(modelPath: String, useGpu: Boolean) =
            LlmLoad(error = loadError, loadMs = 1200, memoryBeforeMb = 400, memoryMb = 720, availableMb = 900)

        override suspend fun generate(prompt: String, choices: List<String>, maxTokens: Int): LlmReply {
            prompts += prompt
            lastChoices = choices
            val text = answer(choices)
            return LlmReply(text = text, error = if (text == null) "boom" else null, ms = 800, memoryMb = 730, availableMb = 880)
        }

        override fun unload() {
            unloaded = true
        }
    }

    @Test
    fun contextOfOnePerson() {
        val ctx = PoseContext.from(frame(person(0.5f, 0.2f)))
        assertEquals(1, ctx.people)
        assertNull(ctx.spacing)
        assertNull(ctx.heightDiff)
        assertEquals(0.2f, ctx.size, 0.001f)
        assertEquals(0.30f, ctx.headroom, 0.001f)
        assertEquals(PeopleGroup.SOLO, ctx.group)
    }

    @Test
    fun contextOfTwoPeopleMeasuresSpacingAndHeightInShoulderWidths() {
        val crouching = person(0.7f, 0.2f, mapOf(PoseIndex.NOSE to (0.7f to 0.50f)))
        val ctx = PoseContext.from(frame(person(0.3f, 0.2f), crouching))
        assertEquals(2, ctx.people)
        assertEquals(2.0f, ctx.spacing!!, 0.01f)
        assertEquals(1.0f, ctx.heightDiff!!, 0.01f)
        assertEquals(0.30f, ctx.headroom, 0.001f)
        assertEquals(PeopleGroup.DUO, ctx.group)
    }

    @Test
    fun emptyFrameFallsBackToSoloPool() {
        val ctx = PoseContext.from(frame())
        assertEquals(0, ctx.people)
        assertEquals(Mission.randomPool(1), ctx.candidates)
    }

    @Test
    fun candidatesSkipUsedMissionsAndStartOverWhenAllUsed() {
        val used = listOf(Mission.MANSE, Mission.VICTORY)
        val ctx = PoseContext.from(frame(person()), used = used)
        assertTrue(ctx.candidates.none { it in used })
        assertFalse(Mission.SMILE in ctx.candidates, "웃음 인식이 없어 무작위 대상이 아니다")
        val allUsed = ctx.copy(used = Mission.randomPool(1))
        assertEquals(Mission.randomPool(1), allUsed.candidates)
    }

    @Test
    fun promptListsOnlyCandidatesWithTheirIds() {
        val ctx = PoseContext(2, spacing = 1.0f, heightDiff = 0.1f, size = 0.2f, headroom = 0.3f, used = listOf(Mission.HIGH_FIVE))
        val prompt = RecommendPrompt.build(ctx)
        assertTrue("people: 2" in prompt)
        assertTrue("close together" in prompt)
        // 줄 머리의 번호로 본다("1 = "은 "11 = " 안에도 있어서 글자 찾기로는 구분되지 않는다).
        val listed = prompt.lines().mapNotNull { it.substringBefore(" = ", "").toIntOrNull() }
        assertEquals(ctx.candidates.map { it.id }, listed)
        assertFalse(Mission.HIGH_FIVE.id in listed)
    }

    @Test
    fun parseReadsWholeNumbersOnly() {
        val duo = Mission.randomPool(2)
        assertEquals(Mission.HIGH_FIVE, RecommendPrompt.parse("11", duo))
        assertEquals(Mission.MIRROR, RecommendPrompt.parse("Pose 14 fits best.", duo))
        assertEquals(Mission.SHOULDER_HUG, RecommendPrompt.parse("<start_function_call>call:pick{id:12}<end_function_call>", duo))
        // 1은 혼자 미션(만세)이라 둘이 후보에 없다. 10의 앞자리로 읽으면 안 된다.
        assertNull(RecommendPrompt.parse("1", duo))
        assertNull(RecommendPrompt.parse("I think a hug", duo))
        // 후보에 없는 번호는 건너뛰고 다음 번호를 본다.
        assertEquals(Mission.DUO_MANSE, RecommendPrompt.parse("99 or 10", duo))
    }

    @Test
    fun recommenderUsesModelAnswer() = runTest {
        val llm = FakeLlm({ "13" })
        val r = LlmMissionRecommender(llm).recommend(PoseContext(2, 2.5f, 0.1f, 0.2f, 0.3f))
        assertEquals(Mission.SIT_STAND, r.mission)
        assertTrue(r.byModel)
        assertEquals(Mission.randomPool(2).map { it.id.toString() }, llm.lastChoices)
    }

    @Test
    fun recommenderFallsBackToRandomCandidate() = runTest {
        val ctx = PoseContext(3, 1.2f, 0.1f, 0.2f, 0.3f, used = listOf(Mission.ALL_MANSE))
        for (answer in listOf<String?>("banana", "1", null)) {
            val r = LlmMissionRecommender(FakeLlm({ answer }), Random(7)).recommend(ctx)
            assertFalse(r.byModel, "answer=$answer")
            assertTrue(r.mission in ctx.candidates, "answer=$answer")
        }
    }

    @Test
    fun benchReportsTimesAndUnloadsModel() = runTest {
        val llm = FakeLlm({ it.first() })
        var fps = 29.7f
        val report = LlmBench.run(
            llm, "/tmp/m.litertlm", "m.litertlm", useGpu = false,
            live = PoseContext.from(frame(person())), fps = { fps.also { fps = 24f } },
        )
        assertTrue(report.ok, report.lines.joinToString("\n"))
        assertTrue(llm.unloaded)
        assertEquals(LlmBench.SAMPLES.size + 1, llm.prompts.size)
        assertNotNull(report.lines.firstOrNull { "평균 0.8초" in it })
        assertTrue("byModel=6/6" in report.csv)
        assertTrue("fpsBefore=29.7" in report.csv && "fpsMin=24.0" in report.csv)
    }

    @Test
    fun benchFlagsSlowFpsAndLoadFailure() = runTest {
        val slow = LlmBench.run(FakeLlm({ it.first() }), "/tmp/m", "m", useGpu = true, live = null, fps = { 9f })
        assertFalse(slow.ok)
        assertTrue(slow.lines.last().contains("포즈 인식이 느려짐"))

        val failed = LlmBench.run(FakeLlm({ "1" }, loadError = "file not found"), "/tmp/m", "m", useGpu = false, live = null, fps = { 30f })
        assertFalse(failed.ok)
        assertTrue(failed.lines.any { "file not found" in it })
        assertTrue("ok=0" in failed.csv)
    }
}
