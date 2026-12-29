package com.zjh1934.phoneguard.core

import org.json.JSONArray
import org.json.JSONObject

/** 规则的 JSON 形式（存盘、遥控下发共用）：days 用 1=周一 … 7=周日，时间用 HH:MM。 */
object RulesJson {
    fun parseTime(text: String): Int {
        val parts = text.trim().split(":")
        require(parts.size == 2) { "时间要写成 HH:MM" }
        val h = parts[0].toInt()
        val m = parts[1].toInt()
        require((h in 0..23 && m in 0..59) || (h == 24 && m == 0)) { "时间超出范围：$text" }
        return h * 60 + m
    }

    fun schedule(o: JSONObject, byHer: Boolean, index: Int): Schedule {
        var days = 0
        val arr = o.optJSONArray("days")
        if (arr == null || arr.length() == 0) {
            days = 127
        } else {
            for (i in 0 until arr.length()) {
                val d = arr.getInt(i)
                require(d in 1..7) { "星期要写 1 到 7" }
                days = days or (1 shl (d - 1))
            }
        }
        return Schedule(
            id = o.optString("id").ifEmpty { "s$index-${System.nanoTime() % 1_000_000}" },
            name = o.optString("name").ifEmpty { "时段" },
            days = days,
            startMin = parseTime(o.getString("start")) % 1440,
            endMin = parseTime(o.getString("end")),
            on = o.optBoolean("on", true),
            byHer = o.optBoolean("byHer", byHer),
        )
    }

    fun toJson(s: Schedule): JSONObject = JSONObject()
        .put("id", s.id)
        .put("name", s.name)
        .put("days", JSONArray((1..7).filter { s.dayOn(it - 1) }))
        .put("start", RuleEngine.hm(s.startMin))
        .put("end", RuleEngine.hm(s.endMin))
        .put("on", s.on)
        .put("byHer", s.byHer)

    fun rules(o: JSONObject): Rules {
        val arr = o.optJSONArray("schedules")
        val list = if (arr == null) emptyList() else (0 until arr.length()).map {
            schedule(arr.getJSONObject(it), false, it)
        }
        return Rules(
            schedules = list,
            dailyLimitMin = o.optInt("limit", 0),
            limitByHer = o.optBoolean("limitByHer", false),
            focusUntil = o.optLong("focusUntil", 0L),
            focusByHer = o.optBoolean("focusByHer", false),
        )
    }

    fun toJson(r: Rules): JSONObject = JSONObject()
        .put("schedules", JSONArray(r.schedules.map { toJson(it) }))
        .put("limit", r.dailyLimitMin)
        .put("limitByHer", r.limitByHer)
        .put("focusUntil", r.focusUntil)
        .put("focusByHer", r.focusByHer)
}
