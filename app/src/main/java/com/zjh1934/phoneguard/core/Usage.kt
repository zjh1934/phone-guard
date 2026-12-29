package com.zjh1934.phoneguard.core

/** 把系统使用事件折算成每个应用的前台时长。同一时刻只认一个前台应用。 */
data class UEvent(val time: Long, val type: Int, val pkg: String)

object Usage {
    const val RESUMED = 1
    const val PAUSED = 2
    const val SCREEN_OFF = 16
    const val KEYGUARD_SHOWN = 17

    fun perApp(events: List<UEvent>, from: Long, to: Long): Map<String, Long> {
        val total = HashMap<String, Long>()
        var current: String? = null
        var since = 0L
        fun close(at: Long) {
            val pkg = current ?: return
            val a = since.coerceAtLeast(from)
            val b = at.coerceAtMost(to)
            if (b > a) total[pkg] = (total[pkg] ?: 0L) + (b - a)
            current = null
        }
        for (e in events) {
            when (e.type) {
                RESUMED -> if (current != e.pkg) {
                    close(e.time)
                    current = e.pkg
                    since = e.time
                }
                PAUSED -> if (current == e.pkg) close(e.time)
                SCREEN_OFF, KEYGUARD_SHOWN -> close(e.time)
            }
        }
        close(to)
        return total
    }
}
