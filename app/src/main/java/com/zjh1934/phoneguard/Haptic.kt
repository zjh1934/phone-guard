package com.zjh1934.phoneguard

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * I 项体验基线：点按短震约 10ms；口令使用 / 申请发出等关键动作双段震。
 * 用 Android 官方 Vibrator / VibrationEffect（API 26+ 的 createWaveform，
 * API 31+ 走 VibratorManager）；无震动硬件或权限缺失时静默失败，不崩、不影响业务。
 */
object Haptic {

    private fun vibrator(context: Context): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
    }.getOrNull()

    /** 普通点按：10ms 短震 */
    fun tap(context: Context) {
        val v = vibrator(context) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(10, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(10)
            }
        }
    }

    /** 关键动作：10ms + 60ms 间隔 + 10ms 双段震，不循环 */
    fun key(context: Context) {
        val v = vibrator(context) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 10, 60, 10), -1))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(longArrayOf(0, 10, 60, 10), -1)
            }
        }
    }
}
