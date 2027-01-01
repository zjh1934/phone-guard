package com.zjh1934.phoneguard

import com.zjh1934.phoneguard.core.Chunks
import com.zjh1934.phoneguard.core.Coupon
import com.zjh1934.phoneguard.core.Outbound
import com.zjh1934.phoneguard.core.ShortCode
import com.zjh1934.phoneguard.core.Space
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletTest {
    @Test
    fun shortCodeAcceptsSpacesDashesAndLowerCase() {
        assertEquals("7KQM2XPD", ShortCode.normalize(" 7kqm-2xpd "))
        assertNull(ShortCode.normalize("7KQM2XP"))
        assertNull(ShortCode.normalize("7KQM2XP0"))
        // 与控制端算法一致
        assertEquals("4f1c0bf8", ShortCode.hash("7KQM2XPD").take(8))
    }

    @Test
    fun couponStates() {
        val c = Coupon("a", "t", "", "all", 30, expiresAt = 100)
        assertTrue(c.usable(99))
        assertFalse(c.usable(100))
        assertTrue(c.expired(100))
        assertFalse(c.copy(usedAt = 5).expired(100))
        assertFalse(c.copy(claimed = false).usable(1))
    }

    @Test
    fun chunksRejoin() {
        val data = ByteArray(30_000) { (it % 251).toByte() }
        val parts = Chunks.split(data, 12_000)
        assertEquals(3, parts.size)
        assertArrayEquals(data, parts.reduce { a, b -> a + b })
    }

    @Test
    fun outboundWordsOnShortButtonsOnly() {
        assertEquals("立即沟通", Outbound.risky(listOf("立即沟通")))
        assertEquals("发送", Outbound.risky(listOf("", "发送")))
        assertNull(Outbound.risky(listOf("查看订单")))
        assertNull(Outbound.risky(listOf("这是一段很长的正文，里面提到了发送快递的事情")))
    }

    @Test
    fun oneCoordinateSpaceEverywhere() {
        val space = Space(1440, 3200)
        assertEquals(1200, space.height)
        assertEquals(720 to 1600, space.toReal(270, 600))
        assertEquals(270 to 600, space.fromReal(720, 1600))
    }
}
