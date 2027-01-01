package com.zjh1934.phoneguard.guard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.remote.VirtualScreen
import kotlin.math.abs

/**
 * AI 操作时屏幕侧边的悬浮形象：可拖动，点一下出「收起 / 停止」。
 * 形象由控制端下发（presence.webp / gif / png / mp4），没下发时是一个安静的小圆环。
 */
class Presence(private val service: GuardAccessibilityService) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var view: LinearLayout? = null
    private var lastPing = 0L
    private var folded = false

    /** AI 每动一下调用一次（任意线程） */
    fun ping() {
        main.post {
            val now = SystemClock.elapsedRealtime()
            if (now - lastPing > IDLE_MS) folded = false
            lastPing = now
            if (Store.presence && !folded) show()
        }
    }

    fun tick() {
        if (view != null && SystemClock.elapsedRealtime() - lastPing > IDLE_MS) hide()
    }

    fun hide() {
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
    }

    private fun stop() {
        Store.stoppedUntil = System.currentTimeMillis() + 5 * 60_000L
        VirtualScreen.closeAsync(service)
        EventLog.add("ai", "他点了停止")
        hide()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun show() {
        if (view != null) return
        fun dp(v: Float) = Ui.dp(service, v)
        val row = LinearLayout(service).apply { gravity = Gravity.CENTER_VERTICAL }
        val menu = Ui.column(service).apply { visibility = View.GONE }
        val fold = Ui.pill(service, "收起", Color.rgb(41, 56, 52), Color.WHITE) {
            folded = true
            hide()
        }
        val halt = Ui.pill(service, "停止", Color.rgb(184, 67, 47), Color.WHITE) { stop() }
        E2E.mark(halt, "停止")
        menu.addView(fold)
        menu.addView(halt, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8f) })
        row.addView(menu, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8f) })
        val figure = figure(service)
        E2E.mark(figure, "形象")
        row.addView(figure, LinearLayout.LayoutParams(dp(72f), dp(96f)))

        val params = WindowManager.LayoutParams(
            -2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT,
        )
        params.gravity = Gravity.TOP or Gravity.END
        params.x = dp(4f)
        params.y = service.resources.displayMetrics.heightPixels / 3
        var startX = 0f
        var startY = 0f
        var originX = 0
        var originY = 0
        var moved = false
        figure.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    originX = params.x
                    originY = params.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startX
                    val dy = event.rawY - startY
                    if (abs(dx) > dp(6f) || abs(dy) > dp(6f)) moved = true
                    if (moved) {
                        params.x = (originX - dx).toInt()
                        params.y = (originY + dy).toInt()
                        runCatching { wm.updateViewLayout(row, params) }
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) {
                    menu.visibility = if (menu.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                }
            }
            true
        }
        if (runCatching { wm.addView(row, params) }.isSuccess) view = row
    }

    private fun figure(context: Context): View {
        val dir = Media.dir(context)
        val file = dir.listFiles { f -> f.name.startsWith("presence.") && !f.name.endsWith(".part") }?.firstOrNull()
        val rounded = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) =
                outline.setRoundRect(0, 0, v.width, v.height, Ui.dp(context, 18f).toFloat())
        }
        if (file != null && file.extension == "mp4") {
            return VideoStage(context).apply {
                play(Clip(null, file, muted = true, loop = true, then = null))
                outlineProvider = rounded
                clipToOutline = true
            }
        }
        if (file != null) {
            val drawable = runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) }.getOrNull()
            if (drawable != null) {
                return ImageView(context).apply {
                    setImageDrawable(drawable)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    (drawable as? AnimatedImageDrawable)?.start()
                }
            }
        }
        return Orb(context)
    }

    private class Orb(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val r = width * 0.36f
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(230, 23, 59, 57)
            canvas.drawCircle(cx, cy, r, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = width * 0.07f
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = Color.rgb(240, 168, 64)
            val turn = (SystemClock.uptimeMillis() % 2400L) * 360f / 2400f
            canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), turn, 100f, false, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.textSize = width * 0.24f
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText("AI", cx, cy + paint.textSize * 0.35f, paint)
            postInvalidateDelayed(40)
        }
    }

    private companion object {
        const val IDLE_MS = 90_000L
    }
}
