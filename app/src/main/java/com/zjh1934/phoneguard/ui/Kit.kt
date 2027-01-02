package com.zjh1934.phoneguard.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/** 颜色：夜里守着的一盏灯 —— 深青底色，琥珀色表示「正在守」，青绿表示「放行」。 */
class Palette(val dark: Boolean) {
    private fun c(light: Long, night: Long) = (if (dark) night else light).toInt()

    val bg = c(0xFFF2F5F3, 0xFF0C1514)
    val surface = c(0xFFFFFFFF, 0xFF15211F)
    val ink = c(0xFF12211F, 0xFFE8F0ED)
    val muted = c(0xFF5F706C, 0xFF8FA29E)
    val line = c(0xFFDDE4E0, 0xFF223230)
    val brand = c(0xFF173B39, 0xFF9FD3C7)
    val onBrand = c(0xFFFFFFFF, 0xFF0C1514)
    val accent = c(0xFFD4861C, 0xFFF0A840)
    val accentSoft = c(0xFFFBEBD0, 0xFF33270F)
    val safe = c(0xFF2F7D62, 0xFF5BC49A)
    val safeSoft = c(0xFFDCEFE6, 0xFF143026)
    val block = c(0xFFB8432F, 0xFFE8735F)
}

enum class Tone { PRIMARY, SOFT, PLAIN, DANGER }

class Kit(val context: Context) {
    val p = Palette(
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES,
    )

    fun dp(v: Float): Int = (v * context.resources.displayMetrics.density + 0.5f).toInt()
    fun dp(v: Int): Int = dp(v.toFloat())

    fun shape(color: Int, radius: Float = 16f, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != 0) setStroke(dp(1f), stroke)
    }

    fun ripple(content: GradientDrawable?, mask: GradientDrawable? = null) =
        RippleDrawable(ColorStateList.valueOf(Color.argb(40, 120, 140, 130)), content, mask ?: content)

    fun text(value: CharSequence, size: Float = 15f, color: Int = p.ink, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            fontFeatureSettings = "tnum"
            setLineSpacing(0f, 1.15f)
            if (bold) typeface = Typeface.create(Typeface.DEFAULT, 600, false)
        }

    fun muted(value: CharSequence, size: Float = 13f) = text(value, size, p.muted)

    fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun row() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun LinearLayout.gap(height: Float) {
        addView(View(context), LinearLayout.LayoutParams(1, dp(height)))
    }

    fun section(title: String) = text(title, 13f, p.muted, true).apply { setPadding(0, dp(22f), 0, dp(6f)) }

    fun divider() = View(context).apply { setBackgroundColor(p.line) }
        .also { it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1f)) }

    fun button(label: String, tone: Tone = Tone.PRIMARY, onClick: () -> Unit): TextView {
        val (fill, ink) = when (tone) {
            Tone.PRIMARY -> p.brand to p.onBrand
            Tone.SOFT -> p.surface to p.ink
            Tone.PLAIN -> Color.TRANSPARENT to p.brand
            Tone.DANGER -> Color.TRANSPARENT to p.block
        }
        return text(label, 15f, ink, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(18f), dp(12f), dp(18f), dp(12f))
            background = ripple(shape(fill, 24f, if (tone == Tone.SOFT) p.line else 0), shape(Color.WHITE, 24f))
            setOnClickListener { onClick() }
        }
    }

    fun chip(label: String, fg: Int, bg: Int) = text(label, 12f, fg, true).apply {
        setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
        background = shape(bg, 12f)
    }

    fun switch(checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Switch(context).apply {
        isChecked = checked
        isEnabled = enabled
        thumbTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(p.accent, p.muted),
        )
        trackTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(p.accent, p.muted),
        )
        setOnCheckedChangeListener { _, value -> onChange(value) }
    }

    /** 滑杆行：标题 + 当前值 + 滑杆，松手才回调（避免拖动中反复重建页面） */
    fun sliderRow(title: String, min: Int, max: Int, value: Int, unit: String, onDone: (Int) -> Unit): LinearLayout {
        val col = column().apply { setPadding(0, dp(10f), 0, dp(10f)) }
        val head = row()
        head.addView(text(title, 16f), LinearLayout.LayoutParams(0, -2, 1f))
        val label = muted("$value$unit")
        head.addView(label)
        col.addView(head)
        col.addView(SeekBar(context).apply {
            this.max = max - min
            progress = value - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    label.text = "${progress + min}$unit"
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = onDone(bar.progress + min)
            })
        }, LinearLayout.LayoutParams(-1, -2))
        return col
    }

    /** 一行设置：左边标题和说明，右边放一个控件 */
    fun item(title: String, note: String = "", trailing: View? = null, onClick: (() -> Unit)? = null): LinearLayout {
        val row = row().apply { setPadding(0, dp(13f), 0, dp(13f)) }
        val words = column()
        words.addView(text(title, 16f))
        if (note.isNotEmpty()) words.addView(muted(note))
        row.addView(words, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        trailing?.let {
            row.addView(it, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12f) })
        }
        if (onClick != null) {
            row.background = ripple(null, shape(Color.WHITE, 12f))
            row.setOnClickListener { onClick() }
        }
        return row
    }
}
