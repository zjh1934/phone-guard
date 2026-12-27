package com.zjh1934.phoneguard

import android.content.Context

/**
 * R23：特权命令（Shizuku shell 通道）的用户开关。
 * 与 RekanBridge `Store.shellEnabled` 同口径：默认关，只在「Muse 控制会话」页由用户手动打开；
 * 会话结束不自动关（用户明确授权过的偏好），但每条命令仍要过手机确认弹窗。
 */
object MuseShellSwitch {
    private const val PREF = "muse_shell_switch"
    private const val KEY = "privileged_enabled"

    fun enabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun set(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
        LocalLog.write(ctx, LocalLog.Layer.GUARD, if (on) "Muse 特权命令已由用户打开" else "Muse 特权命令已由用户关闭")
    }
}
