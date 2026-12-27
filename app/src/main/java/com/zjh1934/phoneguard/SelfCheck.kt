package com.zjh1934.phoneguard

import android.Manifest
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import android.provider.Settings
import rikka.shizuku.Shizuku

/** 四项真实状态快照；借鉴来源见 CODEMAP.md「依赖与借鉴来源」。 */
data class SelfCheckState(
    val shizukuServiceRunning: Boolean,
    val shizukuPermissionGranted: Boolean,
    val shizukuPreV11: Boolean,
    val shizukuManagerInstalled: Boolean,
    val accessibilityEnabled: Boolean,
    val accessibilityServiceAlive: Boolean,
    val rebindRequired: Boolean,
    val usageStatsGranted: Boolean,
    val deviceAdminActive: Boolean,
)

/**
 * 端侧四项能力真实状态读取。
 * 只读取系统状态，不承载任何指令通道、采集或管控逻辑。
 */
object SelfCheck {

    const val SHIZUKU_MANAGER_PACKAGE = "moe.shizuku.privileged.api"

    fun read(context: Context): SelfCheckState {
        // Shizuku 官方示例：binder 未就绪时调用 Shizuku 方法会抛 IllegalStateException，故先 pingBinder
        val running = shizukuServiceRunning()
        val preV11 = running && runCatching { Shizuku.isPreV11() }.getOrDefault(true)
        val enabled = accessibilityEnabled(context)
        val alive = GuardAccessibilityService.isAlive()
        ServiceLiveness.noteAlive(context)
        return SelfCheckState(
            shizukuServiceRunning = running,
            shizukuPermissionGranted = running && !preV11 && shizukuPermissionGranted(),
            shizukuPreV11 = preV11,
            shizukuManagerInstalled = shizukuManagerInstalled(context),
            accessibilityEnabled = enabled,
            accessibilityServiceAlive = alive,
            rebindRequired = ServiceLiveness.needsRebind(context, enabled),
            usageStatsGranted = usageStatsGranted(context),
            deviceAdminActive = deviceAdminActive(context),
        )
    }

    /** Shizuku-API 官方 demo / 集成指南：pingBinder 判断服务是否运行 */
    private fun shizukuServiceRunning(): Boolean =
        runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    /** Shizuku-API 官方 demo DemoActivity#checkPermission：checkSelfPermission */
    private fun shizukuPermissionGranted(): Boolean = runCatching {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    private fun shizukuManagerInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(SHIZUKU_MANAGER_PACKAGE, 0)
        true
    }.getOrDefault(false)

    /** AOSP SettingsLib AccessibilityUtils#getEnabledServicesFromSettings 通行写法（v0.1.15 公开复用） */
    fun accessibilityEnabled(context: Context): Boolean {
        val expected = ComponentName(context, GuardAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == expected }
    }

    /** 通行开源写法：AppOpsManager.OPSTR_GET_USAGE_STATS，MODE_DEFAULT 回落权限声明（v0.1.15 公开复用） */
    fun usageStatsGranted(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        )
        return when (mode) {
            AppOpsManager.MODE_ALLOWED -> true
            AppOpsManager.MODE_DEFAULT -> context.checkCallingOrSelfPermission(
                Manifest.permission.PACKAGE_USAGE_STATS,
            ) == PackageManager.PERMISSION_GRANTED
            else -> false
        }
    }

    /** Android 官方设备管理指南 / AOSP DataWiper sample：isAdminActive */
    fun deviceAdminComponent(context: Context): ComponentName =
        ComponentName(context, GuardDeviceAdminReceiver::class.java)

    fun deviceAdminActive(context: Context): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return dpm.isAdminActive(deviceAdminComponent(context))
    }
}
