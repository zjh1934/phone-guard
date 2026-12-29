package com.zjh1934.phoneguard.ui

import android.Manifest
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.net.Uri
import android.os.Build
import android.os.CountDownTimer
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.MainActivity
import com.zjh1934.phoneguard.core.RuleEngine
import com.zjh1934.phoneguard.core.Schedule
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.E2E
import com.zjh1934.phoneguard.guard.Guard
import com.zjh1934.phoneguard.sys.Setup
import com.zjh1934.phoneguard.sys.Shell
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun MainActivity.homePage(): View {
    val k = kit
    val facts = Guard.facts(this)
    val rules = Store.rules
    val window = RuleEngine.window(facts, rules)
    val running = GuardAccessibilityService.instance != null
    val col = k.column().apply { setPadding(k.dp(22), k.dp(10), k.dp(22), k.dp(28)) }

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
            dial.word = "放行中"
            dial.wordColor = k.p.safe
            val next = RuleEngine.minutesToNextStart(facts.day, facts.minute, rules)
            dial.line = next?.let { (minutes, s) ->
                val day = when (val d = (facts.minute + minutes) / 1440) {
                    0 -> ""
                    1 -> "明天 "
                    else -> "$d 天后 "
                }
                "$day${RuleEngine.hm(s.startMin)} 起拦「${s.name}」"
            } ?: "没有开着的时段"
        }
    }
    col.addView(dial, LinearLayout.LayoutParams(-1, k.dp(290)))

    val count = Store.managed.count { it !in Store.allowed }
    col.addView(
        k.text("受管应用 $count 个 · 改名单", 14f, k.p.brand, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, k.dp(4), 0, k.dp(8))
            setOnClickListener { show("apps") }
        },
    )

    setupBlock(col)
    herMessage(col)

    col.addView(k.section("现在专注"))
    if (rules.focusUntil > facts.now) {
        val note = if (rules.focusByHer) "${Store.herName}开的，到点放开" else "到点放开，提前放开要口令"
        col.addView(k.item("专注到 ${Guard.clock(rules.focusUntil)}", note))
    } else {
        val row = k.row()
        listOf(30, 60, 120).forEachIndexed { i, minutes ->
            row.addView(
                k.button(RuleEngine.duration(minutes), Tone.SOFT) { confirmFocus(minutes) },
                LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = k.dp(10) },
            )
        }
        col.addView(row)
    }

    val locked = window != null
    col.addView(k.section("时段"))
    rules.schedules.forEach { s ->
        col.addView(scheduleRow(s, locked))
        col.addView(k.divider())
    }
    col.addView(k.item("＋ 添加时段", "比如睡前、上午做事时") { addSchedule() })

    col.addView(k.section("每天时长"))
    val limit = if (rules.dailyLimitMin == 0) "不限" else RuleEngine.duration(rules.dailyLimitMin)
    val limitNote = when {
        rules.dailyLimitMin > 0 && !Setup.usageGranted(this) -> "需要开「使用情况访问」才算得出时长"
        rules.limitByHer -> "${Store.herName}定的"
        else -> "受管应用合计，用完当天就拦"
    }
    col.addView(k.item("每天最多", limitNote, k.text(limit, 15f, k.p.brand, true)) { chooseLimit(locked) })

    col.addView(k.section("今天"))
    col.addView(k.item("受管应用用了 ${RuleEngine.duration(facts.usedTodayMin)}", "拦下 ${Store.blocksToday} 次"))

    if (locked && facts.pauseUntil <= facts.now) {
        col.addView(
            k.button("紧急解除", Tone.DANGER) { confirmEmergency() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(18) },
        )
    }
    return ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        addView(col)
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

/** 圆形头像 */
internal fun MainActivity.portrait(size: Int): ImageView = ImageView(this).apply {
    runCatching { assets.open("media/portrait.jpg").use { setImageBitmap(BitmapFactory.decodeStream(it)) } }
    scaleType = ImageView.ScaleType.CENTER_CROP
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
    }
    clipToOutline = true
    layoutParams = LinearLayout.LayoutParams(size, size)
}

private fun MainActivity.herMessage(col: LinearLayout) {
    val text = Store.herText
    if (text.isEmpty()) return
    val k = kit
    val row = k.row().apply {
        gravity = Gravity.TOP
        setPadding(k.dp(14), k.dp(14), k.dp(14), k.dp(14))
        background = k.shape(k.p.surface, 18f, k.p.line)
    }
    row.addView(portrait(k.dp(40)))
    val words = k.column()
    val at = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(Store.herAt))
    words.addView(k.muted("${Store.herName} · $at", 12f))
    words.addView(k.text(text, 15f))
    row.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = k.dp(12) })
    col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(12) })
}

private fun MainActivity.confirmFocus(minutes: Int) {
    AlertDialog.Builder(this)
        .setTitle("专注 ${RuleEngine.duration(minutes)}？")
        .setMessage("开始后受管应用都拦，到点自动放开；中途要放开得用口令。")
        .setPositiveButton("开始") { _, _ -> Guard.focus(minutes, byHer = false) }
        .setNegativeButton("算了", null)
        .show()
}

private fun daysText(days: Int): String = when (days) {
    127 -> "每天"
    31 -> "工作日"
    96 -> "周末"
    else -> "周" + (0..6).filter { days and (1 shl it) != 0 }.joinToString("") { "一二三四五六日"[it].toString() }
}

private const val LOCKED = "现在是拦截时段，规则不能放宽；要用就走口令或紧急解除"

private fun MainActivity.scheduleRow(s: Schedule, locked: Boolean): View {
    val k = kit
    val note = "${RuleEngine.hm(s.startMin)} – ${RuleEngine.hm(s.endMin)} · ${daysText(s.days)}" +
        if (s.byHer) " · ${Store.herName}定的" else ""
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
            s.byHer -> toast("这是${Store.herName}定的，改不了")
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
        toast("这是${Store.herName}定的，改不了")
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
        .setMessage("受管应用全部放行 30 分钟，会记下来给${Store.herName}看。")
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
