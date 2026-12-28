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
import androidx.core.widget.doOnTextChanged
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import rikka.shizuku.Shizuku

/**
 * 四页签界面（FluxDown 界面语言 / 总工规格）：
 * 白色悬浮胶囊底栏（正式图标 + 文字）+ 右侧同排蓝色圆球；
 * 点按蓝球=申请解锁入口，长按=上行弹出选择菜单（申请解锁/输入特权口令/查看今日守护）。
 * 状态页读真实状态与 UsageStats 今日娱乐时长；管控页名单本地持久化、
 * 指令页读本地指令日志、我的页各行进入独立二级页（带返回）。用户界面只做查看与申请。
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQUEST_CODE_SHIZUKU_PERMISSION = 1001
        private const val SHIZUKU_DOWNLOAD_URL = "https://shizuku.rikka.app/download/"
        private const val LEVEL_READY = 0
        private const val LEVEL_PENDING = 1
        private const val LEVEL_ERROR = 2
        private const val LEVEL_HINT = 3
        private const val MAX_INSTRUCTION_CARDS = 30

        /** R20：后台备数据节流窗口，避免每次 onResume 都全量重扫并作废宫格数据 */
        private const val GRID_REFRESH_INTERVAL_MS = 10 * 60 * 1000L

        /** D 项：测试拦截仅验收用，代码开关默认隐藏，不出现在日常界面 */
        private const val SHOW_TEST_INTERCEPT = false

        /** 仅 CI 截图用：由 exported 主界面在应用内部拉起非导出的拦截页 */
        const val EXTRA_CI_PREVIEW_INTERCEPT = "ci_preview_intercept"
    }

    // Shizuku-API 官方 demo 写法：binder 生命周期与授权结果监听器，onCreate 注册 / onDestroy 移除
    private val binderReceivedListener = Shizuku.OnBinderReceivedListener { refresh() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener { refresh() }
    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    private var lastCheck: SelfCheckState? = null
    /** C 项：管控宫格筛选 0=全部 1=受管 2=放行 */
    private var gridFilter = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        setupNavigation()
        setupMainAction()
        setupControlChips()
        setupInterceptSwitch()
        setupMineRows()

        val swipe = findViewById<SwipeRefreshLayout>(R.id.swipeRefresh)
        swipe.setOnRefreshListener {
            refresh()
            loadGridDataAsync(force = true) // R20：用户主动下拉才越过节流窗口重扫宫格数据
            swipe.isRefreshing = false
        }

        // 管控页：内置表 + 自动识别默认生效，宫格只读展示（名单由琳琳下发）
        // 重活全在后台备数据（v0.2.1 白屏修复），主线程只渲染现成数据。
        setupGrid()
        loadGridDataAsync()
        renderInstructionList()
        refreshTodayUsage()
        updateVaultRow()

        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)

        // CI 截图入口：adb 只能启动 exported 的主界面，再由应用内部拉起非导出拦截页
        if (intent.getBooleanExtra(EXTRA_CI_PREVIEW_INTERCEPT, false)) {
            LocalLog.write(this, LocalLog.Layer.GUARD, "CI 截图：预览拦截页")
            startActivity(Intent(this, InterceptActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(InterceptActivity.EXTRA_PACKAGE, "com.ss.android.ugc.aweme")
            })
        }
    }

    override fun onResume() {
        super.onResume()
        loadGridDataAsync() // 节流后台备数据：仅首次 / 超过 10 分钟 / 下拉刷新才重扫，不堵首帧
        refresh() // 从系统设置页返回后自动复检
        bindGrid() // 名单被热更新改过时只重绑可见格，不重建 View 树
        refreshInterceptSwitch() // R27：从详情页/指令通道改了开关，回来立刻显示真状态
        renderInstructionList()
        refreshTodayUsage()
        updateVaultRow()
        updatePermissionRow() // 从权限页 / 系统设置页回来自动复检九项
        refreshUnreadDot() // G 项：回到界面复检琳琳未读留言粉点
    }

    /**
     * 管控宫格数据源（v0.2.1 白屏修复）：全部重活在后台线程一次备齐——
     * 全量扫描 + 自动识别刷新 + 图标逐个加载 + 今日时长一次聚合查询；
     * 主线程只拿现成数据构建 View。旧实现是宫格在主线程同步扫描、
     * 每格重查一遍全天事件流、逐格加载图标，真机数百应用时首帧堵死成白屏。
     */
    private data class GridData(
        val entries: List<InstalledAppCatalog.Entry>,
        val icons: Map<String, android.graphics.drawable.Drawable?>,
        val minutes: Map<String, Int>?,
    )

    @Volatile
    private var gridData: GridData? = null

    /** R20：宫格回收结构，RecyclerView + Adapter 只建一次，之后换数据不重建 View 树 */
    private var gridAdapter: GridAdapter? = null
    private var lastGridLoadAt = 0L

    /**
     * 后台备数据（v0.2.1 白屏修复成果不回退）+ R20 节流：
     * 旧实现 onCreate / 每次 onResume 都全量重扫，完成后无条件在主线程重建整棵宫格树；
     * 从任意二级页返回都会作废一次树，再切管控页就是一次集中 addView + measure/layout。
     * 现在仅首次、超过 10 分钟或下拉刷新才重扫；数据未变化时连 notify 都不做。
     */
    private fun loadGridDataAsync(force: Boolean = false) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && gridData != null && now - lastGridLoadAt < GRID_REFRESH_INTERVAL_MS) return
        lastGridLoadAt = now
        val appContext = applicationContext
        val pm = packageManager
        Thread {
            val t0 = android.os.SystemClock.elapsedRealtime()
            val fresh = runCatching {
                InstalledAppCatalog.refresh(appContext)
                val entries = InstalledAppCatalog.scan(appContext)
                val icons = entries.associate { e ->
                    e.pkg to runCatching { pm.getApplicationIcon(e.pkg) }.getOrNull()
                }
                val minutes = AppUsage.todayMinutesByPackage(appContext)
                GridData(entries, icons, minutes)
            }.onFailure {
                LocalLog.write(
                    appContext, LocalLog.Layer.GUARD,
                    "后台宫格数据加载异常已拦截：${it.javaClass.simpleName}",
                )
            }.getOrNull()
            if (fresh != null) {
                val cost = android.os.SystemClock.elapsedRealtime() - t0
                LocalLog.write(
                    appContext, LocalLog.Layer.GUARD,
                    "宫格后台备数据 ${cost}ms · ${fresh.entries.size} 个应用",
                )
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        val old = gridData
                        val changed = old == null ||
                            old.entries.map { it.pkg } != fresh.entries.map { it.pkg } ||
                            old.minutes != fresh.minutes
                        if (changed) {
                            gridData = fresh
                            bindGrid()
                        }
                    }
                }
            }
        }.start()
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
        val swipe = findViewById<SwipeRefreshLayout>(R.id.swipeRefresh)
        fun select(index: Int) {
            val t0 = android.os.SystemClock.elapsedRealtime()
            // R23：外层 SwipeRefreshLayout 会吃掉垂直手势，导致管控页 RecyclerView 与整页滑不动；
            // 下拉刷新只在状态页启用，其余页把滚动事件完整交还给内容区。
            swipe.isEnabled = index == 0
            pages.forEachIndexed { i, page ->
                page.visibility = if (i == index) View.VISIBLE else View.GONE
                if (i == index) {
                    // R20：视图动画每帧 invalidate 整棵页面树，数百格时放大掉帧；
                    // 属性动画只动容器 RenderNode，不触发子 View 重绘，淡入 250ms 口径不变
                    page.alpha = 0.6f
                    page.animate().alpha(1f).setDuration(250)
                        .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                }
            }
            // 切页首帧耗时打点：真机可从守护日志读「切页首帧」与当前格数，作为卡顿测量数据
            android.view.Choreographer.getInstance().postFrameCallback {
                LocalLog.write(
                    this, LocalLog.Layer.GUARD,
                    "切页首帧 ${android.os.SystemClock.elapsedRealtime() - t0}ms · 页 $index · 应用格 ${gridAdapter?.itemCount ?: 0}",
                )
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
            // 预览稿 v2.2 无顶部标题栏，四页由底栏胶囊标识
        }
        tabs.forEachIndexed { index, tab ->
            tab.setOnClickListener { Haptic.tap(this); select(index) }
        }
        select(0)
    }

    private var breathing: List<android.animation.ObjectAnimator> = emptyList()

    /** G 项：蓝球定案——单击状态快照上报，长按上行扇形三键，呼吸待机，未读留言粉点 */
    private fun setupMainAction() {
        val ball = findViewById<View>(R.id.mainAction)
        ball.setOnClickListener {
            Haptic.tap(this)
            bounceBall(ball)
            StatusSnapshot.send(this, StatusSnapshot.KIND_CALL) { showToldLinlin() }
        }
        ball.setOnLongClickListener {
            Haptic.tap(this)
            showFanMenu(ball)
            true
        }
        startBreathing(ball)
        refreshUnreadDot()
        // 状态页申请解锁次级按钮：申请解锁收进长按菜单与这里
        findViewById<View>(R.id.statusUnlockEntry).setOnClickListener {
            Haptic.tap(this)
            showUnlockRequest()
        }
    }

    /** 待机缓慢呼吸缩放，1.6s 往复 */
    private fun startBreathing(ball: View) {
        stopBreathing()
        breathing = listOf("scaleX", "scaleY").map { prop ->
            android.animation.ObjectAnimator.ofFloat(ball, prop, 1f, 1.06f).apply {
                duration = 1600
                repeatCount = android.animation.ValueAnimator.INFINITE
                repeatMode = android.animation.ValueAnimator.REVERSE
                start()
            }
        }
    }

    private fun stopBreathing() {
        breathing.forEach { it.cancel() }
        breathing = emptyList()
    }

    /** 按下回弹：250ms 落在 200–300ms 区间，结束恢复呼吸 */
    private fun bounceBall(ball: View) {
        stopBreathing()
        ball.animate().scaleX(0.86f).scaleY(0.86f).setDuration(110)
            .withEndAction {
                ball.animate().scaleX(1f).scaleY(1f).setDuration(140)
                    .setInterpolator(android.view.animation.OvershootInterpolator())
                    .withEndAction { startBreathing(ball) }.start()
            }.start()
    }

    /** 「已告诉琳琳」浮层确认：淡入后 1.2s 淡出，不挡界面 */
    private fun showToldLinlin() {
        val decor = window.decorView as? android.widget.FrameLayout ?: return
        val text = TextView(this).apply {
            text = getString(R.string.told_linlin)
            setTextColor(Color.WHITE)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(getColor(R.color.primary_blue))
                cornerRadius = 999f
            }
            setPadding(36, 16, 36, 16)
            textSize = 15f
            alpha = 0f
        }
        val lp = android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
            topMargin = (120 * resources.displayMetrics.density).toInt()
        }
        decor.addView(text, lp)
        text.animate().alpha(1f).setDuration(200).withEndAction {
            text.postDelayed({
                text.animate().alpha(0f).setDuration(250)
                    .withEndAction { runCatching { decor.removeView(text) } }.start()
            }, 1200)
        }.start()
    }

    /** 未读留言粉点：数据源先本地占位（LinlinWords），有未读时轻晃提醒 */
    private fun refreshUnreadDot() {
        val dot = findViewById<View>(R.id.unreadDot)
        val unread = LinlinWords.read(this).unread
        dot.visibility = if (unread) View.VISIBLE else View.GONE
        if (unread) {
            dot.startAnimation(
                android.view.animation.RotateAnimation(
                    -12f, 12f,
                    android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f,
                    android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f,
                ).apply {
                    duration = 250
                    repeatCount = 2
                    repeatMode = android.view.animation.Animation.REVERSE
                },
            )
        }
    }

    /** 长按蓝球：在蓝球上方「上行弹出」扇形三键，弹性展开 250ms */
    private fun showFanMenu(anchor: View) {
        val menu = layoutInflater.inflate(R.layout.view_fan_menu, null)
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
        val xOff = -(menu.measuredWidth - anchor.width)
        val yOff = -(anchor.height + menu.measuredHeight + gap)
        popup.showAsDropDown(anchor, xOff, yOff)
        listOf(R.id.fanKeyUnlock, R.id.fanKeyPasscode, R.id.fanKeyToday).forEachIndexed { i, id ->
            val key = menu.findViewById<View>(id)
            key.alpha = 0f
            key.scaleX = 0.3f
            key.scaleY = 0.3f
            key.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(250)
                .setStartDelay((i * 40).toLong())
                .setInterpolator(android.view.animation.OvershootInterpolator())
                .start()
        }
        menu.findViewById<View>(R.id.fanKeyUnlock).setOnClickListener {
            popup.dismiss()
            showUnlockRequest()
        }
        menu.findViewById<View>(R.id.fanKeyPasscode).setOnClickListener {
            popup.dismiss()
            Haptic.tap(this)
            startActivity(Intent(this, PasscodeVaultActivity::class.java))
        }
        menu.findViewById<View>(R.id.fanKeyToday).setOnClickListener {
            popup.dismiss()
            Haptic.tap(this)
            startActivity(Intent(this, TodayGuardActivity::class.java))
        }
    }

    /** 申请解锁入口：提交申请（人话说明 + 指令层日志），用户界面只做查看与申请 */
    private fun showUnlockRequest() {
        Haptic.key(this) // 申请发出：关键动作双段震
        LocalLog.write(this, LocalLog.Layer.INSTRUCTION, "申请解锁 · 已提交申请")
        renderInstructionList()
        showInfoSheet(getString(R.string.unlock_title), getString(R.string.unlock_body))
    }

    /** C 项：管控宫格 chip 组（全部 / 受管 / 放行），选中蓝边浅蓝底，切换只重绘宫格 */
    private fun setupControlChips() {
        val chips = listOf(
            findViewById<TextView>(R.id.controlChipAll),
            findViewById<TextView>(R.id.controlChipManaged),
            findViewById<TextView>(R.id.controlChipAllowed),
        )
        fun select(index: Int) {
            gridFilter = index
            chips.forEachIndexed { i, chip ->
                chip.setBackgroundResource(if (i == index) R.drawable.bg_chip_selected else R.drawable.bg_chip)
                chip.setTextColor(getColor(if (i == index) R.color.tab_text_selected else R.color.text_secondary))
            }
            bindGrid() // R20：筛选变了只换 adapter 数据，不重建 View 树
        }
        chips.forEachIndexed { index, chip ->
            chip.setOnClickListener { Haptic.tap(this); select(index) }
        }
        select(0)
    }

    /**
     * R27 成品：拦截总开关与名单口径上台面。
     * 默认关 → 打开安守绝不锁任何应用；显式开启后仍受名单/阈值/专注时段/豁免/解锁审批约束；
     * 再点一次立即全放开，这就是"没有退出路径的拦截不许上线"的退出路径。
     */
    private fun setupInterceptSwitch() {
        findViewById<Button>(R.id.controlInterceptSwitch).setOnClickListener {
            Haptic.tap(this)
            GuardRules.setInterceptEnabled(this, !GuardRules.read(this).interceptEnabled)
            refreshInterceptSwitch()
            bindGrid()
        }
        refreshInterceptSwitch()
    }

    private fun refreshInterceptSwitch() {
        val on = GuardRules.read(this).interceptEnabled
        findViewById<Button>(R.id.controlInterceptSwitch).text =
            getString(if (on) R.string.control_switch_on else R.string.control_switch_off)
        findViewById<TextView>(R.id.controlScopeNote).text =
            getString(if (on) R.string.control_scope_note_on else R.string.control_scope_note_off)
        findViewById<TextView>(R.id.controlScopeSummary).text = getString(
            R.string.control_scope_summary,
            EntertainmentApps.effective(this).size,
            EntertainmentApps.BUILT_IN.size,
            InstalledAppCatalog.cached(this).size,
            EntertainmentApps.selected(this).size,
            EntertainmentApps.explicitAllowed(this).size,
        )
    }

    /** 我的页两组四行：点击进入独立二级页（带返回），不用底部弹出卡片；运维功能保留在代码与自动流程里，只删界面入口 */
    private fun setupMineRows() {
        val version = "v${BuildConfig.VERSION_NAME}"
        findViewById<TextView>(R.id.mineAboutValue).text =
            "${getString(R.string.app_name)} $version"
        val rows = mapOf(
            R.id.mineRowPasscode to SettingsDetailActivity.KEY_PASSCODE,
            R.id.mineRowAbout to SettingsDetailActivity.KEY_ABOUT,
        )
        rows.forEach { (id, key) ->
            findViewById<View>(id).setOnClickListener { Haptic.tap(this); openSetting(key) }
        }
        // D 项：测试拦截仅验收用，代码开关默认隐藏；打开开关后点击模拟命中验证拦截页
        val testRow = findViewById<View>(R.id.mineRowTestIntercept)
        testRow.visibility = if (SHOW_TEST_INTERCEPT) View.VISIBLE else View.GONE
        testRow.setOnClickListener {
            Haptic.tap(this)
            openSetting(SettingsDetailActivity.KEY_TEST_INTERCEPT)
        }
        // 口令匣本身已是带返回的独立二级页，直接进
        findViewById<View>(R.id.mineRowVault).setOnClickListener {
            Haptic.tap(this)
            startActivity(Intent(this, PasscodeVaultActivity::class.java))
        }
        // 权限全要：九项一页收口的独立二级页（v0.1.15）
        findViewById<View>(R.id.mineRowPermissions).setOnClickListener {
            Haptic.tap(this)
            startActivity(Intent(this, PermissionHubActivity::class.java))
        }
        // R21：Muse 控制会话——用户主动开/关、看配对码与审计，界面不提供控制动作
        findViewById<View>(R.id.mineRowMuse).setOnClickListener {
            Haptic.tap(this)
            startActivity(Intent(this, MuseSessionActivity::class.java))
        }
        updateVaultRow()
        updatePermissionRow()
        setupToolRows()
    }

    /**
     * R24：把以前只在代码里、界面没入口的守护功能接成真能点的行。
     * 每行都进 SettingsDetailActivity 的对应动作页（带返回），动作实现早已存在，
     * 只是用户从「我的」页根本进不去，看起来像"很多页面冻结、按钮是假的"。
     */
    private fun setupToolRows() {
        val list = findViewById<LinearLayout>(R.id.mineToolList)
        val tools = listOf(
            Triple("通", R.string.mine_channel, SettingsDetailActivity.KEY_CHANNEL),
            Triple("规", R.string.mine_rule_version, SettingsDetailActivity.KEY_RULE),
            Triple("址", R.string.mine_channel_config, SettingsDetailActivity.KEY_CHANNEL_CONFIG),
            Triple("更", R.string.mine_hot_update, SettingsDetailActivity.KEY_HOT_UPDATE),
            Triple("令", R.string.mine_command_import, SettingsDetailActivity.KEY_COMMAND),
            Triple("媒", R.string.mine_media_import, SettingsDetailActivity.KEY_MEDIA_IMPORT),
            Triple("志", R.string.mine_log_export, SettingsDetailActivity.KEY_LOG),
            Triple("传", R.string.mine_report, SettingsDetailActivity.KEY_REPORT),
            Triple("查", R.string.mine_screenshot, SettingsDetailActivity.KEY_SCREENSHOT),
        )
        val dp = resources.displayMetrics.density
        fun px(v: Float): Int = (v * dp).toInt()
        tools.forEach { (icon, titleRes, key) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = px(12f) }
                setOnClickListener { Haptic.tap(this@MainActivity); openSetting(key) }
            }
            row.addView(TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(px(36f), px(36f))
                setBackgroundResource(R.drawable.bg_icon_block)
                gravity = android.view.Gravity.CENTER
                text = icon
                setTextColor(getColor(R.color.tab_text_selected))
                textSize = 13f
            })
            row.addView(TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = px(10f) }
                text = getString(titleRes)
                setTextColor(getColor(R.color.text_primary))
                textSize = 15f
            })
            row.addView(TextView(this).apply {
                text = "›"
                setTextColor(getColor(R.color.text_caption))
                textSize = 17f
            })
            list.addView(row)
        }
    }

    /** 我的页权限行副标题：直接读九项真实状态，覆盖安装后也不回显任何凭据 */
    private fun updatePermissionRow() {
        val (granted, total) = PermissionHub.summary(PermissionHub.read(this))
        findViewById<TextView>(R.id.minePermissionValue).text =
            if (granted == total) {
                getString(R.string.mine_permission_all)
            } else {
                getString(R.string.mine_permission_summary, granted, total)
            }
    }

    private fun openSetting(key: String) {
        startActivity(
            Intent(this, SettingsDetailActivity::class.java)
                .putExtra(SettingsDetailActivity.EXTRA_KEY, key),
        )
    }

    /** 我的页「口令匣」副标题：未使用张数 + 临过期提醒，不显示任何口令明文 */
    private fun updateVaultRow() {
        val unused = PasscodeVault.unused(this).size
        val soon = PasscodeVault.expiringSoon(this).size
        findViewById<TextView>(R.id.mineVaultValue).text = if (soon > 0) {
            getString(R.string.mine_vault_value_expiring, unused, soon)
        } else {
            getString(R.string.mine_vault_value, unused)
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
        makeCenteredDialog(dialog)
        dialog.show()
    }

    /** 补充调整弹窗：搜索框 + 卡片化应用行（图标块 + 名称 + 包名小字 + 勾选框） */
    /** F 项：底部抽屉改居中弹窗卡（左右 inset 16dp + 白底 24dp 圆角），无底部滑入动画 */
    private fun makeCenteredDialog(dialog: AlertDialog) {
        dialog.setOnShowListener {
            dialog.window?.setGravity(Gravity.CENTER)
            dialog.window?.setBackgroundDrawableResource(R.drawable.bg_dialog_card)
        }
    }

    /** 规则页：一句人话写清当前是否拦截、为什么，以及阈值/时段/开关/权限 */

    /**
     * C 项 / R20：管控宫格改 4 列 RecyclerView 回收结构。
     * 旧实现一次性构建整棵 View 树（数百格 × 每格 5–6 View + 每行一层 LinearLayout），
     * 四页同处一个 ScrollView，GONE→VISIBLE 要对整棵树做一次 measure/layout/draw；
     * gridBuilt 只省了 addView，没省这次集中遍历。现在只 layout 可见格，
     * 数据 / 筛选变化走 adapter 换数据，切页不再有整树测量。
     */
    private fun setupGrid() {
        val grid = findViewById<RecyclerView>(R.id.controlAppGrid)
        grid.layoutManager = GridLayoutManager(this, 4)
        grid.setHasFixedSize(true)
        // R23：ScrollView / SwipeRefreshLayout 会抢走垂直拖动；在宫格内按下时请求父链不要拦截，
        // 让固定高度视窗里的 RecyclerView 自己滚（nestedScrollingEnabled=false 保持原口径）。
        grid.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE ->
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                    v.parent?.requestDisallowInterceptTouchEvent(false)
            }
            false // 不消费，点击与滚动仍由 RecyclerView 自己处理
        }
        gridAdapter = GridAdapter { e ->
            Haptic.tap(this)
            startActivity(
                Intent(this, AppDetailActivity::class.java)
                    .putExtra(AppDetailActivity.EXTRA_PKG, e.pkg),
            )
        }
        grid.adapter = gridAdapter
        bindGrid()
    }

    /** 只换 adapter 数据 + 空状态文案，不碰 View 树；测量打点落在后台备数据与切页首帧两条日志 */
    private fun bindGrid() {
        val managed = EntertainmentApps.effective(this)
        val data = gridData
        val entries = data?.entries ?: emptyList()
        val shown = entries.filter { e ->
            when (gridFilter) {
                1 -> e.pkg in managed
                2 -> e.pkg !in managed
                else -> true
            }
        }
        gridAdapter?.submit(
            shown, managed,
            data?.icons ?: emptyMap<String, android.graphics.drawable.Drawable?>(),
            data?.minutes,
        )
        val empty = findViewById<TextView>(R.id.controlAppsEmpty)
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        empty.text = getString(
            if (data == null || entries.isEmpty()) R.string.control_apps_empty else R.string.control_filter_empty,
        )
    }

    /** 4 列回收 adapter：onBind 只更新可见格，复用 item_grid_cell.xml 模板 */
    private class GridAdapter(
        private val onClick: (InstalledAppCatalog.Entry) -> Unit,
    ) : RecyclerView.Adapter<GridAdapter.CellHolder>() {

        private var items: List<InstalledAppCatalog.Entry> = emptyList()
        private var managed: Set<String> = emptySet()
        private var icons: Map<String, android.graphics.drawable.Drawable?> = emptyMap()
        private var minutes: Map<String, Int>? = null

        fun submit(
            items: List<InstalledAppCatalog.Entry>,
            managed: Set<String>,
            icons: Map<String, android.graphics.drawable.Drawable?>,
            minutes: Map<String, Int>?,
        ) {
            this.items = items
            this.managed = managed
            this.icons = icons
            this.minutes = minutes
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): CellHolder {
            val view = android.view.LayoutInflater.from(parent.context)
                .inflate(R.layout.item_grid_cell, parent, false)
            return CellHolder(view)
        }

        override fun onBindViewHolder(holder: CellHolder, position: Int) {
            val e = items[position]
            val blocked = e.pkg in managed
            val drawable = icons[e.pkg]
            holder.icon.visibility = if (drawable != null) View.VISIBLE else View.GONE
            holder.fallback.visibility = if (drawable == null) View.VISIBLE else View.GONE
            if (drawable != null) {
                holder.icon.setImageDrawable(drawable)
                holder.icon.colorFilter = if (blocked) {
                    android.graphics.PorterDuffColorFilter(
                        android.graphics.Color.argb(60, 128, 128, 128),
                        android.graphics.PorterDuff.Mode.SRC_ATOP,
                    )
                } else {
                    null
                }
            } else {
                holder.fallback.text = e.label.take(1)
            }
            holder.badge.visibility = if (blocked) View.VISIBLE else View.GONE
            holder.label.text = e.label
            // 时长口径沿用：整表为 null=未授权（显示需权限）；包不在表里=今天没用过，按 0 分钟
            val mins = minutes?.let { it[e.pkg] ?: 0 }
            val ctx = holder.usage.context
            holder.usage.text = if (mins == null) {
                ctx.getString(R.string.control_usage_need)
            } else {
                ctx.getString(R.string.control_usage_value, mins)
            }
            holder.usage.setTextColor(ctx.getColor(if (blocked) R.color.status_error else R.color.text_caption))
            // R27：来源上台面，受管/放行/未管控一眼可辨
            val src = EntertainmentApps.sourceOf(ctx, e.pkg)
            holder.source.text = if (src == "未管控") "" else src
            holder.source.visibility = if (src == "未管控") View.GONE else View.VISIBLE
            holder.root.setOnClickListener { onClick(e) }
        }

        class CellHolder(view: View) : RecyclerView.ViewHolder(view) {
            val root: LinearLayout = view.findViewById(R.id.cellRoot)
            val icon: ImageView = view.findViewById(R.id.cellIcon)
            val fallback: TextView = view.findViewById(R.id.cellIconFallback)
            val badge: TextView = view.findViewById(R.id.cellLockBadge)
            val label: TextView = view.findViewById(R.id.cellLabel)
            val usage: TextView = view.findViewById(R.id.cellUsage)
            val source: TextView = view.findViewById(R.id.cellSource)
        }
    }

    /** 指令页：本地指令日志 → 人话卡片（时间 / 做了什么 / 结果 + 同类合并计数），不出现英文标记裸日志 */
    private fun renderInstructionList() {
        val list = findViewById<LinearLayout>(R.id.instructionsLogList)
        list.removeAllViews()
        val items = InstructionFeed.build(this, MAX_INSTRUCTION_CARDS)
        findViewById<View>(R.id.instructionsEmpty).visibility =
            if (items.isEmpty()) View.VISIBLE else View.GONE
        items.forEach { item -> list.addView(instructionCard(item)) }
    }

    private fun instructionCard(item: InstructionFeed.Item): View {
        val dp = resources.displayMetrics.density
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_row_card)
            setPadding((18 * dp).toInt(), (14 * dp).toInt(), (18 * dp).toInt(), (14 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, (10 * dp).toInt(), 0, 0) }
        }
        val icon = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                resources.getDimensionPixelSize(R.dimen.icon_block_size),
                resources.getDimensionPixelSize(R.dimen.icon_block_size),
            )
            setBackgroundResource(R.drawable.bg_icon_block)
            gravity = Gravity.CENTER
            text = item.icon
            setTextColor(getColor(R.color.tab_text_selected))
            textSize = 13f
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = (10 * dp).toInt() }
        }
        texts.addView(TextView(this).apply {
            text = if (item.count > 1) {
                getString(R.string.instructions_action_count, item.action, item.count)
            } else {
                item.action
            }
            setTextColor(getColor(R.color.text_primary))
            textSize = 15f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        texts.addView(TextView(this).apply {
            text = getString(R.string.instructions_card_time, item.time)
            setTextColor(getColor(R.color.text_caption))
            textSize = 13f
        })
        texts.addView(TextView(this).apply {
            text = getString(R.string.instructions_card_result, item.result)
            setTextColor(getColor(R.color.text_secondary))
            textSize = 13f
        })
        val pill = TextView(this).apply {
            text = item.shortResult
            textSize = 13f
            setPadding((10 * dp).toInt(), (5 * dp).toInt(), (10 * dp).toInt(), (5 * dp).toInt())
            when (item.tone) {
                InstructionFeed.Tone.READY -> {
                    setBackgroundResource(R.drawable.bg_status_pill_ready)
                    setTextColor(getColor(R.color.status_ready))
                }
                InstructionFeed.Tone.PENDING -> {
                    setBackgroundResource(R.drawable.bg_status_pill_pending)
                    setTextColor(getColor(R.color.status_pending))
                }
                else -> {
                    setBackgroundResource(R.drawable.bg_status_pill_hint)
                    setTextColor(getColor(R.color.status_hint))
                }
            }
        }
        row.addView(icon)
        row.addView(texts)
        row.addView(pill)
        return row
    }

    /** 今日娱乐时长：UsageStats 统计，权限未授予时给人话提示 */
    private fun refreshTodayUsage() {
        val minutes = UsageStatsReader.todayEntertainmentMinutes(this)
        findViewById<TextView>(R.id.todayUsage).text = if (minutes == null) {
            getString(R.string.today_need_permission)
        } else {
            UsageStatsReader.format(minutes)
        }
        // 预览稿副行：模式 + 限额一句人话，两项都读 GuardRules 真值（v0.1.9 起不写死「日常」）
        val rules = GuardRules.read(this)
        val modeText = getString(
            if (rules.mode == GuardRules.MODE_FOCUS) R.string.mode_focus else R.string.mode_daily,
        )
        findViewById<TextView>(R.id.currentMode).text =
            if (rules.mode == GuardRules.MODE_FOCUS) {
                getString(R.string.today_mode_hint_focus, modeText)
            } else {
                getString(R.string.today_mode_hint, modeText, rules.dailyLimitMinutes)
            }
        renderLinlinWords()
        renderCurrentRules()
    }

    /** B 项：琳琳的话（本地占位 / 下发留言只读展示，不回显下发字段细节） */
    private fun renderLinlinWords() {
        val words = LinlinWords.read(this)
        findViewById<TextView>(R.id.linlinWordsText).text = words.text
        findViewById<TextView>(R.id.linlinWordsTag).setText(
            if (words.kind == "local") R.string.linlin_words_local_tag else R.string.linlin_words_downlink_tag,
        )
        // 预览稿「守护日记 · 更新时间」行：sentAt 为空时用人话兜底，不编造时间
        findViewById<TextView>(R.id.linlinWordsTime).text =
            if (words.sentAt.isBlank()) {
                getString(R.string.linlin_words_time_local)
            } else {
                getString(R.string.linlin_words_time_downlink, words.sentAt)
            }
    }

    /** B 项：当前规则只读小卡，三行都读 GuardRules 真值，页内不可改 */
    private fun renderCurrentRules() {
        val s = GuardRules.read(this)
        findViewById<TextView>(R.id.currentRulesMode).text = getString(
            if (s.mode == GuardRules.MODE_FOCUS) R.string.mode_focus else R.string.mode_daily,
        )
        findViewById<TextView>(R.id.currentRulesLimit).text =
            getString(R.string.current_rules_limit_value, s.dailyLimitMinutes)
        findViewById<TextView>(R.id.currentRulesFocus).text =
            getString(R.string.current_rules_focus_value, s.focusStartHour, s.focusEndHour)
    }

    private fun refresh() {
        val s = SelfCheck.read(this)
        logPermissionChange(s)
        // IA v2.2：首页只说守护在岗与否，权限逐项状态只在首次引导与「我的 → 权限全要」出现
        val accessibilityReady = s.accessibilityEnabled && s.accessibilityServiceAlive
        findViewById<TextView>(R.id.guardSummary).text = getString(
            if (accessibilityReady) R.string.guard_on_duty else R.string.guard_resting,
        )
        applyPill(findViewById(R.id.guardPill), if (accessibilityReady) LEVEL_READY else LEVEL_PENDING)
        refreshTodayUsage()
        val decision = GuardRules.evaluate(this)
        // 文案与状态一致（v0.2.2 修复）：正在拦截就用「正在拦截」前缀，
        // 旧逻辑把 hint_on 错绑在 accessibilityReady 上，与决策脱节、自相矛盾
        findViewById<TextView>(R.id.guardInterceptHint).text = getString(
            if (decision.intercepting) R.string.guard_intercept_hint_on else R.string.guard_intercept_hint_off,
            decision.reason,
        )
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
        append(" 服务=").append(if (s.accessibilityServiceAlive) "在跑" else "未连接")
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

    /** 部分定制 ROM 不存在目标设置页，避免引导按钮直接抛异常；返回是否成功便于回退 */
    private fun open(intent: Intent): Boolean = runCatching { startActivity(intent) }.isSuccess
}
