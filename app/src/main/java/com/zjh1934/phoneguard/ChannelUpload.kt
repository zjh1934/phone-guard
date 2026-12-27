package com.zjh1934.phoneguard

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * HTTPS 回传接口预留（地址可配置，带签名头）：通道地址由总工后续下发，
 * 本轮只落接口与本地配置，不做真实上报闭环。
 *
 * 签名头：X-Anshou-Signature = HMAC-SHA256(body, 服务端下发密钥) 的 Base64；
 * 密钥只存在设备私有 SharedPreferences，不进仓库、不进日志、不回显。
 */
object HttpsUploader {

    private const val PREF_NAME = "channel_config"
    const val KEY_URL = "upload_url"
    const val KEY_SIGN_KEY = "upload_sign_key"
    private const val HEADER_SIGNATURE = "X-Anshou-Signature"
    private const val TIMEOUT_MS = 10_000

    fun url(context: Context): String =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_URL, "") ?: ""

    /** 地址可配置：我的页「回传地址」行输入，只接受 https:// */
    fun setUrl(context: Context, value: String) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_URL, value.trim()).apply()
        LocalLog.write(context, LocalLog.Layer.GUARD, "回传地址已配置（值不记日志）")
    }

    /** 服务端下发签名密钥后由通道写入；本轮我的页可手动录入用于验收，界面不回显已有值 */
    fun setSignKey(context: Context, value: String) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_SIGN_KEY, value).apply()
        LocalLog.write(context, LocalLog.Layer.GUARD, "回传签名密钥已更新（值不记日志、不回显）")
    }

    private fun signature(context: Context, body: String): String {
        val key = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SIGN_KEY, "") ?: ""
        if (key.isBlank()) return ""
        return runCatching {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
            Base64.encodeToString(mac.doFinal(body.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        }.getOrDefault("")
    }

    /** @return true 表示 2xx 上报成功；地址未配置或非 https 时只记日志返回 false */
    fun submit(context: Context, json: String): Boolean {
        val endpoint = url(context)
        if (endpoint.isBlank() || !endpoint.startsWith("https://")) {
            LocalLog.write(context, LocalLog.Layer.GUARD, "HTTPS 回传：通道地址未下发，跳过上报（JSON 已本地落盘）")
            return false
        }
        return runCatching {
            val conn = URL(endpoint).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty(HEADER_SIGNATURE, signature(context, json))
            conn.setRequestProperty("X-Anshou-Schema", "anshou.report.v1")
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            conn.disconnect()
            LocalLog.write(context, LocalLog.Layer.GUARD, "HTTPS 回传：响应码 $code")
            code in 200..299
        }.onFailure {
            LocalLog.write(context, LocalLog.Layer.GUARD, "HTTPS 回传失败：${it.javaClass.simpleName}，JSON 已本地落盘")
        }.getOrDefault(false)
    }
}

/** 每日一次的非精确重复闹钟；应用启动后注册，触发时重排下一次 */
object ReportScheduler {

    private const val REQUEST_CODE = 7701

    fun schedule(context: Context) {
        val intent = Intent(context, ReportReceiver::class.java)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pi = PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val trigger = System.currentTimeMillis() + AlarmManager.INTERVAL_DAY
        alarm.setInexactRepeating(AlarmManager.RTC_WAKEUP, trigger, AlarmManager.INTERVAL_DAY, pi)
    }
}

/** 定时回传：导出 JSON 到下载目录「安守回传」并尝试 HTTPS 上报，不弹任何界面 */
class ReportReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        Thread {
            runCatching { ReportExporter.exportScheduled(context) }
            ReportScheduler.schedule(context)
        }.start()
    }
}
