package com.yongho.posephotobooth

import com.yongho.posephotobooth.model.AppSettings
import com.yongho.posephotobooth.model.Mission
import com.yongho.posephotobooth.model.PeopleGroup
import com.yongho.posephotobooth.model.RecommendMode
import com.yongho.posephotobooth.platform.SettingsStore
import com.yongho.posephotobooth.recommend.Fit
import com.yongho.posephotobooth.recommend.FitSource
import com.yongho.posephotobooth.recommend.FitTier
import com.yongho.posephotobooth.recommend.LiveRecommender
import com.yongho.posephotobooth.recommend.MissionFit
import com.yongho.posephotobooth.recommend.MissionStats
import com.yongho.posephotobooth.recommend.PoseContext
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 실시간 포즈 추천(LiveRecommender): 맞는 정도, 부스 기록, 고르기, 화면에 보이는 추천의 움직임. */
class LiveRecommendTest {

    private fun duo(spacing: Float, headroom: Float = 0.3f, heightDiff: Float = 0.1f, used: List<Mission> = emptyList()) =
        PoseContext(people = 2, spacing = spacing, heightDiff = heightDiff, size = 0.2f, headroom = headroom, used = used)

    private fun solo(size: Float = 0.2f, headroom: Float = 0.3f) =
        PoseContext(people = 1, spacing = null, heightDiff = null, size = size, headroom = headroom)

    private fun LiveRecommender.see(ctx: PoseContext, ticks: Int = LiveRecommender.WINDOW) = repeat(ticks) { observe(ctx) }

    // ---- 맞는 정도 ----

    @Test
    fun hugFitsBestWhenCloseAndDropsWithDistance() {
        val fits = listOf(1.0f, 1.3f, 2.2f, 3.0f, 4.0f).map { MissionFit.hug(it) }
        assertEquals(fits.sortedDescending(), fits)
        assertEquals(1f, fits.first(), 0.001f)
        // COCO: 가까이(1.3 미만) 21%, 조금 떨어져(1.3~2.2) 13%, 멀리 1%. 식도 같은 순서로 크게 벌어져야 한다.
        assertTrue(fits[2] < 0.5f && fits[4] < 0.15f, "$fits")
    }

    @Test
    fun manseNeedsRoomAboveTheHead() {
        val low = MissionFit.manse(solo(headroom = 0.08f))
        val mid = MissionFit.manse(solo(headroom = 0.30f))
        val high = MissionFit.manse(solo(headroom = 0.45f))
        assertTrue(low < mid && mid < high, "$low $mid $high")
        assertTrue(low < LiveRecommender.BLOCKED_FIT, "머리가 화면 위에 붙으면 만세는 못 하는 것으로 본다: $low")
        // 같은 여백이면 가까이 선 쪽(손이 화면 밖으로 나가기 쉽다)이 낮다.
        assertTrue(MissionFit.manse(solo(size = 0.30f, headroom = 0.4f)) < MissionFit.manse(solo(size = 0.15f, headroom = 0.4f)))
    }

    @Test
    fun everyMissionHasAFitBetweenFloorAndOne() {
        val contexts = listOf(solo(), solo(size = 0.1f, headroom = 0f), duo(0.2f), duo(9f, headroom = 0.9f), PoseContext.EMPTY)
        for (ctx in contexts) for (m in Mission.entries) {
            val fit = MissionFit.of(m, ctx)
            assertTrue(fit.value in 0.05f..1f, "$m $ctx → ${fit.value}")
        }
    }

    @Test
    fun onlyHugAndManseClaimToBeLearnedFromCoco() {
        val learned = Mission.entries.filter { MissionFit.of(it, duo(1.2f)).source == FitSource.COCO }
        assertEquals(listOf(Mission.MANSE, Mission.SHOULDER_HUG), learned)
    }

    @Test
    fun sitStandIsNotAMissionWhenHeightsAlreadyDiffer() {
        val even = MissionFit.of(Mission.SIT_STAND, duo(1.5f, heightDiff = 0.1f)).value
        val uneven = MissionFit.of(Mission.SIT_STAND, duo(1.5f, heightDiff = 0.9f)).value
        assertTrue(uneven < even)
    }

    // ---- 부스 기록 ----

    @Test
    fun estimateStartsAtFitAndMovesTowardWhatTheBoothSaw() {
        val stats = MissionStats()
        val fit = Fit(0.7f, FitSource.RULE)
        assertEquals(0.7f, stats.estimate(Mission.HELLO, fit), 0.001f)
        repeat(12) { stats.record(Mission.HELLO, fit.tier, success = false) }
        val after = stats.estimate(Mission.HELLO, fit)
        assertTrue(after < 0.3f, "열두 번 다 실패했으면 점수가 크게 내려가야 한다: $after")
        // 다른 미션과 다른 칸은 그대로다.
        assertEquals(0.7f, stats.estimate(Mission.VICTORY, fit), 0.001f)
        assertEquals(0.2f, stats.estimate(Mission.HELLO, Fit(0.2f, FitSource.RULE)), 0.001f)
    }

    @Test
    fun statsSurviveSavingAndIgnoreBrokenLines() {
        val stats = MissionStats()
        stats.record(Mission.SHOULDER_HUG, FitTier.HIGH, true)
        stats.record(Mission.SHOULDER_HUG, FitTier.HIGH, false)
        stats.record(Mission.MIRROR, FitTier.LOW, false)
        val loaded = MissionStats.parse(stats.toCsv() + "99,H,3,1\n12,X,1,1\n12,H,1,5\nnot a line\n")
        assertEquals(3, loaded.trials)
        assertEquals(1, loaded.successes)
        assertEquals(stats.toCsv(), loaded.toCsv())
        loaded.clear()
        assertEquals(0, loaded.trials)
    }

    // ---- 고르기 ----

    /** 같은 상황에서 여러 번 골랐을 때 미션마다 뽑힌 비율. */
    private fun shares(ctx: PoseContext, draws: Int = 4000): Map<Mission, Float> {
        val counts = mutableMapOf<Mission, Int>()
        val random = Random(7)
        repeat(draws) {
            val pick = LiveRecommender(random = random).pickNow(ctx)!!
            counts[pick.mission] = (counts[pick.mission] ?: 0) + 1
        }
        return counts.mapValues { it.value.toFloat() / draws }
    }

    @Test
    fun closePairsGetHugFarMoreOftenThanFarPairs() {
        val close = shares(duo(1.1f))[Mission.SHOULDER_HUG] ?: 0f
        val far = shares(duo(3.5f))[Mission.SHOULDER_HUG] ?: 0f
        // 무작위면 둘 다 20%다.
        assertTrue(close > 0.25f, "가까이: $close")
        assertTrue(far < 0.03f, "멀리: $far")
    }

    @Test
    fun everyCandidateStillComesUpSoPosesDoNotAlwaysRepeat() {
        val picked = shares(duo(1.5f))
        assertEquals(Mission.randomPool(2).toSet(), picked.keys)
    }

    @Test
    fun picksOnlyFromTheRightGroupAndSkipsUsedMissions() {
        val random = Random(3)
        repeat(200) {
            val used = listOf(Mission.SHOULDER_HUG, Mission.HIGH_FIVE)
            val pick = LiveRecommender(random = random).pickNow(duo(1.1f, used = used))!!
            assertEquals(PeopleGroup.DUO, pick.mission.group)
            assertFalse(pick.mission in used)
        }
        // 아무도 안 보이면 ESP32처럼 혼자 묶음에서 고른다. 웃기(인식 없음)는 고르지 않는다.
        repeat(200) {
            val pick = LiveRecommender(random = random).pickNow(PoseContext.EMPTY)!!
            assertEquals(PeopleGroup.SOLO, pick.mission.group)
            assertTrue(pick.mission.inRandomPool)
        }
    }

    @Test
    fun boothRecordsChangeWhatGetsPicked() {
        val ctx = solo()
        val stats = MissionStats()
        val tier = MissionFit.of(Mission.HELLO, ctx).tier
        repeat(30) { stats.record(Mission.HELLO, tier, success = false) }
        val random = Random(11)
        val hello = (1..2000).count { LiveRecommender(stats, random).pickNow(ctx)!!.mission == Mission.HELLO }
        assertTrue(hello < 2000 * 0.02, "서른 번 다 실패한 포즈는 거의 안 나와야 한다: $hello")
    }

    // ---- 화면에 보이는 추천 ----

    @Test
    fun situationUsesTheMostCommonHeadCountAndMedians() {
        val r = LiveRecommender()
        repeat(7) { r.observe(duo(1.0f + it * 0.1f)) }
        r.observe(solo())
        r.observe(duo(9f)) // 관절이 한 번 튄 값
        r.observe(duo(1.3f))
        val s = r.situation()
        assertEquals(2, s.people)
        assertEquals(1.3f, s.spacing!!, 0.051f)
    }

    @Test
    fun nobodyInViewMeansNoLiveRecommendation() {
        val r = LiveRecommender()
        assertNull(r.live())
        r.see(PoseContext.EMPTY)
        assertNull(r.live())
    }

    @Test
    fun liveRecommendationHoldsStillWhileThePeopleDo() {
        val random = Random(5)
        repeat(50) {
            val r = LiveRecommender(random = random)
            val jitter = Random(it)
            r.see(duo(1.2f))
            val first = r.live()!!.mission
            // 관절이 조금씩 떨려도(간격 ±0.1) 추천은 그대로다.
            repeat(50) {
                r.observe(duo(1.2f + (jitter.nextFloat() - 0.5f) * 0.2f))
                assertEquals(first, r.live()!!.mission)
            }
        }
    }

    @Test
    fun liveRecommendationFollowsThePeopleWhenTheyMoveApart() {
        var hugFirst = 0
        var switched = 0
        var seed = 0
        while (hugFirst < 100) {
            val r = LiveRecommender(random = Random(seed++))
            r.see(duo(1.0f))
            if (r.live()!!.mission != Mission.SHOULDER_HUG) continue
            hugFirst++
            // 멀리 떨어진다. 1초(모습을 고르게 펴는 구간) + 0.5초(바꾸기 전 확인) 안에 바뀌어야 한다.
            var now: Mission? = null
            repeat(LiveRecommender.WINDOW + LiveRecommender.SWITCH_TICKS) {
                r.observe(duo(3.8f))
                now = r.live()!!.mission
            }
            if (now != Mission.SHOULDER_HUG) switched++
        }
        assertTrue(switched >= 95, "어깨동무를 추천하던 100번 중 $switched 번만 바뀜")
    }

    @Test
    fun liveRecommendationChangesGroupWhenSomeoneJoins() {
        val r = LiveRecommender(random = Random(1))
        r.see(solo())
        assertEquals(PeopleGroup.SOLO, r.live()!!.mission.group)
        var group: PeopleGroup? = null
        repeat(LiveRecommender.WINDOW) {
            r.observe(duo(1.4f))
            group = r.live()!!.mission.group
        }
        assertEquals(PeopleGroup.DUO, group)
    }

    // ---- 컷 도중 바꾸기 ----

    @Test
    fun missionIsBlockedOnlyAfterTwoSecondsOfNotBeingPossible() {
        val r = LiveRecommender()
        r.see(duo(1.2f))
        repeat(30) { assertFalse(r.blocked(Mission.SHOULDER_HUG)) }
        // 한 명이 나갔다.
        var blockedAt = -1
        for (tick in 1..40) {
            r.observe(solo())
            if (r.blocked(Mission.SHOULDER_HUG)) {
                blockedAt = tick
                break
            }
        }
        // 인원수가 바뀐 것으로 보기까지 0.5초쯤 + 2초.
        assertTrue(blockedAt in LiveRecommender.BLOCK_TICKS..LiveRecommender.BLOCK_TICKS + LiveRecommender.WINDOW, "blockedAt=$blockedAt")
    }

    @Test
    fun aBriefGlitchDoesNotBlockTheMission() {
        val r = LiveRecommender()
        r.see(duo(1.2f))
        repeat(100) { tick ->
            // 10번에 3번꼴로 한 사람이 안 잡힌다.
            r.observe(if (tick % 10 < 3) solo() else duo(1.2f))
            assertFalse(r.blocked(Mission.SHOULDER_HUG))
        }
    }

    @Test
    fun swapPicksAnUnusedMissionForThePeopleNowInView() {
        val r = LiveRecommender(random = Random(2))
        r.see(solo())
        val used = listOf(Mission.VICTORY)
        val swap = assertNotNull(r.swapFor(Mission.SHOULDER_HUG, used))
        assertEquals(PeopleGroup.SOLO, swap.mission.group)
        assertFalse(swap.mission in used)
    }

    @Test
    fun noSwapWhenNothingBetterIsLeft() {
        val r = LiveRecommender(random = Random(2))
        // 멀리 떨어져 있고 남은 것은 하이파이브뿐인데, 그것도 닿지 않는 거리다.
        r.see(duo(3.8f))
        val used = listOf(Mission.DUO_MANSE, Mission.SIT_STAND, Mission.MIRROR)
        assertNull(r.swapFor(Mission.SHOULDER_HUG, used))
        // 남은 것이 지금 미션보다 조금 낫더라도 그것 역시 하기 어려운 상황이면 바꾸지 않는다.
        assertNull(r.swapFor(Mission.HIGH_FIVE, used))
        // 남은 것이 하나도 없을 때도 바꾸지 않는다.
        assertNull(r.swapFor(Mission.SHOULDER_HUG, used + Mission.HIGH_FIVE))
    }

    // ---- 설정 ----

    @Test
    fun recommendModeIsSavedAndOldSettingsFilesGetTheDefault() {
        val saved = SettingsStore.toProperties(AppSettings(recommend = RecommendMode.RANDOM)).toMap()
        assertEquals(RecommendMode.RANDOM, SettingsStore.fromProperties(saved).recommend)
        assertEquals(AppSettings().recommend, SettingsStore.fromProperties(saved - "recommend").recommend)
    }
}
