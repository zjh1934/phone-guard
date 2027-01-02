package com.zjh1934.phoneguard.guard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/** 浮层（拦截页、遥控提示）用的小部件，固定深色。 */
object Ui {
    fun dp(context: Context, value: Float): Int = (value * context.resources.displayMetrics.density + 0.5f).toInt()

    fun shape(color: Int, radius: Float, strokeColor: Int = 0, strokeWidth: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (strokeWidth > 0) setStroke(strokeWidth, strokeColor)
    }

    fun ripple(content: GradientDrawable) =
        RippleDrawable(ColorStateList.valueOf(Color.argb(60, 255, 255, 255)), content, null)

    fun text(context: Context, value: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
        }

    /** 两个字的圆钮 */
    fun round(context: Context, label: String, fill: Int, onClick: () -> Unit) =
        text(context, label, 18f, Color.WHITE, true).apply {
            contentDescription = label
            gravity = Gravity.CENTER
            background = ripple(shape(fill, dp(context, 40f).toFloat(), Color.WHITE, dp(context, 1.5f)))
            setOnClickListener { onClick() }
            E2E.mark(this, label)
        }

    fun pill(context: Context, label: String, fill: Int, textColor: Int, onClick: () -> Unit) =
        text(context, label, 16f, textColor, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(context, 20f), dp(context, 12f), dp(context, 20f), dp(context, 12f))
            background = ripple(shape(fill, dp(context, 24f).toFloat()))
            setOnClickListener { onClick() }
        }

    fun column(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
}
