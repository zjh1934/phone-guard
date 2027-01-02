package com.zjh1934.phoneguard.ui

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.zjh1934.phoneguard.BuildConfig
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.MainActivity
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.Apps
import com.zjh1934.phoneguard.guard.E2E
import com.zjh1934.phoneguard.guard.Guard
import com.zjh1934.phoneguard.remote.VirtualScreen
import com.zjh1934.phoneguard.sys.Setup
import com.zjh1934.phoneguard.sys.Shell
import com.zjh1934.phoneguard.sys.Updater
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

private fun MainActivity.linkStatus(): Pair<String, Boolean> {
    if (!Store.paired) return "还没配对" to false
    if (!Setup.a11yEnabled(this)) return "守护没开，连不上" to false
    val ok = Store.linkOkAt
    return when {
        System.currentTimeMillis() - ok < 90_000L -> "在线" to true
        Store.linkError.isNotEmpty() -> "连不上：${Store.linkError}" to false
        ok > 0 -> "上次连上是 ${Guard.clock(ok)}" to false
        else -> "正在连…" to false
    }
}

/** AI 页：一眼看清授权没有、连没连上、在干什么；设置、版本和日志也在这里。 */
internal fun MainActivity.aiPage(): View {
    val k = kit
    val time = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)
    val col = k.column().apply { setPadding(k.dp(20), k.dp(10), k.dp(20), k.dp(28)) }
    col.addView(k.text("AI", 26f, bold = true))

    val card = k.column().apply {
        setPadding(k.dp(18), k.dp(16), k.dp(18), k.dp(16))
        background = k.shape(if (Store.authorized) k.p.safeSoft else k.p.surface, 20f, if (Store.authorized) 0 else k.p.line)
    }
    card.addView(k.text(if (Store.authorized) "已授权" else "没有授权", 22f, if (Store.authorized) k.p.safe else k.p.ink, true))
    card.addView(
        k.muted(
            if (Store.authorized) "AI 可以随时看你当前屏幕，在后台屏里办事，不占你的屏幕。发消息、下单、付款前会问你。"
            else "授权后 AI 能看当前屏幕、在后台屏里打开应用替你办事。不授权时它只能下规则、发券、收记录。",
        ),
    )
    val button = if (Store.authorized) {
        k.button("关闭授权", Tone.SOFT) { revoke() }
    } else {
        k.button("授权 AI") { confirmAuthorize() }
    }
    E2E.mark(button, "授权开关")
    card.addView(button, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(12) })
    col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) })

    col.addView(k.section("现在"))
    val (status, online) = linkStatus()
    col.addView(k.item("连接", "", k.text(status, 14f, if (online) k.p.safe else k.p.muted)))
    if (Store.controllerAt > 0) col.addView(k.item("AI 上次来", "", k.muted(time.format(Date(Store.controllerAt)))))
    if (Store.peekAt > 0) col.addView(k.item("上次看屏幕", "", k.muted(time.format(Date(Store.peekAt)))))
    val shizuku = Shell.granted()
    if (VirtualScreen.open) {
        col.addView(
            k.item("后台屏", "正在用${Apps.label(this, VirtualScreen.app)}", k.chip("查看", k.p.onBrand, k.p.brand)) { viewBackground() },
        )
        col.addView(k.button("停止 AI 操作", Tone.DANGER) { stopAi() })
    } else {
        col.addView(
            k.item(
                "后台屏", if (shizuku) "需要时自动打开" else "要先启动 Shizuku 并一键开通",
                k.muted(if (shizuku) "待命" else "Shizuku 没连上"),
            ),
        )
    }

    if (!shizuku) {
        col.addView(
            k.button("Shizuku 已启动？重启安守接回") { Shell.restartApp(this) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(10) },
        )
    }

    col.addView(k.section("连接"))
    col.addView(k.button("复制配对码给 AI") { copyPairing() })
    col.addView(k.muted("配对码只发给你的 AI：拿到它的人能看记录、发指令。", 12f).apply { setPadding(0, k.dp(8), 0, 0) })
    if (Store.paired) col.addView(k.button("换一个配对码", Tone.PLAIN) { confirmReset() })

    col.addView(k.section("悬浮窗"))
    val cfg = Store.presenceCfg
    fun save(next: com.zjh1934.phoneguard.core.PresenceCfg) {
        Store.presenceCfg = next
        if (!next.enabled) GuardAccessibilityService.instance?.presence?.hide()
    }
    col.addView(k.item("显示悬浮形象", "侧边，可拖动、双指缩放、长按出菜单", k.switch(cfg.enabled) {
        save(cfg.copy(enabled = it))
    }))
    col.addView(k.divider())
    col.addView(k.item("常驻显示", "没操作时也挂在侧边；关掉只在 AI 干活时出现", k.switch(cfg.resident) {
        save(cfg.copy(resident = it))
    }))
    col.addView(k.divider())
    col.addView(k.item("松手吸边", "拖完自动贴到最近的屏幕边", k.switch(cfg.snapEdge) {
        save(cfg.copy(snapEdge = it))
    }))
    col.addView(k.divider())
    col.addView(k.item("收起时半藏", "只露一条边，点一下弹回；关掉则完全消失", k.switch(cfg.tuck) {
        save(cfg.copy(tuck = it))
    }))
    col.addView(k.divider())
    col.addView(k.item("干活时绿边", "后台屏缩略图加状态边框", k.switch(cfg.statusGlow) {
        save(cfg.copy(statusGlow = it))
    }))
    col.addView(k.divider())
    col.addView(k.item("操作时缩到侧边", "AI 干活时只留小窗，点一下展开看后台", k.switch(cfg.operatingMini) {
        save(cfg.copy(operatingMini = it))
    }))
    col.addView(k.divider())
    col.addView(k.sliderRow("形象大小", 40, 200, cfg.widthDp, " dp") { save(cfg.copy(widthDp = it)) })
    col.addView(k.sliderRow("后台缩略大小", 64, 240, cfg.thumbWidthDp, " dp") { save(cfg.copy(thumbWidthDp = it)) })
    col.addView(k.sliderRow("透明度", 30, 100, (cfg.alpha * 100).toInt(), "%") { save(cfg.copy(alpha = it / 100.0)) })
    col.addView(k.sliderRow("圆角", 0, 48, cfg.cornerDp, " dp") { save(cfg.copy(cornerDp = it)) })
    val modeLabel = when (cfg.mode) { "presence" -> "只看形象"; "thumb" -> "只看后台"; else -> "自动切换" }
    col.addView(k.item("形态", "AI 干活时自动变后台屏小画面", k.chip(modeLabel, k.p.onBrand, k.p.brand)) {
        save(cfg.copy(mode = when (cfg.mode) { "auto" -> "presence"; "presence" -> "thumb"; else -> "auto" }))
    })
    col.addView(k.divider())
    val idleLabel = when (cfg.idleHideSec) { 0 -> "不隐藏"; 60 -> "1 分钟"; 300 -> "5 分钟"; else -> "15 分钟" }
    col.addView(k.item("闲置隐藏", "多久没操作自动藏起形象", k.chip(idleLabel, k.p.onBrand, k.p.brand)) {
        save(cfg.copy(idleHideSec = when (cfg.idleHideSec) { 0 -> 60; 60 -> 300; 300 -> 900; else -> 0 }))
    })

    col.addView(k.section("偏好"))
    col.addView(k.item("熄屏也保持在线", "手机闲着 AI 也够得着，稍费电", k.switch(Store.keepOnline) {
        Store.keepOnline = it
        GuardAccessibilityService.instance?.wakeLink()
    }))
    col.addView(k.divider())
    col.addView(k.item("支付、银行应用也让 AI 看和点", "默认关", k.switch(Store.payOps) {
        Store.payOps = it
        EventLog.add("ui", "支付类应用给 AI：${if (it) "开" else "关"}")
    }))
    col.addView(k.divider())
    val healNote = if (Setup.canSecure(this)) "被系统或清理工具关掉后自动开回来" else "先用 Shizuku 一键开通一次"
    col.addView(k.item("守护自动恢复", healNote, k.switch(Store.autoHeal) {
        Store.autoHeal = it
        EventLog.add("ui", "守护自动恢复：${if (it) "开" else "关"}")
    }))
    col.addView(k.divider())
    col.addView(k.item("有新版本自动装", "熄屏时装；有 Shizuku 全程不用点", k.switch(Store.autoUpdate) { Store.autoUpdate = it }))

    col.addView(k.section("版本与日志"))
    col.addView(k.item("安守 ${BuildConfig.VERSION_NAME}", "", k.chip("检查更新", k.p.onBrand, k.p.brand)) { checkUpdate() })
    col.addView(k.divider())
    val logs = k.item("日志", "看记录、导出、发给 AI", k.muted("打开 ›")) { show("logs") }
    E2E.mark(logs, "日志入口")
    col.addView(logs)

    return ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        addView(col, LinearLayout.LayoutParams(-1, -2))
    }
}

private fun MainActivity.confirmAuthorize() {
    AlertDialog.Builder(this)
        .setTitle("授权 AI？")
        .setMessage("AI 随时可以看你当前的屏幕，在后台屏里打开应用替你办事。发消息、下单、付款前会再问你。随时能在这里关掉。")
        .setPositiveButton("授权") { _, _ ->
            Store.authorized = true
            Store.stoppedUntil = 0L
            EventLog.add("ai", "他授权了 AI")
            GuardAccessibilityService.instance?.wakeLink()
        }
        .setNegativeButton("取消", null)
        .show()
}

private fun MainActivity.revoke() {
    Store.authorized = false
    VirtualScreen.closeAsync(this)
    GuardAccessibilityService.instance?.presence?.hide()
    EventLog.add("ai", "他关闭了授权")
}

private fun MainActivity.copyPairing() {
    val text = "安守配对码：${pairingCode()}\n控制端用法（3.0 起指令变了，先看这个）：https://github.com/zjh1934/phone-guard/blob/main/docs/CONTROLLER.md"
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("安守配对码", text))
    Store.paired = true
    GuardAccessibilityService.instance?.wakeLink()
    toast("已复制，发给 AI")
}

private fun MainActivity.confirmReset() {
    AlertDialog.Builder(this)
        .setTitle("换一个配对码？")
        .setMessage("旧配对码马上失效，AI 要用新的重新配对。")
        .setPositiveButton("换") { _, _ ->
            Store.resetPairing()
            EventLog.add("sys", "重置了配对码")
        }
        .setNegativeButton("取消", null)
        .show()
}

private fun MainActivity.checkUpdate() {
    toast("正在检查…")
    thread(name = "anshou-update") {
        val message = Updater.checkAndInstall(applicationContext)
        runOnUiThread { toast(message) }
    }
}
