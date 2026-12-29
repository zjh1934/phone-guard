package com.zjh1934.phoneguard

import com.zjh1934.phoneguard.core.Codes
import com.zjh1934.phoneguard.core.Crypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature

class CodesTest {
    private val pair: KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    private fun sign(json: String, key: KeyPair = pair): String {
        val head = "AS1." + Crypto.b64u(json.toByteArray())
        val s = Signature.getInstance("SHA256withRSA").apply { initSign(key.private); update(head.toByteArray()) }
        return head + "." + Crypto.b64u(s.sign())
    }

    private val body = """{"id":"p1","s":"all","m":30,"exp":2000,"t":"做饭奖励"}"""

    private fun fails(block: () -> Unit): String = try {
        block(); ""
    } catch (e: Codes.Invalid) {
        e.message.orEmpty()
    }

    @Test
    fun acceptsSignedCodeInsideChatTextEvenIfWrapped() {
        val token = sign(body)
        val chat = "给你，辛苦啦：\n" + token.chunked(70).joinToString("\n") + "\n记得早点睡"
        val found = Codes.extract(chat)
        assertEquals(token, found)
        val code = Codes.verify(found!!, listOf(pair.public), 1_000_000L)
        assertEquals("做饭奖励", code.title)
        assertEquals(30, code.minutes)
    }

    @Test
    fun rejectsOtherKeysTamperingAndExpiry() {
        val other = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        assertTrue(fails { Codes.verify(sign(body, other), listOf(pair.public), 0) }.contains("签名"))
        val token = sign(body)
        val forged = "AS1." + Crypto.b64u(body.replace("30", "600").toByteArray()) + "." + token.substringAfterLast('.')
        assertTrue(fails { Codes.verify(forged, listOf(pair.public), 0) }.contains("签名"))
        assertTrue(fails { Codes.verify(token, listOf(pair.public), 2_000_000L) }.contains("过期"))
    }

    @Test
    fun readsPemPublicKey() {
        val pem = "-----BEGIN PUBLIC KEY-----\n" + Crypto.b64(pair.public.encoded).chunked(64).joinToString("\n") +
            "\n-----END PUBLIC KEY-----\n"
        assertEquals(pair.public, Codes.publicKey(pem))
    }
}
