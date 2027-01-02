package com.zjh1934.phoneguard.remote

import android.app.KeyguardManager
import android.os.PowerManager
import android.util.Base64
import android.view.accessibility.AccessibilityWindowInfo
import com.zjh1934.phoneguard.BuildConfig
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.core.Codes
import com.zjh1934.phoneguard.core.Coupon
import com.zjh1934.phoneguard.core.Grant
import com.zjh1934.phoneguard.core.Outbound
import com.zjh1934.phoneguard.core.RuleEngine
import com.zjh1934.phoneguard.core.RulesJson
import com.zjh1934.phoneguard.core.Space
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.Apps
import com.zjh1934.phoneguard.guard.Guard
import com.zjh1934.phoneguard.guard.Media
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
import java.util.UUID

/** 控制端能发的指令。看屏和动手类需要机主授权；动手全部在后台屏。 */
object Commands {
    class Fail(val code: String, message: String) : Exception(message)

    private val MEDIA_NAME = Regex("presence(_[A-Za-z0-9-]{1,24})?|idle|line_[A-Za-z0-9_-]{1,32}")

    private val NEEDS_ACCESS = setOf(
        "peek", "open", "screen", "tree", "tap", "long_press", "swipe", "type", "back", "enter", "close", "clipboard", "paste",
    )

    fun run(service: GuardAccessibilityService, type: String, args: JSONObject): JSONObject {
        if (type in NEEDS_ACCESS) checkAccess()
        return when (type) {
            "ping" -> JSONObject().put("pong", true)
            "status" -> status(service)
            "report" -> Reports.build(service, args.optLong("since", 0L))
            "logs" -> Reports.logs(args.optLong("since", 0L))
            "apps" -> apps(service)
            "manage" -> manage(service, args)
            "rules" -> rules(service, args)
            "focus" -> focus(service, args)
            "unblock" -> unblock(service, args)
            "coupon" -> coupon(service, args)
            "pass" -> pass(service, args)
            "say" -> say(service, args)
            "clipboard" -> clipboard(service, args)
            "authorize" -> authorize(service)
            "trust" -> trust(args)
            "media" -> media(service, args)
            "presence_cfg" -> presenceCfg(args)
            "update" -> JSONObject().put("message", Updater.checkAndInstall(service))
            "peek" -> peek(service, args)
            "open" -> open(service, args)
            "screen" -> screen(service)
            "tree" -> JSONObject().put("app", VirtualScreen.front(service)).put("nodes", VirtualScreen.tree(service))
            "tap" -> tap(service, args, long = false)
            "long_press" -> tap(service, args, long = true)
            "swipe" -> swipe(service, args)
            "type" -> type(service, args)
            "back" -> {
                VirtualScreen.key(service, 4)
                done(service)
            }
            "enter" -> {
                guardMoney(service)
                gate(service, "回车发送")
                VirtualScreen.key(service, 66)
                done(service)
            }
            "paste" -> {
                // KEYCODE_PASTE 直发：微信这类无障碍树为空的应用，
                // 长按不出菜单时靠它把剪贴板贴进已聚焦的输入框
                VirtualScreen.key(service, 279)
                done(service)
            }
            "restart" -> {
                // 远端重启安守：Shizuku 服务重启后 binder 送不回来时，
                // 不用机主点按钮，控制端一条指令自愈接回
                val reply = JSONObject().put("restarting", true)
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    com.zjh1934.phoneguard.sys.Shell.restartApp(service)
                }, 600)
                reply
            }
            "close" -> {
                VirtualScreen.close(service)
                JSONObject().put("closed", true)
            }
            else -> throw Fail("unknown", "不认识的指令：$type（控制端和手机版本对不上？）")
        }
    }

    private fun checkAccess() {
        if (!Store.authorized) throw Fail("not_authorized", "他还没授权：发 authorize，等他点同意")
        val left = Store.stoppedUntil - System.currentTimeMillis()
        if (left > 0) throw Fail("stopped", "他点了停止，${left / 60_000 + 1} 分钟后再试")
    }

    /** 主屏最前面的应用 */
    private fun mainFront(service: GuardAccessibilityService): String =
        service.windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .maxByOrNull { it.layer }?.root?.packageName?.toString() ?: service.foregroundPkg

    private fun status(service: GuardAccessibilityService): JSONObject {
        val power = service.getSystemService(PowerManager::class.java)
        val keyguard = service.getSystemService(KeyguardManager::class.java)
        val front = mainFront(service)
        val blocking = RuleEngine.window(Guard.facts(service), Store.rules)
        val stopped = (Store.stoppedUntil - System.currentTimeMillis()).coerceAtLeast(0)
        return JSONObject()
            .put("version", BuildConfig.VERSION_NAME)
            .put("time", SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date()))
            .put("screen_on", power.isInteractive)
            .put("locked", keyguard.isKeyguardLocked)
            .put("front", front)
            .put("front_label", Apps.label(service, front))
            .put("authorized", Store.authorized)
            .put("stopped_min", (stopped + 59_999) / 60_000)
            .put("background", JSONObject().put("open", VirtualScreen.open).put("app", VirtualScreen.app).put("id", VirtualScreen.displayId))
            .put("shizuku", Shell.granted())
            .put("blocking", blocking?.let { Guard.describe(it) } ?: "")
            .put("blocks_today", Store.blocksToday)
            .put("used_today_min", Guard.usedTodayMinutes(service))
            .put("rules", RulesJson.toJson(Store.rules))
            .put("managed", JSONArray(Store.managed.toList()))
            .put("requests", Reports.requests())
            .put("coupons", Reports.coupons())
            .put("presence_cfg", Store.presenceCfg.toJson())
            .put("health", Setup.health(service))
    }

    private fun apps(service: GuardAccessibilityService): JSONObject {
        val never = Apps.neverBlock(service)
        val managed = Store.managed
        val used = Guard.usageToday(service)
        val list = JSONArray()
        Apps.launchables(service).sortedBy { it.label }.forEach {
            list.put(
                JSONObject().put("id", it.id).put("label", it.label)
                    .put("managed", it.id in managed)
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
        EventLog.add("rule", "AI 调整了受管名单，现在 ${next.size} 个")
        return JSONObject().put("managed", JSONArray(next.toList())).put("skipped", skipped)
    }

    private fun rules(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        var rules = Store.rules
        args.optJSONArray("schedules")?.let { arr ->
            val theirs = (0 until arr.length()).map {
                RulesJson.schedule(arr.getJSONObject(it), true, it).copy(byHer = true)
            }
            rules = rules.copy(schedules = rules.schedules.filter { !it.byHer } + theirs)
        }
        if (args.has("limit")) {
            val limit = args.getInt("limit").coerceIn(0, 1440)
            rules = rules.copy(dailyLimitMin = limit, limitByHer = limit > 0)
        }
        if (args.optBoolean("clear_focus")) rules = rules.copy(focusUntil = 0L)
        Store.rules = rules
        EventLog.add("rule", "AI 更新了规则")
        Notify.info(service, "AI 更新了规则", "打开安守看看")
        return JSONObject().put("rules", RulesJson.toJson(rules))
    }

    private fun focus(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val minutes = args.getInt("minutes").coerceIn(1, 720)
        Guard.focus(minutes, byHer = true)
        Notify.info(service, "AI 开了专注", "受管应用先放下 ${RuleEngine.duration(minutes)}")
        return status(service)
    }

    private fun unblock(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val minutes = args.getInt("minutes").coerceIn(1, 720)
        val scope = args.optString("app").ifEmpty { "all" }
        val until = System.currentTimeMillis() + minutes * 60_000L
        Store.grants = Store.grants + Grant(scope, until, "AI 批准")
        Store.answerAsks("approved")
        android.os.Handler(service.mainLooper).post { service.overlay.dismiss() }
        val who = if (scope == "all") "受管应用" else Apps.label(service, scope)
        EventLog.add("pass", "AI 批准：$who 放行 $minutes 分钟")
        Notify.info(service, "AI 放行了", "$who 可以用 ${RuleEngine.duration(minutes)}")
        return JSONObject().put("until", Guard.clock(until))
    }

    /** 直接发一张卡券；带 code_hash 的要他输兑换码才到手 */
    private fun coupon(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val minutes = args.getInt("minutes").coerceIn(1, 720)
        val hours = args.optDouble("hours", 48.0).coerceIn(0.5, 720.0)
        val hash = args.optString("code_hash")
        val now = System.currentTimeMillis()
        val coupon = Coupon(
            id = "c" + UUID.randomUUID().toString().replace("-", "").take(12),
            title = args.optString("title").ifEmpty { "放行券" }.take(30),
            reason = args.optString("reason").take(100),
            scope = args.optString("app").ifEmpty { "all" },
            minutes = minutes,
            expiresAt = now + (hours * 3_600_000).toLong(),
            addedAt = now,
            codeHash = hash,
            claimed = hash.isEmpty(),
        )
        Store.coupons = Store.coupons + coupon
        if (coupon.claimed) {
            Store.answerAsks("coupon")
            Notify.info(service, "AI 发来一张券", "「${coupon.title}」在卡券里了", page = "wallet")
            EventLog.add("pass", "AI 发来「${coupon.title}」${minutes} 分钟")
        } else {
            EventLog.add("pass", "AI 备好一张兑换码券「${coupon.title}」")
        }
        return JSONObject().put("saved", coupon.title).put("id", coupon.id).put("needs_code", !coupon.claimed)
    }

    private fun pass(service: GuardAccessibilityService, args: JSONObject): JSONObject = try {
        val coupon = Guard.redeem(service, args.getString("code"))
        Store.answerAsks("coupon")
        Notify.info(service, "AI 发来一张券", "「${coupon.title}」在卡券里了", page = "wallet")
        JSONObject().put("saved", coupon.title).put("minutes", coupon.minutes)
    } catch (e: Codes.Invalid) {
        throw Fail("bad_code", e.message.orEmpty())
    }

    /** 把文字写进系统剪贴板：微信这类 tree 为空、type 找不到输入框的应用靠长按粘贴输入 */
    private fun clipboard(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val text = args.getString("text").take(2000)
        val result = com.zjh1934.phoneguard.sys.Shell.setClipboard(service, text)
            ?: return JSONObject().put("set", false).put("error", "no_shizuku")
        return JSONObject().put("set", result == "ok").put("len", text.length)
            .apply { if (result != "ok") put("error", result) }
    }

    private fun say(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val text = args.getString("text").trim().take(500)
        Store.message = text
        Store.messageAt = System.currentTimeMillis()
        Store.changed()
        Notify.message(service, text)
        return JSONObject().put("shown", true)
    }

    private fun authorize(service: GuardAccessibilityService): JSONObject {
        if (Store.authorized) return JSONObject().put("authorized", true)
        android.os.Handler(service.mainLooper).post { service.prompts.showAuthorize() }
        Notify.authorizeRequest(service)
        EventLog.add("ai", "AI 请求授权")
        return JSONObject().put("authorized", false).put("asked", true)
    }

    private fun trust(args: JSONObject): JSONObject {
        val key = args.getString("key").trim()
        runCatching { Codes.publicKey(key) }.getOrElse { throw Fail("bad_args", "公钥读不出来") }
        val old = Store.controllerKey
        if (old.isNotEmpty() && old != key) throw Fail("already_trusted", "已经认过另一把钥匙；要换就在手机上重置配对")
        Store.controllerKey = key
        EventLog.add("sys", "记下了控制端的口令钥匙")
        return JSONObject().put("trusted", true)
    }

    /** 悬浮窗配置：无参回全量；带参部分合并（逐字段夹紧），存好立即刷新窗口，回合并后全量 */
    private fun presenceCfg(args: JSONObject): JSONObject {
        if (args.length() > 0) {
            Store.presenceCfg = Store.presenceCfg.merged(args)
            EventLog.add("sys", "AI 调整了悬浮窗配置")
        }
        return JSONObject().put("presence_cfg", Store.presenceCfg.toJson())
    }

    /**
     * 素材：presence / presence_<名>（悬浮形象多套，配置 material 选当前套）、
     * idle / line_xxx（拦截页视频）。给 https 链接，或分块直传。
     * op=list 列素材，op=delete 删一套（带 name）。
     */
    private fun media(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val dir = Media.dir(service)
        when (args.optString("op")) {
            "list" -> {
                val list = JSONArray()
                dir.listFiles { f -> !f.name.endsWith(".part") }?.sortedBy { it.name }?.forEach {
                    list.put(JSONObject().put("name", it.name).put("bytes", it.length()))
                }
                return JSONObject().put("media", list)
            }
            "delete" -> {
                val name = args.getString("name")
                if (!MEDIA_NAME.matches(name)) throw Fail("bad_args", "名字要是 presence、presence_xxx、idle 或 line_xxx")
                var removed = 0
                dir.listFiles { f -> f.name.startsWith("$name.") }?.forEach { if (it.delete()) removed++ }
                if (name.startsWith("presence")) {
                    android.os.Handler(service.mainLooper).post { service.presence.refresh() }
                }
                EventLog.add("sys", "AI 删了素材 $name（$removed 个文件）")
                return JSONObject().put("deleted", name).put("files", removed)
            }
        }
        val name = args.getString("name")
        val ext = args.optString("ext", "mp4").lowercase()
        if (!MEDIA_NAME.matches(name)) throw Fail("bad_args", "名字要是 presence、presence_xxx、idle 或 line_xxx")
        val isPresence = name == "presence" || name.startsWith("presence_")
        if (isPresence) {
            if (ext !in setOf("mp4", "webp", "gif", "png", "jpg", "jpeg")) {
                throw Fail("bad_args", "悬浮形象收 webp / gif / png / jpg / mp4")
            }
        } else if (ext != "mp4") {
            throw Fail("bad_args", "拦截页只收 mp4")
        }
        val temp = File(dir, "$name.$ext.part")
        if (args.has("url")) {
            download(args.getString("url"), temp)
        } else {
            val part = args.getInt("part")
            val parts = args.getInt("parts")
            if (part == 0) temp.delete()
            temp.appendBytes(Base64.decode(args.getString("data"), Base64.DEFAULT))
            if (temp.length() > 40_000_000L) throw Fail("too_large", "超过 40MB")
            if (part < parts - 1) return JSONObject().put("received", part)
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(temp.readBytes()).joinToString("") { "%02x".format(it) }
        val expected = args.optString("sha256").lowercase()
        if (expected.isNotEmpty() && expected != digest) {
            temp.delete()
            throw Fail("bad_file", "文件校验不对")
        }
        // 同一套只留一个文件（换扩展名时清掉旧的）；presence. 与 presence_xxx. 互不干扰
        dir.listFiles { f -> f.name.startsWith("$name.") && f != temp }?.forEach { it.delete() }
        if (!temp.renameTo(File(dir, "$name.$ext"))) throw Fail("internal", "保存失败")
        if (isPresence) {
            android.os.Handler(service.mainLooper).post { service.presence.refresh() }
        }
        EventLog.add("sys", "AI 换了素材 $name.$ext")
        return JSONObject().put("saved", "$name.$ext").put("sha256", digest)
    }

    private fun download(url: String, target: File) {
        if (!url.startsWith("https://")) throw Fail("bad_args", "只接受 https 链接")
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        var total = 0L
        conn.inputStream.use { input ->
            target.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > 40_000_000L) throw Fail("too_large", "超过 40MB")
                    out.write(buffer, 0, n)
                }
            }
        }
    }

    private fun peek(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val front = mainFront(service)
        if (Apps.isPayOrBank(front) && !Store.payOps) throw Fail("blocked_app", "他在用支付、银行类应用，这张不截")
        val shot = Screen.screenshot(service, Space.WIDTH, args.optInt("quality", 55).coerceIn(30, 90))
            ?: throw Fail("internal", "这次没截到（熄屏时系统可能不让截）")
        Store.peekAt = System.currentTimeMillis()
        val label = Apps.label(service, front)
        EventLog.add("ai", "看了一眼当前屏幕（$label）")
        return JSONObject()
            .put("jpg", Base64.encodeToString(shot.bytes, Base64.NO_WRAP))
            .put("width", shot.width).put("height", shot.height)
            .put("front", front).put("front_label", label)
            .put("screen_on", service.getSystemService(PowerManager::class.java).isInteractive)
    }

    private fun findApp(service: GuardAccessibilityService, query: String): Apps.App {
        val list = Apps.launchables(service).filter { it.id != Apps.FINDER }
        return list.firstOrNull { it.id == query || it.label.equals(query, true) }
            ?: list.firstOrNull { it.label.contains(query, true) }
            ?: throw Fail("not_found", "没装「$query」")
    }

    private fun open(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        val app = findApp(service, args.getString("app").trim())
        if (Apps.isPayOrBank(app.pkg) && !Store.payOps) throw Fail("blocked_app", "支付、银行类应用不代开")
        if (app.pkg == service.packageName) throw Fail("blocked_app", "安守自己不在后台开")
        if (app.pkg == mainFront(service)) throw Fail("in_use", "他正在用「${app.label}」，不抢过来")
        val using = VirtualScreen.launch(service, app.pkg, preferClone = !args.optBoolean("main"))
        service.presence.ping()
        EventLog.add("ai", "在后台屏打开${app.label}（$using）")
        return done(service).put("app", app.pkg).put("label", app.label).put("using", using)
    }

    private fun done(service: GuardAccessibilityService): JSONObject {
        service.presence.ping()
        return JSONObject().put("done", true).put("front", VirtualScreen.front(service))
    }

    private fun screen(service: GuardAccessibilityService): JSONObject {
        guardMoney(service)
        val space = VirtualScreen.space()
        val jpg = VirtualScreen.frame(service, Space.WIDTH, 55)
        service.presence.ping()
        return JSONObject()
            .put("jpg", Base64.encodeToString(jpg, Base64.NO_WRAP))
            .put("width", Space.WIDTH).put("height", space.height)
            .put("app", VirtualScreen.front(service))
    }

    private fun guardMoney(service: GuardAccessibilityService) {
        val front = VirtualScreen.front(service)
        if (Apps.isPayOrBank(front) && !Store.payOps) throw Fail("blocked_app", "后台屏进了支付页面，不看不点；让他自己来")
    }

    private fun gate(service: GuardAccessibilityService, word: String) {
        val label = Apps.label(service, VirtualScreen.front(service))
        when (Confirms.check(service, word, label)) {
            Confirms.Verdict.OK -> Unit
            Confirms.Verdict.WAITING -> throw Fail("needs_confirm", "「$word」是对外动作，已经问他了；他点允许后把同一条指令再发一次")
            Confirms.Verdict.DENIED -> throw Fail("denied", "他不同意点「$word」")
        }
    }

    private fun tap(service: GuardAccessibilityService, args: JSONObject, long: Boolean): JSONObject {
        guardMoney(service)
        val text = args.optString("text")
        val (x, y) = if (text.isNotEmpty()) {
            VirtualScreen.locate(service, text) ?: throw Fail("not_found", "后台屏上没找到「$text」")
        } else {
            VirtualScreen.space().toReal(args.getInt("x"), args.getInt("y"))
        }
        Outbound.risky(VirtualScreen.labelsAt(service, x, y))?.let { gate(service, it) }
        if (long) VirtualScreen.swipe(service, x, y, x, y, 700) else VirtualScreen.tap(service, x, y)
        return done(service)
    }

    private fun swipe(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        guardMoney(service)
        val space = VirtualScreen.space()
        val (x1, y1) = space.toReal(args.getInt("x1"), args.getInt("y1"))
        val (x2, y2) = space.toReal(args.getInt("x2"), args.getInt("y2"))
        VirtualScreen.swipe(service, x1, y1, x2, y2, args.optLong("ms", 350L))
        return done(service)
    }

    private fun type(service: GuardAccessibilityService, args: JSONObject): JSONObject {
        guardMoney(service)
        VirtualScreen.type(service, args.getString("text"))?.let { throw Fail("cannot_type", it) }
        return done(service)
    }
}
