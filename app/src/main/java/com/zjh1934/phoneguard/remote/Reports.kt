package com.zjh1934.phoneguard.remote

import android.content.Context
import android.util.Base64
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.Apps
import com.zjh1934.phoneguard.guard.Guard
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 回传给她的内容。她来取才给，手机不会偷偷往外推。 */
object Reports {
    fun build(context: Context, since: Long): JSONObject {
        val events = EventLog.since(since, 100)
        val managed = Store.managed
        val today = JSONArray()
        Guard.usageToday(context, 0).entries
            .filter { it.value >= 60_000L }
            .sortedByDescending { it.value }
            .take(15)
            .forEach { (pkg, ms) ->
                today.put(
                    JSONObject().put("app", pkg).put("label", Apps.label(context, pkg))
                        .put("min", ms / 60_000L).put("managed", pkg in managed),
                )
            }
        return JSONObject()
            .put("events", JSONArray(events))
            .put("next_since", events.lastOrNull()?.optLong("seq") ?: since)
            .put("today", today)
            .put("managed_min", Guard.usedTodayMinutes(context))
            .put("blocks_today", Store.blocksToday)
            .put("shots", takeShots(context))
    }

    /** 还没发过的抽查截图，一次最多两张 */
    private fun takeShots(context: Context): JSONArray {
        val out = JSONArray()
        val pending = File(context.filesDir, "shots").listFiles()
            ?.filter { it.name.endsWith(".jpg") && !it.name.endsWith(".sent.jpg") }
            ?.sortedByDescending { it.name }
            ?.take(2)
            .orEmpty()
        for (file in pending) {
            out.put(
                JSONObject().put("at", file.name.removeSuffix(".jpg").toLongOrNull() ?: 0L)
                    .put("jpg", Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)),
            )
            file.renameTo(File(file.parentFile, file.name.removeSuffix(".jpg") + ".sent.jpg"))
        }
        return out
    }

    /** 拦截页上点「申请」。返回给他看的一句实话。 */
    fun ask(context: Context, id: String, urgent: Boolean): String {
        val label = Apps.label(context, id)
        EventLog.add("ask", (if (urgent) "急着申请放行" else "申请放行") + " $label")
        val name = Store.herName
        val online = Store.paired && System.currentTimeMillis() - Store.linkOkAt < 10 * 60_000L
        return when {
            !Store.paired -> "还没和${name}连上，去聊天里跟她说一声"
            online -> "记下了，${name}下次来看就能看到；急的话直接去聊天里说"
            else -> "现在连不上中继，去聊天里跟${name}说一声"
        }
    }
}
