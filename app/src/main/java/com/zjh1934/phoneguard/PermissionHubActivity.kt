package com.zjh1934.phoneguard

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * 「权限全要」集中页（v0.1.15）：安守需要的九项权限在一页逐项要齐。
 *
 * 交互口径借鉴 Android 官方「请求特殊权限」与「请求运行时权限」、getActivity/XXPermissions
 * 的国产 ROM 回退（详见 docs/PERMISSIONS.md）：每项显示真实「已开 / 未开」状态胶囊、
 * 一句人话说明与按 REDMI K80（HyperOS）实际路径写的引导，点「去开启」直达对应系统设置页；
 * 从设置页回来 onResume 自动刷新；全部开齐时总览与九张卡整页变绿完成态。
 * 自启动/后台保活没有标准读取接口，按「用户确认」计入并在卡上明写，不冒充系统读数；
 * 第 25 项另给「接口实测」诊断键，用 AutostartProbe 把 Shizuku 官方 API 与 AOSP/厂商私有接口的
 * 逐项结果写守护日志并在卡上显示结论，结果只作诊断，不改变确认态。
 *
 * 界面沿用 UI-SPEC：白卡片 bg_card、36dp 图标块 bg_icon_block、状态胶囊 bg_status_pill_*、
 * bg_small_button 小键，不堆全宽大按钮、不做主动锁机动作。
 */
class PermissionHubActivity : AppCompatActivity() {

    companion object {
        private const val REQ_NOTIFICATIONS = 8801
        private const val REQ_SHIZUKU = 8802
        private const val TAG_PROBE_RESULT = "probe_result"
    }

    private val dp: Float get() = resources.displayMetrics.density
    private fun px(v: Float): Int = (v * dp).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_permission_hub)
        findViewById<View>(R.id.permBack).setOnClickListener { finish() }
        render()
    }

    /** 从任意系统设置页返回都重新读真实状态，不缓存上一次结果 */
    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val items = PermissionHub.read(this)
        val (granted, total) = PermissionHub.summary(items)
        val allReady = total > 0 && granted == total

        val pill = findViewById<TextView>(R.id.permSummaryPill)
        if (allReady) {
            stylePill(pill, granted = true, needsConfirm = false)
            pill.setText(R.string.perm_all_ready)
        } else {
            pill.setBackgroundResource(R.drawable.bg_status_pill_pending)
            pill.setTextColor(getColor(R.color.status_pending))
            pill.text = getString(R.string.perm_remaining, total - granted)
        }
        findViewById<TextView>(R.id.permSummaryBody).text = getString(
            if (allReady) R.string.perm_summary_done else R.string.perm_hub_body,
        )
        findViewById<TextView>(R.id.permFoot).text = getString(
            if (allReady) R.string.perm_foot_done else R.string.perm_foot_hint,
        )

        val list = findViewById<LinearLayout>(R.id.permList)
        list.removeAllViews()
        items.forEach { item -> list.addView(itemCard(item)) }
    }

    /** 单张权限卡：图标块 + 名称/人话引导 + 状态胶囊 + 一枚小键（沿用 UI-SPEC 组件） */
    private fun itemCard(item: PermissionHub.Item): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            elevation = 2f * dp
            setPadding(px(16f), px(16f), px(16f), px(16f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = px(12f) }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                resources.getDimensionPixelSize(R.dimen.icon_block_size),
                resources.getDimensionPixelSize(R.dimen.icon_block_size),
            )
            setBackgroundResource(R.drawable.bg_icon_block)
            gravity = Gravity.CENTER
            text = item.icon
            setTextColor(getColor(R.color.tab_text_selected))
            textSize = 13f
        })
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = px(10f) }
        }
        texts.addView(TextView(this).apply {
            text = item.title
            setTextColor(getColor(R.color.text_primary))
            textSize = 15f
        })
        texts.addView(TextView(this).apply {
            text = item.guide
            setTextColor(getColor(R.color.text_caption))
            textSize = 13f
        })
        row.addView(texts)
        row.addView(TextView(this).apply {
            setPadding(px(10f), px(5f), px(10f), px(5f))
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = px(6f) }
            stylePill(this, item.granted, item.needsConfirm)
        })
        card.addView(row)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = px(10f) }
        }
        if (!item.granted) {
            actions.addView(smallButton(getString(R.string.perm_go_open)) { onOpen(item) })
        }
        if (item.needsConfirm) {
            actions.addView(
                smallButton(
                    getString(if (item.granted) R.string.perm_unconfirm else R.string.perm_confirm),
                ) {
                    PermissionHub.confirmAutostart(this, !item.granted)
                    render()
                },
            )
            // 第 25 项：接口实测诊断入口，只给依据不改确认态
            actions.addView(smallButton(getString(R.string.perm_probe)) { runProbe(card) })
        }
        if (actions.childCount > 0) card.addView(actions)
        if (item.needsConfirm) {
            card.addView(TextView(this).apply {
                tag = TAG_PROBE_RESULT
                text = getString(R.string.perm_probe_hint)
                setTextColor(getColor(R.color.text_caption))
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = px(8f) }
            })
        }
        return card
    }

    /** 探针在后台线程跑（含 content 命令试探），结论回主线程显示，完整逐项结果写守护日志 */
    private fun runProbe(card: View) {
        val out = card.findViewWithTag<TextView>(TAG_PROBE_RESULT) ?: return
        out.text = getString(R.string.perm_probe_running)
        Thread {
            val report = runCatching { AutostartProbe.run(this) }
                .getOrElse { AutostartProbe.Report(emptyList(), "探针异常：${it.javaClass.simpleName}") }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) out.text = report.humanText()
            }
        }.start()
    }

    private fun stylePill(pill: TextView, granted: Boolean, needsConfirm: Boolean) {
        when {
            granted -> {
                pill.setBackgroundResource(R.drawable.bg_status_pill_ready)
                pill.setTextColor(getColor(R.color.status_ready))
                pill.setText(R.string.perm_state_on)
            }
            needsConfirm -> {
                pill.setBackgroundResource(R.drawable.bg_status_pill_hint)
                pill.setTextColor(getColor(R.color.status_hint))
                pill.setText(R.string.perm_state_confirm)
            }
            else -> {
                pill.setBackgroundResource(R.drawable.bg_status_pill_pending)
                pill.setTextColor(getColor(R.color.status_pending))
                pill.setText(R.string.perm_state_off)
            }
        }
    }

    private fun smallButton(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        setBackgroundResource(R.drawable.bg_small_button)
        setTextColor(getColor(R.color.tab_text_selected))
        textSize = 13f
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        stateListAnimator = null
        setPadding(px(16f), px(10f), px(16f), px(10f))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { marginEnd = px(10f) }
        setOnClickListener { onClick() }
    }

    /** 通知先走官方运行时授权框（Android 13+），其余特殊权限直接跳系统设置页 */
    private fun onOpen(item: PermissionHub.Item) {
        if (item.key == PermissionHub.Key.NOTIFICATIONS &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            runCatching {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            }.onFailure { openSettings(item.key) }
            return
        }
        if (item.key == PermissionHub.Key.SHIZUKU) {
            // R23：软件授权给不了的根因之一——以前没有真正的授权入口。
            val alive = runCatching { rikka.shizuku.Shizuku.pingBinder() }.getOrDefault(false)
            if (alive && !runCatching { rikka.shizuku.Shizuku.isPreV11() }.getOrDefault(false)) {
                runCatching { rikka.shizuku.Shizuku.requestPermission(REQ_SHIZUKU) }
                    .onFailure { openSettings(item.key) }
                Toast.makeText(this, getString(R.string.perm_shizuku_request), Toast.LENGTH_LONG).show()
                return
            }
        }
        openSettings(item.key)
    }

    /**
     * 国产 ROM 入口差异：按 intentsFor 顺序**直接尝试 startActivity**。
     * R23：以前用 resolveActivity 做硬门槛，HyperOS 上不少特殊权限页 resolve 不到却仍能启动，
     * 结果「去开启」变成死键，用户理解为"权限给不了"；现在逐个试，最后兜底应用详情页。
     */
    private fun openSettings(key: PermissionHub.Key) {
        var lastError = ""
        PermissionHub.intentsFor(this, key).forEach { intent ->
            runCatching { startActivity(intent); return }
                .onFailure { lastError = it.javaClass.simpleName }
        }
        Toast.makeText(
            this,
            if (lastError.isEmpty()) getString(R.string.perm_open_failed)
            else getString(R.string.perm_open_failed_reason, lastError),
            Toast.LENGTH_LONG,
        ).show()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_NOTIFICATIONS) return
        render() // 授权结果回来立即复检
        val ok = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        if (!ok) {
            // 官方口径：拒绝后优雅降级，允许再去设置页，不阻塞用户
            Toast.makeText(this, getString(R.string.perm_notice_denied), Toast.LENGTH_SHORT).show()
            openSettings(PermissionHub.Key.NOTIFICATIONS)
        }
    }
}
