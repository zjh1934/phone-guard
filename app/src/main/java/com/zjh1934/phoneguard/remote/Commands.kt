package com.zjh1934.phoneguard.remote

import android.app.KeyguardManager
import android.os.PowerManager
import android.util.Base64
import com.zjh1934.phoneguard.BuildConfig
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.core.Codes
import com.zjh1934.phoneguard.core.Grant
import com.zjh1934.phoneguard.core.RuleEngine
import com.zjh1934.phoneguard.core.RulesJson
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.Apps
import com.zjh1934.phoneguard.guard.Guard
import com.zjh1934.phoneguard.guard.Media
import com.zjh1934.phoneguard.guard.Session
import com.zjh1934.phoneguard.sys.Notify
import com.zjh1934.phoneguard.sys.Setup
import com.zjh1934.phoneguard.sys.Shell
import com.zjh1934.phoneguard.sys.Updater
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 控制端能发的指令。动手类（看屏、点、滑、输入、打开应用）必须在他同意的会话里。 */
object Commands {
    class Fail(val code: String, message: String) : Exception(message)

    private val OPERATE = setOf("screen", "tree", "tap", "long_press", "swipe", "type", "key", "open")

    fun run(service: GuardAccessibilityService, type: String, args: JSONObject): JSONObject {
        if (type in OPERATE) checkOperate(service, type)
        return when (type) {
            "ping" -> JSONObject().put("pong", true)
            "status" -> status(service)
            "report" -> Reports.build(service, args.optLong("since", 0L))
            "apps" -> apps(service)
            "manage" -> manage(service, args)
            "rules" -> rules(service, args)
            "focus" -> {
                Guard.focus(args.getInt("minutes").coerceIn(1, 720), byHer = true)
                Notify.info(service, "${Store.herName}开了专注", "受管应用先放下 ${args.getInt("minutes")} 分钟")
                status(service)
            }
            "unblock" -> unblock(service, args)
            "pass" -> pass(service, args)
            "say" -> say(service, args)
            "session" -> session(service, args)
            "trust" -> trust(args)
            "name" -> {
                Store.herName = args.getString("name").take(12)
                JSONObject().put("name", Store.herName)
            }
            "media" -> media(service, args)
            "update" -> JSONObject().put("message", Updater.checkAndInstall(service))
            "screen" -> screen(service, args)
            "tree" -> JSONObject().put("pkg", service.foregroundPkg).put("nodes", Screen.tree(service))
            "tap" -> tap(service, args, 60)
            "long_press" -> tap(service, args, 700)
            "swipe" -> swipe(service, args)
            "type" -> type(service, args)
            "key" -> key(service, args)
            "open" -> open(service, args)
            else -> throw Fail("unknown", "不认识的指令：$type")
        }
    }

    private fun checkOperate(service: GuardAccessibilityService, type: String) {
        if (!Session.active) throw Fail("session_inactive", "没有遥控会话：先发 session request，等他点同意")
        val power = service.getSystemService(PowerManager::class.java)
        val keyguard = service.getSystemService(KeyguardManager::class.java)
        if (!power.isInteractive || keyguard.isKeyguardLocked) {
            Session.end(service, "锁屏")
            throw Fail("screen_off", "屏幕熄灭或锁着，会话已结束")
        }
        val front = service.rootInActiveWindow?.packageName?.toString() ?: service.foregroundPkg
        // 回桌面、返回、换应用是「离开」，任何页面都允许
        if (type != "key" && type != "open") {
            if (front == service.packageName) throw Fail("blocked_app", "安守自己的页面不能遥控")
            if (Apps.isPayOrBank(front) && !Store.payOps) throw Fail("blocked_app", "支付、银行类应用里不操作")
        }
        Session.touch()
    }

    private fun status(service: GuardAccessibilityService): JSONObject {
        val power = service.getSystemService(PowerManager::class.java)
        val keyguard = service.getSystemService(KeyguardManager::class.java)
        val blocking = RuleEngine.window(Guard.facts(service), Store.rules)
        return JSONObject()
            .put("version", BuildConfig.VERSION_NAME)
            .put("time", SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date()))
            .put("screen_on", power.isInteractive)
            .put("locked", keyguard.isKeyguardLocked)
            .put("front", service.foregroundPkg)
            .put("front_label", Apps.label(service, service.foreground))
            .put("session", if (Session.active) "active" else if (Session.pending) "pending" else "none")
            .put("last_answer", Session.lastAnswer)
            .put("blocking", blocking?.let { Guard.describe(it) } ?: "")
            .put("blocks_today", Store.blocksToday)
            .put("used_today_min", Guard.usedTodayMinutes(service))
            .put("rules", RulesJson.toJson(Store.rules))
            .put("managed", JSONArray(Store.managed.toList()))
            .put("allowed", JSONArray(Store.allowed.toList()))
            .put("health", Setup.health(service))
    }

    private fun apps(service: GuardAccessibilityService): JSONObject {
        val never = Apps.neverBlock(service)
        val managed = Store.managed
        val allowed = Store.allowed
        val used = Guard.usageToday(service)
        val list = JSONArray()
        Apps.launchables(service).sortedBy { it.label }.forEach {
            list.put(
                JSONObject().put("id", it.id).put("label", it.label)
                    .put("managed", it.id in managed).put("allowed", it.id in allowed)
                    .put("essential", it.id in never || Apps.isMuse(it.id))
                    .put("today_min", (used[it.id] ?: 0L) / 60_000L),
            )
        }
        return JSONObject().put("apps", list)
    }

    private fun strings(args: JSONObject, key: String): List<String> {
        val arr = args.optJSONArray(key) ?: return emptyList()
        return (0 until arr.length()).map { arr.getString(it) }
    }

    private fun manage(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val never = Apps.neverBlock(service)
        val installed = Apps.launchables(service).map { it.id }.toSet()
        val skipped = JSONArray()
        fun usable(id: String): Boolean {
            val ok = id in installed && id !in never && !Apps.isMuse(id)
            if (!ok) skipped.put(id)
            return ok
        }
        val next = Store.managed.toMutableSet()
        if (args.has("set")) {
            next.clear()
            next.addAll(strings(args, "set").filter(::usable))
        }
        next.addAll(strings(args, "add").filter(::usable))
        next.removeAll(strings(args, "remove").toSet())
        Store.managed = next
        EventLog.add("rule", "${Store.herName}调整了受管名单，现在 ${next.size} 个")
        return JSONObject().put("managed", JSONArray(next.toList())).put("skipped", skipped)
            .put("still_allowed_by_him", JSONArray(next.filter { it in Store.allowed }))
    }

    private fun rules(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        var rules = Store.rules
        args.optJSONArray("schedules")?.let { arr ->
            val hers = (0 until arr.length()).map {
                RulesJson.schedule(arr.getJSONObject(it), true, it).copy(byHer = true)
            }
            rules = rules.copy(schedules = rules.schedules.filter { !it.byHer } + hers)
        }
        if (args.has("limit")) {
            val limit = args.getInt("limit").coerceIn(0, 1440)
            rules = rules.copy(dailyLimitMin = limit, limitByHer = limit > 0)
        }
        if (args.optBoolean("clear_focus")) rules = rules.copy(focusUntil = 0L)
        Store.rules = rules
        EventLog.add("rule", "${Store.herName}更新了规则")
        Notify.info(service, "${Store.herName}更新了规则", "打开安守看看")
        return JSONObject().put("rules", RulesJson.toJson(rules))
    }

    private fun unblock(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val minutes = args.getInt("minutes").coerceIn(1, 720)
        val scope = args.optString("app").ifEmpty { "all" }
        val until = System.currentTimeMillis() + minutes * 60_000L
        Store.grants = Store.grants + Grant(scope, until, "${Store.herName}批准")
        service.overlay.let { o -> android.os.Handler(service.mainLooper).post { o.dismiss() } }
        val who = if (scope == "all") "受管应用" else Apps.label(service, scope)
        EventLog.add("pass", "${Store.herName}批准：$who 放行 $minutes 分钟")
        Notify.info(service, "${Store.herName}放行了", "$who 可以用 $minutes 分钟")
        return JSONObject().put("until", Guard.clock(until))
    }

    private fun pass(service: GuardAccessibilityService, args: JSONObject): JSONObject = try {
        val code = Guard.redeem(service, args.getString("code"))
        Notify.info(service, "收到一条口令", "「${code.title}」在口令匣里了")
        JSONObject().put("saved", code.title).put("minutes", code.minutes)
    } catch (e: Codes.Invalid) {
        throw Fail("bad_code", e.message.orEmpty())
    }

    private fun say(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val text = args.getString("text").trim().take(500)
        Store.herText = text
        Store.herAt = System.currentTimeMillis()
        Store.changed()
        Notify.message(service, Store.herName, text)
        return JSONObject().put("shown", true)
    }

    private fun session(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        when (args.optString("action", "request")) {
            "request" -> Session.request(service)
            "stop" -> Session.end(service, "${Store.herName}结束了会话")
            else -> throw Fail("bad_args", "action 只能是 request 或 stop")
        }
        return JSONObject().put("session", if (Session.active) "active" else if (Session.pending) "pending" else "none")
    }

    private fun trust(args: JSONObject): JSONObject {
        val key = args.getString("key").trim()
        runCatching { Codes.publicKey(key) }.getOrElse { throw Fail("bad_args", "公钥读不出来") }
        val old = Store.controllerKey
        if (old.isNotEmpty() && old != key) throw Fail("already_trusted", "已经认过另一把钥匙；要换就在手机上重置配对")
        Store.controllerKey = key
        EventLog.add("sys", "记下了${Store.herName}的口令钥匙")
        return JSONObject().put("trusted", true)
    }

    private fun media(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val url = args.getString("url")
        if (!url.startsWith("https://")) throw Fail("bad_args", "只接受 https 链接")
        val name = args.getString("name")
        if (!Regex("line_[A-Za-z0-9_-]{1,32}|idle").matches(name)) throw Fail("bad_args", "名字要是 idle 或 line_xxx")
        val target = File(Media.dir(service), "$name.mp4")
        val temp = File(Media.dir(service), "$name.part")
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        val digest = MessageDigest.getInstance("SHA-256")
        conn.inputStream.use { input ->
            temp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > 40_000_000L) throw Fail("too_large", "视频超过 40MB")
                    out.write(buf, 0, n)
                    digest.update(buf, 0, n)
                }
            }
        }
        val sha = digest.digest().joinToString("") { "%02x".format(it) }
        val expected = args.optString("sha256").lowercase()
        if (expected.isNotEmpty() && expected != sha) {
            temp.delete()
            throw Fail("bad_file", "下载的文件校验不对")
        }
        if (!temp.renameTo(target)) throw Fail("internal", "保存失败")
        EventLog.add("sys", "${Store.herName}换了新视频 $name")
        return JSONObject().put("saved", name).put("sha256", sha)
    }

    private fun screen(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val width = args.optInt("width", 540).coerceIn(240, 1080)
        val shot = Screen.screenshot(service, width, args.optInt("quality", 60).coerceIn(30, 90))
            ?: throw Fail("internal", "截图失败")
        return JSONObject()
            .put("jpg", Base64.encodeToString(shot.bytes, Base64.NO_WRAP))
            .put("width", shot.width).put("height", shot.height)
            .put("scale", shot.screenWidth.toDouble() / shot.width)
            .put("front", service.foregroundPkg)
    }

    private fun tap(service: GuardAccessibilityService, args: JSONObject, duration: Long): JSONObject {
        val text = args.optString("text")
        val ok = if (text.isNotEmpty()) {
            val node = Screen.find(service, text) ?: throw Fail("not_found", "屏幕上没找到「$text」")
            if (duration > 200) {
                val r = android.graphics.Rect()
                node.getBoundsInScreen(r)
                Screen.tap(service, r.centerX(), r.centerY(), duration)
            } else {
                Screen.click(service, node)
            }
        } else {
            Screen.tap(service, args.getInt("x"), args.getInt("y"), duration)
        }
        if (!ok) throw Fail("internal", "点击没有生效")
        return JSONObject().put("done", true)
    }

    private fun swipe(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val ok = Screen.swipe(
            service, args.getInt("x1"), args.getInt("y1"), args.getInt("x2"), args.getInt("y2"),
            args.optLong("ms", 350L),
        )
        if (!ok) throw Fail("internal", "滑动没有生效")
        return JSONObject().put("done", true)
    }

    private fun type(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        Screen.type(service, args.getString("text"))?.let { throw Fail("cannot_type", it) }
        return JSONObject().put("done", true)
    }

    private fun key(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val action = when (args.optString("name")) {
            "back" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
            "home" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
            "recents" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS
            "notifications" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            else -> throw Fail("bad_args", "name 要是 back / home / recents / notifications")
        }
        if (!service.performGlobalAction(action)) throw Fail("internal", "按键没有生效")
        return JSONObject().put("done", true)
    }

    private fun open(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val query = args.getString("app").trim()
        val list = Apps.launchables(service).filter { it.id != Apps.FINDER }
        val app = list.firstOrNull { it.id == query || it.label.equals(query, true) }
            ?: list.firstOrNull { it.label.contains(query, true) }
            ?: throw Fail("not_found", "没装「$query」")
        if (Apps.isPayOrBank(app.pkg) && !Store.payOps) throw Fail("blocked_app", "支付、银行类应用不代开")
        val decision = Guard.decide(service, app.id)
        if (decision.blocked) throw Fail("blocked_by_rule", "「${app.label}」现在被规则拦着：${Guard.describe(decision)}")
        service.openApp(app.pkg)
        Thread.sleep(1500)
        if (service.foregroundPkg != app.pkg && Shell.granted()) {
            Shell.run(service, "monkey -p ${app.pkg} -c android.intent.category.LAUNCHER 1")
            Thread.sleep(1500)
        }
        return JSONObject().put("app", app.pkg).put("front", service.foregroundPkg)
            .put("opened", service.foregroundPkg == app.pkg)
    }
}
