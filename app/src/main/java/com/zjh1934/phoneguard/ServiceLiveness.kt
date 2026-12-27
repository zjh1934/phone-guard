package com.zjh1934.phoneguard

import android.content.Context

/**
 * 守护服务存活自检（v0.1.7）：区分「开关开了」与「服务真在跑」。
 * `SelfCheck.accessibilityEnabled` 只读 Settings.Secure 的开关字符串；覆盖安装后系统可能
 * 保留开关却未重新绑定服务进程，此时拦截不会触发。这里用服务自身的连接标记 + 版本标记
 * 判断是否需要提示用户到系统设置重新绑定。
 */
object ServiceLiveness {

    private const val PREF_NAME = "service_liveness"
    private const val KEY_VERSION = "seen_version"
    private const val KEY_REBIND_PENDING = "rebind_pending"
    private const val KEY_LAST_CONNECTED_AT = "last_connected_at"
    private const val KEY_LAST_DISCONNECTED_AT = "last_disconnected_at"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /** 应用启动调用：版本变化即置「待重新绑定」标记 */
    fun onAppStart(context: Context): Boolean {
        val p = prefs(context)
        val seen = p.getString(KEY_VERSION, "") ?: ""
        val current = BuildConfig.VERSION_NAME
        if (seen == current) return false
        p.edit().putString(KEY_VERSION, current).putBoolean(KEY_REBIND_PENDING, true).apply()
        LocalLog.write(
            context, LocalLog.Layer.GUARD,
            "版本变化 $seen → $current，覆盖安装后需确认无障碍服务重新绑定",
        )
        return true
    }

    /** 服务 connected / destroyed 时由 GuardAccessibilityService 调用 */
    fun markConnected(context: Context) {
        prefs(context).edit()
            .putLong(KEY_LAST_CONNECTED_AT, System.currentTimeMillis())
            .putBoolean(KEY_REBIND_PENDING, false)
            .apply()
    }

    fun markDisconnected(context: Context) {
        prefs(context).edit().putLong(KEY_LAST_DISCONNECTED_AT, System.currentTimeMillis()).apply()
    }

    fun lastConnectedAt(context: Context): Long = prefs(context).getLong(KEY_LAST_CONNECTED_AT, 0L)
    fun lastDisconnectedAt(context: Context): Long = prefs(context).getLong(KEY_LAST_DISCONNECTED_AT, 0L)

    /** 观察到服务真在跑时清掉提示 */
    fun noteAlive(context: Context) {
        if (GuardAccessibilityService.isAlive()) {
            prefs(context).edit().putBoolean(KEY_REBIND_PENDING, false).apply()
        }
    }

    /** 是否需要「重新绑定」提示：版本刚变且服务没跑，或开关已开但服务没跑 */
    fun needsRebind(context: Context, enabled: Boolean): Boolean {
        val pending = prefs(context).getBoolean(KEY_REBIND_PENDING, false)
        return !GuardAccessibilityService.isAlive() && (pending || enabled)
    }

    fun rebindPending(context: Context): Boolean = prefs(context).getBoolean(KEY_REBIND_PENDING, false)
}
