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
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import rikka.shizuku.Shizuku

/**
 * M4 轮：四页签界面（总工规格）。
 * 状态页读 SelfCheck 的真实状态；管控/指令/我的为结构占位，但导航真实可切。
 * 不含任何通道、规则包或管控业务逻辑。
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQUEST_CODE_SHIZUKU_PERMISSION = 1001
        private const val SHIZUKU_DOWNLOAD_URL = "https://shizuku.rikka.app/download/"
        private const val LEVEL_READY = 0
        private const val LEVEL_PENDING = 1
        private const val LEVEL_ERROR = 2
    }

    // Shizuku-API 官方 demo 写法：binder 生命周期与授权结果监听器，onCreate 注册 / onDestroy 移除
    private val binderReceivedListener = Shizuku.OnBinderReceivedListener { refresh() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener { refresh() }
    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    private var locked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val pages = listOf(
            findViewById<View>(R.id.pageStatus),
            findViewById<View>(R.id.pageControl),
            findViewById<View>(R.id.pageInstructions),
            findViewById<View>(R.id.pageMine),
        )
        val tabs = listOf(
            findViewById<TextView>(R.id.tabStatus),
            findViewById<TextView>(R.id.tabControl),
            findViewById<TextView>(R.id.tabInstructions),
            findViewById<TextView>(R.id.tabMine),
        )
        tabs.forEachIndexed { index, tab ->
            tab.setOnClickListener {
                pages.forEachIndexed { i, page ->
                    page.visibility = if (i == index) View.VISIBLE else View.GONE
                }
                tabs.forEachIndexed { i, t ->
                    if (i == index) {
                        t.setBackgroundResource(R.drawable.bg_tab_selected)
                        t.setTextColor(getColor(R.color.tab_text_selected))
                    } else {
                        t.setBackgroundResource(0)
                        t.setTextColor(getColor(R.color.tab_text_normal))
                    }
                }
            }
        }
        tabs[0].setBackgroundResource(R.drawable.bg_tab_selected)
        pages[0].visibility = View.VISIBLE

        // 下拉刷新 + onResume 自动刷新
        val swipe = findViewById<SwipeRefreshLayout>(R.id.swipeRefresh)
        swipe.setOnRefreshListener {
            refresh()
            swipe.isRefreshing = false
        }

        // 四行能力的引导键：一步直达对应系统设置页
        findViewById<Button>(R.id.guideShizuku).setOnClickListener { guideShizuku() }
        findViewById<Button>(R.id.guideAccessibility).setOnClickListener {
            open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.guideUsageStats).setOnClickListener {
            val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            intent.data = Uri.fromParts("package", packageName, null)
            open(intent)
        }
        findViewById<Button>(R.id.guideDeviceAdmin).setOnClickListener {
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

        // 右下独立浮起主操作键：立即锁机 / 申请解锁随状态切换
        val mainAction = findViewById<Button>(R.id.mainAction)
        val lockOverlay = findViewById<View>(R.id.lockOverlay)
        mainAction.setOnClickListener {
            locked = true
            mainAction.text = getString(R.string.action_request_unlock)
            lockOverlay.visibility = View.VISIBLE
        }
        findViewById<Button>(R.id.lockRequest).setOnClickListener {
            locked = false
            mainAction.text = getString(R.string.action_lock_now)
            lockOverlay.visibility = View.GONE
            refresh()
        }

        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
    }

    override fun onResume() {
        super.onResume()
        refresh() // 从系统设置页返回后自动复检
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        super.onDestroy()
    }

    private fun refresh() {
        val s = SelfCheck.read(this)
        val shizukuReady = s.shizukuServiceRunning && s.shizukuPermissionGranted && !s.shizukuPreV11
        val deniedForever = s.shizukuServiceRunning && !s.shizukuPermissionGranted &&
            runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)
        val flags = listOf(
            shizukuReady,
            s.accessibilityEnabled,
            s.usageStatsGranted,
            s.deviceAdminActive,
        )
        val notReady = flags.count { !it }
        findViewById<TextView>(R.id.guardSummary).text = when {
            notReady == 0 -> getString(R.string.guard_ready)
            notReady == flags.size -> getString(R.string.guard_none)
            else -> getString(R.string.guard_partial, notReady)
        }

        applyDot(
            findViewById(R.id.dotShizuku),
            when {
                shizukuReady -> LEVEL_READY
                s.shizukuPreV11 || deniedForever -> LEVEL_ERROR
                else -> LEVEL_PENDING
            },
        )
        applyDot(findViewById(R.id.dotAccessibility), levelOf(s.accessibilityEnabled))
        applyDot(findViewById(R.id.dotUsageStats), levelOf(s.usageStatsGranted))
        applyDot(findViewById(R.id.dotDeviceAdmin), levelOf(s.deviceAdminActive))

        findViewById<TextView>(R.id.detailShizuku).text = getString(
            when {
                !s.shizukuServiceRunning -> R.string.shizuku_service_off
                s.shizukuPreV11 -> R.string.shizuku_pre_v11
                !s.shizukuPermissionGranted -> R.string.shizuku_permission_off
                else -> R.string.shizuku_ready
            },
        )
        val shizukuGuide = findViewById<Button>(R.id.guideShizuku)
        shizukuGuide.visibility = if (shizukuReady) View.GONE else View.VISIBLE
        shizukuGuide.text = getString(
            if (s.shizukuServiceRunning && !s.shizukuPreV11 && !s.shizukuPermissionGranted) {
                R.string.guide_authorize
            } else {
                R.string.guide_open
            },
        )
        findViewById<Button>(R.id.guideAccessibility).visibility =
            if (s.accessibilityEnabled) View.GONE else View.VISIBLE
        findViewById<Button>(R.id.guideUsageStats).visibility =
            if (s.usageStatsGranted) View.GONE else View.VISIBLE
        findViewById<Button>(R.id.guideDeviceAdmin).visibility =
            if (s.deviceAdminActive) View.GONE else View.VISIBLE
    }

    private fun levelOf(ready: Boolean): Int = if (ready) LEVEL_READY else LEVEL_PENDING

    private fun applyDot(dot: View, level: Int) {
        dot.setBackgroundResource(
            when (level) {
                LEVEL_READY -> R.drawable.dot_ready
                LEVEL_ERROR -> R.drawable.dot_error
                else -> R.drawable.dot_pending
            },
        )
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
}
