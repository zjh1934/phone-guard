package com.zjh1934.phoneguard.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import com.zjh1934.phoneguard.MainActivity
import com.zjh1934.phoneguard.core.RuleEngine
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.Apps
import com.zjh1934.phoneguard.guard.Guard
import kotlin.concurrent.thread

internal fun MainActivity.appsPage(): View {
    val k = kit
    val col = k.column().apply { setPadding(k.dp(14), k.dp(10), k.dp(14), 0) }
    col.addView(k.text("应用", 26f, bold = true).apply { setPadding(k.dp(8), 0, 0, 0) })

    val apps = appCache
    if (apps == null) {
        col.addView(k.muted("正在读应用列表…").apply { setPadding(k.dp(8), k.dp(8), 0, 0) })
        loadApps()
        return col
    }
    val managed = Store.managed
    val allowed = Store.allowed
    val on = apps.count { it.id in managed && it.id !in allowed }
    col.addView(
        k.muted("带圈的 $on 个受管，规则生效时才拦。点图标切换。\n微信、支付宝、电话、短信、地图永远不拦，这里不列。")
            .apply { setPadding(k.dp(8), k.dp(4), k.dp(8), k.dp(6)) },
    )
    val used = Guard.usageToday(this)
    val grid = GridView(this).apply {
        numColumns = 4
        verticalSpacing = k.dp(14)
        setPadding(0, k.dp(8), 0, k.dp(24))
        clipToPadding = false
        isVerticalScrollBarEnabled = false
        selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
    }
    grid.adapter = object : BaseAdapter() {
        override fun getCount() = apps.size
        override fun getItem(position: Int) = apps[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val app = apps[position]
            val selected = app.id in managed && app.id !in allowed
            val cell = k.column().apply { gravity = Gravity.CENTER_HORIZONTAL }
            val ring = FrameLayout(this@appsPage).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (selected) {
                        setColor(k.p.accentSoft)
                        setStroke(k.dp(2.5f), k.p.accent)
                    } else {
                        setColor(Color.TRANSPARENT)
                    }
                }
            }
            val icon = ImageView(this@appsPage).apply { setImageDrawable(iconCache[app.id]) }
            ring.addView(icon, FrameLayout.LayoutParams(k.dp(44), k.dp(44), Gravity.CENTER))
            cell.addView(ring, LinearLayout.LayoutParams(k.dp(62), k.dp(62)))
            cell.addView(
                k.text(app.label, 12f).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    setPadding(k.dp(2), k.dp(4), k.dp(2), 0)
                },
                LinearLayout.LayoutParams(-1, -2),
            )
            val minutes = ((used[app.pkg] ?: 0L) / 60_000L).toInt()
            val sub = when {
                app.id == Apps.FINDER -> "只拦视频号"
                app.id in allowed && app.id in managed -> "已放行"
                minutes > 0 -> RuleEngine.duration(minutes)
                else -> ""
            }
            cell.addView(k.muted(sub, 10.5f).apply { gravity = Gravity.CENTER })
            return cell
        }
    }
    grid.setOnItemClickListener { _, _, position, _ ->
        gridPosition = grid.firstVisiblePosition
        toggle(apps[position])
    }
    col.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
    grid.setSelection(gridPosition)
    return col
}

private fun MainActivity.loadApps() {
    thread(name = "anshou-apps") {
        val context = applicationContext
        val never = Apps.neverBlock(context)
        val used = Guard.usageToday(context)
        val managed = Store.managed
        val list = Apps.launchables(context)
            .filter { it.id !in never && !Apps.isMuse(it.id) }
            .sortedWith(
                compareByDescending<Apps.App> { it.id in managed }
                    .thenByDescending { used[it.pkg] ?: 0L }
                    .thenBy { it.label },
            )
        val icons = list.associate { it.id to Apps.icon(context, it.id) }
        runOnUiThread {
            iconCache.putAll(icons)
            appCache = list
            if (page == "apps") render()
        }
    }
}

private fun MainActivity.toggle(app: Apps.App) {
    val id = app.id
    if (id in Store.managed && id !in Store.allowed) {
        val window = RuleEngine.window(Guard.facts(this), Store.rules) != null
        Store.allowed = Store.allowed + id
        EventLog.add("rule", "他放行了${app.label}" + if (window) "（当时是拦截时段）" else "")
        toast("${app.label}：放行")
    } else {
        Store.allowed = Store.allowed - id
        Store.managed = Store.managed + id
        EventLog.add("rule", "${app.label} 设为受管")
        toast("${app.label}：受管")
    }
}
