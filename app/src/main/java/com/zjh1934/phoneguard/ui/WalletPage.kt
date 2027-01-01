package com.zjh1934.phoneguard.ui

import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import com.zjh1934.phoneguard.MainActivity
import com.zjh1934.phoneguard.core.Codes
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.E2E
import com.zjh1934.phoneguard.guard.Guard

/** 卡券包：输兑换码或粘贴口令；按能用 / 用过 / 过期分开看。 */
internal fun MainActivity.walletPage(): View {
    val k = kit
    val col = k.column().apply { setPadding(k.dp(20), k.dp(10), k.dp(20), k.dp(28)) }
    col.addView(k.text("卡券", 26f, bold = true))
    col.addView(k.muted("AI 给的放行券。拦截页上点「口令」也能直接用。").apply { setPadding(0, k.dp(4), 0, k.dp(12)) })

    val input = EditText(this).apply {
        hint = "8 位兑换码，或粘贴长口令"
        setText(walletInput)
        setSingleLine(true)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_DONE
        textSize = 16f
        setTextColor(k.p.ink)
        setHintTextColor(k.p.muted)
        background = k.shape(k.p.surface, 14f, k.p.line)
        setPadding(k.dp(14), k.dp(12), k.dp(14), k.dp(12))
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                walletInput = s?.toString().orEmpty()
            }
        })
        setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) redeem()
            true
        }
    }
    E2E.mark(input, "兑换框")
    val row = k.row()
    row.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
    val add = k.button("添加") { redeem() }
    E2E.mark(add, "添加券")
    row.addView(add, LinearLayout.LayoutParams(-2, -2).apply { marginStart = k.dp(10) })
    col.addView(row)
    col.addView(
        k.text("从剪贴板粘贴", 13f, k.p.brand, true).apply {
            setPadding(0, k.dp(10), 0, 0)
            setOnClickListener {
                val clip = getSystemService(ClipboardManager::class.java).primaryClip
                val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this@walletPage)?.toString().orEmpty()
                walletInput = text.trim()
                redeem()
            }
        },
    )

    val now = System.currentTimeMillis()
    val coupons = Store.coupons.filter { it.claimed }
    val usable = coupons.filter { it.usable(now) }.sortedBy { it.expiresAt }
    val used = coupons.filter { it.usedAt > 0 }.sortedByDescending { it.usedAt }
    val expired = coupons.filter { it.expired(now) }.sortedByDescending { it.expiresAt }
    val waiting = Store.coupons.count { !it.claimed && it.expiresAt > now }

    val tabs = k.row().apply { setPadding(0, k.dp(18), 0, k.dp(10)) }
    listOf("能用 ${usable.size}", "用过 ${used.size}", "过期 ${expired.size}").forEachIndexed { i, label ->
        val selected = i == walletTab
        val tab = k.chip(label, if (selected) k.p.onBrand else k.p.ink, if (selected) k.p.brand else k.p.line).apply {
            textSize = 13f
            setPadding(k.dp(14), k.dp(7), k.dp(14), k.dp(7))
            setOnClickListener {
                walletTab = i
                render()
            }
        }
        tabs.addView(tab, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = k.dp(8) })
    }
    col.addView(tabs)
    if (walletTab == 0 && waiting > 0) {
        col.addView(k.muted("有 $waiting 张等着输兑换码（AI 在聊天里给）。").apply { setPadding(0, 0, 0, k.dp(8)) })
    }

    val shown = when (walletTab) {
        0 -> usable
        1 -> used
        else -> expired
    }
    if (shown.isEmpty()) {
        col.addView(k.muted(if (walletTab == 0) "现在没有能用的券。" else "这里还没有。"))
    }
    shown.take(30).forEach { coupon ->
        val card = ticket(coupon, "用") { confirmUse(coupon) }
        if (walletTab != 0) {
            card.setOnLongClickListener {
                AlertDialog.Builder(this)
                    .setMessage("删掉「${coupon.title}」？")
                    .setPositiveButton("删掉") { _, _ -> Store.coupons = Store.coupons.filter { it.id != coupon.id } }
                    .setNegativeButton("取消", null)
                    .show()
                true
            }
        }
        col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = k.dp(10) })
    }
    if (walletTab != 0 && shown.isNotEmpty()) col.addView(k.muted("长按可以删掉。", 12f))

    return ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        addView(col, LinearLayout.LayoutParams(-1, -2))
    }
}

private fun MainActivity.redeem() {
    val text = walletInput.trim()
    if (text.isEmpty()) {
        toast("先输兑换码或粘贴口令")
        return
    }
    try {
        val coupon = Guard.redeem(this, text)
        walletInput = ""
        walletTab = 0
        currentFocus?.let {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(it.windowToken, 0)
            it.clearFocus()
        }
        toast("收到「${coupon.title}」${coupon.minutes} 分钟")
    } catch (e: Codes.Invalid) {
        toast(e.message ?: "用不了")
    }
    render()
}
