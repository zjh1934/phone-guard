package com.zjh1934.phoneguard

import android.content.Context
import android.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 通道配置唯一收口处（v0.1.16 建立，v0.1.18 对齐线上服务端）：
 * 指令拉取 / 回传上报 / 热更新三类包共用一份可配置基址与设备私有签名密钥，端点拼接也集中在这里。
 *
 * v0.1.18 起服务端已部署上线：默认基址 [DEFAULT_BASE_URL] 直接对齐总工下发的 Worker 地址
 * （地址不是密钥，可写进仓库）；签名密钥**不写进仓库**，走构建注入：
 * `app/build.gradle.kts` 从环境变量 `ANSHOU_UPLOAD_SIGN_KEY` 或本地 `local.properties`
 * 读取后生成 `BuildConfig.UPLOAD_SIGN_KEY`，再由 [signKey] 回退使用。
 * 设备侧「我的 → 回传地址 / 签名密钥」仍可用 [setUrl] / [setSignKey] 覆盖，覆盖值只存
 * 设备私有 SharedPreferences(channel_config)，不进仓库、不进日志、不进界面回显、不进回传 JSON。
 *
 * 未就绪态（地址非 https 或密钥未注入）一律跳过联网动作并写守护日志，
 * 不报错、不崩、**不降级为不验签通过**。
 *
 * v0.1.17 服务端对齐：下列端点常量与 server/worker/src/index.js 的路由逐一对齐
 * （/config /pack /report 三类契约的映射表见 docs/SERVER_DEPLOY.md）。
 */
object ChannelConfig {

    const val PREF_NAME = "channel_config"
    const val KEY_URL = "upload_url"
    const val KEY_SIGN_KEY = "upload_sign_key"

    const val HEADER_SIGNATURE = "X-Anshou-Signature"
    const val SCHEMA_REPORT = "anshou.report.v1"
    const val SCHEMA_HOT_UPDATE = "anshou.hotupdate.v1"
    const val SCHEMA_INSTRUCTION = "anshou.instruction.v1"

    /** 总工下发并已部署上线的服务端基址（v0.1.18）；地址不是密钥 */
    const val DEFAULT_BASE_URL = "https://anshou-relay.1934074843.workers.dev"

    /** 与 Worker 路由常量对齐，契约表与签名体口径见 docs/SERVER_DEPLOY.md §1 */
    private const val PATH_INSTRUCTIONS = "/instructions/latest"
    private const val PATH_MANIFEST = "/hotupdate/manifest/"
    private const val PATH_PACKAGE = "/hotupdate/package/"

    fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /** 设备侧配置优先，未配置时回落到服务端默认地址 */
    fun url(context: Context): String =
        prefs(context).getString(KEY_URL, "")?.takeIf { it.isNotBlank() } ?: DEFAULT_BASE_URL

    /** 设备侧配置优先，未配置时回落到构建注入的密钥（值不进仓库） */
    private fun signKey(context: Context): String =
        prefs(context).getString(KEY_SIGN_KEY, "")?.takeIf { it.isNotBlank() } ?: BuildConfig.UPLOAD_SIGN_KEY

    /** 只认 https:// 且签名密钥可用；缺任一都按未配置处理，绝不降级为明文通道或免验签通过 */
    fun configured(context: Context): Boolean =
        url(context).startsWith("https://") && signKey(context).isNotBlank()

    fun setUrl(context: Context, value: String) {
        prefs(context).edit().putString(KEY_URL, value.trim()).apply()
        LocalLog.write(context, LocalLog.Layer.GUARD, "通道地址已配置（值不记日志、不回显）")
    }

    fun setSignKey(context: Context, value: String) {
        prefs(context).edit().putString(KEY_SIGN_KEY, value).apply()
        LocalLog.write(context, LocalLog.Layer.GUARD, "通道签名密钥已更新（值不记日志、不回显）")
    }

    /** 人话状态：已配置 / 未就绪，绝不回显地址或密钥本身 */
    fun status(context: Context): String =
        if (configured(context)) "已配置（地址与密钥均不回显）"
        else "通道未就绪（地址或签名密钥未注入），跳过且不降级为不验签通过"

    /** X-Anshou-Signature = HmacSHA256(body, 密钥) 的 Base64；密钥缺失返回空串 */
    fun signature(context: Context, body: String): String {
        val key = signKey(context)
        if (key.isBlank()) return ""
        return runCatching {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
            Base64.encodeToString(mac.doFinal(body.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        }.getOrDefault("")
    }

    // —— 端点集中：调用方必须先查 configured()，这里只做拼接 ——

    /** 回传上报：HttpsUploader.submit() 的 POST 目标，保持 v0.1.9 起「配置的地址即上报端点」语义 */
    fun reportEndpoint(context: Context): String = url(context)

    /** 指令通道骨架：定时拉取入口（地址下发后才会有响应，本轮不解析响应体） */
    fun instructionEndpoint(context: Context): String =
        url(context).trimEnd('/') + PATH_INSTRUCTIONS

    /** 热更新 manifest（Omaha Update Check）：服务端按同一基址下发 */
    fun hotUpdateManifestUrl(base: String, type: String): String =
        base.trimEnd('/') + PATH_MANIFEST + type

    /** 热更新包体（Omaha Download）：按 sha256 寻址 */
    fun hotUpdatePackageUrl(base: String, sha256: String): String =
        base.trimEnd('/') + PATH_PACKAGE + sha256
}
