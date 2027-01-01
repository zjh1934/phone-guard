package com.zjh1934.phoneguard.ui

import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import com.zjh1934.phoneguard.MainActivity
import com.zjh1934.phoneguard.core.RuleEngine
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.Apps
import com.zjh1934.phoneguard.guard.E2E
import com.zjh1934.phoneguard.guard.Guard
import kotlin.concurrent.thread

/** 应用分两组：受管的在上面（带底色、开关开着），其他在下面。 */
internal fun MainActivity.appsPage(): View {
    val k = kit
    val col = k.column().apply { setPadding(k.dp(16), k.dp(10), k.dp(16), 0) }
    col.addView(k.text("应用", 26f, bold = true).apply { setPadding(k.dp(4), 0, 0, 0) })
    col.addView(
        k.muted("开关开着的受管，规则生效时拦。微信、支付宝、电话、短信、地图永远不拦，不列出来。", 12f)
            .apply { setPadding(k.dp(4), k.dp(2), k.dp(4), k.dp(6)) },
    )

    val apps = appCache
    if (apps == null) {
        col.addView(k.muted("正在读应用列表…").apply { setPadding(k.dp(4), k.dp(8), 0, 0) })
        loadApps()
        return col
    }
    val managed = Store.managed
    val used = Guard.usageToday(this)
    val byUse = compareByDescending<Apps.App> { used[it.pkg] ?: 0L }.thenBy { it.label }
    val on = apps.filter { it.id in managed }.sortedWith(byUse)
    val off = apps.filter { it.id !in managed }.sortedWith(byUse)
    val rows: List<Any> = listOf("受管 ${on.size}") + on + listOf("不管 ${off.size}") + off
    val max = used.values.maxOrNull()?.coerceAtLeast(1L) ?: 1L

    val list = ListView(this).apply {
        divider = null
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        setPadding(0, 0, 0, k.dp(24))
    }
    list.adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (rows[position] is String) 0 else 1
        override fun isEnabled(position: Int) = rows[position] !is String

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = rows[position]
            if (row is String) return k.section(row).apply { setPadding(k.dp(4), k.dp(14), 0, k.dp(6)) }
            val app = row as Apps.App
            val selected = app.id in managed
            val line = k.row().apply {
                setPadding(k.dp(10), k.dp(9), k.dp(8), k.dp(9))
                if (selected) background = k.shape(k.p.accentSoft, 14f)
            }
            line.addView(ImageView(this@appsPage).apply { setImageDrawable(iconCache[app.id]) }, LinearLayout.LayoutParams(k.dp(40), k.dp(40)))
            val words = k.column()
            words.addView(
                k.text(app.label, 15f, bold = selected).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
            val ms = used[app.pkg] ?: 0L
            val note = when {
                app.id == Apps.FINDER -> "只拦视频号，聊天照常"
                ms >= 60_000L -> "今天 ${RuleEngine.duration((ms / 60_000L).toInt())}"
                else -> "今天没用"
            }
            words.addView(k.muted(note, 12f))
            if (ms >= 60_000L && app.id != Apps.FINDER) {
                val bar = LinearLayout(this@appsPage)
                val share = (ms.toFloat() / max).coerceIn(0.03f, 1f)
                bar.addView(View(this@appsPage).apply { background = k.shape(k.p.accent, 2f) }, LinearLayout.LayoutParams(0, -1, share))
                bar.addView(View(this@appsPage), LinearLayout.LayoutParams(0, -1, 1f - share))
                words.addView(bar, LinearLayout.LayoutParams(-1, k.dp(3)).apply { topMargin = k.dp(3) })
            }
            line.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = k.dp(12); marginEnd = k.dp(10) })
            val toggle = k.switch(selected) { toggle(app, it) }
            toggle.isFocusable = false
            E2E.mark(toggle, "应用-${app.label}")
            line.addView(toggle)
            return line
        }
    }
    list.setOnItemClickListener { _, _, position, _ ->
        val app = rows[position] as? Apps.App ?: return@setOnItemClickListener
        toggle(app, app.id !in Store.managed)
    }
    col.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
    list.setSelectionFromTop(listPosition, listOffset)
    list.setOnScrollListener(object : android.widget.AbsListView.OnScrollListener {
        override fun onScrollStateChanged(view: android.widget.AbsListView?, state: Int) = Unit
        override fun onScroll(view: android.widget.AbsListView, first: Int, visible: Int, total: Int) {
            listPosition = first
            listOffset = view.getChildAt(0)?.top ?: 0
        }
    })
    return col
}

private fun MainActivity.loadApps() {
    thread(name = "anshou-apps") {
        val context = applicationContext
        val never = Apps.neverBlock(context)
        val list = Apps.launchables(context).filter { it.id !in never && !Apps.isMuse(it.id) }
        val icons = list.associate { it.id to Apps.icon(context, it.id) }
        runOnUiThread {
            iconCache.putAll(icons)
            appCache = list
            if (page == "apps") render()
        }
    }
}

private fun MainActivity.toggle(app: Apps.App, on: Boolean) {
    val id = app.id
    if (on == (id in Store.managed)) return
    if (on) {
        Store.managed = Store.managed + id
        EventLog.add("ui", "他把${app.label}设为受管")
    } else {
        // 拦截时段里不能自己移出名单：放行走卡券或向 AI 申请
        if (RuleEngine.window(Guard.facts(this), Store.rules) != null) {
            toast("现在是拦截时段，放行走卡券或向 AI 申请")
            render()
            return
        }
        Store.managed = Store.managed - id
        EventLog.add("ui", "他把${app.label}移出了受管名单")
    }
}
