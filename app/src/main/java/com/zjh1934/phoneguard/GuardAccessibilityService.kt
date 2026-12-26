package com.zjh1934.phoneguard

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 安守守护服务：无障碍前台应用监测（相对锁拦截）与手动抽查截图。
 *
 * 借鉴开源锁机应用写法（详见 CODEMAP.md「借鉴来源」）：
 * - Lockout：TYPE_WINDOW_STATE_CHANGED 事件到达即时判定，零轮询；命中后
 *   GLOBAL_ACTION_HOME 再拉起拦截 Activity。
 * - AppLock / Touch Blocker：事件驱动包名集合判定、SharedPreferences 名单持久化。
 * - Android 官方 AccessibilityService#takeScreenshot（API 30）与 ScreenshotResult。
 */
class GuardAccessibilityService : AccessibilityService() {

    companion object {
        private const val INTERCEPT_THROTTLE_MS = 1500L

        @Volatile
        private var instance: GuardAccessibilityService? = null

        /** 我的页「守护抽查」手动触发：截图存应用私有目录并记守护日志 */
        fun captureScreenshot(context: Context): Boolean {
            val service = instance
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || service == null) {
                LocalLog.write(
                    context,
                    LocalLog.Layer.GUARD,
                    "守护抽查：截图不可用（需 Android 11+ 且无障碍服务已开启）",
                )
                return false
            }
            val executor = Executors.newSingleThreadExecutor()
            return runCatching {
                service.takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    executor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            executor.shutdown()
                            runCatching {
                                val buffer = screenshot.hardwareBuffer
                                val bitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                                if (bitmap == null) {
                                    buffer.close()
                                    LocalLog.write(context, LocalLog.Layer.GUARD, "守护抽查：截图位图为空")
                                    return@runCatching
                                }
                                val dir = File(context.filesDir, "screenshots").apply { mkdirs() }
                                val stamp = SimpleDateFormat(
                                    "yyyyMMdd-HHmmss", Locale.CHINA,
                                ).format(Date())
                                val file = File(dir, "anshou-capture-$stamp.png")
                                file.outputStream().use { out ->
                                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                                }
                                bitmap.recycle()
                                buffer.close()
                                LocalLog.write(context, LocalLog.Layer.GUARD, "守护抽查：截图已保存 ${file.name}")
                            }.onFailure {
                                LocalLog.write(
                                    context,
                                    LocalLog.Layer.GUARD,
                                    "守护抽查：截图写入失败 ${it.javaClass.simpleName}",
                                )
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            executor.shutdown()
                            LocalLog.write(context, LocalLog.Layer.GUARD, "守护抽查：截图失败 code=$errorCode")
                        }
                    },
                )
                true
            }.getOrDefault(false)
        }
    }

    private var lastPackage: String = ""
    private var lastInterceptAt: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        LocalLog.write(
            this,
            LocalLog.Layer.GUARD,
            "无障碍服务已连接，娱乐名单 ${EntertainmentApps.effective(this).size} 项",
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg.isEmpty()) return
        val now = System.currentTimeMillis()
        // 同一包名短窗口节流，避免窗口事件风暴重复拉起提示页
        if (pkg == lastPackage && now - lastInterceptAt < INTERCEPT_THROTTLE_MS) return
        lastPackage = pkg
        if (!GuardEngine.shouldIntercept(this, pkg)) return
        lastInterceptAt = now
        LocalLog.write(this, LocalLog.Layer.GUARD, "拦截娱乐应用 $pkg，拉起安守提示页")
        performGlobalAction(GLOBAL_ACTION_HOME)
        val intent = Intent(this, InterceptActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(InterceptActivity.EXTRA_PACKAGE, pkg)
        }
        runCatching { startActivity(intent) }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance == this) instance = null
        LocalLog.write(this, LocalLog.Layer.GUARD, "无障碍服务断开")
        super.onDestroy()
    }
}
