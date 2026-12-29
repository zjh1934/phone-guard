package com.zjh1934.phoneguard

import com.zjh1934.phoneguard.core.Crypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CryptoTest {
    @Test
    fun roundTripAndSeparateKeys() {
        val token = ByteArray(32) { it.toByte() }
        val key = Crypto.encKey(token, "dev")
        assertFalse(key.contentEquals(Crypto.verifier(token, "dev")))
        val (iv, ct) = Crypto.encrypt(key, "你好".toByteArray())
        assertArrayEquals("你好".toByteArray(), Crypto.decrypt(key, iv, ct))
        assertEquals(64, Crypto.authHex(Crypto.verifier(token, "dev"), "dev", 1L).length)
    }
}
