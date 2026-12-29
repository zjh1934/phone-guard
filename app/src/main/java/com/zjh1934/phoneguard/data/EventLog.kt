package com.zjh1934.phoneguard.data

import android.content.Context
import org.json.JSONObject
import java.io.File

/** 事件流水：拦截、规则、口令、遥控、系统。只记做了什么，不记聊天内容。 */
object EventLog {
    private var file: File? = null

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
            .put("m", message)
        runCatching {
            f.appendText(line.toString() + "\n")
            if (f.length() > 300_000) f.writeText(f.readLines().takeLast(1000).joinToString("\n", postfix = "\n"))
        }
    }

    @Synchronized
    fun all(): List<JSONObject> {
        val f = file ?: return emptyList()
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
    }

    fun since(seq: Long, limit: Int): List<JSONObject> = all().filter { it.optLong("seq") > seq }.take(limit)

    fun recent(n: Int): List<JSONObject> = all().takeLast(n).reversed()
}
