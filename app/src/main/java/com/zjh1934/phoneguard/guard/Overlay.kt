package com.zjh1934.phoneguard.guard

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.core.Codes
import com.zjh1934.phoneguard.core.Decision
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.remote.Reports

/**
 * 拦截页：无障碍浮层，直接盖在屏幕上（不需要悬浮窗权限，也不受后台弹出界面限制）。
 * 视频带声音播一段；底部三个钮：知道 / 口令 / 申请。
 */
class Overlay(private val service: GuardAccessibilityService) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private var root: View? = null
    private var stage: VideoStage? = null
    private var hint: TextView? = null
    private var sheet: LinearLayout? = null
    private var focus: AudioFocusRequest? = null
    private val lastBlocked = HashMap<String, Long>()
    private var again = false

    var blockedId: String = ""
        private set
    var shownAt: Long = 0L
        private set
    val showing get() = root != null

    fun show(id: String, decision: Decision) {
        dismiss()
        blockedId = id
        shownAt = SystemClock.elapsedRealtime()
        again = lastBlocked[id]?.let { shownAt - it < 10 * 60_000L } == true
        lastBlocked[id] = shownAt
        val view = build(id, decision)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.OPAQUE,
        )
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        runCatching { wm.addView(view, params) }
            .onSuccess {
                root = view
                takeAudio()
                service.getSystemService(Vibrator::class.java)
                    ?.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))
                E2E.log("overlay:shown $id")
            }
            .onFailure { EventLog.add("sys", "拦截页弹出失败：${it.javaClass.simpleName}") }
    }

    fun dismiss() {
        val view = root ?: return
        root = null
        stage?.release()
        stage = null
        sheet = null
        hint = null
        runCatching { wm.removeViewImmediate(view) }
        focus?.let { service.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        focus = null
        blockedId = ""
        E2E.log("overlay:gone")
    }

    /** 让被拦的应用停下声音 */
    private fun takeAudio() {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .build()
        service.getSystemService(AudioManager::class.java).requestAudioFocus(request)
        focus = request
    }

    private fun leave() {
        dismiss()
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
    }

    private fun build(id: String, decision: Decision): View {
        val c: Context = service
        fun dp(v: Float) = Ui.dp(c, v)

        val frame = object : FrameLayout(c) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) leave()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        frame.setBackgroundColor(Color.BLACK)
        frame.isFocusableInTouchMode = true

        val video = VideoStage(c)
        stage = video
        frame.addView(video, FrameLayout.LayoutParams(-1, -1))
        Media.next(c, again)?.let { video.play(it) }

        val why = Ui.text(c, "${Apps.label(c, id)} · ${Guard.describe(decision)}", 13f).apply {
            setPadding(dp(14f), dp(7f), dp(14f), dp(7f))
            background = Ui.shape(Color.argb(150, 0, 0, 0), dp(16f).toFloat())
        }
        frame.addView(why, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        val bottom = Ui.column(c).apply { gravity = Gravity.CENTER_HORIZONTAL }
        hint = Ui.text(c, "", 14f).apply {
            gravity = Gravity.CENTER
            setShadowLayer(8f, 0f, 2f, Color.BLACK)
            setPadding(dp(24f), 0, dp(24f), dp(12f))
        }
        bottom.addView(hint)

        val buttons = LinearLayout(c).apply { gravity = Gravity.CENTER }
        val dim = Color.argb(120, 0, 0, 0)
        fun place(button: View) = buttons.addView(
            button,
            LinearLayout.LayoutParams(dp(76f), dp(76f)).apply { leftMargin = dp(18f); rightMargin = dp(18f) },
        )
        place(Ui.round(c, "知道", dim) { leave() })
        place(Ui.round(c, "口令", dim) { toggleSheet() })
        val ask = Ui.round(c, "申请", Color.argb(220, 217, 138, 31)) { ask(urgent = false) }
        ask.setOnLongClickListener {
            ask(urgent = true)
            true
        }
        place(ask)
        bottom.addView(buttons)

        val panel = Ui.column(c).apply {
            visibility = View.GONE
            setPadding(dp(20f), dp(16f), dp(20f), dp(16f))
            background = Ui.shape(Color.argb(240, 17, 28, 26), dp(20f).toFloat())
        }
        sheet = panel
        bottom.addView(panel, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16f); leftMargin = dp(12f); rightMargin = dp(12f) })

        frame.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        frame.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            (why.layoutParams as FrameLayout.LayoutParams).topMargin = bars.top + dp(12f)
            why.requestLayout()
            bottom.setPadding(0, 0, 0, bars.bottom + dp(28f))
            insets
        }
        return frame
    }

    private fun toggleSheet() {
        val panel = sheet ?: return
        if (panel.visibility == View.VISIBLE) {
            panel.visibility = View.GONE
            return
        }
        val c: Context = service
        fun dp(v: Float) = Ui.dp(c, v)
        panel.removeAllViews()
        val now = System.currentTimeMillis()
        val usable = Store.coupons.filter { it.usable(now) && (it.scope == "all" || it.scope == blockedId) }
            .sortedBy { it.expiresAt }
        if (usable.isEmpty()) {
            panel.addView(Ui.text(c, "没有能用的券。AI 发来的会出现在这里；聊天里给的兑换码到「卡券」页输入。", 14f, Color.LTGRAY))
        } else {
            val list = Ui.column(c)
            usable.forEach { coupon ->
                val ticket = LinearLayout(c).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14f), dp(10f), dp(12f), dp(10f))
                    background = Ui.shape(Color.argb(60, 255, 255, 255), dp(14f).toFloat())
                }
                val stub = Ui.text(c, "${coupon.minutes}\n分钟", 15f, Color.rgb(240, 168, 64), true).apply { gravity = Gravity.CENTER }
                ticket.addView(stub, LinearLayout.LayoutParams(dp(52f), -2))
                val words = Ui.column(c)
                words.addView(Ui.text(c, coupon.title, 16f, Color.WHITE, true))
                val who = if (coupon.scope == "all") "全部受管应用" else Apps.label(c, coupon.scope)
                words.addView(Ui.text(c, who, 12f, Color.LTGRAY))
                ticket.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(10f) })
                val use = Ui.pill(c, "用", Color.rgb(217, 138, 31), Color.WHITE) { useCoupon(coupon.id) }
                E2E.mark(use, "用")
                ticket.addView(use)
                list.addView(ticket, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f) })
            }
            val scroll = ScrollView(c)
            scroll.addView(list)
            panel.addView(scroll, LinearLayout.LayoutParams(-1, if (usable.size > 3) dp(240f) else -2))
        }
        panel.visibility = View.VISIBLE
    }

    private fun useCoupon(id: String) {
        try {
            val target = blockedId
            val coupon = Guard.use(service, id)
            dismiss()
            Toast.makeText(service, "放行 ${coupon.minutes} 分钟", Toast.LENGTH_SHORT).show()
            if (coupon.scope == "all" || coupon.scope == target) service.openApp(target)
        } catch (e: Codes.Invalid) {
            hint?.text = e.message
        }
    }

    private fun ask(urgent: Boolean) {
        hint?.text = Reports.ask(service, blockedId, urgent)
        Media.next(service)?.let { stage?.play(it) }
    }
}
