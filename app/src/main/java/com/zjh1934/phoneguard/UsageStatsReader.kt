package com.zjh1934.phoneguard

import android.app.usage.UsageStatsManager
import android.content.Context
import java.util.Calendar

/**
 * 今日娱乐时长：用 UsageStatsManager 统计今日 0 点至当前，娱乐类应用的前台总时长。
 * 依赖用户授予「使用情况访问」权限；口径见 EntertainmentApps.effective()。
 */
object UsageStatsReader {

    /** @return 今日娱乐总分钟数；null 表示使用情况访问未授予 */
    fun todayEntertainmentMinutes(context: Context): Long? {
        if (!SelfCheck.read(context).usageStatsGranted) return null
        return runCatching {
            val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val begin = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val stats = manager.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY, begin, System.currentTimeMillis(),
            ) ?: emptyList()
            val targets = EntertainmentApps.effective(context)
            val totalMillis = stats.filter { it.packageName in targets }
                .sumOf { it.totalTimeInForeground }
            totalMillis / 60000L
        }.getOrNull()
    }

    fun format(minutes: Long): String = if (minutes < 60) {
        "$minutes 分钟"
    } else {
        "${minutes / 60} 小时 ${minutes % 60} 分钟"
    }
}
