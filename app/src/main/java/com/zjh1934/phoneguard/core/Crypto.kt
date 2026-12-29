package com.zjh1934.phoneguard.core

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 端到端加密。中继只拿到 verifier（用于鉴权），拿不到解密用的 key。
 * 派生与信封格式沿用 rootremon/RekanBridge（MIT），info 字符串换成安守自己的。
 */
object Crypto {
    private const val INFO_ENC = "anshou-v2-enc"
    private const val INFO_VERIFIER = "anshou-v2-verifier"

    fun hmac(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    /** HKDF-SHA256，只需要 32 字节输出 */
    private fun hkdf(ikm: ByteArray, salt: ByteArray, info: String): ByteArray {
        val prk = hmac(salt, ikm)
        return hmac(prk, info.toByteArray(Charsets.UTF_8) + byteArrayOf(1))
    }

    fun encKey(token: ByteArray, deviceId: String) = hkdf(token, deviceId.toByteArray(), INFO_ENC)

    fun verifier(token: ByteArray, deviceId: String) = hkdf(token, deviceId.toByteArray(), INFO_VERIFIER)

    fun authHex(verifier: ByteArray, deviceId: String, ts: Long): String =
        hmac(verifier, "$deviceId.$ts".toByteArray()).joinToString("") { "%02x".format(it) }

    fun random(n: Int): ByteArray = ByteArray(n).also { SecureRandom().nextBytes(it) }

    fun encrypt(key: ByteArray, plain: ByteArray): Pair<ByteArray, ByteArray> {
        val iv = random(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return iv to c.doFinal(plain)
    }

    fun decrypt(key: ByteArray, iv: ByteArray, ct: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return c.doFinal(ct)
    }

    fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
    fun unb64(s: String): ByteArray = Base64.getDecoder().decode(s.trim())
    fun b64u(b: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    fun unb64u(s: String): ByteArray = Base64.getUrlDecoder().decode(s.trim().trimEnd('='))

    /** 配对码：AS2.<设备号>.<令牌>.<中继地址> */
    fun pairingCode(deviceId: String, token: ByteArray, relay: String) =
        "AS2.$deviceId.${b64u(token)}.${b64u(relay.toByteArray())}"
}
