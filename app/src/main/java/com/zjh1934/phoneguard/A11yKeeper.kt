package com.zjh1934.phoneguard

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * R21：无障碍服务自愈（借鉴 RekanBridge `A11yKeeper.kt` 的 dsh-go keeper 模式，MIT）。
 *
 * 端上已用 Shizuku-API；拿到 WRITE_SECURE_SETTINGS 后，可在系统把无障碍服务关掉时
 * 按 5s→10min 退避把**自己这一条**写回 Settings.Secure（不改别的服务条目）。
 * 只在「用户明确想要控制」时运行，权限没拿到就静默返回 false，不猜、不绕。
 * 这直接补上安守 v0.1.6 吃过亏的「能力被静默吞掉」：掉线要可自愈、也要可审计。
 */
object A11yKeeper {

    private const val OWN_COMPONENT = "com.zjh1934.phoneguard/.GuardAccessibilityService"

    @Volatile private var nextAttemptMs = 0L
    @Volatile private var delayMs = 5_000L

    fun hasSecureSettings(ctx: Context): Boolean =
        ctx.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    fun isListed(ctx: Context): Boolean {
        val current = Settings.Secure.getString(
            ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        return current.split(':').any { it.equals(OWN_COMPONENT, ignoreCase = true) }
    }

    fun ensureEnabledNow(ctx: Context): Boolean {
        if (!hasSecureSettings(ctx)) return false
        return runCatching {
            val current = Settings.Secure.getString(
                ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ).orEmpty()
            val withoutOwn = current.split(':').filter { it.isNotBlank() && !it.equals(OWN_COMPONENT, ignoreCase = true) }
            Settings.Secure.putString(
                ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                (withoutOwn + OWN_COMPONENT).joinToString(":"),
            )
            Settings.Secure.putInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            val ok = isListed(ctx)
            if (ok) LocalLog.write(ctx, LocalLog.Layer.GUARD, "无障碍自愈：已把安守服务写回 Settings.Secure")
            ok
        }.getOrElse {
            LocalLog.write(ctx, LocalLog.Layer.GUARD, "无障碍自愈写回失败：${it.javaClass.simpleName}")
            false
        }
    }

    /** 由控制通道循环与界面刷新周期调用；已绑定则重置退避 */
    fun tick(ctx: Context, serviceBound: Boolean, controlDesired: Boolean) {
        if (!controlDesired || !hasSecureSettings(ctx)) return
        if (serviceBound) {
            delayMs = 5_000L
            nextAttemptMs = 0L
            return
        }
        val now = System.currentTimeMillis()
        if (now < nextAttemptMs) return
        ensureEnabledNow(ctx)
        nextAttemptMs = now + delayMs
        delayMs = minOf(delayMs * 2, 600_000L)
    }
}
