package com.zjh1934.phoneguard.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** 24 小时表盘：琥珀色的弧是今天会拦的时段，红色是专注，圆点是现在。 */
class DialView(private val kit: Kit) : View(kit.context) {
    var arcs: List<Pair<Int, Int>> = emptyList()
    var focus: Pair<Int, Int>? = null
    var now = 0
    var word = ""
    var line = ""
    var wordColor = kit.p.ink

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun angle(minute: Int) = Math.toRadians(minute / 4.0 - 90.0)

    override fun onDraw(canvas: Canvas) {
        val p = kit.p
        val cx = width / 2f
        val cy = height / 2f
        val stroke = kit.dp(18f).toFloat()
        val radius = min(width, height) / 2f - stroke / 2 - kit.dp(8f)
        val ring = RectF(cx - radius, cy - radius, cx + radius, cy + radius)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.strokeCap = Paint.Cap.BUTT
        paint.color = p.line
        canvas.drawArc(ring, 0f, 360f, false, paint)
        paint.color = p.accent
        arcs.forEach { (a, b) -> canvas.drawArc(ring, a / 4f - 90f, (b - a) / 4f, false, paint) }
        focus?.let { (a, b) ->
            val sweep = ((b - a + 1440) % 1440) / 4f
            paint.color = p.block
            canvas.drawArc(ring, a / 4f - 90f, sweep, false, paint)
        }

        // 小时刻度
        paint.strokeWidth = kit.dp(1.2f).toFloat()
        paint.color = p.muted
        val inner = radius - stroke / 2 - kit.dp(6f)
        for (h in 0 until 24) {
            val a = angle(h * 60)
            val len = if (h % 6 == 0) kit.dp(7f) else kit.dp(3f)
            canvas.drawLine(
                cx + (inner * cos(a)).toFloat(), cy + (inner * sin(a)).toFloat(),
                cx + ((inner - len) * cos(a)).toFloat(), cy + ((inner - len) * sin(a)).toFloat(), paint,
            )
        }
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = kit.dp(11f).toFloat()
        paint.typeface = Typeface.DEFAULT
        val label = inner - kit.dp(19f)
        for (h in listOf(0, 6, 12, 18)) {
            val a = angle(h * 60)
            canvas.drawText(
                h.toString(), cx + (label * cos(a)).toFloat(),
                cy + (label * sin(a)).toFloat() + paint.textSize / 3, paint,
            )
        }

        // 现在
        val a = angle(now)
        val dx = cx + (radius * cos(a)).toFloat()
        val dy = cy + (radius * sin(a)).toFloat()
        paint.color = p.bg
        canvas.drawCircle(dx, dy, stroke * 0.62f, paint)
        paint.color = p.ink
        canvas.drawCircle(dx, dy, stroke * 0.4f, paint)

        // 中间的字
        paint.color = wordColor
        paint.textSize = kit.dp(34f).toFloat()
        paint.typeface = Typeface.create(Typeface.DEFAULT, 700, false)
        canvas.drawText(word, cx, cy + kit.dp(6f), paint)
        paint.color = p.muted
        paint.textSize = kit.dp(13f).toFloat()
        paint.typeface = Typeface.DEFAULT
        canvas.drawText(line, cx, cy + kit.dp(32f), paint)
        contentDescription = "$word，$line"
    }
}
