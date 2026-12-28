package com.zjh1934.phoneguard

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.MediaPlayer
import java.io.File

/**
 * 拦截页媒体三层（v0.1.8 骨架，v0.1.10 固定层台词轮换与视频位）：
 *
 * 1. **固定层预置**：APK 内自带形象图 `res/drawable/ic_linlin_placeholder.xml`、
 *    六条台词 `intercept_line_1..6`、六条台词音频与一条形象视频的仓库下发位
 *    `app/src/main/assets/media/fixed/`。无网可用，永不被下发覆盖；每次拦截按 1→6→1 轮换。
 * 2. **热更新层（v0.1.11）**：媒体包 `HotUpdate.activeMediaFile()` 提供六条音频与形象图/视频的
 *    **同名覆盖**，台词包 `HotUpdate.activeDialogueTexts()` 覆盖六条文字，不发版也能换；
 *    规则包管名单 / 阈值 / 模式。三类包共用下载→验签→解压→切换→失败回滚流水线。
 * 3. **个性化缓存**：`filesDir/media/audio/`（听本中继预留）与 `filesDir/media/video/`；
 *    优先级低于热更新媒体包。无可用音频静默，不报错、不发声。
 *
 * 媒体包格式与下发接口见 `docs/HOT_UPDATE.md` 与 `docs/INTERCEPT_MEDIA.md`；
 * 文件缺失时：形象区显示固定层图，台词显示对应人话，音频静默。
 */
object InterceptMedia {

    const val LAYER_FIXED = "fixed"
    const val LAYER_FIXED_VIDEO = "fixed_video"
    const val LAYER_AUDIO_CACHE = "personalized_audio_cache"
    const val LAYER_VIDEO_DELIVERY = "personalized_video_delivery"
    const val LAYER_MEDIA_PACK = "media_pack"

    private const val ASSET_FIXED_DIR = "media/fixed"
    private const val FIXED_VIDEO_DIR = "media/fixed"
    private const val FIXED_VIDEO_FILE = "linlin_portrait.mp4"
    /** R27：锁屏《在呢》循环垫底，与台词视频同源入库 */
    private const val LOOP_VIDEO_FILE = "linlin_loop.mp4"
    private const val PREF_NAME = "intercept_media"
    private const val KEY_LINE_INDEX = "line_index"

    private val VIDEO_EXTS = listOf(".mp4", ".webm", ".3gp")

    /** 固定层台词条目：音频文件名 + 台词文案 + 与媒体包 manifest 对齐的 lineId */
    data class FixedLine(val audioFile: String, val lineResId: Int, val lineId: String)

    data class StageVideo(val file: File, val layer: String)

    /** 六条固定台词（v0.1.11），轮换顺序写死；音频可由媒体包热更新同名覆盖 */
    val FIXED_LINES = listOf(
        FixedLine("line_01.mp3", R.string.intercept_line_1, "rest-reminder-01"),
        FixedLine("line_02.mp3", R.string.intercept_line_2, "rest-reminder-02"),
        FixedLine("line_03.mp3", R.string.intercept_line_3, "rest-reminder-03"),
        FixedLine("line_04.mp3", R.string.intercept_line_4, "rest-reminder-04"),
        FixedLine("line_05.mp3", R.string.intercept_line_5, "rest-reminder-05"),
        FixedLine("line_06.mp3", R.string.intercept_line_6, "rest-reminder-06"),
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun audioCacheDir(context: Context): File =
        File(context.filesDir, "media/audio").apply { if (!exists()) mkdirs() }

    fun videoDeliveryDir(context: Context): File =
        File(context.filesDir, "media/video").apply { if (!exists()) mkdirs() }

    private fun fixedVideoDir(context: Context): File =
        File(context.filesDir, FIXED_VIDEO_DIR).apply { if (!exists()) mkdirs() }

    /** 轮换游标：每次拦截推进一条，1→2→3→1；返回本轮选中的固定台词条目并写守护日志 */
    fun selectLine(context: Context): FixedLine {
        val p = prefs(context)
        // 默认值为末条，首次进入即落到第 1 条
        val index = (p.getInt(KEY_LINE_INDEX, FIXED_LINES.size - 1) + 1) % FIXED_LINES.size
        p.edit().putInt(KEY_LINE_INDEX, index).apply()
        val line = FIXED_LINES[index]
        LocalLog.write(
            context, LocalLog.Layer.GUARD,
            "拦截页台词轮换：第 ${index + 1} 条（${line.lineId}），共 ${FIXED_LINES.size} 条",
        )
        return line
    }

    /** 台词文本：台词包热更新优先（六条按序号取），缺条目时回固定层预置 */
    fun dialogueText(context: Context, line: FixedLine): String =
        HotUpdate.activeDialogueTexts(context)?.getOrNull(FIXED_LINES.indexOf(line))
            ?: context.getString(line.lineResId)

    /** 形象图：媒体包热更新优先（png / jpg），无文件则显示 APK 内置固定层图 */
    fun hotPortraitImage(context: Context): File? =
        HotUpdate.activeMediaFile(context, "linlin_portrait.png")
            ?: HotUpdate.activeMediaFile(context, "linlin_portrait.jpg")

    private fun fixedAssetExists(context: Context, name: String): Boolean = runCatching {
        context.assets.list(ASSET_FIXED_DIR)?.contains(name) == true
    }.getOrDefault(false)

    /** 个性化视频下发：按文件名取第一份可用视频 */
    fun deliveredVideo(context: Context): File? = runCatching {
        videoDeliveryDir(context).listFiles()
            ?.filter { it.isFile && VIDEO_EXTS.any { e -> it.name.lowercase().endsWith(e) } }
            ?.sortedBy { it.name }
            ?.firstOrNull()
    }.getOrDefault(null)

    /**
     * 固定层预置视频位：仓库下发到 assets/media/fixed/linlin_portrait.mp4 后，
     * 复制到应用私有目录供 VideoView 按路径播放（VideoView 不能直接读 assets）。
     * 已复制且非空则复用，避免每次拦截重复拷贝；素材替换走下发流程，下轮接。
     */
    private fun fixedVideo(context: Context, name: String = FIXED_VIDEO_FILE): File? {
        if (!fixedAssetExists(context, name)) return null
        val target = File(fixedVideoDir(context), name)
        // R27：APK 升级换了预置素材时按大小重拷，否则旧缓存一直盖着新内容（"视频没放上去"的隐蔽成因）
        val assetSize = runCatching {
            context.assets.open("$ASSET_FIXED_DIR/$name").use { it.available().toLong() }
        }.getOrDefault(-1L)
        if (target.isFile && target.length() > 0 && (assetSize < 0 || target.length() == assetSize)) return target
        return runCatching {
            context.assets.open("$ASSET_FIXED_DIR/$name").use { input ->
                target.outputStream().use { input.copyTo(it) }
            }
            LocalLog.write(context, LocalLog.Layer.GUARD, "拦截页：固定层预置视频已复制到私有目录（$name）")
            target
        }.onFailure {
            LocalLog.write(
                context, LocalLog.Layer.GUARD,
                "拦截页：固定层预置视频复制失败 ${it.javaClass.simpleName}，显示固定层图",
            )
        }.getOrNull()?.takeIf { it.isFile && it.length() > 0 }
    }

    /**
     * 形象区选层（R27 成品）：台词对应的真视频 > 媒体包热更新 > 个性化视频下发 >
     * 固定层预置视频 > 固定层图。仓库 `media/intercept/` 的五条台词视频按 line_0X.mp4 入库，
     * 媒体包同名文件可热更新覆盖，不需要发 APK；第 6 条台词回落到第 1 条真视频。
     */
    fun stageVideo(context: Context, line: FixedLine? = null): StageVideo? {
        val named = line?.let { it.audioFile.removeSuffix(".mp3") + ".mp4" }
        if (named != null) {
            HotUpdate.activeMediaFile(context, named)?.let { return StageVideo(it, LAYER_MEDIA_PACK) }
            fixedVideo(context, named)?.let { return StageVideo(it, LAYER_FIXED_VIDEO) }
            // 第 6 条台词没有独立视频，复用第 1 条真视频，不落回占位图
            fixedVideo(context, "line_01.mp4")?.let { return StageVideo(it, LAYER_FIXED_VIDEO) }
        }
        HotUpdate.activeMediaFile(context, FIXED_VIDEO_FILE)?.let { return StageVideo(it, LAYER_MEDIA_PACK) }
        deliveredVideo(context)?.let { return StageVideo(it, LAYER_VIDEO_DELIVERY) }
        fixedVideo(context)?.let { return StageVideo(it, LAYER_FIXED_VIDEO) }
        return null
    }

    /** 循环垫底：媒体包 > 个性化下发含 loop 的视频 > 固定层《在呢》；没有则由主视频循环 */
    fun loopVideo(context: Context): File? =
        HotUpdate.activeMediaFile(context, LOOP_VIDEO_FILE)
            ?: runCatching {
                videoDeliveryDir(context).listFiles()
                    ?.firstOrNull { it.isFile && it.name.endsWith(".mp4") && it.name.contains("loop") }
            }.getOrNull()
            ?: fixedVideo(context, LOOP_VIDEO_FILE)

    fun stageLayer(context: Context, stage: StageVideo? = stageVideo(context)): String =
        stage?.layer ?: LAYER_FIXED

    /** 台词音频状态，供媒体层摘要与验收核对，不暴露内部键名 */
    fun audioState(context: Context, line: FixedLine): String = when {
        HotUpdate.activeMediaFile(context, line.audioFile) != null -> "媒体包已就绪"
        File(audioCacheDir(context), line.audioFile).let { it.isFile && it.length() > 0 } -> "缓存已就绪"
        fixedAssetExists(context, line.audioFile) -> "固定层预置"
        else -> "暂无文件，静默"
    }

    /** 三层人话摘要：形象层 + 台词轮换序号 + 音频状态 */
    fun layerSummary(context: Context, line: FixedLine, stage: StageVideo?): String = buildString {
        append("形象：").append(
            when (stageLayer(context, stage)) {
                LAYER_MEDIA_PACK -> "媒体包视频"
                LAYER_VIDEO_DELIVERY -> "个性化视频"
                LAYER_FIXED_VIDEO -> "固定层预置视频"
                else -> "固定层预置图"
            },
        )
        append(" · 台词：第 ").append(FIXED_LINES.indexOf(line) + 1).append(" 条")
        append(" · 音频：").append(audioState(context, line))
    }

    private data class AudioSource(val name: String, val fd: AssetFileDescriptor?, val path: String?)

    /** 本条台词的可用音频：媒体包热更新 > 个性化缓存同名文件 > 固定层预置 assets；无文件返回 null */
    private fun resolveAudio(context: Context, line: FixedLine): AudioSource? {
        HotUpdate.activeMediaFile(context, line.audioFile)?.let {
            return AudioSource("媒体包/${it.name}", null, it.absolutePath)
        }
        val cached = File(audioCacheDir(context), line.audioFile)
        if (cached.isFile && cached.length() > 0) {
            return AudioSource(cached.name, null, cached.absolutePath)
        }
        val assetPath = "$ASSET_FIXED_DIR/${line.audioFile}"
        if (!fixedAssetExists(context, line.audioFile)) return null
        val fd = runCatching { context.assets.openFd(assetPath) }.getOrNull()
        if (fd != null && fd.length > 0) return AudioSource(line.audioFile, fd, null)
        // openFd 失败（资产被压缩）：先落到私有缓存再按路径播放；已复制过直接复用，避免每次拦截重写
        val copy = File(context.cacheDir, "media/fixed/${line.audioFile}")
            .apply { parentFile?.mkdirs() }
        if (copy.isFile && copy.length() > 0) return AudioSource(line.audioFile, null, copy.absolutePath)
        return runCatching {
            context.assets.open(assetPath).use { input -> copy.outputStream().use { input.copyTo(it) } }
            AudioSource(line.audioFile, null, copy.absolutePath)
        }.getOrNull()?.takeIf { src ->
            src.path?.let { p -> File(p).length() > 0 } == true
        }
    }

    private var player: MediaPlayer? = null

    /**
     * 拦截时播放当前轮换条目的台词音频；无音频文件时静默（不播放任何声音），返回是否实际播放。
     * 播放完成 / 出错自动释放播放器，AssetFileDescriptor 用完即关。
     */
    fun playLineAudio(context: Context, line: FixedLine): Boolean {
        val src = resolveAudio(context, line) ?: run {
            LocalLog.write(
                context, LocalLog.Layer.GUARD,
                "拦截页：第 ${FIXED_LINES.indexOf(line) + 1} 条台词音频文件未下发，静默",
            )
            return false
        }
        return runCatching {
            releasePlayer()
            val fd = src.fd
            val mp = MediaPlayer().apply {
                if (fd != null) setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
                else setDataSource(requireNotNull(src.path) { "台词音频路径缺失" })
            }
            runCatching { fd?.close() }
            mp.setOnCompletionListener { releasePlayer() }
            mp.setOnErrorListener { _, _, _ -> releasePlayer(); true }
            mp.prepare()
            mp.start()
            player = mp
            LocalLog.write(
                context, LocalLog.Layer.GUARD,
                "拦截页：播放第 ${FIXED_LINES.indexOf(line) + 1} 条台词音频 ${src.name}",
            )
            true
        }.onFailure {
            runCatching { src.fd?.close() }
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
