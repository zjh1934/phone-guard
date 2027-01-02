package com.zjh1934.phoneguard.sys

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import org.json.JSONObject

/** 权限检查、一键开通、守护被系统关掉后的自己恢复。 */
object Setup {
    private fun component(context: Context) = ComponentName(context, GuardAccessibilityService::class.java)

    fun a11yEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        val me = component(context)
        return enabled.split(':').any { it.equals(me.flattenToString(), true) || it.equals(me.flattenToShortString(), true) }
    }

    fun usageGranted(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED || (
            mode == AppOpsManager.MODE_DEFAULT &&
                context.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
            )
    }

    fun notifications(context: Context) =
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    fun batteryFree(context: Context) =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    fun canSecure(context: Context) =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun health(context: Context): JSONObject = JSONObject()
        .put("guard_on", a11yEnabled(context))
        .put("guard_running", GuardAccessibilityService.instance != null)
        .put("usage_access", usageGranted(context))
        .put("notifications", notifications(context))
        .put("battery_unrestricted", batteryFree(context))
        .put("self_heal", canSecure(context))
        .put("shizuku", Shell.apply { poke(context) }.granted())

    /** 有「写安全设置」权限时直接打开守护；rebind 用于开关开着但服务没起来的情况 */
    fun enableA11y(context: Context, rebind: Boolean = false): Boolean {
        if (!canSecure(context)) return false
        return runCatching {
            val resolver = context.contentResolver
            val me = component(context)
            val names = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty().split(':').filter { it.isNotBlank() }
            val others = names.filterNot { it.equals(me.flattenToString(), true) || it.equals(me.flattenToShortString(), true) }
            if (rebind) {
                Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, others.joinToString(":"))
                Thread.sleep(400)
            }
            Settings.Secure.putString(
                resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                (others + me.flattenToString()).joinToString(":"),
            )
            Settings.Secure.putString(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, "1")
            true
        }.getOrDefault(false)
    }

    /** 他开着「自动恢复」时，系统或清理工具关掉守护后把它开回来。后台线程调用。 */
    fun heal(context: Context) {
        if (!Store.autoHeal || !Store.everOn) return
        if (!a11yEnabled(context)) {
            if (enableA11y(context)) EventLog.add("sys", "守护被关过，已自动开回来")
            return
        }
        if (GuardAccessibilityService.instance == null) {
            Thread.sleep(8_000)
            if (GuardAccessibilityService.instance == null && enableA11y(context, rebind = true)) {
                EventLog.add("sys", "守护没在运行，已重新启动")
            }
        }
    }

    /** 用 Shizuku 一次开齐；返回没开成的项目。后台线程调用。 */
    fun oneTap(context: Context): List<String> {
        val pkg = context.packageName
        listOf(
            "pm grant $pkg android.permission.WRITE_SECURE_SETTINGS",
            "appops set $pkg GET_USAGE_STATS allow",
            "pm grant $pkg android.permission.POST_NOTIFICATIONS",
            "dumpsys deviceidle whitelist +$pkg",
            "appops set $pkg 10008 allow", // 澎湃的「自启动」；别的系统没有这项，报错忽略
        ).forEach { Shell.run(context, it) }
        if (GuardAccessibilityService.instance == null) enableA11y(context, rebind = a11yEnabled(context))
        Thread.sleep(1_500)
        val missing = ArrayList<String>()
        if (!a11yEnabled(context)) missing.add("无障碍")
        if (!usageGranted(context)) missing.add("使用情况")
        if (!notifications(context)) missing.add("通知")
        if (!batteryFree(context)) missing.add("后台不受限")
        EventLog.add("sys", if (missing.isEmpty()) "一键开通完成" else "一键开通，还差：${missing.joinToString("、")}")
        Store.changed()
        return missing
    }
}
