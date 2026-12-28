package com.zjh1934.phoneguard

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.util.Calendar

/**
 * C 项 / IA-DETAIL：应用详情二级页（从管控宫格点格子进），只读。
 * 真抓：图标、应用名、包名、今日 / 本周时长（queryEvents 按包配对合并）、
 * 当前状态（受管 / 放行 / 永不拦）、历史被拦次数与最近一次拦截时间（守护层日志真文件）。
 * 抓不到就没有假数据；页脚「名单由琳琳下发」。
 */
class AppDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PKG = "app_detail_pkg"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_app_detail)
        findViewById<TextView>(R.id.appDetailBack).setOnClickListener { Haptic.tap(this); finish() }

        val pkg = intent.getStringExtra(EXTRA_PKG).orEmpty()
        if (pkg.isBlank()) { finish(); return }
        val pm = packageManager
        val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
        val label = info?.let { runCatching { it.loadLabel(pm).toString() }.getOrDefault(pkg) } ?: pkg
        findViewById<TextView>(R.id.appDetailName).text = label
        findViewById<TextView>(R.id.appDetailPkg).text = pkg
        if (info != null) {
            runCatching { findViewById<ImageView>(R.id.appDetailIcon).setImageDrawable(info.loadIcon(pm)) }
        }

        val today = AppUsage.minutesFor(this, pkg, days = 1)
        val week = AppUsage.minutesFor(this, pkg, days = 7)
        val managed = pkg in EntertainmentApps.effective(this)
        val never = GuardEngine.isNeverIntercept(this, pkg)
        findViewById<TextView>(R.id.appDetailToday).text =
            getString(R.string.app_detail_today, AppUsage.text(this, today))
        findViewById<TextView>(R.id.appDetailWeek).text =
            getString(R.string.app_detail_week, AppUsage.text(this, week))
        findViewById<TextView>(R.id.appDetailState).text = getString(
            R.string.app_detail_state,
            when {
                never -> getString(R.string.app_detail_state_never)
                managed -> getString(R.string.app_detail_state_managed)
                else -> getString(R.string.app_detail_state_allowed)
            },
        )

        val (count, last) = BlockHistory.of(this, pkg)
        findViewById<TextView>(R.id.appDetailBlocks).text =
            getString(R.string.app_detail_blocks, count)
        findViewById<TextView>(R.id.appDetailLastBlock).text =
            getString(R.string.app_detail_last_block, last ?: getString(R.string.app_detail_none))

        // R27 成品：来源说清楚、放行改得动。放行优先于内置表/自动识别/我加的，且刷新清单不回弹。
        val source = findViewById<TextView>(R.id.appDetailSource)
        val toggle = findViewById<Button>(R.id.appDetailToggle)
        fun renderScope() {
            val allowed = pkg in EntertainmentApps.explicitAllowed(this)
            source.text = getString(R.string.app_detail_source, EntertainmentApps.sourceOf(this, pkg))
            toggle.text = getString(
                if (allowed) R.string.app_detail_btn_add else R.string.app_detail_btn_remove,
            )
        }
        renderScope()
        if (!never) {
            toggle.setOnClickListener {
                Haptic.tap(this)
                val allowed = pkg in EntertainmentApps.explicitAllowed(this)
                EntertainmentApps.setExplicitAllowed(this, pkg, !allowed)
                LocalLog.write(
                    this, LocalLog.Layer.GUARD,
                    "应用详情：${if (allowed) "收回放行" else "移出管控"} $pkg（来源 ${EntertainmentApps.sourceOf(this, pkg)}）",
                )
                Toast.makeText(
                    this,
                    getString(if (allowed) R.string.app_detail_changed_back else R.string.app_detail_changed_free),
                    Toast.LENGTH_SHORT,
                ).show()
                renderScope()
            }
        } else {
            toggle.visibility = android.view.View.GONE
        }
    }
}

/**
 * 按包真抓时长：沿用 M7 的 queryEvents 口径（今日 0 点硬窗口、RESUMED/PAUSED 配对、
 * 时间戳 coerceIn、末尾仍在前台计到 end），扩展到 N 日窗口；事件历史窗口不足时返回 null。
 */
object AppUsage {

    fun minutesFor(context: Context, pkg: String, days: Int): Int? {
        if (!SelfCheck.usageStatsGranted(context)) return null
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (days > 1) cal.add(Calendar.DAY_OF_YEAR, -(days - 1))
        val begin = cal.timeInMillis
        val end = System.currentTimeMillis()
        val mgr = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val events = runCatching { mgr.queryEvents(begin, end) }.getOrNull() ?: return null
        var resumeAt: Long? = null
        var total = 0L
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.packageName != pkg) continue
            val t = e.timeStamp.coerceIn(begin, end)
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> if (resumeAt == null) resumeAt = t
                UsageEvents.Event.ACTIVITY_PAUSED -> {
                    val r = resumeAt
                    if (r != null && t >= r) { total += t - r; resumeAt = null }
                }
            }
        }
        val r = resumeAt
        if (r != null && end >= r) total += end - r
        return (total / 60000L).toInt()
    }

    fun text(context: Context, minutes: Int?): String =
        if (minutes == null) context.getString(R.string.app_detail_need_permission)
        else if (minutes <= 0) context.getString(R.string.today_zero)
        else context.getString(R.string.app_detail_minutes, minutes)

    /**
     * 批量今日时长（v0.2.1 白屏修复）：一次 queryEvents 全量遍历、按包名聚合，
     * 供管控宫格一次取齐。旧的逐格 minutesFor 每格重查一遍全天事件流，
     * 数百个应用就是数百遍全量遍历，是首帧主线程负担的大头。
     * 未授权或查询失败返回 null（调用方按「需权限」展示，与逐格口径一致）。
     */
    fun todayMinutesByPackage(context: Context): Map<String, Int>? {
        if (!SelfCheck.usageStatsGranted(context)) return null
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val begin = cal.timeInMillis
        val end = System.currentTimeMillis()
        val mgr = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
        val events = runCatching { mgr.queryEvents(begin, end) }.getOrNull() ?: return null
        val resumeAt = HashMap<String, Long>()
        val totals = HashMap<String, Long>()
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val pkg = e.packageName ?: continue
            val t = e.timeStamp.coerceIn(begin, end)
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> if (pkg !in resumeAt) resumeAt[pkg] = t
                UsageEvents.Event.ACTIVITY_PAUSED -> {
                    val r = resumeAt.remove(pkg)
                    if (r != null && t >= r) totals[pkg] = (totals[pkg] ?: 0L) + (t - r)
                }
            }
        }
        resumeAt.forEach { (pkg, r) -> if (end >= r) totals[pkg] = (totals[pkg] ?: 0L) + (end - r) }
        return totals.mapValues { (it.value / 60000L).toInt() }
    }
}

/** 历史被拦次数与最近一次拦截时间：只读守护层日志真文件，抓不到就报暂无记录 */
object BlockHistory {
    fun of(context: Context, pkg: String): Pair<Int, String?> {
        val dir = File(context.filesDir, "logs")
        val files = dir.listFiles { f -> f.name.startsWith("guard-") && f.name.endsWith(".log") }
            ?.sortedBy { it.name } ?: return 0 to null
        var count = 0
        var last: String? = null
        files.forEach { f ->
            runCatching {
                f.forEachLine { line ->
                    if (line.contains("拦截") && line.contains(pkg)) {
                        count++
                        val stamp = line.take(19).takeIf { it.length == 19 && it[4] == '-' }
                        if (stamp != null) last = stamp
                    }
                }
            }
        }
        return count to last
    }
}
