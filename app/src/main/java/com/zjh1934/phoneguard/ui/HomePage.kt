package com.zjh1934.phoneguard.ui

import android.Manifest
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.CountDownTimer
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.MainActivity
import com.zjh1934.phoneguard.core.RuleEngine
import com.zjh1934.phoneguard.core.Schedule
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.Apps
import com.zjh1934.phoneguard.guard.E2E
import com.zjh1934.phoneguard.guard.Guard
import com.zjh1934.phoneguard.remote.Reports
import com.zjh1934.phoneguard.remote.VirtualScreen
import com.zjh1934.phoneguard.sys.Setup
import com.zjh1934.phoneguard.sys.Shell
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 首页：现在拦不拦、AI 在干什么、手头的券、今天用了多少。常看常点的都在这一页。 */
internal fun MainActivity.homePage(): View {
    val k = kit
    val facts = Guard.facts(this)
    val rules = Store.rules
    val window = RuleEngine.window(facts, rules)
    val running = GuardAccessibilityService.instance != null
    val col = k.column().apply { setPadding(k.dp(20), k.dp(10), k.dp(20), k.dp(28)) }

    val head = k.row()
    head.addView(k.text("安守", 26f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
    head.addView(
        if (running) k.chip("守护开着", k.p.safe, k.p.safeSoft) else k.chip("守护没开", k.p.block, k.p.accentSoft),
    )
    col.addView(head)

    val dial = DialView(k)
    dial.now = facts.minute
    dial.arcs = RuleEngine.todayArcs(facts.day, rules)
    if (rules.focusUntil > facts.now) {
        val left = ((rules.focusUntil - facts.now) / 60_000L).toInt()
        dial.focus = facts.minute to (facts.minute + left) % 1440
    }
    when {
        !running -> {
            dial.word = "未开启"
            dial.line = "开通后才拦得住"
            dial.wordColor = k.p.block
        }
        facts.pauseUntil > facts.now -> {
            dial.word = "紧急解除"
            dial.line = "到 ${Guard.clock(facts.pauseUntil)}"
            dial.wordColor = k.p.safe
        }
        window != null -> {
            dial.word = "守护中"
            dial.line = Guard.describe(window)
            dial.wordColor = k.p.accent
        }
        else -> {
            val granted = facts.grants.maxByOrNull { it.until }
            dial.word = "放行中"
            dial.wordColor = k.p.safe
            val next = RuleEngine.minutesToNextStart(facts.day, facts.minute, rules)
            dial.line = if (granted != null) "券到 ${Guard.clock(granted.until)}" else next?.let { (minutes, s) ->
                val day = when (val d = (facts.minute + minutes) / 1440) {
                    0 -> ""
                    1 -> "明天 "
                    else -> "$d 天后 "
                }
                "$day${RuleEngine.hm(s.startMin)} 起拦「${s.name}」"
            } ?: "没有开着的时段"
        }
    }
    col.addView(dial, LinearLayout.LayoutParams(-1, k.dp(250)))

    setupBlock(col)
    aiStrip(col)

    if (window != null && facts.pauseUntil <= facts.now) {
        val pending = Store.pendingAsk()
        val label = if (pending != null) "申请已发出，等 AI 回应" else "向 AI 申请放行"
        val ask = k.button(label, if (pending != null) Tone.SOFT else Tone.PRIMARY) {
            toast(Reports.ask(this, "", urgent = false))
            render()
        }
        col.addView(ask, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(12) })
    }

    message(col)
    couponStrip(col)
    today(col, facts.usedTodayMin)

    val locked = window != null
    col.addView(k.section("时段"))
    rules.schedules.forEach { s ->
        col.addView(scheduleRow(s, locked))
        col.addView(k.divider())
    }
    col.addView(k.item("＋ 添加时段", "比如睡前、上午做事时") { addSchedule() })

    val limit = if (rules.dailyLimitMin == 0) "不限" else RuleEngine.duration(rules.dailyLimitMin)
    val limitNote = when {
        rules.dailyLimitMin > 0 && !Setup.usageGranted(this) -> "需要开「使用情况访问」才算得出时长"
        rules.limitByHer -> "AI 定的"
        else -> "受管应用合计，用完当天就拦"
    }
    col.addView(k.divider())
    col.addView(k.item("每天最多", limitNote, k.text(limit, 15f, k.p.brand, true)) { chooseLimit(locked) })

    // 紧急解除只在连不上 AI 时给：平时放行由 AI 决定
    val reachable = Store.paired && System.currentTimeMillis() - Store.linkOkAt < 10 * 60_000L
    if (locked && facts.pauseUntil <= facts.now && !reachable) {
        col.addView(
            k.button("连不上 AI：紧急解除", Tone.DANGER) { confirmEmergency() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(18) },
        )
    }
    return ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        addView(col)
    }
}

/** 一句话说清 AI 现在的状态，和此刻能做的那一个动作 */
private fun MainActivity.aiStrip(col: LinearLayout) {
    val k = kit
    val box = k.row().apply {
        setPadding(k.dp(16), k.dp(12), k.dp(12), k.dp(12))
        background = k.shape(k.p.surface, 18f, k.p.line)
    }
    val words = k.column()
    val online = System.currentTimeMillis() - Store.linkOkAt < 2 * 60_000L
    val (title, note) = when {
        !Store.authorized -> "AI 还没授权" to "授权后能看屏幕、在后台办事"
        VirtualScreen.open -> "AI 正在后台用${Apps.label(this, VirtualScreen.app)}" to "不占你的屏幕"
        else -> "AI 待命" to (if (online) "在线" else "暂时连不上") +
            if (Store.peekAt > 0) " · 上次看屏幕 ${Guard.clock(Store.peekAt)}" else ""
    }
    words.addView(k.text(title, 16f, bold = true))
    words.addView(k.muted(note, 12f))
    box.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
    val action = when {
        !Store.authorized -> k.chip("授权", k.p.onBrand, k.p.brand) to { show("ai") }
        VirtualScreen.open -> k.chip("查看", k.p.onBrand, k.p.brand) to { viewBackground() }
        else -> k.chip("设置", k.p.ink, k.p.line) to { show("ai") }
    }
    action.first.setPadding(k.dp(14), k.dp(8), k.dp(14), k.dp(8))
    action.first.setOnClickListener { action.second() }
    box.addView(action.first)
    col.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(12) })
}

private fun MainActivity.message(col: LinearLayout) {
    val text = Store.message
    if (text.isEmpty()) return
    val k = kit
    val box = k.column().apply {
        setPadding(k.dp(16), k.dp(12), k.dp(16), k.dp(12))
        background = k.shape(k.p.safeSoft, 18f)
    }
    val at = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(Store.messageAt))
    box.addView(k.muted("AI · $at", 12f))
    box.addView(k.text(text, 15f))
    col.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(12) })
}

private fun MainActivity.couponStrip(col: LinearLayout) {
    val k = kit
    val now = System.currentTimeMillis()
    val usable = Store.coupons.filter { it.usable(now) }.sortedBy { it.expiresAt }
    val head = k.row()
    head.addView(k.section("卡券" + if (usable.isEmpty()) "" else " · ${usable.size} 张能用"), LinearLayout.LayoutParams(0, -2, 1f))
    head.addView(k.text("全部 / 输兑换码 ›", 13f, k.p.brand, true).apply {
        setPadding(0, k.dp(22), 0, k.dp(6))
        setOnClickListener { show("wallet") }
    })
    col.addView(head)
    if (usable.isEmpty()) {
        col.addView(k.muted("手上没有券。要放行就向 AI 申请。"))
        return
    }
    usable.take(2).forEach { coupon ->
        col.addView(
            ticket(coupon, "用") { confirmUse(coupon) },
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = k.dp(8) },
        )
    }
}

private fun MainActivity.today(col: LinearLayout, usedMin: Int) {
    val k = kit
    col.addView(k.section("今天"))
    col.addView(k.text("受管应用 ${RuleEngine.duration(usedMin)} · 拦下 ${Store.blocksToday} 次", 16f))
    val managed = Store.managed
    val top = Guard.usageToday(this).entries.filter { it.key in managed && it.value >= 60_000L }
        .sortedByDescending { it.value }.take(4)
    val max = top.firstOrNull()?.value ?: 1L
    top.forEach { (pkg, ms) ->
        col.addView(usageLine(Apps.label(this, pkg), (ms / 60_000L).toInt(), ms.toFloat() / max))
    }
}

private fun MainActivity.setupBlock(col: LinearLayout) {
    val k = kit
    class Need(val title: String, val note: String, val done: Boolean, val go: () -> Unit)
    val needs = listOf(
        Need("无障碍", "拦截和遥控都靠它", Setup.a11yEnabled(this) && GuardAccessibilityService.instance != null) {
            openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        },
        Need("使用情况访问", "按时长拦要用", Setup.usageGranted(this)) {
            openSettings(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        },
        Need("通知", "消息、抽查、遥控请求都走通知", Setup.notifications(this)) {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            } else {
                openSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            }
        },
        Need("后台不受限", "别让系统把守护清掉", Setup.batteryFree(this)) {
            openSettings(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        },
    )
    val missing = needs.filter { !it.done }
    if (missing.isEmpty()) return

    val box = k.column().apply {
        setPadding(k.dp(16), k.dp(14), k.dp(16), k.dp(14))
        background = k.shape(k.p.accentSoft, 18f)
    }
    box.addView(k.text("还差 ${missing.size} 项才拦得住", 16f, bold = true))
    if (Shell.running()) {
        box.addView(
            k.button("用 Shizuku 一键开通") { if (Shell.granted()) runOneTap() else Shell.requestPermission() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) },
        )
    }
    missing.forEach { need ->
        box.addView(k.item(need.title, need.note, k.chip("去开", k.p.onBrand, k.p.brand)) { need.go() })
    }
    val hints = buildString {
        if (missing.any { it.title == "无障碍" }) append("开无障碍时如果提示「受限设置」：打开应用信息，右上角 ⋮ 里允许受限设置。")
        if (isXiaomi()) append("澎湃系统在应用信息里把「自启动」打开，省电策略选「无限制」。")
    }
    if (hints.isNotEmpty()) {
        box.addView(k.muted(hints, 12f))
        box.addView(
            k.button("打开安守的应用信息", Tone.PLAIN) {
                openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            },
        )
    }
    col.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8) })
}

internal fun isXiaomi() = listOf(Build.MANUFACTURER, Build.BRAND).any {
    it.equals("Xiaomi", true) || it.equals("Redmi", true) || it.equals("POCO", true)
}

private fun daysText(days: Int): String = when (days) {
    127 -> "每天"
    31 -> "工作日"
    96 -> "周末"
    else -> "周" + (0..6).filter { days and (1 shl it) != 0 }.joinToString("") { "一二三四五六日"[it].toString() }
}

private const val LOCKED = "现在是拦截时段，规则不能放宽；要用就走卡券或向 AI 申请"

private fun MainActivity.scheduleRow(s: Schedule, locked: Boolean): View {
    val k = kit
    val note = "${RuleEngine.hm(s.startMin)} – ${RuleEngine.hm(s.endMin)} · ${daysText(s.days)}" +
        if (s.byHer) " · AI 定的" else ""
    val toggle = k.switch(s.on, enabled = !s.byHer) { on ->
        if (!on && locked) {
            toast(LOCKED)
            render()
        } else {
            saveSchedule(s.copy(on = on))
        }
    }
    E2E.mark(toggle, "switch-${s.name}")
    return k.item(s.name, note, toggle) {
        when {
            s.byHer -> toast("这是AI 定的，改不了")
            locked -> toast(LOCKED)
            else -> editSchedule(s, isNew = false)
        }
    }
}

private fun saveSchedule(s: Schedule) {
    val rules = Store.rules
    val list = rules.schedules.toMutableList()
    val i = list.indexOfFirst { it.id == s.id }
    if (i >= 0) list[i] = s else list.add(s)
    Store.rules = rules.copy(schedules = list)
    EventLog.add("rule", "时段「${s.name}」${if (s.on) "开" else "关"} ${RuleEngine.hm(s.startMin)}–${RuleEngine.hm(s.endMin)}")
}

private fun MainActivity.addSchedule() {
    val id = "me-${System.currentTimeMillis()}"
    val presets = arrayOf("睡觉 23:00–07:00", "上午做事 09:00–11:30", "自定义")
    AlertDialog.Builder(this)
        .setItems(presets) { _, which ->
            when (which) {
                0 -> saveSchedule(Schedule(id, "睡觉", 127, 23 * 60, 7 * 60, on = true, byHer = false))
                1 -> saveSchedule(Schedule(id, "上午做事", 127, 9 * 60, 11 * 60 + 30, on = true, byHer = false))
                else -> editSchedule(Schedule(id, "时段", 127, 21 * 60, 22 * 60, on = true, byHer = false), isNew = true)
            }
        }
        .show()
}

private fun MainActivity.editSchedule(s: Schedule, isNew: Boolean) {
    val k = kit
    var start = s.startMin
    var end = s.endMin
    val form = k.column().apply { setPadding(k.dp(24), k.dp(8), k.dp(24), 0) }
    val name = EditText(this).apply {
        setText(s.name)
        hint = "名字"
    }
    form.addView(name)
    val times = k.row()
    fun timeButton(label: String, get: () -> Int, set: (Int) -> Unit) =
        k.button("$label ${RuleEngine.hm(get())}", Tone.SOFT) {}.also { button ->
            button.setOnClickListener {
                TimePickerDialog(this, { _, h, m ->
                    set(h * 60 + m)
                    button.text = "$label ${RuleEngine.hm(get())}"
                }, get() / 60, get() % 60, true).show()
            }
        }
    times.addView(timeButton("开始", { start }, { start = it }), LinearLayout.LayoutParams(0, -2, 1f))
    times.addView(
        timeButton("结束", { end % 1440 }, { end = it }),
        LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = k.dp(10) },
    )
    form.addView(times)
    val week = k.row()
    val boxes = (0..6).map { d ->
        CheckBox(this).apply {
            text = "一二三四五六日"[d].toString()
            isChecked = s.dayOn(d)
        }.also { week.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
    }
    form.addView(week)
    val dialog = AlertDialog.Builder(this)
        .setTitle(if (isNew) "新时段" else "改时段")
        .setView(form)
        .setPositiveButton("保存") { _, _ ->
            var days = 0
            boxes.forEachIndexed { d, box -> if (box.isChecked) days = days or (1 shl d) }
            if (days == 0 || start == end % 1440) {
                toast("至少选一天，开始和结束不能一样")
            } else {
                saveSchedule(s.copy(name = name.text.toString().trim().ifEmpty { "时段" }, days = days, startMin = start, endMin = end))
            }
        }
        .setNegativeButton("取消", null)
    if (!isNew) {
        dialog.setNeutralButton("删除") { _, _ ->
            val rules = Store.rules
            Store.rules = rules.copy(schedules = rules.schedules.filter { it.id != s.id })
            EventLog.add("rule", "删了时段「${s.name}」")
        }
    }
    dialog.show()
}

private fun MainActivity.chooseLimit(locked: Boolean) {
    val rules = Store.rules
    if (rules.limitByHer) {
        toast("这是AI 定的，改不了")
        return
    }
    val values = intArrayOf(0, 30, 60, 90, 120, 180)
    val labels = values.map { if (it == 0) "不限" else RuleEngine.duration(it) }.toTypedArray()
    AlertDialog.Builder(this)
        .setTitle("受管应用每天最多")
        .setSingleChoiceItems(labels, values.indexOf(rules.dailyLimitMin)) { dialog, which ->
            dialog.dismiss()
            val next = values[which]
            val looser = rules.dailyLimitMin > 0 && (next == 0 || next > rules.dailyLimitMin)
            if (locked && looser) {
                toast(LOCKED)
            } else {
                Store.rules = Store.rules.copy(dailyLimitMin = next)
                EventLog.add("rule", "每日时长改为 ${labels[which]}")
            }
        }
        .show()
}

private fun MainActivity.confirmEmergency() {
    val dialog = AlertDialog.Builder(this)
        .setTitle("紧急解除 30 分钟？")
        .setMessage("受管应用全部放行 30 分钟，会记进日志，AI 看得到。")
        .setPositiveButton("解除") { _, _ -> Guard.emergency(30) }
        .setNegativeButton("算了", null)
        .show()
    val ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
    ok.isEnabled = false
    val timer = object : CountDownTimer(30_000, 1_000) {
        override fun onTick(left: Long) {
            ok.text = "解除（${left / 1000}）"
        }

        override fun onFinish() {
            ok.text = "解除"
            ok.isEnabled = true
        }
    }.start()
    dialog.setOnDismissListener { timer.cancel() }
}
