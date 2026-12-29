package com.zjh1934.phoneguard

import com.zjh1934.phoneguard.core.Facts
import com.zjh1934.phoneguard.core.Grant
import com.zjh1934.phoneguard.core.RuleEngine
import com.zjh1934.phoneguard.core.Rules
import com.zjh1934.phoneguard.core.RulesJson
import com.zjh1934.phoneguard.core.Schedule
import com.zjh1934.phoneguard.core.Why
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    private val douyin = "com.ss.android.ugc.aweme"
    private val wechat = "com.tencent.mm"
    private val mon = 0
    private val tue = 1

    private fun facts(day: Int = mon, minute: Int = 12 * 60, used: Int = 0, grants: List<Grant> = emptyList(), pause: Long = 0) = Facts(
        now = 1_000_000L, day = day, minute = minute,
        neverBlock = setOf(wechat), allowed = emptySet(), managed = setOf(douyin, wechat),
        grants = grants, pauseUntil = pause, usedTodayMin = used,
    )

    private fun night(days: Int = 127) = Rules(schedules = listOf(Schedule("n", "睡觉", days, 23 * 60, 7 * 60, on = true, byHer = false)))

    @Test
    fun noRulesBlocksNothing() {
        assertFalse(RuleEngine.decide(douyin, facts(), Rules()).blocked)
        assertNull(RuleEngine.window(facts(), Rules()))
    }

    @Test
    fun essentialAppsAreNeverBlockedEvenInsideWindow() {
        val d = RuleEngine.decide(wechat, facts(minute = 23 * 60 + 30), night())
        assertEquals(Why.SAFE, d.why)
    }

    @Test
    fun overnightScheduleBelongsToStartDay() {
        val mondayOnly = night(days = 1)
        assertTrue(RuleEngine.decide(douyin, facts(mon, 23 * 60 + 1), mondayOnly).blocked)
        assertTrue(RuleEngine.decide(douyin, facts(tue, 6 * 60 + 59), mondayOnly).blocked)
        assertFalse(RuleEngine.decide(douyin, facts(tue, 7 * 60), mondayOnly).blocked)
        assertFalse(RuleEngine.decide(douyin, facts(mon, 6 * 60), mondayOnly).blocked)
        assertFalse(RuleEngine.decide(douyin, facts(tue, 23 * 60 + 1), mondayOnly).blocked)
    }

    @Test
    fun scheduleReportsWhenItEnds() {
        val d = RuleEngine.decide(douyin, facts(minute = 23 * 60), night())
        assertEquals(1_000_000L + 8 * 60 * 60_000L, d.until)
    }

    @Test
    fun dailyLimit() {
        val r = Rules(dailyLimitMin = 60)
        assertFalse(RuleEngine.decide(douyin, facts(used = 59), r).blocked)
        assertEquals(Why.LIMIT, RuleEngine.decide(douyin, facts(used = 60), r).why)
    }

    @Test
    fun grantsReleaseOnlyTheirScope() {
        val focus = Rules(focusUntil = 2_000_000L)
        val own = listOf(Grant(douyin, 1_500_000L, "奖励"))
        val other = listOf(Grant("tv.danmaku.bili", 1_500_000L, "奖励"))
        val expired = listOf(Grant("all", 999_999L, "过期"))
        assertFalse(RuleEngine.decide(douyin, facts(grants = own), focus).blocked)
        assertTrue(RuleEngine.decide(douyin, facts(grants = other), focus).blocked)
        assertTrue(RuleEngine.decide(douyin, facts(grants = expired), focus).blocked)
        assertFalse(RuleEngine.decide(douyin, facts(pause = 1_200_000L), focus).blocked)
    }

    @Test
    fun userAllowedWins() {
        val f = facts().copy(allowed = setOf(douyin))
        assertEquals(Why.USER_ALLOWED, RuleEngine.decide(douyin, f, Rules(focusUntil = 2_000_000L)).why)
    }

    @Test
    fun nextStartAndArcs() {
        val r = night()
        assertEquals(60, RuleEngine.minutesToNextStart(mon, 22 * 60, r)!!.first)
        assertEquals(listOf(23 * 60 to 1440, 0 to 7 * 60), RuleEngine.todayArcs(mon, r))
        val weekend = Rules(schedules = listOf(Schedule("w", "周末", 96, 60, 120, on = true, byHer = false)))
        assertEquals(5 * 1440 + 60 - 0, RuleEngine.minutesToNextStart(mon, 0, weekend)!!.first)
    }

    @Test
    fun jsonRoundTripAndTimes() {
        val s = RulesJson.schedule(JSONObject("""{"name":"睡觉","days":[1,7],"start":"23:00","end":"24:00"}"""), true, 0)
        assertEquals(1 or (1 shl 6), s.days)
        assertEquals(1440, s.endMin)
        assertTrue(s.byHer)
        val back = RulesJson.rules(RulesJson.toJson(Rules(listOf(s), dailyLimitMin = 30)))
        assertEquals(s, back.schedules[0])
        assertEquals(30, back.dailyLimitMin)
        assertEquals("07:05", RuleEngine.hm(RulesJson.parseTime("7:05")))
    }
}
