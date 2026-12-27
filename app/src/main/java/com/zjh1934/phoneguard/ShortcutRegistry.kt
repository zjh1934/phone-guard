package com.zjh1934.phoneguard

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings

/**
 * R21：固定意图注册表（借鉴 RekanBridge `ShortcutEngine.kt` / ShortcutRegistry，MIT）。
 *
 * 端上按注册表构造 Intent，**绝不接受控制面下发的自由 Intent / 自由 URI / 组件名字符串**。
 * 设置页类 shortcut 只「打开页面给用户」，页面内部操作仍属 MuseGuard.isBlocked 的硬阻断范围。
 * 参数用严格字符白名单校验，避免把任意文本塞进系统组件。
 */
object ShortcutRegistry {

    private const val SAFE_ARG = Regex("""^[A-Za-z0-9_.@:/?=&%+\-\s\u4e00-\u9fa5]{0,200}$""")
    private const val SAFE_KEY = Regex("""^[A-Za-z0-9_.]{1,64}$""")

    val NAMES = setOf(
        "dial", "sms", "mailto", "web", "search", "share_text", "app",
        "settings_wifi", "settings_bluetooth", "settings_display", "settings_sound",
        "settings_apps", "settings_accessibility", "settings_app_detail",
        "alarm", "timer",
    )

    fun isKnown(name: String): Boolean = name in NAMES

    /** 返回校验失败原因；null 表示可以构造意图 */
    fun validate(name: String, args: Map<String, Any?>): String? {
        if (!isKnown(name)) return "未知快捷方式 $name"
        fun str(k: String): String = (args[k] as? String).orEmpty()
        fun need(k: String): String? {
            val v = str(k)
            if (v.isBlank()) return "缺参数 $k"
            if (!SAFE_ARG.matches(v)) return "参数 $k 含不允许字符"
            return null
        }
        when (name) {
            "dial", "sms" -> { need("number")?.let { return it }; if (str("body").isNotEmpty() && !SAFE_ARG.matches(str("body"))) return "参数 body 含不允许字符" }
            "mailto" -> { if (str("to").isNotEmpty() && !SAFE_ARG.matches(str("to"))) return "参数 to 含不允许字符"; if (str("subject").isNotEmpty() && !SAFE_ARG.matches(str("subject"))) return "参数 subject 含不允许字符"; if (str("body").isNotEmpty() && !SAFE_ARG.matches(str("body"))) return "参数 body 含不允许字符" }
            "web" -> { val u = need("url") ?: return null; if (!str("url").startsWith("https://")) return "web 只接受 https://" }
            "search", "share_text" -> need("q".takeIf { name == "search" } ?: "text")?.let { return it }
            "app", "settings_app_detail" -> {
                val pkg = str("pkg")
                if (pkg.isBlank()) return "缺参数 pkg"
                if (!SAFE_KEY.matches(pkg)) return "参数 pkg 只能是包名字符"
                if (MuseGuard.isBlocked(pkg)) return "目标应用在硬阻断名单"
            }
            "alarm" -> {
                val h = (args["hour"] as? Number)?.toInt() ?: return "缺参数 hour"
                val m = (args["minute"] as? Number)?.toInt() ?: return "缺参数 minute"
                if (h !in 0..23 || m !in 0..59) return "闹钟时间越界"
                if (str("message").isNotEmpty() && !SAFE_ARG.matches(str("message"))) return "参数 message 含不允许字符"
            }
            "timer" -> {
                val s = (args["seconds"] as? Number)?.toInt() ?: return "缺参数 seconds"
                if (s !in 1..86400) return "计时秒数越界"
            }
        }
        return null
    }

    fun targetPkg(name: String, args: Map<String, Any?>): String? = when (name) {
        "app", "settings_app_detail" -> args["pkg"] as? String
        else -> null
    }

    /** skip_ui 会直接改设备状态，必须走手机上确认 */
    fun needsConfirm(name: String, args: Map<String, Any?>): Boolean =
        (name == "alarm" || name == "timer") && (args["skip_ui"] == true || args["skip_ui"] == "true")

    fun buildIntent(ctx: Context, name: String, args: Map<String, Any?>): Intent {
        fun s(k: String): String = (args[k] as? String).orEmpty()
        fun i(k: String): Int = (args[k] as? Number)?.toInt() ?: 0
        return when (name) {
            "dial" -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(s("number"))}"))
            "sms" -> Intent(Intent.ACTION_SENDTO, Uri.parse("sms:${Uri.encode(s("number"))}")).apply {
                if (s("body").isNotEmpty()) putExtra("sms_body", s("body"))
            }
            "mailto" -> Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(s("to"))}")).apply {
                if (s("subject").isNotEmpty()) putExtra(Intent.EXTRA_SUBJECT, s("subject"))
                if (s("body").isNotEmpty()) putExtra(Intent.EXTRA_TEXT, s("body"))
            }
            "web" -> Intent(Intent.ACTION_VIEW, Uri.parse(s("url")))
            "search" -> Intent(Intent.ACTION_WEB_SEARCH).apply { putExtra("query", s("q")) }
            "share_text" -> Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, s("text")) }, null,
            )
            "app" -> ctx.packageManager.getLaunchIntentForPackage(s("pkg"))
                ?: throw MuseCmdException("internal", "目标应用未安装或没有主界面")
            "settings_wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
            "settings_bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "settings_display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            "settings_sound" -> Intent(Settings.ACTION_SOUND_SETTINGS)
            "settings_apps" -> Intent(Settings.ACTION_APPLICATION_SETTINGS)
            "settings_accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            "settings_app_detail" -> Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${s("pkg")}"),
            )
            "alarm" -> Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, i("hour"))
                putExtra(AlarmClock.EXTRA_MINUTES, i("minute"))
                if (s("message").isNotEmpty()) putExtra(AlarmClock.EXTRA_MESSAGE, s("message"))
                putExtra(AlarmClock.EXTRA_SKIP_UI, args["skip_ui"] == true || args["skip_ui"] == "true")
            }
            "timer" -> Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, i("seconds"))
                if (s("message").isNotEmpty()) putExtra(AlarmClock.EXTRA_MESSAGE, s("message"))
                putExtra(AlarmClock.EXTRA_SKIP_UI, args["skip_ui"] == true || args["skip_ui"] == "true")
            }
            else -> throw MuseCmdException("shortcut_unknown", "未知快捷方式 $name")
        }.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    }
}
