package com.zjh1934.phoneguard

import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import rikka.shizuku.Shizuku

/**
 * 四页签界面（FluxDown 界面语言 / 总工规格）：
 * 白色悬浮胶囊底栏（图标 + 文字）+ 右下独立蓝色圆形主操作键；
 * 状态页读 SelfCheck 的真实状态；管控 / 指令 / 我的为结构占位，但导航真实可切。
 * 弹窗统一为底部抽屉式；不含任何通道、规则包或管控业务逻辑。
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQUEST_CODE_SHIZUKU_PERMISSION = 1001
        private const val SHIZUKU_DOWNLOAD_URL = "https://shizuku.rikka.app/download/"
        private const val LEVEL_READY = 0
        private const val LEVEL_PENDING = 1
        private const val LEVEL_ERROR = 2
        private const val LEVEL_HINT = 3
        private const val FILTER_ALL = 0
        private const val FILTER_READY = 1
        private const val FILTER_PENDING = 2
    }

    // Shizuku-API 官方 demo 写法：binder 生命周期与授权结果监听器，onCreate 注册 / onDestroy 移除
    private val binderReceivedListener = Shizuku.OnBinderReceivedListener { refresh() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener { refresh() }
    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    // 管控页娱乐应用名单：仅本页临时状态，不持久化、不涉业务逻辑
    private val entertainmentApps = mutableListOf<String>()
    private var statusFilter = FILTER_ALL
    private var capabilityFlags = listOf(false, false, false, false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        setupNavigation()
        setupSheets()
        setupGuides()
        setupControlChips()
        setupStatusChips()

        val swipe = findViewById<SwipeRefreshLayout>(R.id.swipeRefresh)
        swipe.setOnRefreshListener {
            refresh()
            swipe.isRefreshing = false
        }

        // 管控页：娱乐应用名单可增删（仅本页临时状态，弹窗为底部样式）
        findViewById<Button>(R.id.controlAdd).setOnClickListener { showAddAppDialog() }
        renderAppList()

        // 指令页：点开日志（底部抽屉式弹窗）
        findViewById<View>(R.id.instructionsLogHint).setOnClickListener {
            findViewById<View>(R.id.logSheet).visibility = View.VISIBLE
        }
        findViewById<View>(R.id.logSheet).setOnClickListener {
            it.visibility = View.GONE
        }
        findViewById<View>(R.id.logSheetClose).setOnClickListener {
            findViewById<View>(R.id.logSheet).visibility = View.GONE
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

    /** 四页签真实导航：页面可见性、选中浅蓝胶囊底、图标着色、顶部标题同步 */
    private fun setupNavigation() {
        val pages = listOf(
            findViewById<View>(R.id.pageStatus),
            findViewById<View>(R.id.pageControl),
            findViewById<View>(R.id.pageInstructions),
            findViewById<View>(R.id.pageMine),
        )
        val tabs = listOf(
            findViewById<View>(R.id.tabStatus),
            findViewById<View>(R.id.tabControl),
            findViewById<View>(R.id.tabInstructions),
            findViewById<View>(R.id.tabMine),
        )
        val icons = listOf(
            findViewById<ImageView>(R.id.tabIconStatus),
            findViewById<ImageView>(R.id.tabIconControl),
            findViewById<ImageView>(R.id.tabIconInstructions),
            findViewById<ImageView>(R.id.tabIconMine),
        )
        val labels = listOf(
            findViewById<TextView>(R.id.tabLabelStatus),
            findViewById<TextView>(R.id.tabLabelControl),
            findViewById<TextView>(R.id.tabLabelInstructions),
            findViewById<TextView>(R.id.tabLabelMine),
        )
        val titles = listOf(
            R.string.header_status,
            R.string.header_control,
            R.string.header_instructions,
            R.string.header_mine,
        )
        fun select(index: Int) {
            pages.forEachIndexed { i, page ->
                page.visibility = if (i == index) View.VISIBLE else View.GONE
            }
            tabs.forEachIndexed { i, tab ->
                tab.setBackgroundResource(if (i == index) R.drawable.bg_tab_selected else 0)
            }
            icons.forEachIndexed { i, icon ->
                icon.setColorFilter(
                    getColor(if (i == index) R.color.tab_text_selected else R.color.tab_text_normal),
                )
            }
            labels.forEachIndexed { i, label ->
                label.setTextColor(
                    getColor(if (i == index) R.color.tab_text_selected else R.color.tab_text_normal),
                )
            }
            findViewById<TextView>(R.id.headerTitle).setText(titles[index])
        }
        tabs.forEachIndexed { index, tab -> tab.setOnClickListener { select(index) } }
        select(0)
    }

    /** 主操作键 / 右上圆形按钮 → 底部抽屉；抽屉三项为界面占位动作 */
    private fun setupSheets() {
        val sheet = findViewById<View>(R.id.actionSheetOverlay)
        val lockOverlay = findViewById<View>(R.id.lockOverlay)
        val openSheet = {
            sheet.visibility = View.VISIBLE
        }
        val closeSheet = {
            sheet.visibility = View.GONE
        }
        findViewById<View>(R.id.mainAction).setOnClickListener { openSheet() }
        findViewById<View>(R.id.headerMore).setOnClickListener { openSheet() }
        findViewById<View>(R.id.sheetScrim).setOnClickListener { closeSheet() }

        findViewById<View>(R.id.sheetRowLock).setOnClickListener {
            lockOverlay.visibility = View.VISIBLE
            closeSheet()
        }
        findViewById<View>(R.id.sheetRowUnlock).setOnClickListener {
            lockOverlay.visibility = View.GONE
            closeSheet()
            refresh()
        }
        findViewById<View>(R.id.sheetRowRefresh).setOnClickListener {
            closeSheet()
            refresh()
        }
        findViewById<View>(R.id.lockRequest).setOnClickListener {
            lockOverlay.visibility = View.GONE
            refresh()
        }
    }

    /** 四行能力的引导键：一步直达对应系统设置页 */
    private fun setupGuides() {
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
            intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, SelfCheck.deviceAdminComponent(this))
            intent.putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                getString(R.string.device_admin_explanation),
            )
            open(intent)
        }
    }

    /** 管控页 chip 组：切换「应用 / 规则」分组白卡，选中蓝边浅蓝底 */
    private fun setupControlChips() {
        val apps = findViewById<View>(R.id.controlChipApps)
        val rules = findViewById<View>(R.id.controlChipRules)
        val groupApps = findViewById<View>(R.id.controlGroupApps)
        val groupRules = findViewById<View>(R.id.controlGroupRules)
        fun select(showApps: Boolean) {
            apps.setBackgroundResource(if (showApps) R.drawable.bg_chip_selected else R.drawable.bg_chip)
            rules.setBackgroundResource(if (showApps) R.drawable.bg_chip else R.drawable.bg_chip_selected)
            (apps as TextView).setTextColor(
                getColor(if (showApps) R.color.tab_text_selected else R.color.text_secondary),
            )
            (rules as TextView).setTextColor(
                getColor(if (showApps) R.color.text_secondary else R.color.tab_text_selected),
            )
            groupApps.visibility = if (showApps) View.VISIBLE else View.GONE
            groupRules.visibility = if (showApps) View.GONE else View.VISIBLE
        }
        apps.setOnClickListener { select(true) }
        rules.setOnClickListener { select(false) }
        select(true)
    }

    /** 状态页 chip 组：按就绪 / 待处理过滤四项能力行，选中蓝边浅蓝底 */
    private fun setupStatusChips() {
        val chips = listOf(
            findViewById<TextView>(R.id.chipAll),
            findViewById<TextView>(R.id.chipReady),
            findViewById<TextView>(R.id.chipPending),
        )
        fun select(filter: Int) {
            statusFilter = filter
            chips.forEachIndexed { i, chip ->
                val selected = i == filter
                chip.setBackgroundResource(if (selected) R.drawable.bg_chip_selected else R.drawable.bg_chip)
                chip.setTextColor(
                    getColor(if (selected) R.color.tab_text_selected else R.color.text_secondary),
                )
            }
            applyStatusFilter()
        }
        chips.forEachIndexed { i, chip -> chip.setOnClickListener { select(i) } }
    }

    private fun applyStatusFilter() {
        val rows = listOf(
            findViewById<View>(R.id.rowShizuku),
            findViewById<View>(R.id.rowAccessibility),
            findViewById<View>(R.id.rowUsageStats),
            findViewById<View>(R.id.rowDeviceAdmin),
        )
        rows.forEachIndexed { i, row ->
            val ready = capabilityFlags[i]
            row.visibility = when (statusFilter) {
                FILTER_READY -> if (ready) View.VISIBLE else View.GONE
                FILTER_PENDING -> if (ready) View.GONE else View.VISIBLE
                else -> View.VISIBLE
            }
        }
        // 状态点说明行跟随 Shizuku 行
        findViewById<View>(R.id.detailShizuku).visibility =
            findViewById<View>(R.id.rowShizuku).visibility
    }

    private fun refresh() {
        val s = SelfCheck.read(this)
        val shizukuReady = s.shizukuServiceRunning && s.shizukuPermissionGranted && !s.shizukuPreV11
        val deniedForever = s.shizukuServiceRunning && !s.shizukuPermissionGranted &&
            runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)
        capabilityFlags = listOf(
            shizukuReady,
            s.accessibilityEnabled,
            s.usageStatsGranted,
            s.deviceAdminActive,
        )
        val notReady = capabilityFlags.count { !it }
        findViewById<TextView>(R.id.guardSummary).text = when {
            notReady == 0 -> getString(R.string.guard_ready)
            notReady == capabilityFlags.size -> getString(R.string.guard_none)
            else -> getString(R.string.guard_partial, notReady)
        }
        applyPill(
            findViewById(R.id.guardPill),
            when {
                notReady == 0 -> LEVEL_READY
                deniedForever || s.shizukuPreV11 -> LEVEL_ERROR
                else -> LEVEL_PENDING
            },
        )

        applyDot(
            findViewById(R.id.dotShizuku),
            when {
                shizukuReady -> LEVEL_READY
                s.shizukuPreV11 || deniedForever -> LEVEL_ERROR
                else -> LEVEL_PENDING
            },
        )
        applyPill(findViewById(R.id.pillShizuku), levelOf(shizukuReady, s.shizukuServiceRunning))
        applyDot(findViewById(R.id.dotAccessibility), levelOf(s.accessibilityEnabled))
        applyPill(findViewById(R.id.pillAccessibility), levelOf(s.accessibilityEnabled))
        applyDot(findViewById(R.id.dotUsageStats), levelOf(s.usageStatsGranted))
        applyPill(findViewById(R.id.pillUsageStats), levelOf(s.usageStatsGranted))
        applyDot(findViewById(R.id.dotDeviceAdmin), levelOf(s.deviceAdminActive))
        applyPill(findViewById(R.id.pillDeviceAdmin), levelOf(s.deviceAdminActive))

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
        applyStatusFilter()
    }

    /** 绿=正常 / 橙=待处理 / 灰=提示 / 红=异常（异常沿用橙色底、红色字） */
    private fun applyPill(pill: TextView, level: Int) {
        when (level) {
            LEVEL_READY -> {
                pill.setBackgroundResource(R.drawable.bg_status_pill_ready)
                pill.setTextColor(getColor(R.color.status_ready))
                pill.setText(R.string.pill_ready)
            }
            LEVEL_ERROR -> {
                pill.setBackgroundResource(R.drawable.bg_status_pill_pending)
                pill.setTextColor(getColor(R.color.status_error))
                pill.setText(R.string.pill_pending)
            }
            LEVEL_HINT -> {
                pill.setBackgroundResource(R.drawable.bg_status_pill_hint)
                pill.setTextColor(getColor(R.color.status_hint))
                pill.setText(R.string.pill_hint)
            }
            else -> {
                pill.setBackgroundResource(R.drawable.bg_status_pill_pending)
                pill.setTextColor(getColor(R.color.status_pending))
                pill.setText(R.string.pill_pending)
            }
        }
    }

    /** Shizuku 服务未运行时用「灰=提示」，其余未就绪用「橙=待处理」 */
    private fun levelOf(ready: Boolean, serviceRunning: Boolean = true): Int = when {
        ready -> LEVEL_READY
        !serviceRunning -> LEVEL_HINT
        else -> LEVEL_PENDING
    }

    private fun applyDot(dot: View, level: Int) {
        dot.setBackgroundResource(
            when (level) {
                LEVEL_READY -> R.drawable.dot_ready
                LEVEL_ERROR -> R.drawable.dot_error
                else -> R.drawable.dot_pending
            },
        )
    }

    /** 娱乐应用名单渲染：一行一名 + 小移除键，字号沿用规格 17/15/13sp */
    private fun renderAppList() {
        val list = findViewById<LinearLayout>(R.id.controlAppList)
        list.removeAllViews()
        findViewById<View>(R.id.controlAppsEmpty).visibility =
            if (entertainmentApps.isEmpty()) View.VISIBLE else View.GONE
        entertainmentApps.forEach { name ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 8, 0, 8)
            }
            val label = TextView(this).apply {
                text = name
                setTextColor(getColor(R.color.text_primary))
                textSize = 15f
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f,
                )
            }
            val remove = Button(this).apply {
                text = getString(R.string.control_remove)
                setBackgroundResource(R.drawable.bg_small_button)
                setTextColor(getColor(R.color.tab_text_selected))
                textSize = 13f
                setMinWidth(0)
                setMinimumWidth(0)
                setMinHeight(0)
                setMinimumHeight(0)
                setPadding(24, 12, 24, 12)
                stateListAnimator = null
                setOnClickListener {
                    entertainmentApps.remove(name)
                    renderAppList()
                }
            }
            row.addView(label)
            row.addView(remove)
            list.addView(row)
        }
    }

    /** 添加应用：底部抽屉式弹窗（原生 Dialog 贴底 + 大圆角白卡背景） */
    private fun showAddAppDialog() {
        val input = EditText(this).apply { hint = getString(R.string.control_add_hint) }
        val dialog = AlertDialog.Builder(this)
            .setView(input)
            .setPositiveButton(R.string.control_add) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty() && !entertainmentApps.contains(name)) {
                    entertainmentApps.add(name)
                    renderAppList()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setGravity(Gravity.BOTTOM)
            dialog.window?.setBackgroundDrawableResource(R.drawable.bg_sheet)
        }
        dialog.show()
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
