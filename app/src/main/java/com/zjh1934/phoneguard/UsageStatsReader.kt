package com.zjh1934.phoneguard

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import java.util.Calendar

/**
 * 今日娱乐时长口径（v0.1.5 修正）：
 * 只统计「今日本地 0 点 00:00:00.000」到「当前时刻」这段窗口内，娱乐类应用处于前台的时长。
 *
 * 旧实现用 queryUsageStats(INTERVAL_DAILY, 今日0点, now) 后累加
 * UsageStats.totalTimeInForeground：该值覆盖的是系统按日历日切分的整个统计桶
 * （UsageStats.getFirstTimeStamp()/getLastTimeStamp() 才是桶的真实边界），
 * 返回的桶只要与窗口相交就会带出桶内全部时长，昨日桶或跨日桶的时长因此被计入，
 * 出现「上午 10 点显示 5 小时 36 分」的跨日累计。
 *
 * 现改为官方 queryEvents(begin, end) 逐事件合并：
 * - 窗口硬边界 begin=今日0点、end=System.currentTimeMillis()，事件时间戳 coerceIn(begin, end)；
 * - 前台起点取 ACTIVITY_RESUMED(=MOVE_TO_FOREGROUND=1)，终点取 ACTIVITY_PAUSED(=MOVE_TO_BACKGROUND=2)，
 *   按包名配对相加，不再使用任何跨桶聚合值；
 * - 窗口结束时仍处于前台的包，按 end 收尾；
 * - 只累加命中 EntertainmentApps.effective() 的包名，分钟数向下取整。
 */
object UsageStatsReader {

    /** @return 今日 0 点至当前的娱乐前台总分钟数；null 表示使用情况访问未授予 */
    fun todayEntertainmentMinutes(context: Context): Long? {
        // v0.1.15：只读 AppOps，不再走 SelfCheck.read()（那会 ping Shizuku binder 并写存活状态，
        // 而本函数在每个窗口事件的拦截判定链路上被调用）
        if (!SelfCheck.usageStatsGranted(context)) return null
        return runCatching {
            val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val begin = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val end = System.currentTimeMillis()
            val targets = EntertainmentApps.effective(context)
            var totalMillis = 0L
            val foregroundSince = HashMap<String, Long>()
            val events: UsageEvents = manager.queryEvents(begin, end)
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                if (pkg !in targets) continue
                val at = event.timeStamp.coerceIn(begin, end)
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        // 同一包多 Activity 连续 resume 只记第一个起点，避免重叠区重复计时
                        if (!foregroundSince.containsKey(pkg)) foregroundSince[pkg] = at
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED -> {
                        val from = foregroundSince.remove(pkg) ?: continue
                        if (at > from) totalMillis += at - from
                    }
                }
            }
            // 窗口末端仍在前台的包，计到「当前」为止
            foregroundSince.values.forEach { from -> if (end > from) totalMillis += end - from }
            totalMillis / 60000L
        }.getOrNull()
    }

    fun format(minutes: Long): String = if (minutes < 60) {
        "$minutes 分钟"
    } else {
        "${minutes / 60} 小时 ${minutes % 60} 分钟"
    }
}
