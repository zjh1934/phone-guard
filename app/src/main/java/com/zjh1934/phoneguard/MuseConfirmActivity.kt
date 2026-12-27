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
    private var latch: CountDownLatch? = null
    @Volatile private var choice: Int = DENY
    private val answered = AtomicBoolean(false)

    @Synchronized
    fun request(ctx: Context, summary: String): Int {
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
        return choice
    }

    @Synchronized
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

        val root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#66000000")) }
        val card = LinearLayout(this).apply {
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
