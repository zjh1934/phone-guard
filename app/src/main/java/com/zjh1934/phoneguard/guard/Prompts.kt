package com.zjh1934.phoneguard.guard

import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.remote.Confirms

/** 两张浮层卡片：AI 请求授权（居中），对外动作确认（底部，不挡操作）。 */
class Prompts(private val service: GuardAccessibilityService) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private var authorize: View? = null
    private var confirm: View? = null

    private fun dp(v: Float) = Ui.dp(service, v)

    private fun card(title: String, note: String, no: String, yes: String, onNo: () -> Unit, onYes: () -> Unit): LinearLayout {
        val card = Ui.column(service).apply {
            setPadding(dp(22f), dp(20f), dp(22f), dp(16f))
            background = Ui.shape(Color.rgb(22, 35, 31), dp(22f).toFloat())
        }
        card.addView(Ui.text(service, title, 18f, Color.WHITE, true))
        card.addView(Ui.text(service, note, 14f, Color.rgb(170, 186, 182)).apply { setPadding(0, dp(8f), 0, dp(16f)) })
        val buttons = LinearLayout(service).apply { gravity = Gravity.END }
        val deny = Ui.pill(service, no, Color.rgb(41, 56, 52), Color.WHITE, onNo)
        val allow = Ui.pill(service, yes, Color.rgb(217, 138, 31), Color.WHITE, onYes)
        E2E.mark(allow, yes)
        buttons.addView(deny)
        buttons.addView(allow, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(10f) })
        card.addView(buttons)
        return card
    }

    fun showAuthorize() {
        if (authorize != null) return
        val frame = FrameLayout(service).apply { setBackgroundColor(Color.argb(140, 0, 0, 0)) }
        val card = card(
            "允许 AI 操作这部手机？",
            "允许后：AI 随时可以看你当前的屏幕；在后台屏里打开应用替你办事，不占你正在用的屏幕。发消息、下单、付款前会再问你。在安守里随时可以关掉。",
            "不要", "同意", { decide(false) }, { decide(true) },
        )
        frame.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { leftMargin = dp(26f); rightMargin = dp(26f) })
        authorize = frame.takeIf { add(it, -1, -1, Gravity.CENTER, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) }
    }

    fun decide(yes: Boolean) {
        hideAuthorize()
        com.zjh1934.phoneguard.sys.Notify.cancelAuthorize(service)
        if (yes) {
            Store.authorized = true
            Store.stoppedUntil = 0L
        }
        EventLog.add("ai", if (yes) "他同意授权 AI" else "他没同意授权 AI")
    }

    fun hideAuthorize() {
        authorize?.let { runCatching { wm.removeViewImmediate(it) } }
        authorize = null
    }

    fun showConfirm(word: String, appLabel: String) {
        hideConfirm()
        val card = card(
            "AI 想在${appLabel}点「$word」", "这是对外动作（发出去、下单或付款一类），你点允许它才能点。",
            "不允许", "允许", { Confirms.answer(service, false) }, { Confirms.answer(service, true) },
        )
        val frame = FrameLayout(service).apply { setPadding(dp(12f), 0, dp(12f), dp(12f)) }
        frame.addView(card)
        confirm = frame.takeIf { add(it, -1, -2, Gravity.BOTTOM, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) }
    }

    fun hideConfirm() {
        confirm?.let { runCatching { wm.removeViewImmediate(it) } }
        confirm = null
    }

    fun clear() {
        hideAuthorize()
        hideConfirm()
    }

    private fun add(view: View, w: Int, h: Int, gravity: Int, flags: Int): Boolean {
        val params = WindowManager.LayoutParams(
            w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT,
        )
        params.gravity = gravity
        return runCatching { wm.addView(view, params) }.isSuccess
    }
}
