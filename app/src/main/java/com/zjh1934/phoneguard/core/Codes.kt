package com.zjh1934.phoneguard.core

import org.json.JSONObject
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * 签名口令：AS1.<内容 base64url>.<签名 base64url>
 * 只认受信公钥签出的内容，手机自己造不出来。
 */
object Codes {
    private val PATTERN = Regex("AS1\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+")

    data class Code(
        val id: String,
        val scope: String,      // "all" 或应用标识
        val minutes: Int,
        val expiresAt: Long,    // 毫秒
        val title: String,
        val reason: String,
        val token: String,
    )

    class Invalid(message: String) : Exception(message)

    /** 从一整段聊天文字里把口令抠出来（允许换行把长串拆开） */
    fun extract(text: String): String? {
        PATTERN.find(text)?.let { m ->
            val joined = PATTERN.find(text.replace(Regex("\\s+"), ""))?.value ?: m.value
            return if (joined.startsWith(m.value)) joined else m.value
        }
        return PATTERN.find(text.replace(Regex("\\s+"), ""))?.value
    }

    fun publicKey(pem: String): PublicKey {
        val body = pem.lines().filterNot { it.startsWith("-----") }.joinToString("").trim()
        val spec = X509EncodedKeySpec(Crypto.unb64(body))
        return runCatching { KeyFactory.getInstance("RSA").generatePublic(spec) }
            .getOrElse { KeyFactory.getInstance("EC").generatePublic(spec) }
    }

    fun verify(token: String, keys: List<PublicKey>, now: Long): Code {
        val parts = token.split(".")
        if (parts.size != 3 || parts[0] != "AS1") throw Invalid("这不是安守口令")
        val signed = "AS1.${parts[1]}".toByteArray()
        val sig = runCatching { Crypto.unb64u(parts[2]) }.getOrElse { throw Invalid("口令不完整") }
        val ok = keys.any { key ->
            runCatching {
                val alg = if (key.algorithm == "RSA") "SHA256withRSA" else "SHA256withECDSA"
                Signature.getInstance(alg).run { initVerify(key); update(signed); verify(sig) }
            }.getOrDefault(false)
        }
        if (!ok) throw Invalid("签名不对，不是认过的控制端签发的")
        val json = runCatching { JSONObject(String(Crypto.unb64u(parts[1]), Charsets.UTF_8)) }
            .getOrElse { throw Invalid("口令内容损坏") }
        val code = Code(
            id = json.optString("id"),
            scope = json.optString("s", "all"),
            minutes = json.optInt("m", 0),
            expiresAt = json.optLong("exp", 0L) * 1000L,
            title = json.optString("t", "放行口令"),
            reason = json.optString("r", ""),
            token = token,
        )
        if (code.id.isEmpty() || code.minutes !in 1..24 * 60) throw Invalid("口令内容不对")
        if (code.expiresAt <= now) throw Invalid("这条口令已经过期")
        return code
    }
}
