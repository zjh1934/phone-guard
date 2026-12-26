package com.zjh1934.phoneguard

import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import rikka.shizuku.Shizuku

/**
 * M2 深化：单 Activity 端侧自检页。
 * 四项真实状态由 SelfCheck 读取；未就绪项显示一步到位的开启引导按钮。
 * 界面保持简单占位风格，UI 设计规格由总工另行下发。
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQUEST_CODE_SHIZUKU_PERMISSION = 1001
        private const val SHIZUKU_DOWNLOAD_URL = "https://shizuku.rikka.app/download/"
    }

    // Shizuku-API 官方 demo 写法：binder 生命周期与授权结果监听器，onCreate 注册 / onDestroy 移除
    private val binderReceivedListener = Shizuku.OnBinderReceivedListener { refresh() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener { refresh() }
    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<Button>(R.id.shizukuGuideButton).setOnClickListener { guideShizuku() }
        findViewById<Button>(R.id.accessibilityGuideButton).setOnClickListener {
            open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.usageStatsGuideButton).setOnClickListener {
            val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            intent.data = Uri.fromParts("package", packageName, null)
            open(intent)
        }
        findViewById<Button>(R.id.deviceAdminGuideButton).setOnClickListener {
            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            intent.putExtra(
                DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                SelfCheck.deviceAdminComponent(this),
            )
            intent.putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                getString(R.string.device_admin_explanation),
            )
            open(intent)
        }

        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
    }

    override fun onResume() {
        super.onResume()
        refresh() // 从系统设置页返回后刷新真实状态
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        super.onDestroy()
    }

    private fun refresh() {
        val s = SelfCheck.read(this)
        findViewById<TextView>(R.id.selfCheckText).text = buildSelfCheckText(s)

        val shizukuReady = s.shizukuServiceRunning && s.shizukuPermissionGranted && !s.shizukuPreV11
        val shizukuButton = findViewById<Button>(R.id.shizukuGuideButton)
        shizukuButton.visibility = if (shizukuReady) View.GONE else View.VISIBLE
        shizukuButton.text = when {
            !s.shizukuServiceRunning || s.shizukuPreV11 -> getString(R.string.guide_shizuku_open)
            else -> getString(R.string.guide_shizuku_permission)
        }
        findViewById<Button>(R.id.accessibilityGuideButton).visibility =
            if (s.accessibilityEnabled) View.GONE else View.VISIBLE
        findViewById<Button>(R.id.usageStatsGuideButton).visibility =
            if (s.usageStatsGranted) View.GONE else View.VISIBLE
        findViewById<Button>(R.id.deviceAdminGuideButton).visibility =
            if (s.deviceAdminActive) View.GONE else View.VISIBLE
    }

    /**
     * Shizuku 无对应系统设置页：服务未运行则拉起/获取 Shizuku 管理器；
     * 服务已运行但未授权则按官方示例一步请求授权。
     */
    private fun guideShizuku() {
        val s = SelfCheck.read(this)
        if (s.shizukuServiceRunning && !s.shizukuPreV11 && !s.shizukuPermissionGranted) {
            checkShizukuPermission(REQUEST_CODE_SHIZUKU_PERMISSION)
            return
        }
        val launch = packageManager.getLaunchIntentForPackage(SelfCheck.SHIZUKU_MANAGER_PACKAGE)
        open(launch ?: Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_DOWNLOAD_URL)))
    }

    /** Shizuku-API 官方 demo DemoActivity#checkPermission(int code) 的 Kotlin 版 */
    private fun checkShizukuPermission(code: Int): Boolean {
        if (Shizuku.isPreV11()) return false
        return try {
            when {
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> true
                Shizuku.shouldShowRequestPermissionRationale() -> false
                else -> {
                    Shizuku.requestPermission(code)
                    false
                }
            }
        } catch (t: Throwable) {
            false
        }
    }

    /** 部分定制 ROM 不存在目标设置页，避免引导按钮直接抛异常 */
    private fun open(intent: Intent) {
        runCatching { startActivity(intent) }
    }

    private fun buildSelfCheckText(s: SelfCheckState): String = buildString {
        appendLine("phone-guard · 端侧自检页")
        appendLine("阶段：M2 深化 / 自检真实化（不碰通道）")
        appendLine()
        appendLine("包名：$packageName")
        appendLine("版本：${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("构建类型：${BuildConfig.BUILD_TYPE}")
        appendLine()
        appendLine("端侧能力真实状态（返回本页自动刷新）")
        appendLine("${mark(s.shizukuServiceRunning)} Shizuku 服务运行：${yesNo(s.shizukuServiceRunning)}")
        val permissionText =
            if (!s.shizukuServiceRunning) "未知（服务未运行）" else yesNo(s.shizukuPermissionGranted)
        appendLine("${mark(s.shizukuPermissionGranted)} Shizuku 已授权：$permissionText")
        appendLine("${mark(s.accessibilityEnabled)} 无障碍服务：${yesNo(s.accessibilityEnabled)}")
        appendLine("${mark(s.usageStatsGranted)} UsageStats 使用情况访问权限：${yesNo(s.usageStatsGranted)}")
        appendLine("${mark(s.deviceAdminActive)} 设备管理员：${yesNo(s.deviceAdminActive)}")
        if (s.shizukuPreV11) appendLine("  提示：Shizuku < v11 不受支持")
        if (!s.shizukuServiceRunning && !s.shizukuManagerInstalled) {
            appendLine("  提示：未检测到 Shizuku 管理器（Sui 场景除外）")
        }
        appendLine()
        appendLine("构建：GitHub Actions CI → debug APK artifact")
        appendLine("覆盖安装保数据：固定包名 + 固定签名（发布签名待后续接入）")
    }

    private fun mark(ok: Boolean): String = if (ok) "[x]" else "[ ]"
    private fun yesNo(ok: Boolean): String = if (ok) "是" else "否"
}
