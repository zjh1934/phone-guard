package com.zjh1934.phoneguard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * R21：敏感动作「手机上问一句」（借鉴 RekanBridge `ConfirmActivity.kt` / ConfirmGate，MIT）。
 * 控制面线程在这里等用户回答，60 秒无回答按拒绝处理；只有第一次回答算数。
 * 弹窗是独立 Activity（NEW_TASK），不依赖悬浮窗权限，样式沿用安守 24dp 白卡与 17/15/13sp 字阶。
 */
object MuseConfirmGate {
    const val DENY = 0
    const val ALLOW_ONCE = 1
    const val ALLOW_SESSION = 2

    @Volatile var activity: MuseConfirmActivity? = null
    @Volatile private var latch: CountDownLatch? = null
    @Volatile private var choice: Int = DENY
    private val answered = AtomicBoolean(false)
    /** R26：「这个会话都准」以前只返回码、从没被记录，下一条命令照样弹窗；现由会话生命周期复位 */
    @Volatile private var sessionWideAllowed = false

    /** 会话开始/结束时由 MuseSession 调用，授权不跨会话残留 */
    fun resetForNewSession() {
        sessionWideAllowed = false
    }

    /**
     * R26 关键修复（"点不动 / 后台发烫"根因）：
     * 旧版 request/answer 都标 @Synchronized，而 request 在持有 MuseConfirmGate 监视器时
     * 调 latch.await(60s) —— CountDownLatch.await 只 park 线程，**不释放 Java 监视器**。
     * 用户点按钮 → UI 线程进 answer → 永远等锁 → 整个弹窗 ANR 般僵死 60 秒，
     * 看起来就是"按钮点不动"。现去掉两处 @Synchronized，靠 @Volatile + AtomicBoolean 保证
     * 只有第一次回答算数，await 不持任何锁。
     */
    fun request(ctx: Context, summary: String): Int {
        // 用户点过「这个会话都准」：本会话内后续敏感动作直接放行，不再重复弹窗
        if (sessionWideAllowed) return ALLOW_ONCE
        val l = CountDownLatch(1)
        latch = l
        choice = DENY
        answered.set(false)
        ctx.startActivity(
            Intent(ctx, MuseConfirmActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("summary", summary),
        )
        val got = l.await(60, TimeUnit.SECONDS)
        if (!got) {
            activity?.let { a -> a.runOnUiThread { a.finish() } }
            return DENY
        }
        val c = choice
        if (c == ALLOW_SESSION) {
            sessionWideAllowed = true
            LocalLog.write(ctx, LocalLog.Layer.GUARD, "Muse 确认：用户选了「这个会话都准」，本会话内不再逐条弹窗（拒绝清单等闸门不变）")
        }
        return c
    }

    fun answer(c: Int) {
        if (answered.compareAndSet(false, true)) {
            choice = c
            latch?.countDown()
        }
    }
}

class MuseConfirmActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MuseConfirmGate.activity = this
        val summary = intent.getStringExtra("summary") ?: "Muse 想做一个敏感动作"

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#66000000"))
            isClickable = true
            // R26：半透明 window 是 modal，点弹窗外以前毫无反应，容易被当成"点不动/卡死"；
            // 现在点卡片外任意处等价于「不要」，60 秒超时也按拒绝，语义一致。
            setOnClickListener { MuseConfirmGate.answer(MuseConfirmGate.DENY); finish() }
        }
        val card = LinearLayout(this).apply {
            isClickable = true // 卡片内点击不外泄到 root，避免误触「不要」
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(16))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(Color.parseColor("#FFFFFF"))
            }
        }
        card.addView(TextView(this).apply {
            text = "要不要让 Muse 做这一步？"
            setTextColor(getColor(R.color.text_primary))
            textSize = 17f
        })
        card.addView(TextView(this).apply {
            text = summary
            setTextColor(getColor(R.color.text_secondary))
            textSize = 15f
            setPadding(0, dp(10), 0, dp(4))
        })
        card.addView(TextView(this).apply {
            text = "60 秒内没回答，就当作不同意。"
            setTextColor(getColor(R.color.text_caption))
            textSize = 13f
            setPadding(0, 0, 0, dp(12))
        })
        card.addView(actionButton("只准这一次", true) { MuseConfirmGate.answer(MuseConfirmGate.ALLOW_ONCE); finish() })
        card.addView(actionButton("这个会话都准", false) { MuseConfirmGate.answer(MuseConfirmGate.ALLOW_SESSION); finish() })
        card.addView(actionButton("不要", false) { MuseConfirmGate.answer(MuseConfirmGate.DENY); finish() })
        val params = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER,
        ).apply { leftMargin = dp(24); rightMargin = dp(24) }
        root.addView(card, params)
        setContentView(root)
    }

    private fun actionButton(label: String, accent: Boolean, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 15f
        isAllCaps = false
        setTextColor(if (accent) Color.WHITE else getColor(R.color.text_secondary))
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(getColor(if (accent) R.color.primary_blue else R.color.blue_tint))
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(8) }
        setOnClickListener { onClick() }
    }

    override fun onDestroy() {
        if (MuseConfirmGate.activity === this) MuseConfirmGate.activity = null
        MuseConfirmGate.answer(MuseConfirmGate.DENY) // 返回键 / 系统销毁 = 拒绝
        super.onDestroy()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
