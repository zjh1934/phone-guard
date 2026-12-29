package com.zjh1934.phoneguard.core

/** 拦截判定的纯逻辑：不依赖 Android，单元测试直接覆盖。默认结果永远是放行。 */

data class Schedule(
    val id: String,
    val name: String,
    val days: Int,        // bit0=周一 … bit6=周日（指开始那天）
    val startMin: Int,    // 0..1439
    val endMin: Int,      // 0..1439；start > end 表示跨夜
    val on: Boolean,
    val byHer: Boolean,
) {
    fun dayOn(day: Int) = days and (1 shl day) != 0

    /** 在 day（0=周一）的 minute 是否处于时段内 */
    fun activeAt(day: Int, minute: Int): Boolean = when {
        !on || startMin == endMin -> false
        startMin < endMin -> dayOn(day) && minute >= startMin && minute < endMin
        else -> (dayOn(day) && minute >= startMin) || (dayOn((day + 6) % 7) && minute < endMin)
    }

    /** 从 minute 起还有多少分钟结束（仅在 activeAt 为真时有意义） */
    fun minutesLeft(minute: Int): Int =
        if (minute < endMin) endMin - minute else 1440 - minute + endMin
}

data class Rules(
    val schedules: List<Schedule> = emptyList(),
    val dailyLimitMin: Int = 0,          // 0 = 不限
    val limitByHer: Boolean = false,
    val focusUntil: Long = 0L,
    val focusByHer: Boolean = false,
)

/** 临时放行。scope 为 "all" 或应用标识 */
data class Grant(val scope: String, val until: Long, val why: String)

enum class Why { SAFE, USER_ALLOWED, NOT_MANAGED, PAUSED, GRANTED, FREE, FOCUS, SCHEDULE, LIMIT }

data class Decision(val blocked: Boolean, val why: Why, val until: Long = 0L, val name: String = "")

data class Facts(
    val now: Long,
    val day: Int,            // 0=周一
    val minute: Int,         // 当天第几分钟
    val neverBlock: Set<String>,
    val allowed: Set<String>,
    val managed: Set<String>,
    val grants: List<Grant>,
    val pauseUntil: Long,
    val usedTodayMin: Int,
)

object RuleEngine {

    fun decide(id: String, f: Facts, r: Rules): Decision {
        if (id.isEmpty() || id in f.neverBlock) return Decision(false, Why.SAFE)
        if (id in f.allowed) return Decision(false, Why.USER_ALLOWED)
        if (id !in f.managed) return Decision(false, Why.NOT_MANAGED)
        if (f.pauseUntil > f.now) return Decision(false, Why.PAUSED, f.pauseUntil)
        f.grants.filter { it.until > f.now && (it.scope == "all" || it.scope == id) }
            .maxByOrNull { it.until }
            ?.let { return Decision(false, Why.GRANTED, it.until, it.why) }
        return window(f, r) ?: Decision(false, Why.FREE)
    }

    /** 当前是否处于「会拦」的状态（与具体应用无关）。null 表示没有任何规则生效 */
    fun window(f: Facts, r: Rules): Decision? {
        if (r.focusUntil > f.now) return Decision(true, Why.FOCUS, r.focusUntil, "专注")
        r.schedules.filter { it.activeAt(f.day, f.minute) }
            .maxByOrNull { it.minutesLeft(f.minute) }
            ?.let { return Decision(true, Why.SCHEDULE, f.now + it.minutesLeft(f.minute) * 60_000L, it.name) }
        if (r.dailyLimitMin > 0 && f.usedTodayMin >= r.dailyLimitMin) {
            return Decision(true, Why.LIMIT, f.now + (1440 - f.minute) * 60_000L, "今日时长用完")
        }
        return null
    }

    /** 距离下一个时段开始还有几分钟；一周内没有返回 null */
    fun minutesToNextStart(day: Int, minute: Int, r: Rules): Pair<Int, Schedule>? {
        var best: Pair<Int, Schedule>? = null
        for (s in r.schedules) {
            if (!s.on || s.startMin == s.endMin) continue
            for (offset in 0..7) {
                if (!s.dayOn((day + offset) % 7)) continue
                val delta = offset * 1440 + s.startMin - minute
                if (delta <= 0) continue
                if (best == null || delta < best.first) best = delta to s
                break
            }
        }
        return best
    }

    /** 表盘用：今天 0–24 点内会拦的区间（分钟） */
    fun todayArcs(day: Int, r: Rules): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        for (s in r.schedules) {
            if (!s.on || s.startMin == s.endMin) continue
            if (s.startMin < s.endMin) {
                if (s.dayOn(day)) out.add(s.startMin to s.endMin)
            } else {
                if (s.dayOn(day)) out.add(s.startMin to 1440)
                if (s.dayOn((day + 6) % 7) && s.endMin > 0) out.add(0 to s.endMin)
            }
        }
        return out
    }

    fun hm(minute: Int): String = "%02d:%02d".format(minute / 60, minute % 60)

    fun duration(minutes: Int): String = when {
        minutes < 60 -> "$minutes 分钟"
        minutes % 60 == 0 -> "${minutes / 60} 小时"
        else -> "${minutes / 60} 小时 ${minutes % 60} 分"
    }
}
