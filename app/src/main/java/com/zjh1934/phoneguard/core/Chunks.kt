package com.zjh1934.phoneguard.core

import java.security.MessageDigest

/** 大回执切小块传：网络差时单块好重试，断一次不用整包重来。 */
object Chunks {
    const val SIZE = 4 * 1024 // 加密 base64 后单块响应约 5.5KB，弱网/代理下不容易被截断

    fun split(data: ByteArray, size: Int = SIZE): List<ByteArray> =
        (data.indices step size).map { data.copyOfRange(it, minOf(it + size, data.size)) }

    fun sha256(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
}
