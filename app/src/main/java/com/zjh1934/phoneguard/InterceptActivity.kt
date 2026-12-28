package com.zjh1934.phoneguard

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity
import java.io.File

/**
 * 安守拦截页：全屏琳琳视频 + 三角圆钮（钮内只有两字，深底白描边，任何画面上都醒目）。
 *
 * 媒体三层沿用 InterceptMedia（固定层预置 / 媒体包热更新 / 个性化音频与视频缓存）。
 * 播放逻辑先落结构：进页完整播一遍带语音的台词视频；播完不停帧切循环垫底；
 * 无字幕（哥哥定案）：台词只用语音播报，久留不做文字轮换；
 * 哥哥有任何操作立刻切回带语音版本回应。
 * 无视频显示固定层图，无音频静默。
 *
 * 圆钮点 / 长按按 IA-DETAIL（钮面只写两字：知道 / 口令 / 申请）：
 * 左上知道（长按无动作防误触）、左下口令匣、右下申请解锁主钮（长按紧急呼叫琳琳，带状态快照即时上报）。
 */
class InterceptActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PACKAGE = "blocked_package"
        const val EXTRA_REASON = "blocked_reason"
        const val EXTRA_TEST = "test_intercept"
    }

    private var line: InterceptMedia.FixedLine? = null
    private var video: VideoView? = null
    private var portrait: ImageView? = null
    private var stage: InterceptMedia.StageVideo? = null
    private var loopStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_intercept)

        val pkg = intent.getStringExtra(EXTRA_PACKAGE) ?: ""
        val isTest = intent.getBooleanExtra(EXTRA_TEST, false)
        val reason = intent.getStringExtra(EXTRA_REASON)
        val label = if (pkg.isEmpty()) "" else EntertainmentApps.labelOf(this, pkg)
        val shown = if (pkg.isEmpty()) getString(R.string.today_guard_no_exempt) else label
        if (isTest) {
            LocalLog.write(this, LocalLog.Layer.GUARD, "测试拦截：安守拦截页已弹出")
        }
        LocalLog.write(
            this, LocalLog.Layer.GUARD,
            "拦截页：${if (shown.isBlank()) "自检" else shown}，" +
                (reason ?: GuardRules.evaluate(this).reason),
        )

        // E 项：interceptStage 保 24dp 圆角（背景 bg_card 提供轮廓）
        val stageView = findViewById<View>(R.id.interceptStage)
        stageView.outlineProvider = ViewOutlineProvider.BACKGROUND
        stageView.clipToOutline = true

        val picked = InterceptMedia.selectLine(this)
        line = picked
        stage = InterceptMedia.stageVideo(this)

        bindMediaLayers(picked, stage)
        // 进页先完整播一遍带语音的台词视频；无音频静默
        InterceptMedia.playLineAudio(this, picked)
        bindRoundButtons()
    }

    /** 形象区选层：有视频则铺满播放，播完切循环垫底；媒体缺失回固定层静态图 */
    private fun bindMediaLayers(line: InterceptMedia.FixedLine, stage: InterceptMedia.StageVideo?) {
        portrait = findViewById(R.id.interceptPortrait)
        video = findViewById(R.id.interceptVideo)
        InterceptMedia.hotPortraitImage(this)?.let { img ->
            runCatching { decodeSampled(img, portrait!!) }?.getOrNull()?.let { portrait?.setImageBitmap(it) }
        }
        if (stage != null) {
            portrait?.visibility = View.GONE
            video?.visibility = View.VISIBLE
            val fallback = {
                video?.visibility = View.GONE
                portrait?.visibility = View.VISIBLE
                LocalLog.write(this, LocalLog.Layer.GUARD, "拦截页：形象视频不可用，回固定层图")
            }
            video?.setOnErrorListener { _, _, _ -> fallback(); true }
            runCatching {
                video?.setVideoPath(stage.file.absolutePath)
                video?.setOnCompletionListener { startLoopVideo(stage) }
                video?.start()
                LocalLog.write(this, LocalLog.Layer.GUARD, "拦截页：播放带语音台词视频 ${stage.file.name}")
            }.onFailure { fallback() }
        } else {
            LocalLog.write(this, LocalLog.Layer.GUARD, "拦截页：媒体缺失，显示固定层静态图")
        }
    }

    /** 播完不停帧：优先切琳琳日常循环短片无声循环垫底，无素材则主视频循环 */
    private fun startLoopVideo(mainStage: InterceptMedia.StageVideo) {
        if (loopStarted) {
            runCatching { video?.start() }
            return
        }
        loopStarted = true
        val loop = HotUpdate.activeMediaFile(this, "linlin_loop.mp4")
            ?: runCatching {
                InterceptMedia.videoDeliveryDir(this).listFiles()
                    ?.firstOrNull { it.isFile && it.name.endsWith(".mp4") && it.name.contains("loop") }
            }.getOrNull()
        val target = loop ?: mainStage.file
        runCatching {
            video?.setOnCompletionListener { video?.start() }
            if (target.absolutePath != mainStage.file.absolutePath) {
                video?.setVideoPath(target.absolutePath)
                video?.start()
                LocalLog.write(this, LocalLog.Layer.GUARD, "拦截页：切日常循环短片垫底 ${target.name}")
            } else {
                video?.start()
                LocalLog.write(this, LocalLog.Layer.GUARD, "拦截页：无垫底素材，主视频循环不息帧")
            }
        }.onFailure {
            LocalLog.write(this, LocalLog.Layer.GUARD, "拦截页：垫底切换失败，主视频继续循环")
            runCatching { video?.start() }
        }
    }

    /** 哥哥有任何操作立刻切回带语音版本回应：重播台词音频与视频（台词只出声、不上字幕） */
    private fun respondWithVoice() {
        val current = line ?: return
        InterceptMedia.playLineAudio(this, current)
        val s = stage
        if (s != null) {
            loopStarted = false
            runCatching {
                video?.setOnCompletionListener { startLoopVideo(s) }
                video?.setVideoPath(s.file.absolutePath)
                video?.start()
            }
        }
    }

    /** 三角圆钮：点按与长按按 IA-DETAIL 写死，用户界面只做查看与申请 */
    private fun bindRoundButtons() {
        // 派单要求圆钮用 clipToOutline 裁圆：oval 背景提供轮廓，三键逐个裁剪
        listOf(R.id.interceptDismiss, R.id.interceptOpenVault, R.id.interceptRequest).forEach { id ->
            findViewById<View>(id).apply {
                outlineProvider = ViewOutlineProvider.BACKGROUND
                clipToOutline = true
            }
        }
        // 左上知道了：点=退出拦截回桌面，长按无动作（防误触）
        findViewById<View>(R.id.interceptDismiss).setOnClickListener {
            Haptic.tap(this)
            LocalLog.write(this, LocalLog.Layer.GUARD, "拦截页：知道了，退出")
            finish()
        }
        findViewById<View>(R.id.interceptDismiss).setOnLongClickListener { true }

        // 左下口令匣：点=开匣浮层选卡，长按=最近一张可用卡一键使用
        findViewById<View>(R.id.interceptOpenVault).setOnClickListener {
            Haptic.tap(this)
            showVaultPicker()
        }
        findViewById<View>(R.id.interceptOpenVault).setOnLongClickListener {
            Haptic.key(this)
            val latest = PasscodeVault.unused(this).firstOrNull()
            if (latest == null) {
                Toast.makeText(this, getString(R.string.intercept_vault_empty), Toast.LENGTH_SHORT).show()
            } else {
                useCard(latest.code)
            }
            true
        }

        // 右下申请解锁主钮：点=发申请转「等琳琳回应」，长按=紧急呼叫琳琳
        findViewById<View>(R.id.interceptRequest).setOnClickListener {
            Haptic.key(this)
            LocalLog.write(this, LocalLog.Layer.INSTRUCTION, "申请解锁 · 拦截页提交")
            findViewById<TextView>(R.id.interceptWaiting).visibility = View.VISIBLE
            Toast.makeText(this, getString(R.string.intercept_request_done), Toast.LENGTH_SHORT).show()
            respondWithVoice()
        }
        findViewById<View>(R.id.interceptRequest).setOnLongClickListener {
            Haptic.key(this)
            StatusSnapshot.emergency(this) // 落本地事件 + 通道即时上报状态快照
            Toast.makeText(this, getString(R.string.intercept_emergency_done), Toast.LENGTH_SHORT).show()
            respondWithVoice()
            true
        }
    }

    /** 口令匣浮层：居中弹窗列出未使用卡，选完回拦截页或直接放行 */
    private fun showVaultPicker() {
        val cards = PasscodeVault.unused(this)
        if (cards.isEmpty()) {
            Toast.makeText(this, getString(R.string.intercept_vault_empty), Toast.LENGTH_SHORT).show()
            return
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 8)
        }
        cards.forEach { entry ->
            box.addView(TextView(this).apply {
                text = getString(R.string.intercept_vault_card, entry.title, entry.reason)
                setTextColor(getColor(R.color.text_primary))
                textSize = 15f
                setPadding(12, 14, 12, 14)
                setOnClickListener { useCard(entry.code) }
            })
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.intercept_vault_title)
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setGravity(Gravity.CENTER)
            dialog.window?.setBackgroundDrawableResource(R.drawable.bg_dialog_card)
        }
        dialog.show()
    }

    private fun useCard(code: String) {
        Haptic.key(this)
        val r = PasscodeVault.use(this, code)
        Toast.makeText(this, r.message, Toast.LENGTH_LONG).show()
        LocalLog.write(this, LocalLog.Layer.GUARD, "拦截页：口令匣一键使用，${r.message}")
        respondWithVoice()
        if (r.ok) finish() // 直接放行
    }

    /** Android 官方 Loading Large Bitmaps 口径：先读尺寸算 inSampleSize，再按视图面积解码 */
    private fun decodeSampled(file: File, view: ImageView): Bitmap? {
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

    /** R27：用户一离开（按 Home、返回、切去安守）就关掉拦截页。
     * 旧版拦截页留在任务栈，之后打开安守会先撞见它，体感成了"打开安守就弹拦截"。 */
    override fun onStop() {
        super.onStop()
        finish()
    }

    override fun onDestroy() {
        InterceptMedia.releasePlayer()
        runCatching { video?.stopPlayback() }
        super.onDestroy()
    }
}
