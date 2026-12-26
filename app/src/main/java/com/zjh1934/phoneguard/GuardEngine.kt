package com.zjh1934.phoneguard

import android.content.Context
import android.content.Intent

/**
 * 相对锁判定：娱乐名单内的应用打开时拦截，白名单永不拦截。
 *
 * 借鉴开源锁机应用写法（详见 CODEMAP.md「借鉴来源」）：
 * - Lockout：TYPE_WINDOW_STATE_CHANGED 事件到达时纯函数判定锁目标，零轮询；命中后
 *   GLOBAL_ACTION_HOME 再拉起 BlockActivity。
 * - AppLock / Touch Blocker：onServiceConnected 时缓存包名集合，事件驱动 O(1) 包名判定。
 * 本工程名单走 SharedPreferences 内存读，白名单为白名单机制兜底。
 */
object GuardEngine {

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

    /** 动态解析默认桌面，避免不同 ROM 桌面包名漏网 */
    fun homePackages(context: Context): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return runCatching {
            context.packageManager.queryIntentActivities(intent, 0)
                .mapNotNull { it.activityInfo?.packageName }.toSet()
        }.getOrDefault(emptySet())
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

    /** 是否拦截：娱乐名单命中 + 不在白名单 + 未处于临时豁免期 */
    fun shouldIntercept(context: Context, pkg: String): Boolean {
        if (isNeverIntercept(context, pkg)) return false
        if (PrivilegePass.isExempt(context)) return false
        return pkg in EntertainmentApps.effective(context)
    }
}
