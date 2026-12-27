package com.zjh1934.phoneguard

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * G 项：蓝球单击「向琳琳喊一声」的状态快照，以及拦截页右下长按的紧急呼叫。
 *
 * 沿用既有 /report 契约不另发明协议：JSON 带 anshou.report.v1 schema，签名头
 * X-Anshou-Signature = Base64(HmacSHA256(JSON body 原文, 密钥)) 由 HttpsUploader.submit 补齐；
 * 未配置地址或密钥时按既有降级跳过并写守护日志，不报错、不崩、不降级为不验签通过。
 * 网络动作一律放子线程，结果回主线程回调，不卡 UI。
 */
object StatusSnapshot {

    const val KIND_CALL = "call_linlin"
    const val KIND_EMERGENCY = "emergency_call"

    /** 当前前台应用：今日窗口内最后一次 ACTIVITY_RESUMED 的包名（人话名称） */
    fun foregroundApp(context: Context): String? = runCatching {
        if (!SelfCheck.usageStatsGranted(context)) return null
        val mgr = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val begin = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val events = mgr.queryEvents(begin, System.currentTimeMillis()) ?: return null
        val e = UsageEvents.Event()
        var last: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED && !e.packageName.isNullOrBlank()) {
                last = e.packageName
            }
        }
        last?.let { EntertainmentApps.labelOf(context, it) }
    }.getOrNull()

    /** 状态快照事件原文，供回传与本地日志共用同一份 JSON */
    fun build(context: Context, kind: String): String {
        val minutes = UsageStatsReader.todayEntertainmentMinutes(context)
        val foreground = foregroundApp(context)
        return JSONObject().apply {
            put("schema", ChannelConfig.SCHEMA_REPORT)
            put("version", BuildConfig.VERSION_NAME)
            put("event", kind)
            put("generated_at", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.CHINA).format(Date()))
            put("package_name", context.packageName)
            put("app_name", context.getString(R.string.app_name))
            put("today_usage_minutes", minutes ?: JSONObject.NULL)
            put("today_usage_text", if (minutes == null) "需要开启使用情况访问" else UsageStatsReader.format(minutes))
            put("foreground_app", foreground ?: JSONObject.NULL)
            put("usage_permission_granted", SelfCheck.usageStatsGranted(context))
            put("mode", GuardRules.read(context).mode)
        }.toString(2)
    }

    /** 经通道真发一条 report 事件；回调在主线程，sent=是否 2xx */
    fun send(context: Context, kind: String, onResult: (Boolean) -> Unit = {}) {
        val main = Handler(Looper.getMainLooper())
        Thread {
            val json = build(context, kind)
            val sent = HttpsUploader.submit(context, json)
            LocalLog.write(
                context, LocalLog.Layer.INSTRUCTION,
                if (kind == KIND_EMERGENCY) {
                    "紧急呼叫琳琳：状态快照${if (sent) "上报成功" else "未上报（通道未就绪或失败，本地不丢数据）"}"
                } else {
                    "向琳琳喊一声：状态快照${if (sent) "上报成功" else "未上报（通道未就绪或失败，本地不丢数据）"}"
                },
            )
            main.post { onResult(sent) }
        }.start()
    }

    /** 拦截页右下长按：落本地事件 + 通道即时上报，回应下发到字幕区由调用方处理 */
    fun emergency(context: Context) {
        LocalLog.write(context, LocalLog.Layer.GUARD, "拦截页：紧急呼叫琳琳（本地事件已记录）")
        send(context, KIND_EMERGENCY)
    }
}
