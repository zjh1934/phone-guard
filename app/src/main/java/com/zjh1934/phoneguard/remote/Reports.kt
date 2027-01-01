package com.zjh1934.phoneguard.remote

import android.content.Context
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.Apps
import com.zjh1934.phoneguard.guard.Guard
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** 回传给 AI 的内容。它来取才给，手机不会偷偷往外推。 */
object Reports {
    fun build(context: Context, since: Long): JSONObject {
        val events = EventLog.since(since, 200)
        val managed = Store.managed
        val today = JSONArray()
        Guard.usageToday(context, 0).entries
            .filter { it.value >= 60_000L }
            .sortedByDescending { it.value }
            .take(20)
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
            .put("requests", requests())
            .put("coupons", coupons())
    }

    fun requests(): JSONArray = JSONArray(
        Store.asks.filter { it.answer.isEmpty() && System.currentTimeMillis() - it.at < 24 * 3_600_000L }.map {
            JSONObject().put("id", it.id).put("app", it.app).put("label", it.label)
                .put("urgent", it.urgent).put("at", it.at)
        },
    )

    fun coupons(): JSONArray {
        val now = System.currentTimeMillis()
        return JSONArray(
            Store.coupons.takeLast(20).map {
                JSONObject().put("id", it.id).put("title", it.title).put("minutes", it.minutes)
                    .put("state", if (it.usedAt > 0) "used" else if (it.expiresAt <= now) "expired" else if (!it.claimed) "waiting_code" else "usable")
            },
        )
    }

    /** 完整日志，从 since 之后最多 1500 条（大了会自动分块传） */
    fun logs(since: Long): JSONObject {
        val events = EventLog.since(since, 1500)
        return JSONObject().put("events", JSONArray(events))
            .put("next_since", events.lastOrNull()?.optLong("seq") ?: since)
    }

    /** 拦截页或首页点「申请」。返回给他看的一句实话。 */
    fun ask(context: Context, app: String, urgent: Boolean): String {
        val label = if (app.isEmpty()) "受管应用" else Apps.label(context, app)
        val pending = Store.pendingAsk()
        if (pending != null && !urgent && System.currentTimeMillis() - pending.at < 3 * 60_000L) {
            return "刚才的申请还在等 AI 回应"
        }
        Store.asks = Store.asks + Store.Ask(UUID.randomUUID().toString().take(8), app, label, urgent, System.currentTimeMillis(), "")
        EventLog.add("ask", (if (urgent) "急着申请放行" else "申请放行") + " $label")
        val online = Store.paired && System.currentTimeMillis() - Store.linkOkAt < 2 * 60_000L
        return when {
            !Store.paired -> "还没接上 AI，去聊天里说一声"
            online -> "申请挂上了，AI 来看时就能看到"
            else -> "现在连不上，去聊天里跟 AI 说一声"
        }
    }
}
