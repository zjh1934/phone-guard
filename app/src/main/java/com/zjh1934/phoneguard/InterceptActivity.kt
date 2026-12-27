package com.zjh1934.phoneguard

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity

/**
 * 安守拦截页（v0.1.8 重构骨架）：全屏琳琳形象区 + 台词文字区 + 三按键。
 *
 * 媒体分三层（见 InterceptMedia / docs/INTERCEPT_MEDIA.md）：
 * - 固定层预置：APK 内占位形象与默认台词，无网可用；
 * - 个性化音频缓存：拦截时播放缓存台词音频，无音频静默；
 * - 个性化视频下发：视频文件落盘后覆盖形象区。
 * 用户界面只做查看与申请：申请解锁 / 打开口令匣 / 知道了。
 */
class InterceptActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PACKAGE = "blocked_package"
        const val EXTRA_REASON = "blocked_reason"
        const val EXTRA_TEST = "test_intercept"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_intercept)

        val pkg = intent.getStringExtra(EXTRA_PACKAGE) ?: ""
        val isTest = intent.getBooleanExtra(EXTRA_TEST, false)
        val reason = intent.getStringExtra(EXTRA_REASON)
        val label = if (pkg.isEmpty()) "" else EntertainmentApps.labelOf(this, pkg)
        val shown = if (pkg.isEmpty()) {
            getString(R.string.today_guard_no_exempt)
        } else if (label == pkg) {
            pkg
        } else {
            "$label（$pkg）"
        }

        findViewById<TextView>(R.id.interceptApp).text = getString(R.string.intercept_app, shown)
        findViewById<TextView>(R.id.interceptTitle).setText(
            if (isTest) R.string.intercept_test_title else R.string.intercept_title,
        )
        if (isTest) {
            LocalLog.write(this, LocalLog.Layer.GUARD, "测试拦截：安守拦截页已弹出")
        }
        findViewById<TextView>(R.id.interceptReason).text = getString(
            R.string.intercept_reason,
            reason ?: GuardRules.evaluate(this).reason,
        )
        findViewById<TextView>(R.id.interceptLine).text = InterceptMedia.dialogueText(this)
        refreshRemaining()
        bindMediaLayers()
        // 拦截时播放缓存台词音频；无缓存音频时静默，不发声、不打扰
        InterceptMedia.playLineAudio(this)

        findViewById<Button>(R.id.interceptRequest).setOnClickListener {
            LocalLog.write(this, LocalLog.Layer.INSTRUCTION, "申请解锁 · 拦截页提交")
            Toast.makeText(this, getString(R.string.intercept_request_done), Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.interceptOpenVault).setOnClickListener {
            startActivity(Intent(this, PasscodeVaultActivity::class.java))
        }
        findViewById<Button>(R.id.interceptDismiss).setOnClickListener { finish() }
    }

    /** 形象区选层：个性化视频下发优先，否则固定层预置占位形象 */
    private fun bindMediaLayers() {
        val portrait = findViewById<ImageView>(R.id.interceptPortrait)
        val video = findViewById<VideoView>(R.id.interceptVideo)
        val hint = findViewById<TextView>(R.id.interceptStageHint)
        val delivered = InterceptMedia.deliveredVideo(this)
        if (delivered != null) {
            portrait.visibility = View.GONE
            video.visibility = View.VISIBLE
            hint.setText(R.string.intercept_stage_video)
            runCatching {
                video.setVideoPath(delivered.absolutePath)
                video.setOnCompletionListener { video.start() }
                video.start()
                LocalLog.write(
                    this, LocalLog.Layer.GUARD,
                    "拦截页：形象区使用个性化视频下发 ${delivered.name}",
                )
            }.onFailure {
                video.visibility = View.GONE
                portrait.visibility = View.VISIBLE
                hint.setText(R.string.intercept_stage_hint)
                LocalLog.write(
                    this, LocalLog.Layer.GUARD,
                    "拦截页：个性化视频播放失败 ${it.javaClass.simpleName}，回固定层预置",
                )
            }
        }
        findViewById<TextView>(R.id.interceptMediaState).text =
            getString(R.string.intercept_media_state, InterceptMedia.layerSummary(this))
    }

    private fun refreshRemaining() {
        findViewById<TextView>(R.id.interceptRemaining).text =
            if (PrivilegePass.isExempt(this)) {
                getString(R.string.intercept_remaining_exempt, PrivilegePass.remainingMinutes(this))
            } else {
                getString(R.string.intercept_remaining_none)
            }
    }

    override fun onDestroy() {
        InterceptMedia.releasePlayer()
        runCatching { findViewById<VideoView>(R.id.interceptVideo).stopPlayback() }
        super.onDestroy()
    }
}
