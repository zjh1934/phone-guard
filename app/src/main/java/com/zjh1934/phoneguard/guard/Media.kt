package com.zjh1934.phoneguard.guard

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import com.zjh1934.phoneguard.data.Store
import java.io.File
import java.util.Calendar

/** 一段要播的视频：来自安装包或 AI 后来下发的文件 */
class Clip(
    private val asset: String?,
    private val file: File?,
    val muted: Boolean,
    val loop: Boolean,
    val then: Clip?,
) {
    fun open(context: Context, player: MediaPlayer) {
        if (file != null) {
            player.setDataSource(file.absolutePath)
        } else {
            context.assets.openFd(asset!!).use { player.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        }
    }
}

/**
 * 拦截页放哪条：文件名带 teas 的给「刚拦过又点开」，带 night 的给深夜，其余是日常。
 * 安装包里的来自仓库 media/intercept/，控制端下发的优先。
 */
object Media {
    fun dir(context: Context) = File(context.filesDir, "media").apply { mkdirs() }

    private class Video(val name: String, val asset: String?, val file: File?)

    private fun videos(context: Context): List<Video> {
        val custom = dir(context).listFiles { f -> f.name.startsWith("line_") && f.name.endsWith(".mp4") }
            ?.map { Video(it.name, null, it) }.orEmpty()
        if (custom.isNotEmpty()) return custom // 下发过就只播下发的，不再与内置混播
        return context.assets.list("intercept").orEmpty()
            .filter { it.endsWith(".mp4") }
            .map { Video(it, "intercept/$it", null) }
    }

    private fun idle(context: Context): Clip? {
        val custom = File(dir(context), "idle.mp4")
        return if (custom.isFile) Clip(null, custom, muted = true, loop = true, then = null) else null
    }

    /** 播一段带声音的台词；播完停在最后一帧（下发过 idle 就接静音循环） */
    fun next(context: Context, again: Boolean = false): Clip? {
        val all = videos(context)
        if (all.isEmpty()) return idle(context)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val night = hour >= 22 || hour < 6
        fun named(key: String) = all.filter { key in it.name.lowercase() }
        val pool = when {
            again && named("teas").isNotEmpty() -> named("teas")
            night && named("night").isNotEmpty() -> named("night")
            else -> all.filter { "night" !in it.name.lowercase() && "teas" !in it.name.lowercase() }.ifEmpty { all }
        }
        val pick = pool[Store.lineCursor.mod(pool.size)]
        Store.lineCursor += 1
        return Clip(pick.asset, pick.file, muted = false, loop = false, then = idle(context))
    }
}

/** 铺满屏幕（居中裁切）播放视频 */
class VideoStage(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var pending: Clip? = null

    init {
        surfaceTextureListener = this
    }

    fun play(clip: Clip) {
        pending = clip
        if (surface != null) start(clip)
    }

    private fun start(clip: Clip) {
        release()
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            clip.open(context, mp)
            mp.setSurface(surface)
            mp.isLooping = clip.loop
            if (clip.muted) mp.setVolume(0f, 0f)
            mp.setOnPreparedListener {
                fit(it.videoWidth, it.videoHeight)
                it.start()
            }
            mp.setOnCompletionListener { clip.then?.let { next -> play(next) } }
            mp.setOnErrorListener { _, _, _ -> true }
            mp.prepareAsync()
            player = mp
        } catch (e: Exception) {
            mp.release()
        }
    }

    private fun fit(videoWidth: Int, videoHeight: Int) {
        if (videoWidth <= 0 || videoHeight <= 0 || width == 0 || height == 0) return
        val scale = maxOf(width.toFloat() / videoWidth, height.toFloat() / videoHeight)
        val matrix = Matrix()
        matrix.setScale(videoWidth * scale / width, videoHeight * scale / height, width / 2f, height / 2f)
        setTransform(matrix)
    }

    fun release() {
        player?.let { runCatching { it.release() } }
        player = null
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        surface = Surface(texture)
        pending?.let { start(it) }
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        player?.let { fit(it.videoWidth, it.videoHeight) }
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        release()
        surface?.release()
        surface = null
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}
