package com.zjh1934.phoneguard

import android.content.Context

/**
 * 特权口令：本地规则（格式 + 有效期字段预留，服务端下发验签下轮接通道）→ 临时豁免 30 分钟。
 * 仓库不落任何口令明文或散列；本轮「口令正确」= 通过本地规则。
 */
object PrivilegePass {

    const val EXEMPTION_MINUTES = 30L

    private const val PREF_NAME = "privilege_pass"
    private const val KEY_EXEMPT_UNTIL = "exempt_until"

    /** 服务端下发后覆盖本规则：格式、有效期、验签状态字段均已预留 */
    data class PasscodeRule(
        val format: String,
        val validFrom: Long,
        val validUntil: Long,
        val serverSigned: Boolean,
        val source: String,
    )

    private val LOCAL_RULE = PasscodeRule(
        format = "[A-Za-z0-9]{8,16}",
        validFrom = 0L,
        validUntil = Long.MAX_VALUE,
        serverSigned = false,
        source = "local",
    )

    data class VerifyResult(val accepted: Boolean, val reason: String)

    /** 本地规则：格式 + 末位校验位 + 有效期字段；服务端验签下轮接通道 */
    fun verify(input: String): VerifyResult {
        val value = input.trim()
        if (!Regex(LOCAL_RULE.format).matches(value)) {
            return VerifyResult(false, "格式不符本地规则")
        }
        val check = value.last()
        if (check !in '0'..'9') return VerifyResult(false, "本地校验位不匹配")
        val sum = value.dropLast(1).sumOf { it.code }
        if (sum % 10 != check - '0') return VerifyResult(false, "本地校验位不匹配")
        val now = System.currentTimeMillis()
        if (now < LOCAL_RULE.validFrom || now > LOCAL_RULE.validUntil) {
            return VerifyResult(false, "不在有效期字段内")
        }
        return VerifyResult(true, "本地规则通过（${LOCAL_RULE.source}，服务端验签下轮接通道）")
    }

    /** 校验通过：临时豁免 30 分钟并记守护日志 */
    fun grant(context: Context, result: VerifyResult): Long {
        val until = System.currentTimeMillis() + EXEMPTION_MINUTES * 60_000L
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putLong(KEY_EXEMPT_UNTIL, until).apply()
        LocalLog.write(
            context,
            LocalLog.Layer.GUARD,
            "特权口令校验通过（${result.reason}），临时豁免 ${EXEMPTION_MINUTES} 分钟，至 $until",
        )
        return until
    }

    fun exemptUntil(context: Context): Long =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_EXEMPT_UNTIL, 0L)

    fun isExempt(context: Context): Boolean =
        System.currentTimeMillis() < exemptUntil(context)

    fun remainingMinutes(context: Context): Long {
        val left = exemptUntil(context) - System.currentTimeMillis()
        return if (left <= 0) 0 else (left + 59_999L) / 60_000L
    }
}
