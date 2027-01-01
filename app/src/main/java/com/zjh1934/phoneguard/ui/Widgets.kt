package com.zjh1934.phoneguard.ui

import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import com.zjh1934.phoneguard.MainActivity
import com.zjh1934.phoneguard.core.Codes
import com.zjh1934.phoneguard.core.Coupon
import com.zjh1934.phoneguard.core.RuleEngine
import com.zjh1934.phoneguard.guard.Apps
import com.zjh1934.phoneguard.guard.E2E
import com.zjh1934.phoneguard.guard.Guard
import com.zjh1934.phoneguard.remote.VirtualScreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** 「用了多久」的一行：名字、时长、按最长的那个画条 */
internal fun MainActivity.usageLine(label: String, minutes: Int, share: Float): View {
    val k = kit
    val column = k.column().apply { setPadding(0, k.dp(8), 0, 0) }
    val words = k.row()
    words.addView(k.text(label, 14f), LinearLayout.LayoutParams(0, -2, 1f))
    words.addView(k.muted(RuleEngine.duration(minutes)))
    column.addView(words)
    val track = LinearLayout(this).apply { background = k.shape(k.p.line, 3f) }
    val filled = View(this).apply { background = k.shape(k.p.accent, 3f) }
    val weight = share.coerceIn(0.04f, 1f)
    track.addView(filled, LinearLayout.LayoutParams(0, -1, weight))
    track.addView(View(this), LinearLayout.LayoutParams(0, -1, 1f - weight))
    column.addView(track, LinearLayout.LayoutParams(-1, k.dp(6)).apply { topMargin = k.dp(4) })
    return column
}

private class Perforation(private val kit: Kit) : View(kit.context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = kit.dp(1.5f).toFloat()
        color = kit.p.line
        pathEffect = DashPathEffect(floatArrayOf(kit.dp(5f).toFloat(), kit.dp(4f).toFloat()), 0f)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawLine(width / 2f, kit.dp(8f).toFloat(), width / 2f, height - kit.dp(8f).toFloat(), paint)
    }
}

fun expiryText(coupon: Coupon, now: Long): String {
    if (coupon.usedAt > 0) return SimpleDateFormat("M月d日 HH:mm 用掉", Locale.CHINA).format(Date(coupon.usedAt))
    val left = coupon.expiresAt - now
    if (left <= 0) return "过期了"
    val hours = left / 3_600_000L
    return when {
        hours >= 48 -> "还剩 ${hours / 24} 天"
        hours >= 1 -> "还剩 $hours 小时"
        else -> "还剩 ${left / 60_000L + 1} 分钟"
    }
}

/** 一张券：左边票根写时长，虚线撕口，右边写给哪些应用、还剩多久 */
internal fun MainActivity.ticket(coupon: Coupon, action: String?, onAction: () -> Unit): LinearLayout {
    val k = kit
    val now = System.currentTimeMillis()
    val live = coupon.usable(now)
    val card = k.row().apply { background = k.shape(k.p.surface, 16f, k.p.line) }
    val stub = k.column().apply {
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            setColor(if (live) k.p.accentSoft else k.p.line)
            val r = k.dp(16f).toFloat()
            cornerRadii = floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
        }
    }
    stub.addView(k.text("${coupon.minutes}", 26f, if (live) k.p.accent else k.p.muted, true).apply { gravity = Gravity.CENTER })
    stub.addView(k.muted("分钟", 11f).apply { gravity = Gravity.CENTER })
    card.addView(stub, LinearLayout.LayoutParams(k.dp(72), -1))
    card.addView(Perforation(k), LinearLayout.LayoutParams(k.dp(8), -1))
    val words = k.column().apply { setPadding(k.dp(8), k.dp(12), k.dp(8), k.dp(12)) }
    words.addView(k.text(coupon.title, 16f, if (live) k.p.ink else k.p.muted, true))
    val who = if (coupon.scope == "all") "全部受管应用" else Apps.label(this, coupon.scope)
    words.addView(k.muted("$who · ${expiryText(coupon, now)}", 12f))
    if (coupon.reason.isNotEmpty()) words.addView(k.muted(coupon.reason, 12f))
    card.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
    if (action != null && live) {
        val button = k.chip(action, k.p.onBrand, k.p.brand).apply {
            textSize = 14f
            setPadding(k.dp(16), k.dp(8), k.dp(16), k.dp(8))
            setOnClickListener { onAction() }
        }
        E2E.mark(button, "券-$action")
        card.addView(button, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = k.dp(12) })
    }
    return card
}

internal fun MainActivity.confirmUse(coupon: Coupon) {
    val who = if (coupon.scope == "all") "全部受管应用" else Apps.label(this, coupon.scope)
    AlertDialog.Builder(this)
        .setTitle("用「${coupon.title}」？")
        .setMessage("$who 放行 ${RuleEngine.duration(coupon.minutes)}，从现在开始算，用了就作废。")
        .setPositiveButton("使用") { _, _ ->
            try {
                Guard.use(this, coupon.id)
                toast("放行中")
            } catch (e: Codes.Invalid) {
                toast(e.message ?: "用不了")
            }
            render()
        }
        .setNegativeButton("留着", null)
        .show()
}

/** 实时看后台屏：一秒多刷新一帧 */
internal fun MainActivity.viewBackground() {
    val k = kit
    val image = ImageView(this).apply {
        adjustViewBounds = true
        setBackgroundColor(Color.BLACK)
        minimumHeight = k.dp(420)
    }
    val handler = Handler(Looper.getMainLooper())
    var showing = true
    val loop = object : Runnable {
        override fun run() {
            if (!showing) return
            thread(name = "anshou-view") {
                val jpg = runCatching { VirtualScreen.frame(applicationContext, 540, 60) }.getOrNull()
                val bitmap = jpg?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
                handler.post {
                    if (bitmap != null) image.setImageBitmap(bitmap)
                    if (showing) handler.postDelayed(this, 1200)
                }
            }
        }
    }
    val title = if (VirtualScreen.open) "后台屏 · ${Apps.label(this, VirtualScreen.app)}" else "后台屏没开"
    AlertDialog.Builder(this)
        .setTitle(title)
        .setView(image)
        .setPositiveButton("收起", null)
        .setNegativeButton("停止") { _, _ -> stopAi() }
        .setOnDismissListener { showing = false }
        .show()
    if (VirtualScreen.open) handler.post(loop)
}

internal fun MainActivity.stopAi() {
    com.zjh1934.phoneguard.data.Store.stoppedUntil = System.currentTimeMillis() + 5 * 60_000L
    VirtualScreen.closeAsync(this)
    com.zjh1934.phoneguard.GuardAccessibilityService.instance?.presence?.hide()
    com.zjh1934.phoneguard.data.EventLog.add("ai", "他点了停止")
    toast("已停，5 分钟内 AI 不再操作")
    render()
}
