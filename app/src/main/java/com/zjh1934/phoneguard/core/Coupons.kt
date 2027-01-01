package com.zjh1934.phoneguard.core

import java.security.MessageDigest

/** 卡券。来源：AI 直接发来（可带 8 位兑换码，输对了才显示），或一段签名长口令。 */
data class Coupon(
    val id: String,
    val title: String,
    val reason: String,
    val scope: String,       // "all" 或应用标识
    val minutes: Int,
    val expiresAt: Long,
    val usedAt: Long = 0L,
    val addedAt: Long = 0L,
    val codeHash: String = "",   // 非空且 claimed=false 时，要输兑换码才算到手
    val claimed: Boolean = true,
) {
    fun usable(now: Long) = claimed && usedAt == 0L && expiresAt > now
    fun expired(now: Long) = usedAt == 0L && expiresAt <= now
}

object ShortCode {
    /** 不含容易看错的 0/O、1/I/L */
    const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    const val LENGTH = 8

    /** 把手输的内容规整成兑换码；不像兑换码返回 null */
    fun normalize(input: String): String? {
        val s = input.uppercase().filter { it.isLetterOrDigit() }
        return if (s.length == LENGTH && s.all { it in ALPHABET }) s else null
    }

    fun hash(code: String): String =
        MessageDigest.getInstance("SHA-256").digest("anshou-code:$code".toByteArray())
            .joinToString("") { "%02x".format(it) }
}
