package com.zjh1934.phoneguard

import android.content.Context
import android.content.Intent

/**
 * 相对锁判定：娱乐名单命中的应用在规则层放行时才拦截，白名单与范围豁免永不拦截。
 *
 * 借鉴开源锁机应用写法（详见 CODEMAP.md「借鉴来源」）：
 * - Lockout：TYPE_WINDOW_STATE_CHANGED 事件到达时纯函数判定锁目标，零轮询；命中后
 *   GLOBAL_ACTION_HOME 再拉起 BlockActivity。
 * - AppLock / Touch Blocker：onServiceConnected 时缓存包名集合，事件驱动 O(1) 包名判定。
 * 本工程名单走 SharedPreferences 内存读，白名单为白名单机制兜底。
 */
object GuardEngine {

    /** 桌面解析有 PackageManager IPC，进程内缓存 60 秒；服务连接时预热（v0.1.15 高优先级修复） */
    private const val HOME_CACHE_MS = 60_000L

    @Volatile
    private var cachedHome: Set<String> = emptySet()

    @Volatile
    private var cachedHomeAt: Long = 0L

    /** Muse 应用包名：查不到完整名单时以前缀 + 白名单机制兜底（com.facebook.stella 为 Meta AI/Muse） */
    val MUSE_PREFIXES: List<String> = listOf(
        "com.facebook.stella",
        "com.facebook.muse",
    )

    /** 系统桌面 / 电话 / 短信及系统关键窗口：永不拦截 */
    val SYSTEM_WHITELIST: Set<String> = setOf(
        // 电话
        "com.android.dialer", "com.google.android.dialer", "com.android.phone",
        "com.samsung.android.dialer", "com.android.contacts", "com.miui.contacts",
        // 短信
        "com.google.android.apps.messaging", "com.android.mms",
        "com.samsung.android.messaging", "com.miui.sms",
        // 常见桌面（当前默认桌面另由 homePackages 动态解析）
        "com.android.launcher", "com.android.launcher2", "com.android.launcher3",
        "com.google.android.apps.nexuslauncher", "com.miui.home",
        "com.samsung.android.launcher", "com.huawei.android.launcher",
        "com.oppo.launcher", "com.vivo.launcher", "com.bbk.launcher",
        // 系统关键窗口
        "com.android.systemui", "com.android.permissioncontroller",
        "com.google.android.permissioncontroller", "com.android.settings", "android",
    )

    /** 动态解析默认桌面，避免不同 ROM 桌面包名漏网；缓存 60 秒，避免每个窗口事件一次 IPC */
    fun homePackages(context: Context): Set<String> {
        val snapshot = cachedHome
        if (snapshot.isNotEmpty() &&
            System.currentTimeMillis() - cachedHomeAt < HOME_CACHE_MS
        ) return snapshot
        return refreshHomePackages(context)
    }

    /** 服务连接时预热桌面名单；桌面变更最多 60 秒后自动跟上 */
    fun refreshHomePackages(context: Context): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val fresh = runCatching {
            context.packageManager.queryIntentActivities(intent, 0)
                .mapNotNull { it.activityInfo?.packageName }.toSet()
        }.getOrDefault(emptySet())
        cachedHome = fresh
        cachedHomeAt = System.currentTimeMillis()
        return fresh
    }

    /** 永不拦截：安守自身 / Muse 应用 / 系统桌面 / 电话 / 短信 / 系统关键窗口 */
    fun isNeverIntercept(context: Context, pkg: String): Boolean {
        if (pkg.isEmpty()) return true
        if (pkg == context.packageName) return true
        if (MUSE_PREFIXES.any { pkg == it || pkg.startsWith("$it.") }) return true
        if (pkg in SYSTEM_WHITELIST) return true
        if (pkg in homePackages(context)) return true
        return false
    }

    /**
     * 是否拦截（v0.1.6 写死）：
     * 永不拦截白名单 → 特权口令豁免 → 娱乐名单命中 → GuardRules 规则层（日常模式达阈值 / 专注时段 / 专注模式）。
     * 日常模式默认只统计不拦截，触发条件与原因见 GuardRules.evaluate()。
     */
    fun shouldIntercept(context: Context, pkg: String): Boolean {
        if (isNeverIntercept(context, pkg)) return false
        // v0.1.7：口令匣按卡上「范围」豁免，单应用范围只放行该包名
        if (PrivilegePass.isExemptFor(context, pkg)) return false
        if (pkg !in EntertainmentApps.effective(context)) return false
        return GuardRules.interceptAllowed(context)
    }
}
