package com.zjh1934.phoneguard.ui

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import com.zjh1934.phoneguard.BuildConfig
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.MainActivity
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.Guard
import com.zjh1934.phoneguard.guard.Session
import com.zjh1934.phoneguard.sys.Setup
import com.zjh1934.phoneguard.sys.Updater
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

private fun linkStatus(): Pair<String, Boolean> {
    if (!Store.paired) return "还没配对" to false
    if (GuardAccessibilityService.instance == null) return "守护没开，连不上" to false
    val ok = Store.linkOkAt
    val now = System.currentTimeMillis()
    return when {
        now - ok < 90_000L -> "中继在线" to true
        Store.linkError.isNotEmpty() -> "连不上：${Store.linkError}" to false
        ok > 0 -> "上次连上是 ${Guard.clock(ok)}" to false
        else -> "正在连…" to false
    }
}

internal fun MainActivity.herPage(): View {
    val k = kit
    val name = Store.herName
    val time = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)
    val col = k.column().apply { setPadding(k.dp(22), k.dp(10), k.dp(22), k.dp(28)) }

    val head = k.row()
    head.addView(portrait(k.dp(72)))
    val words = k.column()
    words.addView(k.text(name, 24f, bold = true))
    val (status, online) = linkStatus()
    words.addView(k.text(status, 13f, if (online) k.p.safe else k.p.muted))
    if (Store.controllerAt > 0) words.addView(k.muted("${name}上次来是 ${time.format(Date(Store.controllerAt))}", 12f))
    head.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = k.dp(16) })
    head.setOnClickListener { rename() }
    col.addView(head)

    col.addView(k.section("连接"))
    col.addView(k.button("复制配对码发给$name") { copyPairing() })
    col.addView(k.muted("配对码只发给她：拿到它的人能看你的记录、发指令。").apply { setPadding(0, k.dp(8), 0, 0) })
    if (Store.paired) {
        col.addView(k.button("换一个配对码", Tone.PLAIN) { confirmReset() })
    }

    col.addView(k.section("遥控"))
    if (Session.active) {
        col.addView(k.item("会话进行中", "熄屏、锁屏或点停止就结束", k.chip("结束", k.p.onBrand, k.p.block)) {
            Session.end(this, "他结束了会话")
        })
    } else {
        col.addView(k.item("没有会话", "她请求时你点同意才开始；也可以自己开", k.chip("开始", k.p.onBrand, k.p.brand)) {
            if (GuardAccessibilityService.instance == null) toast("先把守护开起来") else Session.accept(this)
        })
    }

    col.addView(k.section("开关"))
    col.addView(k.item("随机抽查截图", "只在刷受管应用时，截完会通知你", k.switch(Store.spotCheck) { Store.spotCheck = it }))
    col.addView(k.divider())
    col.addView(k.item("支付、银行应用里也能操作", "默认关，关着时看不到也点不了", k.switch(Store.payOps) {
        Store.payOps = it
        EventLog.add("rule", "支付类应用遥控：${if (it) "开" else "关"}")
    }))
    col.addView(k.divider())
    val healNote = if (Setup.canSecure(this)) "系统或清理工具关掉守护后自动开回来" else "需要先用 Shizuku 一键开通一次"
    col.addView(k.item("守护被关掉时自动恢复", healNote, k.switch(Store.autoHeal) {
        Store.autoHeal = it
        EventLog.add("rule", "自动恢复守护：${if (it) "开" else "关"}")
    }))
    col.addView(k.divider())
    col.addView(k.item("有新版本自动装", "熄屏时装；有 Shizuku 时全程不用你点", k.switch(Store.autoUpdate) { Store.autoUpdate = it }))

    col.addView(k.section("版本"))
    col.addView(k.item("安守 ${BuildConfig.VERSION_NAME}", "", k.chip("检查更新", k.p.onBrand, k.p.brand)) { checkUpdate() })

    col.addView(k.section("最近记录"))
    val records = EventLog.recent(30)
    if (records.isEmpty()) col.addView(k.muted("还没有记录。"))
    records.forEach {
        val at = time.format(Date(it.optLong("t")))
        col.addView(k.text("$at  ${it.optString("m")}", 13f, k.p.muted).apply { setPadding(0, k.dp(3), 0, k.dp(3)) })
    }
    if (records.isNotEmpty()) col.addView(k.button("复制全部记录", Tone.PLAIN) { copyLog() })

    return ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        addView(col, LinearLayout.LayoutParams(-1, -2))
    }
}

private fun MainActivity.copy(label: String, text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun MainActivity.copyPairing() {
    val text = "安守配对码：${pairingCode()}\n控制端用法：https://github.com/zjh1934/phone-guard/blob/main/docs/CONTROLLER.md"
    copy("安守配对码", text)
    Store.paired = true
    GuardAccessibilityService.instance?.wakeLink()
    toast("已复制，发给${Store.herName}")
}

private fun MainActivity.confirmReset() {
    AlertDialog.Builder(this)
        .setTitle("换一个配对码？")
        .setMessage("旧配对码马上失效，她要用新的重新配对。")
        .setPositiveButton("换") { _, _ ->
            Store.resetPairing()
            EventLog.add("sys", "重置了配对码")
        }
        .setNegativeButton("取消", null)
        .show()
}

private fun MainActivity.rename() {
    val input = EditText(this).apply { setText(Store.herName) }
    val box = LinearLayout(this).apply {
        setPadding(kit.dp(24), kit.dp(8), kit.dp(24), 0)
        addView(input, LinearLayout.LayoutParams(-1, -2))
    }
    AlertDialog.Builder(this)
        .setTitle("怎么称呼她")
        .setView(box)
        .setPositiveButton("好") { _, _ -> Store.herName = input.text.toString() }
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

private fun MainActivity.copyLog() {
    val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA)
    val text = EventLog.all().takeLast(300).joinToString("\n") {
        "${time.format(Date(it.optLong("t")))} [${it.optString("k")}] ${it.optString("m")}"
    } + "\n版本 ${BuildConfig.VERSION_NAME} · ${Setup.health(this)}"
    copy("安守记录", text)
    toast("记录复制好了")
}
