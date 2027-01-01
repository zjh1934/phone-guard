package com.zjh1934.phoneguard.data

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 事件流水。种类：block 拦截、ask 申请、pass 卡券、rule 规则、ai 遥控、use 使用、ui 在安守里的操作、sys 系统、err 出错。
 * 只记做了什么，不记聊天内容和输入的文字。
 */
object EventLog {
    private var file: File? = null

    val KINDS = linkedMapOf(
        "block" to "拦截", "ask" to "申请", "pass" to "卡券", "rule" to "规则",
        "ai" to "AI", "use" to "使用", "ui" to "操作", "sys" to "系统", "err" to "出错",
    )

    fun init(context: Context) {
        if (file == null) file = File(context.applicationContext.filesDir, "events.jsonl")
    }

    @Synchronized
    fun add(kind: String, message: String) {
        val f = file ?: return
        val line = JSONObject()
            .put("seq", Store.nextSeq())
            .put("t", System.currentTimeMillis())
            .put("k", kind)
            .put("m", message.take(600))
        runCatching {
            f.appendText(line.toString() + "\n")
            if (f.length() > 900_000) f.writeText(f.readLines().takeLast(3000).joinToString("\n", postfix = "\n"))
        }
    }

    @Synchronized
    fun all(): List<JSONObject> {
        val f = file ?: return emptyList()
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
    }

    fun since(seq: Long, limit: Int): List<JSONObject> = all().filter { it.optLong("seq") > seq }.take(limit)

    fun markdown(header: String): String {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
        val time = SimpleDateFormat("HH:mm:ss", Locale.CHINA)
        val out = StringBuilder("# 安守日志\n\n").append(header).append('\n')
        var last = ""
        for (e in all()) {
            val at = Date(e.optLong("t"))
            val d = day.format(at)
            if (d != last) {
                out.append("\n## ").append(d).append("\n\n")
                last = d
            }
            val kind = KINDS[e.optString("k")] ?: e.optString("k")
            out.append("- ").append(time.format(at)).append(" [").append(kind).append("] ")
                .append(e.optString("m").replace('\n', ' ')).append('\n')
        }
        return out.toString()
    }
}
