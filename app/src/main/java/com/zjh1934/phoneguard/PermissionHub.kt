package com.zjh1934.phoneguard

import android.Manifest
import android.app.AlarmManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/**
 * 权限集中页的状态层（v0.1.15）：九项权限一页收口，每项给出真实「已开 / 未开」状态。
 *
 * 借鉴成熟开源 / 官方口径（不手搓奇怪流程，来源见 docs/PERMISSIONS.md 与 CODEMAP.md）：
 * - Android 官方「请求特殊权限」：特殊权限没有系统对话框，用 intent 跳系统设置页，
 *   用户回来后在 onResume 检查结果；SCHEDULE_EXACT_ALARM 官方示例即 ACTION_REQUEST_SCHEDULE_EXACT_ALARM。
 * - Android 官方「请求运行时权限 / 应用权限最佳做法」：POST_NOTIFICATIONS 用系统授权框先问，
 *   拒绝后优雅降级并允许去设置页，不阻塞用户。
 * - getActivity/XXPermissions（Apache-2.0）：国产 ROM 的权限页入口有差异，跳不通时依次回退到
 *   应用详情页；从设置页返回再复检；永久拒绝时引导到应用权限页。
 * - 小米官方文档与 HyperOS 保活清单：自启动 / 省电策略无标准读取 API，按「引导 + 用户确认」计，
 *   绝不谎报系统状态。
 *
 * 本对象只做状态读取与意图生成，不承载界面、不联网、不写任何凭据。
 */
object PermissionHub {

    private const val PREF_NAME = "permission_hub"
    private const val KEY_AUTOSTART_CONFIRMED = "autostart_confirmed"

    /** 九项固定顺序，便于逐项要齐与 STATUS 对照 */
    enum class Key {
        ACCESSIBILITY, USAGE_STATS, DEVICE_ADMIN, NOTIFICATIONS, OVERLAY,
        EXACT_ALARM, BATTERY, AUTOSTART, QUERY_APPS, SHIZUKU,
    }

    data class Item(
        val key: Key,
        val icon: String,
        val title: String,
        val guide: String,
        val granted: Boolean,
        /** 系统不提供读取接口、按用户确认计（当前仅自启动/后台保活一项） */
        val needsConfirm: Boolean = false,
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun autostartConfirmed(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTOSTART_CONFIRMED, false)

    fun confirmAutostart(context: Context, confirmed: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTOSTART_CONFIRMED, confirmed).apply()
        LocalLog.write(
            context, LocalLog.Layer.GUARD,
            if (confirmed) "权限全要：自启动/后台保活已由用户确认开好" else "权限全要：自启动/后台保活确认已取消",
        )
    }

    /** 九项人话文案与 HyperOS（REDMI K80）实际路径；状态一律由真实系统接口读取 */
    fun read(context: Context): List<Item> = listOf(
        Item(
            Key.ACCESSIBILITY, "碍", "无障碍服务",
            "看到当前打开的应用并拦下娱乐应用。REDMI K80（HyperOS）：设置 → 更多设置 → 无障碍 → 已下载的服务 → 安守 → 开启；开关开着但服务没连上，就关掉再开一次。",
            accessibilityGranted(context),
        ),
        Item(
            Key.USAGE_STATS, "时", "使用情况访问",
            "算出今天娱乐应用用了多久。设置 → 应用设置 → 授权管理 → 特殊权限 → 使用情况访问 → 安守 → 允许；点「去开启」可直达。",
            SelfCheck.usageStatsGranted(context),
        ),
        Item(
            Key.DEVICE_ADMIN, "管", "设备管理员",
            "只用于自检读取激活状态，不启用任何管控策略。设置 → 更多设置 → 设备管理 → 设备管理器 → 安守 → 激活。",
            SelfCheck.deviceAdminActive(context),
        ),
        Item(
            Key.NOTIFICATIONS, "铃", "通知",
            "守护状态有变化时给提醒。设置 → 通知管理 → 安守 → 允许通知；Android 13 及以上会先弹系统授权框，拒绝了也能去设置页开。",
            notificationsGranted(context),
        ),
        Item(
            Key.OVERLAY, "浮", "悬浮窗（显示在其他应用上层）",
            "拦截提示页能从后台弹出来就靠它。设置 → 应用设置 → 授权管理 → 特殊权限 → 显示在其他应用上层 → 安守 → 允许；HyperOS 有时先落到应用权限总页，再点这一项。",
            GuardAccessibilityService.canDrawOverlays(context),
        ),
        Item(
            Key.EXACT_ALARM, "钟", "精确闹钟",
            "每天 00:05 定时回传导出要准点。设置 → 应用设置 → 授权管理 → 特殊权限 → 闹钟和提醒 → 安守 → 允许；没开时端侧退回固定 10 分钟窗口。",
            exactAlarmGranted(context),
        ),
        Item(
            Key.BATTERY, "电", "忽略电池优化",
            "防止 HyperOS 熄屏后杀掉守护服务。设置 → 应用设置 → 应用管理 → 安守 → 省电策略 → 无限制；点「去开启」也可走系统的电池优化白名单。",
            batteryIgnored(context),
        ),
        Item(
            Key.AUTOSTART, "启", "自启动 / 后台保活",
            "重启或被清理后安守能自己回来。REDMI K80（HyperOS）：设置 → 应用设置 → 授权管理 → 自启动管理 → 安守 → 允许自启动；再到应用管理 → 安守 → 省电策略 → 无限制；最近任务里长按安守卡片点「锁定」。第 25 项接口实测：Shizuku 也只能读到特权身份与 AOSP 相邻状态，小米自启动/省电档位/最近任务锁没有可信读取接口；点「接口实测」看逐项依据。这里按「我已开好」确认计，不冒充系统读数。",
            autostartConfirmed(context), needsConfirm = true,
        ),
        Item(
            Key.QUERY_APPS, "查", "查询已装应用",
            "娱乐应用自动识别默认管控要靠它。设置 → 应用设置 → 应用管理 → 安守 → 权限 → 已安装应用列表 → 允许；这里显示系统是否已把该权限授予安守。",
            queryAppsGranted(context),
        ),
        Item(
            Key.SHIZUKU, "授", "软件授权（Shizuku）",
            "Muse 执行特权自动化任务要用的授权：先装 Shizuku 并按它的说明启动服务，回到本页点「去开启」会弹系统授权框，选「始终允许」；服务没运行时本页也会给入口。授权后可在这里复检真实状态。",
            shizukuGranted(context),
        ),
    )

    /** 已开数 / 总数；自启动按确认态计入，页面上明写「按用户确认计」不冒充系统读数 */
    fun summary(items: List<Item> = emptyList()): Pair<Int, Int> =
        items.count { it.granted } to items.size

    private fun accessibilityGranted(context: Context): Boolean =
        SelfCheck.accessibilityEnabled(context) && GuardAccessibilityService.isAlive()

    /** Android 13+ 看 POST_NOTIFICATIONS 授权；低版本看系统是否允许本应用发通知 */
    private fun notificationsGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }
                .getOrDefault(false)
        }

    private fun exactAlarmGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) true else runCatching {
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
        }.getOrDefault(false)

    private fun batteryIgnored(context: Context): Boolean =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) true else runCatching {
            (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(false)

    /** R23：Shizuku 服务存活 + 已授权，才算软件授权到位（官方 Shizuku-API 口径） */
    private fun shizukuGranted(context: Context): Boolean = runCatching {
        rikka.shizuku.Shizuku.pingBinder() &&
            rikka.shizuku.Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    private fun queryAppsGranted(context: Context): Boolean {
        val declared = runCatching {
            context.checkSelfPermission("android.permission.QUERY_ALL_PACKAGES") ==
                PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val readable = runCatching {
            context.packageManager.getInstalledApplications(0).isNotEmpty()
        }.getOrDefault(false)
        return declared && readable
    }

    private fun packageUri(context: Context): Uri = Uri.parse("package:${context.packageName}")

    /** 应用详情页：HyperOS 的自启动 / 省电策略 / 应用权限都从这里进，也是无标准页面的兜底 */
    fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(packageUri(context))

    /**
     * 一项可依次尝试的系统设置页意图（XXPermissions 的国产 ROM 回退口径）：
     * 第一个跳不通就试下一个，最后一律回落到应用详情页，不让「去开启」变成死键。
     */
    fun intentsFor(context: Context, key: Key): List<Intent> {
        val list = mutableListOf<Intent>()
        when (key) {
            Key.ACCESSIBILITY -> {
                list.add(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                // HyperOS 的「已下载的服务」直达页；EXTRA 名称按 AOSP Settings 口径
                list.add(Intent("android.settings.ACCESSIBILITY_SETTINGS"))
            }
            Key.USAGE_STATS -> {
                list.add(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).setData(packageUri(context)))
                // 部分 ROM 带 data 时 resolve 不到，补不带 data 的总列表页
                list.add(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
            Key.DEVICE_ADMIN -> {
                list.add(
                    Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, SelfCheck.deviceAdminComponent(context))
                        .putExtra(
                            DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            context.getString(R.string.device_admin_explanation),
                        ),
                )
                list.add(Intent(Settings.ACTION_SECURITY_SETTINGS))
            }
            Key.NOTIFICATIONS -> {
                list.add(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                )
                list.add(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS))
            }
            Key.OVERLAY -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                list.add(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).setData(packageUri(context)))
                list.add(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            }
            Key.EXACT_ALARM -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                list.add(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).setData(packageUri(context)))
                list.add(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
            }
            Key.BATTERY -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                list.add(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).setData(packageUri(context)))
                list.add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
            Key.SHIZUKU -> {
                // 授权框由 onOpen 走 Shizuku.requestPermission；这里是服务未运行时的候选入口
                context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")?.let { list.add(it) }
                list.add(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
            }
            Key.AUTOSTART, Key.QUERY_APPS -> Unit
        }
        list.add(appDetailsIntent(context))
        return list
    }
}
