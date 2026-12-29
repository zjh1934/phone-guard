package com.zjh1934.phoneguard

import com.zjh1934.phoneguard.core.UEvent
import com.zjh1934.phoneguard.core.Usage
import org.junit.Assert.assertEquals
import org.junit.Test

class UsageTest {
    @Test
    fun countsForegroundOnlyOnceAndStopsAtScreenOff() {
        val events = listOf(
            UEvent(1_000, Usage.RESUMED, "a"),
            UEvent(5_000, Usage.RESUMED, "b"),   // a 没发 PAUSED 也按切走算
            UEvent(6_000, Usage.PAUSED, "a"),
            UEvent(9_000, Usage.SCREEN_OFF, ""),
            UEvent(20_000, Usage.RESUMED, "a"),
        )
        val got = Usage.perApp(events, from = 2_000, to = 25_000)
        assertEquals(3_000L + 5_000L, got["a"])
        assertEquals(4_000L, got["b"])
    }
}
