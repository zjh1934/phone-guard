package com.zjh1934.phoneguard

import android.content.Context
import android.media.MediaPlayer
import java.io.File

/**
 * 拦截页媒体三层（v0.1.8）：
 *
 * 1. **固定层预置**：APK 内自带形象位与默认台词（`res/drawable/ic_linlin_placeholder.xml`、
 *    `R.string.intercept_linlin_line`），无网可用，永不被下发覆盖。
 * 2. **个性化音频缓存**：`filesDir/media/audio/`，走听本中继下发台词音频，拦截时播放；
 *    无缓存音频则静默，不报错、不发声。
 * 3. **个性化视频下发**：`filesDir/media/video/`，下发并验签落盘后覆盖形象区；失败回滚上一版。
 *
 * 媒体包格式与下发接口见 `docs/INTERCEPT_MEDIA.md`；本轮只落三层目录约定、选层与音频播放，
 * 网络下发只留 `MediaDelivery` 接口定义，不联网闭环。
 */
object InterceptMedia {

    const val LAYER_FIXED = "fixed"
    const val LAYER_AUDIO_CACHE = "personalized_audio_cache"
    const val LAYER_VIDEO_DELIVERY = "personalized_video_delivery"

    private val AUDIO_EXTS = listOf(".mp3", ".m4a", ".aac", ".ogg", ".wav")
    private val VIDEO_EXTS = listOf(".mp4", ".webm", ".3gp")

    fun audioCacheDir(context: Context): File =
        File(context.filesDir, "media/audio").apply { if (!exists()) mkdirs() }

    fun videoDeliveryDir(context: Context): File =
        File(context.filesDir, "media/video").apply { if (!exists()) mkdirs() }

    /** 个性化音频缓存：按文件名取第一份可用音频 */
    fun cachedAudio(context: Context): File? = runCatching {
        audioCacheDir(context).listFiles()
            ?.filter { it.isFile && AUDIO_EXTS.any { e -> it.name.lowercase().endsWith(e) } }
            ?.sortedBy { it.name }
            ?.firstOrNull()
    }.getOrDefault(null)

    /** 个性化视频下发：按文件名取第一份可用视频 */
    fun deliveredVideo(context: Context): File? = runCatching {
        videoDeliveryDir(context).listFiles()
            ?.filter { it.isFile && VIDEO_EXTS.any { e -> it.name.lowercase().endsWith(e) } }
            ?.sortedBy { it.name }
            ?.firstOrNull()
    }.getOrDefault(null)

    /** 台词文本：本轮固定层预置；个性化台词字段下发后由 manifest 覆盖（下轮接） */
    fun dialogueText(context: Context): String = context.getString(R.string.intercept_linlin_line)

    /** 形象区选层：个性化视频下发优先，否则回固定层预置 */
    fun stageLayer(context: Context): String =
        if (deliveredVideo(context) != null) LAYER_VIDEO_DELIVERY else LAYER_FIXED

    /** 三层人话摘要，供拦截页与守护日志核对用，不暴露内部键名 */
    fun layerSummary(context: Context): String = buildString {
        append("形象：").append(
            if (stageLayer(context) == LAYER_VIDEO_DELIVERY) "个性化视频" else "固定层预置",
        )
        append(" · 台词音频：").append(
            if (cachedAudio(context) != null) "缓存已就绪" else "暂无缓存，静默",
        )
    }

    private var player: MediaPlayer? = null

    /** 拦截时播放缓存台词音频；无音频时静默（不播放任何声音），返回是否实际播放 */
    fun playLineAudio(context: Context): Boolean {
        val file = cachedAudio(context)
        if (file == null) {
            LocalLog.write(context, LocalLog.Layer.GUARD, "拦截页：无个性化音频缓存，台词静默")
            return false
        }
        return runCatching {
            releasePlayer()
            player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener { releasePlayer() }
                setOnErrorListener { _, _, _ -> releasePlayer(); true }
                prepare()
                start()
            }
            LocalLog.write(context, LocalLog.Layer.GUARD, "拦截页：播放缓存台词音频 ${file.name}")
            true
        }.onFailure {
            releasePlayer()
            LocalLog.write(
                context, LocalLog.Layer.GUARD,
                "拦截页：台词音频播放失败 ${it.javaClass.simpleName}，静默",
            )
        }.getOrDefault(false)
    }

    /** 页面退出时释放播放器；播放完成/出错也会自动释放 */
    fun releasePlayer() {
        runCatching { player?.release() }
        player = null
    }
}

/**
 * 媒体包下发接口预留（v0.1.8）：本轮只定义端点、字段口径与校验顺序，不发起网络请求。
 * 通道地址由总工下发后写入「我的 → 回传地址」配置，下一轮接 `HttpsUploader` 同源上报链路。
 */
object MediaDelivery {

    const val SCHEMA = "anshou.media.v1"
    const val MANIFEST_PATH = "/media/manifest"
    const val FILE_PATH_PREFIX = "/media/file/"
    const val SIGNATURE_HEADER = "X-Anshou-Signature"

    /** manifest 端点：与回传地址同源拼接 */
    fun manifestUrl(baseUrl: String): String = baseUrl.trimEnd('/') + MANIFEST_PATH

    /** 媒体文件端点：按内容摘要取文件，便于缓存与去重 */
    fun fileUrl(baseUrl: String, sha256: String): String =
        baseUrl.trimEnd('/') + FILE_PATH_PREFIX + sha256

    /** 端侧接口状态：本轮未接通道，只留人话状态 */
    fun status(context: Context): String =
        if (HttpsUploader.url(context).isBlank()) {
            context.getString(R.string.media_delivery_no_channel)
        } else {
            context.getString(R.string.media_delivery_pending)
        }
}
