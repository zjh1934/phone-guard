package com.zjh1934.phoneguard

import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import rikka.shizuku.Shizuku
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 四页签界面（FluxDown 界面语言 / 总工规格）：
 * 白色悬浮胶囊底栏（正式图标 + 文字）+ 右侧同排蓝色圆球；
 * 点按蓝球=申请解锁入口，长按=上行弹出选择菜单（申请解锁/输入特权口令/查看今日守护）。
 * 状态页读真实状态与 UsageStats 今日娱乐时长；管控页名单本地持久化、
 * 指令页读本地指令日志、我的页各行真实可点。用户界面只做查看与申请。
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQUEST_CODE_SHIZUKU_PERMISSION = 1001
        private const val SHIZUKU_DOWNLOAD_URL = "https://shizuku.rikka.app/download/"
        private const val LEVEL_READY = 0
        private const val LEVEL_PENDING = 1
        private const val LEVEL_ERROR = 2
        private const val LEVEL_HINT = 3
        private const val MAX_INSTRUCTION_ROWS = 50
    }

    // Shizuku-API 官方 demo 写法：binder 生命周期与授权结果监听器，onCreate 注册 / onDestroy 移除
    private val binderReceivedListener = Shizuku.OnBinderReceivedListener { refresh() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener { refresh() }
    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    private var lastCheck: SelfCheckState? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        setupNavigation()
        setupMainAction()
        setupGuides()
        setupControlChips()
        setupMineRows()

        val swipe = findViewById<SwipeRefreshLayout>(R.id.swipeRefresh)
        swipe.setOnRefreshListener {
            refresh()
            swipe.isRefreshing = false
        }

        // 管控页：内置表 + 自动识别默认生效，勾选页只作补充调整
        InstalledAppCatalog.refresh(this)
        findViewById<Button>(R.id.controlAdd).setOnClickListener { showInstalledAppPicker() }
        renderAppList()
        renderInstructionList()
        refreshTodayUsage()

        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
    }

    override fun onResume() {
        super.onResume()
        InstalledAppCatalog.refresh(this) // 新装/卸载应用后更新自动识别清单
        refresh() // 从系统设置页返回后自动复检
        renderAppList()
        renderInstructionList()
        refreshTodayUsage()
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

    /** 主操作蓝球：与底栏同排；点按=申请解锁入口，长按=上行弹出选择菜单 */
    private fun setupMainAction() {
        val ball = findViewById<View>(R.id.mainAction)
        ball.setOnClickListener { showUnlockRequest() }
        ball.setOnLongClickListener {
            showActionMenu(ball)
            true
        }
        // 状态页申请解锁入口，与蓝球点按一致
        findViewById<View>(R.id.statusUnlockEntry).setOnClickListener { showUnlockRequest() }
    }

    /** 长按蓝球：在蓝球上方「上行弹出」三项选择菜单 */
    private fun showActionMenu(anchor: View) {
        val menu = layoutInflater.inflate(R.layout.view_action_menu, null)
        val popup = PopupWindow(
            menu,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            true,
        ).apply {
            elevation = 12f
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        menu.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val gap = (12 * resources.displayMetrics.density).toInt()
        val xOff = -(menu.measuredWidth - anchor.width) / 2
        val yOff = -(anchor.height + menu.measuredHeight + gap)
        popup.showAsDropDown(anchor, xOff, yOff)
        menu.findViewById<View>(R.id.menuRowUnlock).setOnClickListener {
            popup.dismiss()
            showUnlockRequest()
        }
        menu.findViewById<View>(R.id.menuRowPasscode).setOnClickListener {
            popup.dismiss()
            showPasscodeDialog()
        }
        menu.findViewById<View>(R.id.menuRowToday).setOnClickListener {
            popup.dismiss()
            showTodayGuard()
        }
    }

    /** 申请解锁入口：提交申请（人话说明 + 指令层日志），用户界面只做查看与申请 */
    private fun showUnlockRequest() {
        LocalLog.write(this, LocalLog.Layer.INSTRUCTION, "申请解锁 · 已提交申请")
        renderInstructionList()
        showInfoSheet(getString(R.string.unlock_title), getString(R.string.unlock_body))
    }

    /** 我的页 / 长按菜单共用：特权口令输入，本地规则通过即临时豁免 30 分钟 */
    private fun showPasscodeDialog() {
        val input = EditText(this).apply {
            hint = getString(R.string.passcode_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setPadding(32, 24, 32, 8)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.passcode_title)
            .setView(input)
            .setPositiveButton(R.string.passcode_submit) { _, _ ->
                val result = PrivilegePass.verify(input.text.toString())
                if (result.accepted) {
                    PrivilegePass.grant(this, result)
                    Toast.makeText(this, getString(R.string.passcode_ok), Toast.LENGTH_SHORT).show()
                } else {
                    LocalLog.write(this, LocalLog.Layer.GUARD, "特权口令校验未通过：${result.reason}")
                    Toast.makeText(this, getString(R.string.passcode_bad), Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
        makeBottomSheet(dialog)
        dialog.show()
    }

    /** 查看今日守护：今日娱乐时长 + 当前模式 + 临时豁免 */
    private fun showTodayGuard() {
        val minutes = UsageStatsReader.todayEntertainmentMinutes(this)
        val usage = if (minutes == null) {
            getString(R.string.today_need_permission)
        } else {
            UsageStatsReader.format(minutes)
        }
        val exempt = if (PrivilegePass.isExempt(this)) {
            getString(R.string.today_guard_exempt, PrivilegePass.remainingMinutes(this))
        } else {
            getString(R.string.today_guard_no_exempt)
        }
        showInfoSheet(getString(R.string.menu_today), getString(R.string.today_guard_body, usage, exempt))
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

    /** 我的页各行真实可点：通道状态 / 规则包版本 / 日志导出 / 特权口令 / 守护抽查 / 关于 */
    private fun setupMineRows() {
        val version = "v${BuildConfig.VERSION_NAME}"
        findViewById<TextView>(R.id.mineAboutValue).text =
            "${getString(R.string.app_name)} $version"
        findViewById<View>(R.id.mineRowChannel).setOnClickListener {
            showInfoSheet(getString(R.string.mine_channel), getString(R.string.info_channel_body))
        }
        findViewById<View>(R.id.mineRowRule).setOnClickListener {
            showInfoSheet(getString(R.string.mine_rule_version), getString(R.string.info_rule_body))
        }
        findViewById<View>(R.id.mineRowAbout).setOnClickListener {
            showInfoSheet(getString(R.string.mine_about), getString(R.string.info_about_body, version))
        }
        findViewById<View>(R.id.mineRowLog).setOnClickListener { exportLogs() }
        findViewById<View>(R.id.mineRowPasscode).setOnClickListener { showPasscodeDialog() }
        findViewById<View>(R.id.mineRowScreenshot).setOnClickListener {
            val started = GuardAccessibilityService.captureScreenshot(this)
            Toast.makeText(
                this,
                getString(if (started) R.string.screenshot_start else R.string.screenshot_unavailable),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    /** 通用信息底部抽屉 */
    private fun showInfoSheet(title: String, body: String) {
        val text = TextView(this).apply {
            text = body
            setTextColor(getColor(R.color.text_secondary))
            textSize = 15f
            setPadding(32, 24, 32, 8)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(ScrollView(this).apply { addView(text) })
            .setPositiveButton(R.string.cancel, null)
            .create()
        makeBottomSheet(dialog)
        dialog.show()
    }

    /** 一键导出分享文本文件：合并三层日志，经 FileProvider 发出 ACTION_SEND */
    private fun exportLogs() {
        runCatching {
            LocalLog.trim(this)
            val dir = File(cacheDir, "export").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(Date())
            val file = File(dir, "anshou-log-$stamp.txt")
            file.writeText(LocalLog.exportText(this))
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, getString(R.string.export_subject))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, getString(R.string.export_chooser)))
            Toast.makeText(this, getString(R.string.export_done), Toast.LENGTH_SHORT).show()
        }
    }

    /** 从已安装应用列表勾选娱乐应用，保存后本地持久化 */
    private fun showInstalledAppPicker() {
        val apps = EntertainmentApps.installedApps(this)
        val chosen = EntertainmentApps.selected(this).toMutableSet()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 16, 32, 8)
        }
        apps.forEach { app ->
            val check = CheckBox(this).apply {
                text = "${app.label}\n${app.pkg}"
                isChecked = app.pkg in chosen
                setTextColor(getColor(R.color.text_primary))
                textSize = 14f
                setPadding(0, 12, 0, 12)
                setOnCheckedChangeListener { _, checked ->
                    if (checked) chosen.add(app.pkg) else chosen.remove(app.pkg)
                }
            }
            box.addView(check)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.control_picker_title)
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(R.string.control_save) { _, _ ->
                EntertainmentApps.save(this, chosen)
                renderAppList()
                refreshTodayUsage()
                LocalLog.write(this, LocalLog.Layer.GUARD, "娱乐应用名单已保存，共 ${chosen.size} 项")
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
        makeBottomSheet(dialog)
        dialog.show()
    }

    private fun makeBottomSheet(dialog: AlertDialog) {
        dialog.setOnShowListener {
            dialog.window?.setGravity(Gravity.BOTTOM)
            dialog.window?.setBackgroundDrawableResource(R.drawable.bg_sheet)
        }
    }

    /** 娱乐应用名单渲染：一行应用名 + 包名 + 小移除键，移除即写回本地 */
    private fun renderAppList() {
        val list = findViewById<LinearLayout>(R.id.controlAppList)
        list.removeAllViews()
        val packages = EntertainmentApps.selected(this).sorted()
        findViewById<TextView>(R.id.controlAutoSummary).text = getString(
            R.string.control_auto_summary,
            EntertainmentApps.BUILT_IN.size,
            InstalledAppCatalog.cached(this).size,
        )
        findViewById<View>(R.id.controlAppsEmpty).visibility =
            if (packages.isEmpty()) View.VISIBLE else View.GONE
        packages.forEach { pkg ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 8, 0, 8)
            }
            val label = TextView(this).apply {
                text = "${EntertainmentApps.labelOf(this@MainActivity, pkg)}\n$pkg"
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
                    val next = EntertainmentApps.selected(this@MainActivity).toMutableSet()
                    next.remove(pkg)
                    EntertainmentApps.save(this@MainActivity, next)
                    renderAppList()
                    refreshTodayUsage()
                }
            }
            row.addView(label)
            row.addView(remove)
            list.addView(row)
        }
    }

    /** 指令页：读取本地指令日志，逐行显示，无记录时人话空状态 */
    private fun renderInstructionList() {
        val list = findViewById<LinearLayout>(R.id.instructionsLogList)
        list.removeAllViews()
        val lines = LocalLog.instructionLines(this)
        findViewById<View>(R.id.instructionsEmpty).visibility =
            if (lines.isEmpty()) View.VISIBLE else View.GONE
        lines.take(MAX_INSTRUCTION_ROWS).forEach { line ->
            list.addView(TextView(this).apply {
                text = line
                setTextColor(getColor(R.color.text_secondary))
                textSize = 13f
                setPadding(0, 8, 0, 8)
            })
        }
    }

    /** 今日娱乐时长：UsageStats 统计，权限未授予时给人话提示 */
    private fun refreshTodayUsage() {
        val minutes = UsageStatsReader.todayEntertainmentMinutes(this)
        findViewById<TextView>(R.id.todayUsage).text = if (minutes == null) {
            getString(R.string.today_need_permission)
        } else {
            UsageStatsReader.format(minutes)
        }
    }

    private fun refresh() {
        val s = SelfCheck.read(this)
        logPermissionChange(s)
        val shizukuReady = s.shizukuServiceRunning && s.shizukuPermissionGranted && !s.shizukuPreV11
        val deniedForever = s.shizukuServiceRunning && !s.shizukuPermissionGranted &&
            runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)
        val capabilityFlags = listOf(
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
        refreshTodayUsage()
    }

    /** 守护日志：权限状态变化与应用启动（启动由 GuardApp 记录） */
    private fun logPermissionChange(now: SelfCheckState) {
        val before = lastCheck
        lastCheck = now
        if (before == null) {
            LocalLog.write(this, LocalLog.Layer.GUARD, "权限状态读取：${describe(now)}")
        } else if (before != now) {
            LocalLog.write(
                this,
                LocalLog.Layer.GUARD,
                "权限状态变化：${describe(before)} → ${describe(now)}",
            )
        }
    }

    private fun describe(s: SelfCheckState): String = buildString {
        append("Shizuku=")
        append(if (s.shizukuServiceRunning && s.shizukuPermissionGranted && !s.shizukuPreV11) "就绪" else "未就绪")
        append(" 无障碍=").append(if (s.accessibilityEnabled) "已开启" else "未开启")
        append(" 使用情况=").append(if (s.usageStatsGranted) "已授权" else "未授权")
        append(" 设备管理员=").append(if (s.deviceAdminActive) "已激活" else "未激活")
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
