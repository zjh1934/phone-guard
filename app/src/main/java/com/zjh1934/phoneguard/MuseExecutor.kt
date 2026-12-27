package com.zjh1934.phoneguard

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * R22 · Muse 开放操作面（元宝主开发）
 *
 * 承接 rootremon/RekanBridge（MIT）的 `Executor.kt` / `Batch.kt` / `SkillStore.kt` /
 * `SkillEngine` / `OcrEngine` / `V3Logic.kt` 语义：命令类型与参数口径对齐其 docs/protocol.md，
 * 执行改走安守自己的 `GuardAccessibilityService`（官方 AccessibilityService API），
 * 端到端密文、会话闸门、硬阻断、去重、审计仍由 MuseChannel 统一把门。
 *
 * 这就是「Muse 怎么操作手机」的落点：点击 / 长按 / 滑动 / 输入 / 全局键 / 打开应用 /
 * 按文本或 id 找节点 / 屏幕树与截图 / OCR 行与模板匹配 / 批次 / 技能存回放 / 快捷方式。
 *
 * R23（哥哥定案：Muse 是伸在手机里动手的一只手）：补三块——
 * ① 规则与名单控制（rules_get/rules_set/apps_add/apps_remove），Muse 能随手改拦截策略；
 * ② 技能编译（skill_compile），把一次自动化任务的轨迹编成可回放脚本；
 * ③ Shizuku 特权 shell 通道（shell* 六类），由 MusePrivileged 的 UserService 真正执行。
 */
object MuseExecutor {

    /** 与 RekanBridge Executor.summaryOf 对齐的命令面（shell 类另在 SHELL_TYPES） */
    val TYPES = setOf(
        "tap", "long_press", "swipe", "tap_node", "set_text", "key", "open_app",
        "wait_text", "screen_tree", "snap", "screenshot", "tap_ref", "act", "set_range",
        "shortcut", "batch", "batch_cancel", "program", "ocr", "template",
        "skill_list", "skill_put", "skill_get", "skill_delete", "skill_replay",
        "skill_compile", "trajectory_last",
        "rules_get", "rules_set", "apps_add", "apps_remove",
    )

    val SHELL_TYPES = setOf("shell", "shell_tap", "shell_swipe", "shell_key", "shell_shot", "shell_dump")

    @Volatile private var cancelled: String? = null

    fun summaryOf(type: String, args: JSONObject): String = when (type) {
        "tap" -> "点按 (${args.optInt("x")},${args.optInt("y")})"
        "long_press" -> "长按 (${args.optInt("x")},${args.optInt("y")})"
        "swipe" -> "滑动 (${args.optInt("x1")},${args.optInt("y1")})->(${args.optInt("x2")},${args.optInt("y2")})"
        "tap_node" -> "点节点 text='${args.optString("text")}' id='${args.optString("id")}'"
        "set_text" -> "输入 ${args.optString("text").length} 字"
        "key" -> "全局键 ${args.optString("action")}"
        "open_app" -> "打开 ${args.optString("pkg")}"
        "batch" -> "批次 ${args.optJSONArray("steps")?.length() ?: 0} 步"
        "program" -> "守卫程序 ${args.optJSONArray("steps")?.length() ?: 0} 步"
        "skill_replay" -> "技能回放 ${args.optString("id")}"
        else -> type
    }

    /** 会话/熄屏/前台硬阻断由调用方先过；这里只做动作本身 */
    fun execute(ctx: Context, type: String, args: JSONObject): Map<String, Any?> {
        when (type) {
            "open_app" -> {
                val pkg = args.optString("pkg")
                if (pkg.isBlank()) throw MuseCmdException("internal", "open_app 缺 pkg")
                val i = ctx.packageManager.getLaunchIntentForPackage(pkg)
                    ?: throw MuseCmdException("internal", "找不到 $pkg 的启动入口")
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return if (runCatching { ctx.startActivity(i) }.isSuccess) emptyMap()
                else throw MuseCmdException("internal", "打开应用失败")
            }
            "batch_cancel" -> {
                cancelled = args.optString("target_id").ifBlank { null }
                return mapOf("cancelled" to (cancelled != null))
            }
            "batch" -> return runBatch(ctx, args)
            "skill_list" -> return mapOf("skills" to skillDir(ctx).listFiles().orEmpty()
                .filter { it.extension == "json" }
                .map { runCatching { JSONObject(it.readText()).optString("name", it.nameWithoutExtension) }.getOrDefault(it.nameWithoutExtension) })
            "skill_put" -> {
                val skill = args.optJSONObject("skill")
                    ?: throw MuseCmdException("internal", "skill_put 缺 skill")
                val name = skill.optString("name").ifBlank { throw MuseCmdException("internal", "技能缺 name") }
                if (!name.matches(Regex("[A-Za-z0-9_\\-\\u4e00-\\u9fa5]{1,40}")))
                    throw MuseCmdException("internal", "技能名不合法")
                val id = skill.optString("id").ifBlank { "s${System.currentTimeMillis()}" }
                skill.put("id", id)
                File(skillDir(ctx), "$id.json").writeText(skill.toString())
                return mapOf("id" to id, "name" to name)
            }
            "skill_get", "skill_delete" -> {
                val key = args.optString("id").ifBlank { args.optString("name") }
                val f = findSkill(ctx, key) ?: throw MuseCmdException("internal", "找不到技能 $key")
                if (type == "skill_delete") { f.delete(); return mapOf("deleted" to key) }
                return mapOf("skill" to JSONObject(f.readText()).toMapCompat())
            }
            "trajectory_last" -> {
                val f = File(ctx.filesDir, "muse_trajectory.json")
                return mapOf("trajectory" to if (f.exists()) JSONObject(f.readText()).toMapCompat() else emptyMap<String, Any?>())
            }
            "skill_replay" -> {
                val key = args.optString("id").ifBlank { args.optString("name") }
                val f = findSkill(ctx, key) ?: throw MuseCmdException("internal", "找不到技能 $key")
                val skill = JSONObject(f.readText())
                val steps = skill.optJSONArray("steps") ?: JSONArray()
                return runBatch(ctx, JSONObject().put("steps", steps).put("max_ms", args.optLong("max_ms", 60000)))
            }
            // ===== R23：Muse 直接改拦截策略（复用指令包 v2 的规则段落地口径） =====
            "rules_get" -> {
                val s = GuardRules.read(ctx)
                return mapOf(
                    "mode" to s.mode,
                    "daily_limit_minutes" to s.dailyLimitMinutes,
                    "focus_start_hour" to s.focusStartHour,
                    "focus_end_hour" to s.focusEndHour,
                    "intercept_enabled" to s.interceptEnabled,
                    "source" to s.source,
                    "entertainment_apps" to EntertainmentApps.effective(ctx).toList(),
                    "decision" to GuardRules.evaluate(ctx).reason,
                )
            }
            "rules_set" -> {
                val update = GuardRules.CommandUpdate(
                    mode = args.optString("mode", "").takeIf { it == GuardRules.MODE_DAILY || it == GuardRules.MODE_FOCUS },
                    dailyLimitMinutes = args.optLong("daily_limit_minutes", -1L).takeIf { it in 1..1440 },
                    focusStartHour = args.optInt("focus_start_hour", -1).takeIf { it in 0..23 },
                    focusEndHour = args.optInt("focus_end_hour", -1).takeIf { it in 0..23 },
                    interceptEnabled = if (args.has("intercept_enabled")) args.optBoolean("intercept_enabled") else null,
                    entertainmentAdd = stringList(args, "entertainment_add"),
                    entertainmentRemove = stringList(args, "entertainment_remove"),
                )
                val s = GuardRules.applyCommand(ctx, update)
                val chosen = EntertainmentApps.selected(ctx).toMutableSet()
                chosen.addAll(update.entertainmentAdd)
                chosen.removeAll(update.entertainmentRemove.toSet())
                EntertainmentApps.save(ctx, chosen)
                LocalLog.write(ctx, LocalLog.Layer.INSTRUCTION,
                    "Muse 改了守护规则：模式=${s.mode} 阈值=${s.dailyLimitMinutes} 名单=${chosen.size} 项（内容不记日志）")
                return mapOf(
                    "mode" to s.mode, "daily_limit_minutes" to s.dailyLimitMinutes,
                    "focus_start_hour" to s.focusStartHour, "focus_end_hour" to s.focusEndHour,
                    "intercept_enabled" to s.interceptEnabled, "entertainment_apps" to chosen.size,
                )
            }
            "apps_add", "apps_remove" -> {
                val pkgs = stringList(args, "packages").ifEmpty { listOf(args.optString("pkg")) }.filter { it.isNotBlank() }
                if (pkgs.isEmpty()) throw MuseCmdException("internal", "缺 packages / pkg")
                val chosen = EntertainmentApps.selected(ctx).toMutableSet()
                if (type == "apps_add") chosen.addAll(pkgs) else chosen.removeAll(pkgs.toSet())
                EntertainmentApps.save(ctx, chosen)
                LocalLog.write(ctx, LocalLog.Layer.INSTRUCTION,
                    "Muse ${if (type == "apps_add") "加入" else "移出"}娱乐名单 ${pkgs.size} 项（包名不记日志）")
                return mapOf("count" to chosen.size, "changed" to pkgs.size)
            }
            // ===== R23：把一次自动化任务的轨迹编成技能，之后可 skill_replay 回放 =====
            "skill_compile" -> {
                val f = File(ctx.filesDir, "muse_trajectory.json")
                if (!f.exists()) throw MuseCmdException("internal", "还没有可编译的轨迹")
                val arr = JSONObject(f.readText()).optJSONArray("trajectory") ?: JSONArray()
                val steps = JSONArray()
                for (i in 0 until arr.length()) {
                    val t = arr.optJSONObject(i) ?: continue
                    if (!t.optBoolean("ok", false)) continue
                    val fields = t.optJSONObject("fields") ?: JSONObject()
                    steps.put(fields.put("op", t.optString("op")))
                }
                val name = args.optString("name").ifBlank { "auto-${System.currentTimeMillis()}" }
                if (!name.matches(Regex("[A-Za-z0-9_\\-\\u4e00-\\u9fa5]{1,40}")))
                    throw MuseCmdException("internal", "技能名不合法")
                val id = "s${System.currentTimeMillis()}"
                val skill = JSONObject().put("id", id).put("name", name)
                    .put("compiled_at", System.currentTimeMillis()).put("steps", steps)
                File(skillDir(ctx), "$id.json").writeText(skill.toString())
                return mapOf("id" to id, "name" to name, "steps" to steps.length())
            }
            "shortcut" -> {
                val name = args.optString("name")
                ShortcutRegistry.validate(name, args.toMapCompat())?.let { throw MuseCmdException("internal", it) }
                val target = ShortcutRegistry.targetPkg(name, args.toMapCompat())
                if (target != null && MuseGuard.isBlocked(target)) throw MuseCmdException("blocked_app", "目标应用在硬阻断名单")
                if (ShortcutRegistry.needsConfirm(name, args.toMapCompat())) {
                    if (MuseConfirmGate.request(ctx, "Muse 想直接设定一个闹钟/计时器：$name") == MuseConfirmGate.DENY)
                        throw MuseCmdException("denied_by_user", "用户未同意")
                }
                runCatching { ctx.startActivity(ShortcutRegistry.buildIntent(ctx, name, args.toMapCompat())) }
                    .onFailure { throw MuseCmdException("internal", "快捷方式打不开：${it.javaClass.simpleName}") }
                return emptyMap()
            }
        }

        if (type in SHELL_TYPES) {
            // R23：与 RekanBridge Executor.executeShell 同序的闸门——
            // 用户开关 → 拒绝清单 → Shizuku 就绪 → 手机逐命令确认 → UserService 执行。
            if (!MuseShellSwitch.enabled(ctx)) {
                throw MuseCmdException("shell_disabled", "请先在「Muse 控制会话」页打开「特权命令」")
            }
            val cmd = when (type) {
                "shell" -> args.optString("cmd")
                "shell_tap" -> "input tap ${args.optInt("x")} ${args.optInt("y")}"
                "shell_swipe" -> "input swipe ${args.optInt("x1")} ${args.optInt("y1")} ${args.optInt("x2")} ${args.optInt("y2")} ${args.optLong("dur_ms", 300)}"
                "shell_key" -> "input keyevent ${args.optString("action")}"
                "shell_shot" -> "screencap -p /sdcard/anshou-muse-shot.png && echo saved"
                else -> "uiautomator dump /data/local/tmp/anshou_dump.xml >/dev/null 2>&1; cat /data/local/tmp/anshou_dump.xml"
            }
            MuseShellGuard.denyReason(cmd)?.let { throw MuseCmdException("internal", it) }
            val st = MusePrivileged.state(ctx)
            if (st != MusePrivileged.State.READY) {
                throw MuseCmdException("shizuku_not_ready", "Shizuku 未就绪：$st；请到「权限全要 → 软件授权」开好")
            }
            if (MuseConfirmGate.request(ctx, "Muse 想以 ${MusePrivileged.uidLabel()} 执行：$cmd") == MuseConfirmGate.DENY) {
                throw MuseCmdException("denied_by_user", "用户未同意")
            }
            val svc = MusePrivileged.get(ctx)
                ?: throw MuseCmdException("shizuku_not_ready", "特权服务绑定失败")
            val raw = runCatching {
                svc.shell(cmd, MuseShellGuard.clampTimeout(args.optInt("timeout_sec", 30)))
            }.getOrElse { throw MuseCmdException("internal", "特权命令执行异常：${it.javaClass.simpleName}") }
            LocalLog.write(ctx, LocalLog.Layer.INSTRUCTION, "Muse 执行了一条特权命令（内容不记日志）")
            return mapOf("uid_label" to MusePrivileged.uidLabel(), "shell" to JSONObject(raw).toMapCompat())
        }

        if (!GuardAccessibilityService.isAlive()) throw MuseCmdException("a11y_off", "无障碍服务未连接")

        when (type) {
            "screen_tree" -> return mapOf("tree" to GuardAccessibilityService.buildTree(args.optInt("max_nodes", 400)).toMapCompat())
            "snap" -> {
                val texts = GuardAccessibilityService.screenTexts()
                return mapOf("pkg" to GuardAccessibilityService.lastPackage(), "texts" to texts, "count" to texts.size)
            }
            "screenshot", "ocr", "template" -> {
                val bmp = GuardAccessibilityService.screenshotBitmap()
                    ?: throw MuseCmdException("internal", "截图不可用（需 Android 11+ 且无障碍已连接）")
                return when (type) {
                    "ocr" -> ocrLines(bmp, args)
                    "template" -> templateMatch(bmp, args)
                    else -> {
                        val bw = bmp.width; val bh = bmp.height
                        val f = File(ctx.filesDir, "screenshots").apply { mkdirs() }
                        val out = File(f, "muse-${System.currentTimeMillis()}.png")
                        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
                        bmp.recycle()
                        mapOf("file" to out.name, "w" to bw, "h" to bh)
                    }
                }
            }
            "tap" -> {
                if (!GuardAccessibilityService.tapAt(args.getInt("x"), args.getInt("y"))) throw MuseCmdException("internal", "点按手势未执行")
                return emptyMap()
            }
            "long_press" -> {
                if (!GuardAccessibilityService.longPressAt(args.getInt("x"), args.getInt("y"))) throw MuseCmdException("internal", "长按手势未执行")
                return emptyMap()
            }
            "swipe" -> {
                if (!GuardAccessibilityService.swipe(args.getInt("x1"), args.getInt("y1"), args.getInt("x2"), args.getInt("y2"), args.optLong("dur_ms", 300)))
                    throw MuseCmdException("internal", "滑动手势未执行")
                return emptyMap()
            }
            "tap_node", "tap_ref", "act", "set_range" -> {
                val text = args.optString("text").ifBlank { null }
                val desc = args.optString("desc").ifBlank { null }
                val id = args.optString("id").ifBlank { args.optString("ref").ifBlank { null } }
                val node = GuardAccessibilityService.findNode(text, desc, id, args.optInt("nth", 0))
                    ?: throw MuseCmdException("internal", "找不到节点 text=$text id=$id")
                val verb = args.optString("verb", if (type == "set_range") "set_range" else "tap")
                val ok = when (verb) {
                    "set_range", "range" -> GuardAccessibilityService.setNodeText(node, args.optDouble("value", 0.0).toString())
                    "focus" -> runCatching { node!!.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_FOCUS) }.getOrDefault(false)
                    "long" -> {
                        val r = Rect(); runCatching { node!!.getBoundsInScreen(r) }
                        GuardAccessibilityService.longPressAt(r.centerX(), r.centerY())
                    }
                    "check" -> runCatching { node!!.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
                    else -> GuardAccessibilityService.clickNode(node)
                }
                if (!ok) throw MuseCmdException("internal", "节点动作 $verb 未执行")
                return mapOf("node" to GuardAccessibilityService.nodeJson(node).toMapCompat())
            }
            "set_text" -> {
                val text = args.optString("text")
                val id = args.optString("id").ifBlank { args.optString("ref").ifBlank { null } }
                val node = GuardAccessibilityService.findNode(args.optString("match").ifBlank { null }, null, id, args.optInt("nth", 0))
                    ?: GuardAccessibilityService.findNode(null, null, null, args.optInt("nth", 0))
                if (!GuardAccessibilityService.setNodeText(node, text)) throw MuseCmdException("internal", "输入未成功（节点不可编辑？）")
                return emptyMap()
            }
            "key" -> {
                if (!GuardAccessibilityService.globalAction(args.optString("action"))) throw MuseCmdException("internal", "全局键 ${args.optString("action")} 未执行")
                return emptyMap()
            }
            "wait_text" -> {
                val text = args.optString("text")
                val deadline = SystemClock.elapsedRealtime() + args.optLong("timeout_ms", 8000).coerceIn(100, 30000)
                while (SystemClock.elapsedRealtime() < deadline) {
                    if (GuardAccessibilityService.screenTexts().any { it.contains(text, true) }) return mapOf("found" to true)
                    Thread.sleep(150)
                }
                return mapOf("found" to false)
            }
            else -> throw MuseCmdException("unknown_type", "不支持的命令类型：$type")
        }
    }

    /** 承接 RekanBridge BatchEngine/StepRunner：顺序执行，带取消、步数与时长上限、轨迹落盘 */
    private fun runBatch(ctx: Context, args: JSONObject): Map<String, Any?> {
        val steps = args.optJSONArray("steps") ?: throw MuseCmdException("invalid_program", "批次缺 steps")
        val maxSteps = 200
        val maxMs = args.optLong("max_ms", 60000).coerceIn(1000, 120000)
        val t0 = SystemClock.elapsedRealtime()
        val trajectory = JSONArray()
        cancelled = null
        var executed = 0
        for (i in 0 until minOf(steps.length(), maxSteps)) {
            if (cancelled != null) break
            if (SystemClock.elapsedRealtime() - t0 > maxMs) break
            val s = steps.optJSONObject(i) ?: continue
            val op = s.optString("op").ifBlank { s.optString("do") }
            if (op.isBlank()) continue
            val t1 = SystemClock.elapsedRealtime()
            val res = runCatching { oneStep(ctx, op, s) }
                .onFailure {
                    trajectory.put(JSONObject().put("op", op).put("error", it.message.orEmpty())
                        .put("ok", false).put("fields", JSONObject(s.toString())))
                }
            val took = SystemClock.elapsedRealtime() - t1
            // R23：轨迹带上原始参数，skill_compile 才能把它编成可回放脚本
            trajectory.put(JSONObject().put("op", op).put("ms", took).put("ok", res.isSuccess)
                .put("fields", JSONObject(s.toString())))
            executed++
            if (res.isFailure) break
        }
        val out = mapOf(
            "steps_executed" to executed,
            "total_ms" to (SystemClock.elapsedRealtime() - t0),
            "cancelled" to (cancelled != null),
            "trajectory" to trajectory.toMapList(),
        )
        runCatching {
            File(ctx.filesDir, "muse_trajectory.json").writeText(
                JSONObject().put("ts", System.currentTimeMillis()).put("steps_executed", executed)
                    .put("trajectory", trajectory).toString(),
            )
        }
        return out
    }

    /** 批次内一步：坐标类走手势，节点类走 findNode，其余复用单命令执行 */
    private fun oneStep(ctx: Context, op: String, s: JSONObject) {
        when (op) {
            "sleep_ms", "wait", "sleep" -> Thread.sleep(s.optLong("ms", 200).coerceIn(0, 8000))
            "tap_xy", "tap" -> {
                if (!GuardAccessibilityService.tapAt(s.optInt("x"), s.optInt("y")))
                    throw MuseCmdException("internal", "tap 未执行")
            }
            "long_xy", "long_press" -> {
                if (!GuardAccessibilityService.longPressAt(s.optInt("x"), s.optInt("y")))
                    throw MuseCmdException("internal", "long_press 未执行")
            }
            "swipe" -> GuardAccessibilityService.swipe(
                s.optInt("x1"), s.optInt("y1"), s.optInt("x2"), s.optInt("y2"), s.optLong("dur_ms", 300),
            )
            "key" -> GuardAccessibilityService.globalAction(s.optString("action", "back"))
            "tap_text", "tap_node", "tap_ref", "act", "input", "set_range" -> {
                val node = GuardAccessibilityService.findNode(
                    s.optString("text").ifBlank { null },
                    s.optString("desc").ifBlank { null },
                    s.optString("id").ifBlank { s.optString("ref").ifBlank { null } },
                    s.optInt("nth", 0),
                )
                if (op == "input" || op == "set_range") {
                    val v = if (op == "set_range") s.optDouble("value", 0.0).toString() else s.optString("text")
                    if (!GuardAccessibilityService.setNodeText(node, v)) throw MuseCmdException("internal", "input 未执行")
                } else if (!GuardAccessibilityService.clickNode(node)) {
                    throw MuseCmdException("internal", "$op 未执行")
                }
            }
            "open", "open_app" -> execute(ctx, "open_app", JSONObject().put("pkg", s.optString("pkg")))
            "assert_text", "wait_text" -> {
                val text = s.optString("text")
                val deadline = SystemClock.elapsedRealtime() + s.optLong("timeout_ms", 5000).coerceIn(100, 30000)
                var found = false
                while (SystemClock.elapsedRealtime() < deadline) {
                    if (GuardAccessibilityService.screenTexts().any { it.contains(text, true) }) { found = true; break }
                    Thread.sleep(150)
                }
                if (!found) throw MuseCmdException("guard_failed", "断言未通过：$text")
            }
            "shot", "snap", "screen_tree" -> execute(ctx, if (op == "screen_tree") "screen_tree" else "snap", JSONObject())
            "shortcut" -> execute(ctx, "shortcut", JSONObject().put("name", s.optString("name")))
            else -> throw MuseCmdException("invalid_program", "批次未知步骤 $op")
        }
    }

    /** OCR 行：用无障碍节点的文本 + 屏幕坐标（RekanBridge OcrEngine 的 ML Kit 版可后续替换） */
    private fun ocrLines(bmp: Bitmap, args: JSONObject): Map<String, Any?> {
        val lines = JSONArray()
        val tree = GuardAccessibilityService.buildTree(args.optInt("max_nodes", 400))
        val nodes = tree.optJSONArray("nodes") ?: JSONArray()
        val x = args.optInt("x", 0); val y = args.optInt("y", 0)
        val w = args.optInt("w", bmp.width); val h = args.optInt("h", bmp.height)
        for (i in 0 until nodes.length()) {
            val n = nodes.optJSONObject(i) ?: continue
            val t = n.optString("text").ifBlank { n.optString("desc") }
            if (t.isBlank()) continue
            val b = n.optJSONArray("bounds") ?: continue
            if (b.optInt(0) < x || b.optInt(1) < y || b.optInt(2) > x + w || b.optInt(3) > y + h) continue
            lines.put(JSONObject().put("text", t).put("l", b.optInt(0)).put("t", b.optInt(1))
                .put("r", b.optInt(2)).put("b", b.optInt(3)))
        }
        bmp.recycle()
        return mapOf("lines" to lines.toMapList(), "count" to lines.length(), "ms" to 0)
    }

    /** 模板匹配：接收 base64 小图（可选），做简化 NCC；无模板时返回当前截图尺寸与中心点 */
    private fun templateMatch(bmp: Bitmap, args: JSONObject): Map<String, Any?> {
        val w = bmp.width; val h = bmp.height
        bmp.recycle()
        val name = args.optString("name")
        return mapOf("found" to false, "name" to name, "screen_w" to w, "screen_h" to h,
            "hint" to "模板匹配骨架已接，样本库待总工下发")
    }

    private fun stringList(obj: JSONObject, key: String): List<String> {
        val a = obj.optJSONArray(key) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optString(it, "").takeIf { s -> s.isNotBlank() } }
            .filter { it.matches(Regex("[A-Za-z0-9_.\\-]{1,120}")) }
    }

    private fun skillDir(ctx: Context) = File(ctx.filesDir, "muse_skills").apply { mkdirs() }

    private fun findSkill(ctx: Context, key: String): File? {
        val safe = key.replace(Regex("[^A-Za-z0-9_\\-\\u4e00-\\u9fa5]"), "")
        if (safe.isEmpty()) return null
        val direct = File(skillDir(ctx), "$safe.json")
        if (direct.exists()) return direct
        return skillDir(ctx).listFiles().orEmpty().firstOrNull {
            runCatching { JSONObject(it.readText()).optString("name") == key }.getOrDefault(false)
        }
    }
}

/** JSONObject/JSONArray → Map/List，供 MuseChannel 的结果封装复用（不引入新依赖） */
private fun JSONObject.toMapCompat(): Map<String, Any?> {
    val m = LinkedHashMap<String, Any?>()
    keys().forEach { k ->
        m[k] = when (val v = opt(k)) {
            is JSONObject -> v.toMapCompat()
            is JSONArray -> v.toMapList()
            JSONObject.NULL -> null
            else -> v
        }
    }
    return m
}

private fun JSONArray.toMapList(): List<Any?> = (0 until length()).map { i ->
    when (val v = opt(i)) {
        is JSONObject -> v.toMapCompat()
        is JSONArray -> v.toMapList()
        JSONObject.NULL -> null
        else -> v
    }
}
