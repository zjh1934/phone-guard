package com.zjh1934.phoneguard

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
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

        /** R21：事件驱动的前台包缓存，Muse 控制面的守卫只从这里读，不做轮询 */
        @Volatile
        private var lastPackage: String = ""

        /** 服务是否真在跑：看进程内已连接的实例，而非 Settings.Secure 的开关字符串 */
        fun isAlive(): Boolean = instance != null

        fun lastPackage(): String = lastPackage

        /** R21：只读屏幕文本，供守卫求值；读不到返回空列表，绝不把屏幕文字当指令解释 */
        fun screenTexts(): List<String> {
            val service = instance ?: return emptyList()
            return runCatching {
                val out = ArrayList<String>()
                fun walk(node: android.view.accessibility.AccessibilityNodeInfo?) {
                    if (node == null || out.size >= 120) return
                    val t = node.text?.toString()?.trim().orEmpty()
                    val d = node.contentDescription?.toString()?.trim().orEmpty()
                    if (t.isNotEmpty()) out.add(t)
                    if (d.isNotEmpty() && d != t) out.add(d)
                    for (i in 0 until node.childCount) walk(runCatching { node.getChild(i) }.getOrNull())
                }
                walk(service.rootInActiveWindow)
                out
            }.getOrDefault(emptyList())
        }

        /** R21：全局返回键，走无障碍官方动作而非 shell input keyevent */
        fun globalBack(): Boolean =
            runCatching { instance?.performGlobalAction(GLOBAL_ACTION_BACK) == true }.getOrDefault(false)

        /** 「显示在其他应用上层」是否授予：Android 10+ 从后台拉起拦截页的硬前提，不计入四项能力自检 */
        fun canDrawOverlays(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

        /**
         * 我的页「测试拦截」自检入口（仅验收用）：模拟娱乐名单命中，
         * 走与真实拦截一致的「回桌面 → 拉起安守提示页」链路，并写守护日志。
         */
        fun simulateIntercept(context: Context): Boolean {
            val pkg = "com.ss.android.ugc.aweme"
            val service = instance
            LocalLog.write(context, LocalLog.Layer.GUARD, "测试拦截：模拟命中 $pkg，验证提示页链路")
            service?.performGlobalAction(GLOBAL_ACTION_HOME)
            val intent = Intent(context, InterceptActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(InterceptActivity.EXTRA_PACKAGE, pkg)
                putExtra(InterceptActivity.EXTRA_TEST, true)
            }
            val host = service ?: context
            return runCatching { host.startActivity(intent) }
                .onFailure {
                    LocalLog.write(
                        context, LocalLog.Layer.GUARD,
                        "测试拦截：提示页拉起失败 ${it.javaClass.simpleName}，请确认已授予「显示在其他应用上层」",
                    )
                }
                .isSuccess
        }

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

    private var lastInterceptPackage: String = ""
    private var lastInterceptAt: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        ServiceLiveness.markConnected(this)
        // 桌面名单在服务连接时解析一次，之后走进程内缓存，窗口事件判定不再逐个查 PackageManager
        GuardEngine.refreshHomePackages(this)
        // 借鉴 AppLock / Lockout 的 onServiceConnected 配置写法：在 XML 能力（canTakeScreenshot /
        // canRetrieveWindowContent）基础上显式收窄事件类型，避免 typeAllMask 的事件风暴与 ROM 合并差异
        serviceInfo?.let { info ->
            info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            info.notificationTimeout = 100L
            serviceInfo = info
        }
        LocalLog.write(
            this,
            LocalLog.Layer.GUARD,
            "无障碍服务已连接，娱乐名单 ${EntertainmentApps.effective(this).size} 项，" +
                "事件类型=WINDOW_STATE_CHANGED，可悬浮=${canDrawOverlays(this)}，规则=${GuardRules.evaluate(this).reason}",
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg.isEmpty()) return
        lastPackage = pkg // R21：事件驱动缓存，控制面守卫的 pkg 来源
        val now = System.currentTimeMillis()
        // 节流只针对「已命中的同一包名」；非命中事件不得占用节流窗口（旧写法会让命中事件被挡掉）
        if (pkg == lastInterceptPackage && now - lastInterceptAt < INTERCEPT_THROTTLE_MS) return
        if (!GuardEngine.shouldIntercept(this, pkg)) return
        lastInterceptPackage = pkg
        lastInterceptAt = now
        val reason = GuardRules.evaluate(this).reason
        LocalLog.write(this, LocalLog.Layer.GUARD, "拦截娱乐应用 $pkg，原因：$reason，拉起安守提示页")
        performGlobalAction(GLOBAL_ACTION_HOME)
        val intent = Intent(this, InterceptActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(InterceptActivity.EXTRA_PACKAGE, pkg)
            putExtra(InterceptActivity.EXTRA_REASON, reason)
        }
        runCatching { startActivity(intent) }.onFailure {
            LocalLog.write(
                this, LocalLog.Layer.GUARD,
                "拦截提示页拉起失败 ${it.javaClass.simpleName}；" +
                    "请确认已授予「显示在其他应用上层」且未被 ROM 后台启动限制拦截",
            )
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance == this) instance = null
        ServiceLiveness.markDisconnected(this)
        LocalLog.write(this, LocalLog.Layer.GUARD, "无障碍服务断开")
        super.onDestroy()
    }
}
