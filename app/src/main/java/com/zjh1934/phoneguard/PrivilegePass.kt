package com.zjh1934.phoneguard

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 特权口令：本地强校验（设备私有 salt 的 HMAC 校验段）+ 服务端签发验签预留 → 临时豁免。
 * 仓库不落任何口令明文、salt 或散列；本轮「口令正确」= 通过本地强校验。
 *
 * v0.1.7：口令匣使用一张卡时按卡上的「范围 / 时长」放行，不再固定 30 分钟；
 * 手动输入特权口令的旧入口保持 30 分钟全局豁免不变。
 * v0.1.9 修复测试审查岗高优先级项：旧的「字符码和 mod 10」校验规则写在公开文档里，
 * 任何人都能凭规则猜出可用编码；改为**设备私有 salt + HMAC-SHA256 的 4 位强校验段**，
 * 校验段不可由公开规则推导，并预留服务端签发验签分支（本轮通道未接，不参与判定）。
 */
object PrivilegePass {

    const val EXEMPTION_MINUTES = 30L

    const val SCOPE_ALL = "全局"
    const val SCOPE_ENTERTAINMENT = "娱乐"
    const val SCOPE_SINGLE_APP = "单应用"

    /** 强校验段长度与 alphabet：编码 = 前缀（8–20 位）+ 4 位校验段 */
    const val CHECK_LENGTH = 4
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    private const val PREFIX_MIN = 8
    private const val PREFIX_MAX = 20

    private const val PREF_NAME = "privilege_pass"
    private const val KEY_EXEMPT_UNTIL = "exempt_until"
    private const val KEY_EXEMPT_SCOPE = "exempt_scope"
    private const val KEY_EXEMPT_PACKAGE = "exempt_package"
    private const val KEY_DEVICE_SALT = "device_salt"

    /** 服务端签发后覆盖本规则：格式、有效期、验签状态与签名 keyId 字段均已预留 */
    data class PasscodeRule(
        val format: String,
        val validFrom: Long,
        val validUntil: Long,
        val serverSigned: Boolean,
        val source: String,
        val signatureKeyId: String = "",
    )

    private val LOCAL_RULE = PasscodeRule(
        format = "[A-Z0-9]{12,24}",
        validFrom = 0L,
        validUntil = Long.MAX_VALUE,
        serverSigned = false,
        source = "local-strong-hmac",
    )

    /** 服务端签发验签接口状态：本轮不接通道，只留字段与函数口径 */
    const val SERVER_SIGNATURE_ALGORITHM = "SHA256withRSA"

    data class VerifyResult(val accepted: Boolean, val reason: String)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /** 设备私有 salt：首次使用时由 SecureRandom 生成并只存设备私有配置，不进仓库、不进日志、不回显 */
    private fun deviceSalt(context: Context): ByteArray {
        val p = prefs(context)
        val saved = p.getString(KEY_DEVICE_SALT, "") ?: ""
        if (saved.isNotBlank()) {
            runCatching { Base64.decode(saved, Base64.NO_WRAP) }
                .getOrNull()?.takeIf { it.size == 32 }?.let { return it }
        }
        val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
        p.edit().putString(KEY_DEVICE_SALT, Base64.encodeToString(fresh, Base64.NO_WRAP)).apply()
        return fresh
    }

    /** 本地强校验段：HMAC-SHA256(salt, 前缀) 的前 4 位映射到 36 进制 alphabet，常量时间比较 */
    private fun strongCheck(context: Context, prefix: String): String = runCatching {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(deviceSalt(context), "HmacSHA256"))
        val digest = mac.doFinal(prefix.toByteArray(Charsets.UTF_8))
        buildString {
            repeat(CHECK_LENGTH) { i ->
                append(ALPHABET[(digest[i].toInt() and 0xFF) % ALPHABET.length])
            }
        }
    }.getOrDefault("")

    /** 本地强校验：格式 → 4 位 HMAC 校验段（常量时间比较） → 有效期字段；服务端验签下轮接通道 */
    fun verify(context: Context, input: String): VerifyResult {
        val value = input.trim().uppercase()
        if (!Regex(LOCAL_RULE.format).matches(value)) {
            return VerifyResult(false, "格式不符本地规则")
        }
        val prefix = value.dropLast(CHECK_LENGTH)
        if (prefix.length !in PREFIX_MIN..PREFIX_MAX) {
            return VerifyResult(false, "格式不符本地规则")
        }
        val expected = strongCheck(context, prefix)
        val actual = value.takeLast(CHECK_LENGTH)
        if (expected.isBlank() || !MessageDigest.isEqual(
                expected.toByteArray(Charsets.UTF_8), actual.toByteArray(Charsets.UTF_8),
            )
        ) {
            return VerifyResult(false, "本地强校验段不匹配")
        }
        val now = System.currentTimeMillis()
        if (now < LOCAL_RULE.validFrom || now > LOCAL_RULE.validUntil) {
            return VerifyResult(false, "不在有效期字段内")
        }
        return VerifyResult(true, "本地强校验通过（${LOCAL_RULE.source}，服务端签发验签下轮接通道）")
    }

    /** 防伪编码的本地强校验：口令匣导入与「一键使用」时先验编码再放行 */
    fun verifyCode(context: Context, code: String): VerifyResult = verify(context, code)

    /** 端侧签发入口：给定前缀生成带强校验段的编码，供设备内自检 / 后续服务端签发对接；仓库不落任何明文 */
    fun issueLocalCode(context: Context, prefix: String): String? {
        val clean = prefix.trim().uppercase()
        if (!Regex("[A-Z0-9]{$PREFIX_MIN,$PREFIX_MAX}").matches(clean)) return null
        return clean + strongCheck(context, clean)
    }

    /**
     * 服务端签发验签预留（v0.1.9）：`serverSigned` 分支与 `signatureKeyId` 已留在 PasscodeRule 中；
     * 本轮通道未接，固定返回「未接入」，不参与本地判定，也不因缺少签名降级为不验签通过。
     */
    fun verifyServerIssued(payload: String, signatureBase64: String): VerifyResult {
        if (payload.isBlank() || signatureBase64.isBlank()) {
            return VerifyResult(false, "签发报文不完整")
        }
        return VerifyResult(false, "服务端签发验签通道未接入（算法 $SERVER_SIGNATURE_ALGORITHM 预留）")
    }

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
