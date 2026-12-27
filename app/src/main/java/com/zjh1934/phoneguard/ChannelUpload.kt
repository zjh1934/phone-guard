package com.zjh1934.phoneguard

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar

/**
 * HTTPS 回传接口预留（地址可配置，带签名头）：通道地址由总工后续下发，
 * 本轮只落接口与本地配置，不做真实上报闭环。
 *
 * 签名头：X-Anshou-Signature = HMAC-SHA256(body, 服务端下发密钥) 的 Base64；
 * 密钥只存在设备私有 SharedPreferences，不进仓库、不进日志、不回显。
 */
object HttpsUploader {

    // v0.1.16：配置与端点拼接集中到 ChannelConfig，避免地址口径散落；旧常量保留为别名
    const val KEY_URL = ChannelConfig.KEY_URL
    const val KEY_SIGN_KEY = ChannelConfig.KEY_SIGN_KEY
    private const val TIMEOUT_MS = 10_000

    fun url(context: Context): String = ChannelConfig.url(context)

    /** 地址可配置：我的页「回传地址」行输入，只接受 https:// */
    fun setUrl(context: Context, value: String) = ChannelConfig.setUrl(context, value)

    /** 服务端下发签名密钥后由通道写入；界面不回显已有值 */
    fun setSignKey(context: Context, value: String) = ChannelConfig.setSignKey(context, value)

    /** @return true 表示 2xx 上报成功；地址未配置或非 https 时只记日志返回 false */
    fun submit(context: Context, json: String): Boolean {
        if (!ChannelConfig.configured(context)) {
            LocalLog.write(context, LocalLog.Layer.GUARD, "HTTPS 回传：通道地址未配置，跳过上报（JSON 已本地落盘）")
            return false
        }
        return runCatching {
            val conn = URL(ChannelConfig.reportEndpoint(context)).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty(ChannelConfig.HEADER_SIGNATURE, ChannelConfig.signature(context, json))
            conn.setRequestProperty("X-Anshou-Schema", ChannelConfig.SCHEMA_REPORT)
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

/**
 * 每日定时导出（v0.1.9 修复）：旧的 `setInexactRepeating` 由系统合并窗口，触发时刻会不断顺延、
 * 且以「当前时间 + 1 天」注册会逐日漂移。改为**次日固定日历时刻 00:05** 的精确闹钟，
 * 每次触发后重排下一个固定时刻；精确闹钟权限不可用时退回固定 10 分钟窗口（不跨天顺延）。
 */
object ReportScheduler {

    private const val REQUEST_CODE = 7701
    private const val HOUR = 0
    private const val MINUTE = 5
    private const val WINDOW_MS = 10 * 60 * 1000L

    /** 下一个固定时刻：次日 HOUR:MINUTE，整秒对齐；已过则再顺延一天 */
    fun nextTriggerAt(now: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, HOUR)
            set(Calendar.MINUTE, MINUTE)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun schedule(context: Context) {
        val intent = Intent(context, ReportReceiver::class.java)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pi = PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        // 先取消旧的非精确重复闹钟，避免升级后两套闹钟并存
        alarm.cancel(pi)
        val trigger = nextTriggerAt()
        val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            runCatching { alarm.canScheduleExactAlarms() }.getOrDefault(false)
        if (exactAllowed) {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
        } else {
            alarm.setWindow(AlarmManager.RTC_WAKEUP, trigger - WINDOW_MS / 2, WINDOW_MS, pi)
        }
        LocalLog.write(
            context, LocalLog.Layer.GUARD,
            "每日定时导出：固定次日 ${"%02d".format(HOUR)}:${"%02d".format(MINUTE)}" +
                "，${if (exactAllowed) "精确闹钟" else "固定 10 分钟窗口"}，不顺延不漂移",
        )
    }
}

/** 定时回传：导出 JSON 到下载目录「安守回传」并尝试 HTTPS 上报，不弹任何界面 */
class ReportReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        Thread {
            runCatching { ReportExporter.exportScheduled(context) }
            // v0.1.16：自动定时拉取接到既有固定 00:05 闹钟；地址未配置时 ChannelPull 只写守护日志并跳过
            runCatching { ChannelPull.onDailyAlarm(context) }
                .onFailure {
                    LocalLog.write(
                        context, LocalLog.Layer.GUARD,
                        "定时通道拉取异常已拦截，不影响闹钟重排：${it.javaClass.simpleName}",
                    )
                }
            ReportScheduler.schedule(context)
        }.start()
    }
}
