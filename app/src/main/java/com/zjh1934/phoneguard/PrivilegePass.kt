package com.zjh1934.phoneguard

import android.content.Context

/**
 * 特权口令：本地规则（格式 + 有效期字段预留，服务端下发验签下轮接通道）→ 临时豁免。
 * 仓库不落任何口令明文或散列；本轮「口令正确」= 通过本地规则。
 *
 * v0.1.7：口令匣使用一张卡时按卡上的「范围 / 时长」放行，不再固定 30 分钟；
 * 手动输入特权口令的旧入口保持 30 分钟全局豁免不变。
 */
object PrivilegePass {

    const val EXEMPTION_MINUTES = 30L

    const val SCOPE_ALL = "全局"
    const val SCOPE_ENTERTAINMENT = "娱乐"
    const val SCOPE_SINGLE_APP = "单应用"

    private const val PREF_NAME = "privilege_pass"
    private const val KEY_EXEMPT_UNTIL = "exempt_until"
    private const val KEY_EXEMPT_SCOPE = "exempt_scope"
    private const val KEY_EXEMPT_PACKAGE = "exempt_package"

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

    /** 防伪编码的本地校验：口令匣「一键使用」时先验编码再放行 */
    fun verifyCode(code: String): VerifyResult = verify(code)

    /** 生成一个本地可用的防伪编码（供示例与自检，不写入仓库任何口令明文之外的东西） */
    fun localCheckDigit(prefix: String): Int = prefix.sumOf { it.code } % 10

    /** 校验通过：临时豁免 30 分钟并记守护日志（手动输入旧入口） */
    fun grant(context: Context, result: VerifyResult): Long =
        grantFor(context, EXEMPTION_MINUTES, SCOPE_ALL, "", "手动输入特权口令")

    /** 口令匣专用：按卡上的时长与范围放行，写守护日志与指令层日志 */
    fun grantFor(
        context: Context,
        minutes: Long,
        scope: String,
        singlePackage: String = "",
        source: String = "口令匣",
    ): Long {
        val until = System.currentTimeMillis() + minutes * 60_000L
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putLong(KEY_EXEMPT_UNTIL, until)
            .putString(KEY_EXEMPT_SCOPE, scope)
            .putString(KEY_EXEMPT_PACKAGE, singlePackage)
            .apply()
        LocalLog.write(
            context,
            LocalLog.Layer.GUARD,
            "$source 校验通过，按「${scopeLabel(scope, singlePackage)}·${minutes}分钟」临时豁免至 $until",
        )
        return until
    }

    fun exemptUntil(context: Context): Long =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_EXEMPT_UNTIL, 0L)

    fun exemptScope(context: Context): String =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_EXEMPT_SCOPE, SCOPE_ALL) ?: SCOPE_ALL

    fun exemptPackage(context: Context): String =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_EXEMPT_PACKAGE, "") ?: ""

    fun scopeLabel(scope: String, singlePackage: String = ""): String =
        if (scope == SCOPE_SINGLE_APP && singlePackage.isNotBlank()) {
            "$SCOPE_SINGLE_APP·$singlePackage"
        } else {
            scope
        }

    fun isExempt(context: Context): Boolean =
        System.currentTimeMillis() < exemptUntil(context)

    /** 范围感知的豁免：单应用范围只放行该包名，其余范围放行拦截链路（当前链路只拦娱乐应用） */
    fun isExemptFor(context: Context, pkg: String): Boolean {
        if (!isExempt(context)) return false
        return if (exemptScope(context) == SCOPE_SINGLE_APP) {
            exemptPackage(context).isNotBlank() && exemptPackage(context) == pkg
        } else {
            true
        }
    }

    fun remainingMinutes(context: Context): Long {
        val left = exemptUntil(context) - System.currentTimeMillis()
        return if (left <= 0) 0 else (left + 59_999L) / 60_000L
    }
}
