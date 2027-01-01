package com.zjh1934.phoneguard.ui

import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import com.zjh1934.phoneguard.BuildConfig
import com.zjh1934.phoneguard.MainActivity
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.guard.E2E
import com.zjh1934.phoneguard.sys.Setup
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 日志单独一页：按类别筛，导出成 MD 文件，或直接发给 AI。 */
internal fun MainActivity.logPage(): View {
    val k = kit
    val col = k.column().apply { setPadding(k.dp(16), k.dp(10), k.dp(16), 0) }
    val head = k.row()
    head.addView(
        k.text("‹ ", 26f, k.p.brand, true).apply { setOnClickListener { show("ai") } },
    )
    head.addView(k.text("日志", 24f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
    col.addView(head)

    val chips = k.row()
    (listOf("" to "全部") + EventLog.KINDS.toList()).forEach { (kind, label) ->
        val selected = kind == logFilter
        chips.addView(
            k.chip(label, if (selected) k.p.onBrand else k.p.ink, if (selected) k.p.brand else k.p.line).apply {
                textSize = 13f
                setPadding(k.dp(12), k.dp(6), k.dp(12), k.dp(6))
                setOnClickListener {
                    logFilter = kind
                    render()
                }
            },
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = k.dp(6) },
        )
    }
    col.addView(
        HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        },
        LinearLayout.LayoutParams(-1, -2).apply { topMargin = k.dp(8); bottomMargin = k.dp(6) },
    )

    val events = EventLog.all().filter { logFilter.isEmpty() || it.optString("k") == logFilter }.asReversed()
    val time = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
    val list = ListView(this).apply { isVerticalScrollBarEnabled = true }
    list.adapter = object : BaseAdapter() {
        override fun getCount() = events.size
        override fun getItem(position: Int): JSONObject = events[position]
        override fun getItemId(position: Int) = events[position].optLong("seq")
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val e = events[position]
            val row = k.column().apply { setPadding(k.dp(4), k.dp(7), k.dp(4), k.dp(7)) }
            val kind = e.optString("k")
            row.addView(k.muted("${time.format(Date(e.optLong("t")))} · ${EventLog.KINDS[kind] ?: kind}", 11f))
            row.addView(k.text(e.optString("m"), 13.5f, if (kind == "err") k.p.block else k.p.ink))
            return row
        }
    }
    col.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
    if (events.isEmpty()) col.addView(k.muted("这一类还没有记录。"))

    val actions = k.row().apply { setPadding(0, k.dp(8), 0, k.dp(8)) }
    val export = k.button("导出 MD", Tone.SOFT) {
        val uri = export()
        toast(if (uri != null) "存到「下载/安守」了" else "导出失败")
    }
    E2E.mark(export, "导出")
    actions.addView(export, LinearLayout.LayoutParams(0, -2, 1f))
    actions.addView(
        k.button("发给 AI") { share() },
        LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = k.dp(10) },
    )
    col.addView(actions)
    return col
}

private fun MainActivity.export(): Uri? = runCatching {
    val header = "版本 ${BuildConfig.VERSION_NAME} · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}\n\n" +
        "权限状态：${Setup.health(this)}\n"
    val name = "anshou-log-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".md"
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, name)
        put(MediaStore.Downloads.MIME_TYPE, "text/markdown")
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/安守")
    }
    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
    contentResolver.openOutputStream(uri)!!.use { it.write(EventLog.markdown(header).toByteArray()) }
    EventLog.add("ui", "导出了日志 $name")
    uri
}.getOrNull()

private fun MainActivity.share() {
    val uri = export() ?: run {
        toast("导出失败")
        return
    }
    val intent = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, "安守日志")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    openSettings(Intent.createChooser(intent, "发给 AI"))
}
