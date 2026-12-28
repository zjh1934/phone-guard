package com.zjh1934.phoneguard

import android.content.Context
import android.os.PowerManager
import android.app.KeyguardManager
import android.os.SystemClock
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * R21：Muse 控制面（元宝主开发）。
 *
 * 借鉴 rootremon/RekanBridge（MIT）的链路骨架与执行面：
 * - 中继就是同一个 Cloudflare Worker；命令/结果是 AES-256-GCM 端到端密文，Worker 只看 `{iv, ct}`；
 * - 只有用户在手机上打开「控制会话」时才轮询；熄屏 / 锁屏 / 30 分钟空闲 / 点停止立即结束；
 * - R22 起命令面**开放**：点击/长按/滑动/输入/全局键/打开应用/屏幕树/截图/OCR/批次/技能回放
 *   由 `MuseExecutor` 执行（承接 RekanBridge 的 Executor / Batch / SkillStore 语义）；
 *   `program` 仍保留带守卫的编排作为可选用法，不再限制只能用封闭原语；
 * - cmd_id at-most-once（CommandDedup），瞬态拒绝不缓存，执行过的重投只回存结果不再动手机；
 * - 硬阻断（金融/设置/安守/Muse/锁屏）、敏感动作手机上确认、shell 拒绝清单、轨迹与错误码全部可审计；
 * - 全程沿用既有 ChannelConfig 的地址收口；未就绪不降级为明文或免验签通过。
 */

object MusePairing {
    private const val PREF = "muse_pairing"
    private const val KEY_ID = "device_id"
    private const val KEY_TOKEN = "token"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** device_id 16 位 hex + token 32 字节随机；只存设备私有 SharedPreferences */
    fun getOrCreate(ctx: Context): Pair<String, ByteArray> {
        val p = prefs(ctx)
        val id = p.getString(KEY_ID, "")?.takeIf { it.isNotBlank() }
        val tokenText = p.getString(KEY_TOKEN, "")?.takeIf { it.isNotBlank() }
        if (id != null && tokenText != null) return id to MuseCrypto.b64d(tokenText)
        val newId = MuseCrypto.randomHex(16)
        val token = ByteArray(32)
        java.security.SecureRandom().nextBytes(token)
        p.edit().putString(KEY_ID, newId).putString(KEY_TOKEN, MuseCrypto.b64(token)).apply()
        LocalLog.write(ctx, LocalLog.Layer.GUARD, "Muse 配对码已生成（值不记日志、不回显）")
        return newId to token
    }

    /** 配对码只在「我的 → Muse 控制会话」页显示，泄露后可一键重生 */
    fun code(ctx: Context): String {
        val (id, token) = getOrCreate(ctx)
        return "AM1.$id.${MuseCrypto.b64urlNoPad(token)}"
    }

    fun regenerate(ctx: Context): String {
        prefs(ctx).edit().remove(KEY_ID).remove(KEY_TOKEN).apply()
        MuseSession.stop("pairing_regenerated")
        return code(ctx)
    }

    fun encKey(ctx: Context): ByteArray {
        val (id, token) = getOrCreate(ctx)
        return MuseCrypto.encKey(token, id)
    }

    fun verifier(ctx: Context): ByteArray {
        val (id, token) = getOrCreate(ctx)
        return MuseCrypto.verifier(token, id)
    }
}

object MuseChannel {

    const val SCHEMA_MUSE = "anshou.muse.v1"
    private const val HEADER_AUTH = "X-Anshou-Muse-Auth"
    private const val HEADER_TS = "X-Anshou-Muse-Ts"
    private const val POLL_INTERVAL_MS = 4_000L
    /** R26：无命令时的退避上限，覆盖线上 KV 约 30s 传播又不恒定高频唤醒 */
    private const val POLL_MAX_INTERVAL_MS = 30_000L
    private const val TIMEOUT_MS = 10_000

    @Volatile private var running = false
    private var loopThread: Thread? = null

    private fun base(ctx: Context): String = ChannelConfig.url(ctx).trimEnd('/')

    /**
     * R24：Muse 通道的就绪判定**独立于** ChannelConfig.configured()。
     * Muse 鉴权靠配对码派生的 verifier（HMAC），根本不需要 UPLOAD_SIGN_KEY；
     * 之前所有 Muse 网络动作都误用 configured()，而 CI 未注入该密钥 → register/poll/result
     * 全部被静默跳过，「注册到中继」点了没反应、会话开着也收不到命令——链路断在这。
     */
    fun ready(ctx: Context): Boolean = base(ctx).startsWith("https://")

    /** 供页面显示的人话诊断：地址、鉴权方式、会话/轮询状态 */
    fun diagnose(ctx: Context): String {
        val (id, _) = MusePairing.getOrCreate(ctx)
        val (on, locked) = try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            (pm?.isInteractive ?: true) to (km?.isKeyguardLocked ?: false)
        } catch (e: Exception) { true to false }
        return buildString {
            append("中继：").append(if (ready(ctx)) "https 已就绪" else "地址非 https，未就绪").append('\n')
            append("鉴权：配对码派生 verifier（不需要通道签名密钥）\n")
            append("设备：").append(id).append('\n')
            append("会话：").append(if (MuseSession.active) "进行中" else "未开启")
            append(" · 轮询：").append(if (running) "运行中" else "已停").append('\n')
            append("屏幕：").append(if (on && !locked) "亮屏未锁" else "熄屏/锁屏（不执行）").append('\n')
            append("无障碍：").append(if (GuardAccessibilityService.isAlive()) "已连接" else "未连接").append('\n')
            append("特权通道：").append(MusePrivileged.state(ctx).name)
            append(" · 开关：").append(if (MuseShellSwitch.enabled(ctx)) "开" else "关")
        }
    }

    private fun authHeaders(ctx: Context, deviceId: String): Map<String, String> {
        val ts = (System.currentTimeMillis() / 1000L).toString()
        val v = MusePairing.verifier(ctx)
        return mapOf(
            HEADER_AUTH to MuseCrypto.authHex(v, "$deviceId.$ts"),
            HEADER_TS to ts,
            "X-Anshou-Schema" to SCHEMA_MUSE,
        )
    }

    /** 一轮 HTTP；返回 (响应码, 响应体)。网络异常向上抛，由调用方 runCatching 兜住 */
    private fun http(method: String, url: String, headers: Map<String, String>, body: String?): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = TIMEOUT_MS
        conn.readTimeout = TIMEOUT_MS
        conn.instanceFollowRedirects = false
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val text = runCatching { conn.inputStream.bufferedReader().use { it.readText() } }
            .getOrElse { conn.errorStream?.bufferedReader()?.use { r -> r.readText() }.orEmpty() }
        conn.disconnect()
        return code to text
    }

    /** R24：真实探测中继是否通、muse 系列端点是否已部署，给页面一个看得见的结论 */
    fun probe(ctx: Context): String {
        if (!ready(ctx)) return "中继地址非 https，无法探测"
        val (id, _) = MusePairing.getOrCreate(ctx)
        val url = base(ctx) + "/muse/status?device_id=" + URLEncoder.encode(id, "UTF-8")
        return runCatching {
            val (code, text) = http("GET", url, authHeaders(ctx, id), null)
            when (code) {
                in 200..299 -> "中继可达（HTTP $code），/muse/status 已部署：$text"
                404 -> "中继可达但 /muse/* 未部署（HTTP 404）——需在服务端部署 server/worker/src/index.js"
                403 -> "中继拒绝（HTTP 403）：$text"
                else -> "中继返回 HTTP $code：$text"
            }
        }.getOrElse { "中继不可达：${it.javaClass.simpleName} ${it.message.orEmpty()}" }
    }

    /** 手机把 verifier 注册给中继；token 本身不出设备，verifier 不能解密任何密文 */
    fun register(ctx: Context): String {
        if (!ready(ctx)) return "Muse 中继地址非 https，跳过注册（不降级为明文）"
        val (id, _) = MusePairing.getOrCreate(ctx)
        val body = JSONObject()
            .put("device_id", id)
            .put("verifier_b64", MuseCrypto.b64(MusePairing.verifier(ctx)))
            .toString()
        return runCatching {
            val (code, text) = http("POST", base(ctx) + "/muse/register", authHeaders(ctx, id), body)
            val msg = "Muse 注册：响应码 $code"
            LocalLog.write(ctx, LocalLog.Layer.GUARD, msg)
            if (code in 200..299) "已注册到中继" else "$msg · $text"
        }.getOrElse { "Muse 注册失败：${it.javaClass.simpleName}（已记守护日志）" }
    }

    /** 单轮拉取：最多处理一条命令；没有命令返回 false */
    fun pollOnce(ctx: Context): Boolean {
        if (!ready(ctx) || !MuseSession.active) return false
        val (id, _) = MusePairing.getOrCreate(ctx)
        val url = base(ctx) + "/muse/poll?device_id=" + URLEncoder.encode(id, "UTF-8")
        val (code, text) = http("GET", url, authHeaders(ctx, id), null)
        if (code !in 200..299) return false
        val cmd = runCatching { JSONObject(text).optJSONObject("cmd") }.getOrNull() ?: return false
        val cmdId = cmd.optString("cmd_id")
        val iv = cmd.optString("iv")
        val ct = cmd.optString("ct")
        if (cmdId.isBlank() || iv.isBlank() || ct.isBlank()) return false
        MuseSession.touch()
        handleCommand(ctx, cmdId, iv, ct)
        return true
    }

    /**
     * R26 省电修复（"后台发烫"）：旧版无条件 4 秒一次 HTTPS，且熄屏后线程不退，
     * 会话开着就是恒定高频唤醒。线上 KV 传播实测 28–32s，4s 也快不了一个数量级。
     * 现在：① 取到命令立刻回到 4s 快节奏（便于连续批次）；无命令按 4→8→15→30s 退避；
     * ② 熄屏/锁屏立即结束会话并退出线程（与"熄屏即停"口径一致，不再靠命令层拒绝）；
     * ③ A11yKeeper 自愈最多 60s 一次，不再每轮都跑。
     */
    private fun screenUsable(ctx: Context): Boolean = try {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        (pm?.isInteractive ?: true) && (km?.isKeyguardLocked != true)
    } catch (e: Exception) { true }

    fun startLoop(ctx: Context) {
        if (running) return
        val app = ctx.applicationContext
        running = true
        loopThread = Thread {
            var interval = POLL_INTERVAL_MS
            var lastA11yTick = 0L
            var stopReason = "会话结束"
            while (running && MuseSession.active) {
                if (!screenUsable(app)) { stopReason = "熄屏或锁屏"; break }
                val now = SystemClock.elapsedRealtime()
                if (now - lastA11yTick >= 60_000L) {
                    A11yKeeper.tick(app, GuardAccessibilityService.isAlive(), true)
                    lastA11yTick = now
                }
                val got = runCatching { pollOnce(app) }.onFailure {
                    LocalLog.write(app, LocalLog.Layer.GUARD, "Muse 拉取异常已拦截：${it.javaClass.simpleName}")
                }.getOrDefault(false)
                interval = if (got) POLL_INTERVAL_MS else minOf(interval * 2, POLL_MAX_INTERVAL_MS)
                SystemClock.sleep(interval)
            }
            running = false
            if (stopReason != "会话结束") MuseSession.stop("screen_off")
            LocalLog.write(app, LocalLog.Layer.GUARD, "Muse 控制轮询已停止（$stopReason）· 末轮间隔 ${interval}ms")
        }.apply { isDaemon = true; name = "anshou-muse-poll" }
        loopThread?.start()
    }

    fun stopLoop() {
        running = false
        MuseSession.stop("user_stop")
        loopThread?.interrupt()
        loopThread = null
    }

    private fun handleCommand(ctx: Context, cmdId: String, ivText: String, ctText: String) {
        val key = MusePairing.encKey(ctx)
        val dedup = CommandDedup(File(ctx.filesDir, "muse_dedup.tsv"))
        val plain = try {
            String(MuseCrypto.decrypt(key, MuseCrypto.b64d(ivText), MuseCrypto.b64d(ctText)), Charsets.UTF_8)
        } catch (e: Exception) {
            postResult(ctx, cmdId, errorJson(cmdId, "internal", "密文无法解开（IV/CT 或令牌不匹配）"))
            return
        }
        val cmd = runCatching { JSONObject(plain) }.getOrElse {
            postResult(ctx, cmdId, errorJson(cmdId, "internal", "命令明文不是合法 JSON"))
            return
        }
        val type = cmd.optString("type")
        when (val lookup = dedup.lookup(cmdId)) {
            is CommandDedup.Lookup.Hit -> {
                postResult(ctx, cmdId, lookup.resultJson) // 重投只回存结果，绝不再执行
                return
            }
            is CommandDedup.Lookup.InProgress -> {
                postResult(ctx, cmdId, errorJson(cmdId, "internal", "该命令可能已执行，拒绝重复执行"))
                return
            }
            is CommandDedup.Lookup.Miss -> Unit
        }
        if (DedupPolicy.participates(type)) dedup.markInProgress(cmdId)
        val result = try {
            val ok = execute(ctx, type, cmd)
            okJson(cmdId, ok)
        } catch (e: MuseCmdException) {
            errorJson(cmdId, e.code, e.message.orEmpty())
        } catch (e: GuardedFailure) {
            JSONObject().put("id", cmdId).put("ok", false)
                .put("error", JSONObject().put("code", e.code).put("msg", e.message.orEmpty())
                    .put("failed_at", e.failedAt).put("fp", e.fp).put("steps_executed", e.stepsExecuted))
                .toString()
        } catch (e: ProgramParseException) {
            errorJson(cmdId, "invalid_program", "第 ${e.stepIndex} 步：${e.message.orEmpty()}")
        } catch (e: Exception) {
            errorJson(cmdId, "internal", "${e.javaClass.simpleName}（已记守护日志）")
        }
        val errorCode = runCatching { JSONObject(result).optJSONObject("error")?.optString("code") }.getOrNull()
        if (DedupPolicy.isCacheable(type, errorCode == null, errorCode)) dedup.storeResult(cmdId, result)
        else dedup.remove(cmdId)
        LocalLog.write(
            ctx, LocalLog.Layer.INSTRUCTION,
            "Muse 命令 $type · cmd_id=$cmdId · ${if (errorCode == null) "已执行" else "拒绝 $errorCode"}（内容不记日志）",
        )
        postResult(ctx, cmdId, result)
    }

    private fun postResult(ctx: Context, cmdId: String, resultJson: String) {
        if (!ready(ctx)) return
        val (id, _) = MusePairing.getOrCreate(ctx)
        val (iv, ct) = MuseCrypto.encrypt(MusePairing.encKey(ctx), resultJson.toByteArray(Charsets.UTF_8))
        val body = JSONObject()
            .put("device_id", id)
            .put("cmd_id", cmdId)
            .put("iv", MuseCrypto.b64(iv))
            .put("ct", MuseCrypto.b64(ct))
            .toString()
        runCatching { http("POST", base(ctx) + "/muse/result", authHeaders(ctx, id), body) }
            .onFailure {
                LocalLog.write(ctx, LocalLog.Layer.GUARD, "Muse 结果回传失败：${it.javaClass.simpleName}")
            }
    }

    private fun okJson(cmdId: String, data: Map<String, Any?>): String = JSONObject()
        .put("id", cmdId).put("ok", true).put("data", toJson(data)).toString()

    private fun errorJson(cmdId: String, code: String, msg: String): String = JSONObject()
        .put("id", cmdId).put("ok", false)
        .put("error", JSONObject().put("code", code).put("msg", msg)).toString()

    private fun toJson(value: Any?): Any? = when (value) {
        is Map<*, *> -> {
            val o = JSONObject()
            value.forEach { (k, v) -> if (k is String) o.put(k, toJson(v) ?: JSONObject.NULL) }
            o
        }
        is List<*> -> {
            val a = JSONArray()
            value.forEach { a.put(toJson(it) ?: JSONObject.NULL) }
            a
        }
        else -> value
    }

    private fun deviceState(ctx: Context): Pair<Boolean, Boolean> {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val screenOn = pm?.isInteractive ?: true
        val locked = km?.isKeyguardLocked ?: false
        return screenOn to locked
    }

    /** R22：status 只读、program 走守卫编排，其余全部交给 MuseExecutor 的开放操作面 */
    private fun execute(ctx: Context, type: String, cmd: JSONObject): Map<String, Any?> {
        when (type) {
            "status" -> {
                val (screenOn, locked) = deviceState(ctx)
                return mapOf(
                    "session_active" to MuseSession.active,
                    "screen_on" to screenOn,
                    "keyguard_locked" to locked,
                    "a11y_alive" to GuardAccessibilityService.isAlive(),
                    "foreground_pkg" to GuardAccessibilityService.lastPackage(),
                    "ts" to System.currentTimeMillis(),
                )
            }
            "program" -> {
                val (screenOn, locked) = deviceState(ctx)
                MuseSession.requireActive(screenOn, locked)
                val state = screenState()
                if (MuseGuard.isBlocked(state.pkg)) {
                    throw MuseCmdException("blocked_app", "当前前台应用在硬阻断名单：${state.pkg}")
                }
                val arr = cmd.optJSONArray("steps")
                    ?: throw ProgramParseException(-1, "程序缺 steps 数组")
                val steps = (0 until arr.length()).map { i ->
                    (arr.opt(i) as? JSONObject)?.toMap()
                        ?: throw ProgramParseException(i, "第 $i 步不是对象")
                }
                val parsed = L3Program.parse(
                    steps,
                    cmd.optLong("max_ms").takeIf { it > 0 },
                    cmd.optString("shot_on_fail").takeIf { it.isNotBlank() },
                    if (cmd.has("record")) cmd.optBoolean("record") else null,
                )
                val outcome = L3Program.run(parsed.steps, programHooks(ctx), parsed.maxMs)
                return mapOf(
                    "fp_start" to outcome.fpStart,
                    "fp_end" to outcome.fpEnd,
                    "step_ms" to outcome.stepMs,
                    "steps_executed" to outcome.stepsExecuted,
                    "trajectory" to outcome.trajectory.map { it.toMap() },
                )
            }
            else -> {
                // 与 RekanBridge Executor 同序：熄屏/锁屏 → 会话 → 前台硬阻断 → 动作
                val (screenOn, locked) = deviceState(ctx)
                if (!screenOn || locked) throw MuseCmdException("screen_off", "屏幕熄灭或已锁屏")
                MuseSession.requireActive(screenOn, locked)
                val state = screenState()
                if (MuseGuard.isBlocked(state.pkg)) {
                    throw MuseCmdException("blocked_app", "当前前台应用在硬阻断名单：${state.pkg}")
                }
                return MuseExecutor.execute(ctx, type, cmd.optJSONObject("args") ?: JSONObject())
            }
        }
    }

    private fun sha(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** 屏幕指纹用「包名 + 排序后的文本集合」；sids 供 fuzzy 守卫做 Jaccard 相似度 */
    fun screenState(): MuseScreenState {
        val pkg = GuardAccessibilityService.lastPackage()
        val texts = GuardAccessibilityService.screenTexts()
        val fp = sha("$pkg|" + texts.sorted().joinToString("|")).take(16)
        return MuseScreenState(pkg, texts, fp, texts.map { sha(it).take(8) })
    }

    private fun programHooks(ctx: Context): L3Program.Hooks = object : L3Program.Hooks {
        override fun screen(): MuseScreenState = screenState()
        override fun waitReady(step: StepSpec) {
            val (on, locked) = deviceState(ctx)
            MuseSession.requireActive(on, locked)
            val pkg = screen().pkg
            if (MuseGuard.isBlocked(pkg)) throw MuseCmdException("blocked_app", "前台应用不可操作：$pkg")
            MuseSession.touch()
        }
        override fun act(step: StepSpec) = actStep(ctx, step)
        override fun settle() { runCatching { Thread.sleep(150) } }
        override fun nowMs(): Long = SystemClock.elapsedRealtime()
    }

    /** 单个原语的实际动作。写类动作一律先过敏感确认；不在白名单里的原语在 parse 阶段就已被拒 */
    private fun actStep(ctx: Context, step: StepSpec) {
        when (step.op) {
            "assert_pkg", "assert_text", "absent_text" -> {
                val s = screenState()
                val text = step.str("text").orEmpty()
                val pass = when (step.op) {
                    "assert_pkg" -> s.pkg.equals(step.str("pkg").orEmpty(), ignoreCase = true)
                    "assert_text" -> s.texts.any { it.contains(text, ignoreCase = true) }
                    else -> s.texts.none { it.contains(text, ignoreCase = true) }
                }
                if (!pass) throw GuardedFailure("guard_failed", "断言未通过：${step.op}", step.index, fp = s.fp)
            }
            "wait" -> Thread.sleep(step.long("ms") ?: 0L)
            "show_message" -> {
                val text = step.str("text").orEmpty()
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date())
                LinlinWords.applyDownlink(ctx, "muse-${System.currentTimeMillis()}", text, stamp, "muse")
                LocalLog.write(ctx, LocalLog.Layer.INSTRUCTION, "Muse 留了一句话（内容不记日志）")
            }
            "set_brightness" -> {
                val v = step.double("value") ?: 0.5
                val ok = runCatching {
                    Settings.System.putInt(
                        ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (v * 255).toInt().coerceIn(0, 255),
                    )
                    true
                }.getOrDefault(false)
                if (!ok) throw MuseCmdException("internal", "改亮度需要「修改系统设置」权限")
            }
            "shortcut" -> {
                val name = step.str("name").orEmpty()
                val args = step.fields
                ShortcutRegistry.validate(name, args)?.let { throw MuseCmdException("internal", it) }
                val target = ShortcutRegistry.targetPkg(name, args)
                if (target != null && MuseGuard.isBlocked(target)) {
                    throw MuseCmdException("blocked_app", "目标应用在硬阻断名单")
                }
                if (ShortcutRegistry.needsConfirm(name, args)) {
                    val choice = MuseConfirmGate.request(ctx, "Muse 想直接设定一个闹钟/计时器：$name")
                    if (choice == MuseConfirmGate.DENY) throw MuseCmdException("denied_by_user", "用户未同意")
                }
                runCatching { ctx.startActivity(ShortcutRegistry.buildIntent(ctx, name, args)) }
                    .onFailure { throw MuseCmdException("internal", "快捷方式打不开：${it.javaClass.simpleName}") }
            }
            "key_back" -> {
                if (!GuardAccessibilityService.globalBack()) {
                    throw MuseCmdException("a11y_off", "无障碍服务未连接，无法执行返回")
                }
            }
            "snap" -> {
                val s = screenState()
                LocalLog.write(ctx, LocalLog.Layer.GUARD, "Muse 读了一次屏幕结构：fp=${s.fp} · ${s.texts.size} 条文本（内容不记日志）")
            }
            else -> throw MuseCmdException("invalid_program", "未知原语 ${step.op}")
        }
    }
}

/** JSONObject → Map，供 L3Program.parse 消费（不引入新的 JSON 依赖） */
private fun JSONObject.toMap(): Map<String, Any?> {
    val m = LinkedHashMap<String, Any?>()
    val it = keys()
    while (it.hasNext()) {
        val k = it.next()
        val v = opt(k)
        m[k] = when (v) {
            is JSONObject -> v.toMap()
            is JSONArray -> (0 until v.length()).map { i -> v.opt(i).let { x -> if (x is JSONObject) x.toMap() else x } }
            JSONObject.NULL -> null
            else -> v
        }
    }
    return m
}
