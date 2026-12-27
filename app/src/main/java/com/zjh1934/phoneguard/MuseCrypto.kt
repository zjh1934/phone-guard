package com.zjh1934.phoneguard

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * R21：配对令牌派生 + 端到端加密（借鉴 rootremon/RekanBridge `android/.../Crypto.kt`，MIT）。
 *
 * 安守的指令包是「RSA-SHA256 签名」而非加密——签名保证来源与完整性，不保证内容不落地。
 * Muse 控制面的命令与结果改用「签名包之外再套一层端到端密文」：
 * 中继（同一个 Cloudflare Worker）只存转 `{iv, ct}` 密文，看不到命令内容、看不到屏幕内容。
 *
 * 密钥分层（HKDF-SHA256 的 info 不同，泄露 verifier 不能推导 encKey）：
 *   encKey  = HKDF(token, deviceId, "anshou-muse-v1-enc", 32)
 *   verifier= HKDF(token, deviceId, "anshou-muse-v1-relay-verifier", 32)
 * 令牌本身永远不发给中继；配对码形如 AM1.<device_id>.<token_base64url>，只在设备上显示一次。
 *
 * 纯 JVM，无 Android API，便于宿主机单测。
 */
object MuseCrypto {

    private const val INFO_ENC = "anshou-muse-v1-enc"
    private const val INFO_VERIFIER = "anshou-muse-v1-relay-verifier"

    fun hmac(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    /** RFC 5869 手工 extract+expand，与签发工具 tools/muse_ctl.py 的 Python 实现逐字节一致 */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val actualSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val prk = hmac(actualSalt, ikm)
        val out = ByteArray(length)
        var t = ByteArray(0)
        var pos = 0
        var counter = 1
        while (pos < length) {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val n = minOf(t.size, length - pos)
            System.arraycopy(t, 0, out, pos, n)
            pos += n
            counter++
        }
        return out
    }

    fun encKey(token: ByteArray, deviceId: String): ByteArray =
        hkdf(token, deviceId.toByteArray(Charsets.UTF_8), INFO_ENC.toByteArray(Charsets.UTF_8), 32)

    fun verifier(token: ByteArray, deviceId: String): ByteArray =
        hkdf(token, deviceId.toByteArray(Charsets.UTF_8), INFO_VERIFIER.toByteArray(Charsets.UTF_8), 32)

    /** AES-256-GCM，每条消息随机 12 字节 IV；返回 (iv, ct+tag) */
    fun encrypt(key: ByteArray, plaintext: ByteArray): Pair<ByteArray, ByteArray> {
        val iv = ByteArray(12)
        SecureRandom().nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return iv to cipher.doFinal(plaintext)
    }

    fun decrypt(key: ByteArray, iv: ByteArray, ct: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return cipher.doFinal(ct)
    }

    /** 中继鉴权头：HMAC(verifier, deviceId.ts)，时钟偏移 120 秒由服务端拒绝 */
    fun authHex(verifier: ByteArray, msg: String): String =
        hmac(verifier, msg.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun b64d(s: String): ByteArray {
        val t = s.trim()
        return try {
            Base64.getDecoder().decode(t)
        } catch (e: IllegalArgumentException) {
            Base64.getUrlDecoder().decode(t)
        }
    }

    fun b64urlNoPad(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun randomHex(chars: Int): String {
        val bytes = ByteArray((chars + 1) / 2)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }.take(chars)
    }
}
