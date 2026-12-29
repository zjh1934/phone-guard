package com.zjh1934.phoneguard.ui

import android.app.AlertDialog
import android.content.ClipboardManager
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.zjh1934.phoneguard.MainActivity
import com.zjh1934.phoneguard.core.Codes
import com.zjh1934.phoneguard.core.RuleEngine
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.Apps
import com.zjh1934.phoneguard.guard.Guard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun MainActivity.passPage(): View {
    val k = kit
    val col = k.column().apply { setPadding(k.dp(22), k.dp(10), k.dp(22), k.dp(28)) }
    col.addView(k.text("口令", 26f, bold = true))
    col.addView(
        k.muted("${Store.herName}给的放行口令。整段聊天复制过来就行，多余的字会自动忽略。")
            .apply { setPadding(0, k.dp(6), 0, k.dp(14)) },
    )
    col.addView(k.button("从剪贴板导入") { importFromClipboard() })

    val keys = Guard.keys(this)
    val spent = Store.spent
    val now = System.currentTimeMillis()
    val date = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)
    val vault = Store.vault
    val usable = vault.filter { it.usedAt == 0L }.mapNotNull { saved ->
        runCatching { saved to Codes.verify(saved.token, keys, now) }.getOrNull()
    }.filter { it.second.id !in spent }

    col.addView(k.section("能用的"))
    if (usable.isEmpty()) col.addView(k.muted("现在没有。"))
    usable.forEach { (saved, code) ->
        val who = if (code.scope == "all") "全部受管应用" else Apps.label(this, code.scope)
        val note = "${RuleEngine.duration(code.minutes)} · $who · ${date.format(Date(code.expiresAt))} 前有效" +
            if (code.reason.isNotEmpty()) "\n${code.reason}" else ""
        col.addView(k.item(code.title, note, k.chip("使用", k.p.onBrand, k.p.brand)) { confirmUse(saved.token, code) })
        col.addView(k.divider())
    }

    val gone = vault.filter { saved -> usable.none { it.first.token == saved.token } }.reversed().take(10)
    if (gone.isNotEmpty()) {
        col.addView(k.section("用过和过期的"))
        gone.forEach { saved ->
            val code = runCatching { Codes.verify(saved.token, keys, 0L) }.getOrNull()
            val title = code?.title ?: "读不出的口令"
            val note = if (saved.usedAt > 0) "${date.format(Date(saved.usedAt))} 用掉" else "过期了"
            col.addView(k.muted("$title · $note").apply { setPadding(0, k.dp(5), 0, k.dp(5)) })
        }
    }
    return ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        addView(col, LinearLayout.LayoutParams(-1, -2))
    }
}

private fun MainActivity.importFromClipboard() {
    val clip = getSystemService(ClipboardManager::class.java).primaryClip
    val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
    try {
        val code = Guard.redeem(this, text)
        toast("收到「${code.title}」")
    } catch (e: Codes.Invalid) {
        toast(e.message ?: "这条口令用不了")
    }
}

private fun MainActivity.confirmUse(token: String, code: Codes.Code) {
    AlertDialog.Builder(this)
        .setTitle("用「${code.title}」？")
        .setMessage("放行 ${RuleEngine.duration(code.minutes)}，从现在开始算，用了就作废。")
        .setPositiveButton("使用") { _, _ ->
            try {
                Guard.use(this, token)
                toast("放行中")
            } catch (e: Codes.Invalid) {
                toast(e.message ?: "用不了")
            }
        }
        .setNegativeButton("留着", null)
        .show()
}
