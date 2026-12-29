package com.zjh1934.phoneguard.guard

import android.graphics.Color
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.data.Store

/** 遥控的两个浮层：要不要同意的卡片，和会话中顶部那颗「点这里停」。 */
class SessionUi(private val service: GuardAccessibilityService) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private var prompt: View? = null
    private var pill: View? = null

    fun showPrompt() {
        if (prompt != null) return
        fun dp(v: Float) = Ui.dp(service, v)
        val frame = FrameLayout(service).apply { setBackgroundColor(Color.argb(140, 0, 0, 0)) }
        val card = Ui.column(service).apply {
            setPadding(dp(22f), dp(22f), dp(22f), dp(18f))
            background = Ui.shape(Color.rgb(22, 35, 31), dp(22f).toFloat())
        }
        card.addView(Ui.text(service, "${Store.herName}想操作你的手机", 19f, Color.WHITE, true))
        card.addView(
            Ui.text(service, "同意后她能看屏幕、点和输入。熄屏、锁屏或点停止就结束。", 14f, Color.rgb(170, 186, 182)).apply {
                setPadding(0, dp(8f), 0, dp(18f))
            },
        )
        val buttons = LinearLayout(service).apply { gravity = Gravity.END }
        val no = Ui.pill(service, "不要", Color.rgb(41, 56, 52), Color.WHITE) { Session.reject(service) }
        val yes = Ui.pill(service, "同意", Color.rgb(217, 138, 31), Color.WHITE) { Session.accept(service) }
        E2E.mark(yes, "同意")
        buttons.addView(no)
        buttons.addView(yes, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(10f) })
        card.addView(buttons)
        frame.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { leftMargin = dp(28f); rightMargin = dp(28f) })
        prompt = frame.takeIf { add(it, -1, -1, Gravity.CENTER, 0) }
    }

    fun hidePrompt() {
        prompt?.let { runCatching { wm.removeViewImmediate(it) } }
        prompt = null
    }

    fun showPill() {
        if (pill != null) return
        val view = Ui.pill(service, "● ${Store.herName}在操作 · 停", Color.rgb(196, 80, 62), Color.WHITE) {
            Session.end(service, "他点了停止")
        }
        view.textSize = 13f
        E2E.mark(view, "停")
        pill = view.takeIf { add(it, -2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL, Ui.dp(service, 4f)) }
    }

    fun hidePill() {
        pill?.let { runCatching { wm.removeViewImmediate(it) } }
        pill = null
    }

    fun clear() {
        hidePrompt()
        hidePill()
    }

    private fun add(view: View, w: Int, h: Int, gravity: Int, y: Int): Boolean {
        val params = WindowManager.LayoutParams(
            w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT,
        )
        params.gravity = gravity
        params.y = y
        return runCatching { wm.addView(view, params) }.isSuccess
    }
}
