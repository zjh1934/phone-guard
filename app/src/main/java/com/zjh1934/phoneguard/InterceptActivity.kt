package com.zjh1934.phoneguard

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity

/**
 * 安守拦截页（v0.1.8 重构骨架，v0.1.10 固定层台词轮换与形象视频位）：
 * 全屏琳琳形象区 + 台词文字区 + 三按键。
 *
 * 媒体分三层（见 InterceptMedia / docs/INTERCEPT_MEDIA.md）：
 * - 固定层预置：六条台词与对应音频槽位（文件由总工经仓库下发）、固定层形象视频位与占位图；
 *   每次拦截按 1→6→1 轮换台词，音频文件未下发时台词照常显示、播放静默；
 * - 个性化音频缓存：走听本中继下发，同名文件优先于固定层音频；
 * - 个性化视频下发：落盘后覆盖形象区，播放失败自动回固定层图。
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

        // 本轮只推进一次轮换：台词文字与音频播放共用同一条目
        val line = InterceptMedia.selectLine(this)
        val stage = InterceptMedia.stageVideo(this)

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
        findViewById<TextView>(R.id.interceptLine).text = InterceptMedia.dialogueText(this, line)
        refreshRemaining()
        bindMediaLayers(line, stage)
        // 拦截时播放本条台词音频；文件未下发则静默，不发声、不打扰
        InterceptMedia.playLineAudio(this, line)

        findViewById<Button>(R.id.interceptRequest).setOnClickListener {
            Haptic.key(this) // 申请发出：关键动作双段震
            LocalLog.write(this, LocalLog.Layer.INSTRUCTION, "申请解锁 · 拦截页提交")
            Toast.makeText(this, getString(R.string.intercept_request_done), Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.interceptOpenVault).setOnClickListener {
            Haptic.tap(this)
            startActivity(Intent(this, PasscodeVaultActivity::class.java))
        }
        findViewById<Button>(R.id.interceptDismiss).setOnClickListener { Haptic.tap(this); finish() }
    }

    /** 形象区选层：有视频（个性化下发 / 固定层预置）则播视频，无视频显示固定层图 */
    private fun bindMediaLayers(line: InterceptMedia.FixedLine, stage: InterceptMedia.StageVideo?) {
        val portrait = findViewById<ImageView>(R.id.interceptPortrait)
        val video = findViewById<VideoView>(R.id.interceptVideo)
        val hint = findViewById<TextView>(R.id.interceptStageHint)
        // 媒体包形象图热更新优先，无包时保持 APK 内置固定层图；
        // v0.1.15 中优先级修复：按像素面积采样解码，媒体包下发大图也不会撑爆内存
        InterceptMedia.hotPortraitImage(this)?.let { img ->
            runCatching { decodeSampled(img, portrait) }?.getOrNull()?.let { portrait.setImageBitmap(it) }
        }
        if (stage != null) {
            portrait.visibility = View.GONE
            video.visibility = View.VISIBLE
            hint.setText(
                when (stage.layer) {
                    InterceptMedia.LAYER_MEDIA_PACK -> R.string.intercept_stage_media_pack
                    InterceptMedia.LAYER_VIDEO_DELIVERY -> R.string.intercept_stage_video
                    else -> R.string.intercept_stage_fixed_video
                },
            )
            val fallback = {
                video.visibility = View.GONE
                portrait.visibility = View.VISIBLE
                hint.setText(R.string.intercept_stage_hint)
            }
            video.setOnErrorListener { _, _, _ ->
                fallback()
                LocalLog.write(this, LocalLog.Layer.GUARD, "拦截页：形象视频播放出错，回固定层图")
                true
            }
            runCatching {
                video.setVideoPath(stage.file.absolutePath)
                video.setOnCompletionListener { video.start() } // 循环播放
                video.start()
                LocalLog.write(
                    this, LocalLog.Layer.GUARD,
                    "拦截页：形象区播放" +
                        (when (stage.layer) {
                            InterceptMedia.LAYER_MEDIA_PACK -> "媒体包热更新视频"
                            InterceptMedia.LAYER_VIDEO_DELIVERY -> "个性化视频下发"
                            else -> "固定层预置视频"
                        }) +
                        " ${stage.file.name}",
                )
            }.onFailure {
                fallback()
                LocalLog.write(
                    this, LocalLog.Layer.GUARD,
                    "拦截页：形象视频启动失败 ${it.javaClass.simpleName}，回固定层预置图",
                )
            }
        } else {
            hint.setText(R.string.intercept_stage_hint)
        }
        findViewById<TextView>(R.id.interceptMediaState).text =
            getString(R.string.intercept_media_state, InterceptMedia.layerSummary(this, line, stage))
    }

    /** Android 官方 Loading Large Bitmaps 口径：先读尺寸算 inSampleSize，再按视图面积解码 */
    private fun decodeSampled(file: java.io.File, view: ImageView): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val target = maxOf(view.width, view.height, 720) * maxOf(view.width, view.height, 720)
        var sample = 1
        while (bounds.outWidth * bounds.outHeight / (sample * sample) > target * 2) sample *= 2
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        )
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
