package com.zjh1934.phoneguard

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.core.util.AtomicFile
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.HashingSource
import okio.buffer
import okio.sink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * 统一热更新底层（v0.1.12 借鉴成熟开源方案重写，不自搓协议与网络/文件事务）。
 *
 * 借鉴来源与落点（全文见 docs/HOT_UPDATE.md「借鉴的成熟开源方案」）：
 * - **The Update Framework（TUF，CNCF 规范）**：签名元数据、version 单调防回滚攻击、
 *   expires 防冻结/快进攻击、targets 元数据的 hashes+length 清单、信任根不依赖外部 PKI、
 *   对元数据 Canonical JSON 做签名。本工程 manifest 对应 TUF 的 signed 元数据，
 *   `files[]`（sha256+size）对应 targets，`key_id` 对应 KEYID，`issuedAt+ttlHours` 对应 expires。
 * - **Chromium Component Updater / ComponentUnpacker（BSD-3）**：Update Check → Download →
 *   Verify → Unzip → Install → Finish，任一步出错跳过后续并 Finish；错误码分类与 Omaha
 *   protocol_3.1 的 ping-back 事件类别（下载/验签/解压/安装）用于守护层日志。
 * - **CRX3（Chromium，BSD-3）**：签名容器 = 头部公钥证明 + zip 归档，验签覆盖归档内容；
 *   本工程简化为 manifest 内置签名 + 包体 sha256 + 逐文件清单，验签公钥内置 APK。
 * - **OkHttp 4.12.0 / Okio 3.6.0（square，Apache-2.0）**：HTTPS 下载、超时/连接池、
 *   流式 I/O 与摘要计算，替代手写 HttpURLConnection 与手写字节拷贝。
 * - **androidx.core.util.AtomicFile（AndroidX / AOSP，Apache-2.0）**：版本状态的
 *   startWrite/finishWrite/failWrite 原子提交（.new 临时文件 + sync + rename），
 *   替代手写 SharedPreferences 多键半提交；切换失败天然回到上一份已提交状态。
 * - **Snyk「Zip Slip」披露与修复**：解压逐条目用 canonicalPath 校验落点在暂存目录内，
 *   拒绝 `../` 与绝对路径；Android 14 的 ZipInputStream 另有内置检测，此处显式兜底。
 *
 * 三类包：规则包 anshou.rules.v1（管控名单 / 阈值 / 模式）、媒体包 anshou.media.v1
 * （六条台词音频 + 形象图 / 视频）、台词包 anshou.dialogue.v1（六条台词文字）。
 * 包 = manifest.json + 若干文件，打成 zip 下发；manifest 内含 schema / type / version /
 * issuedAt / ttlHours / package_sha256 / files[]（name + sha256 + size）/ payload /
 * signature / key_id。签名用 APK 内置 RSA 验签公钥（与指令包同一信任根），
 * `SHA256withRSA` 验签 Canonical JSON 元数据串，签名私钥不进客户端与公开仓。
 *
 * 端侧目录：filesDir/hotupdate/<type>/{active, previous, staging-<version>}；
 * active 为当前生效版、previous 为可回滚上一版，切换用目录重命名，失败即恢复 previous。
 * 通道地址来自「我的 → 回传地址」（ChannelConfig.url()，只认 https://，默认未配置），
 * 地址未下发时不做任何网络动作、本地版本不变；签名头沿用 X-Anshou-Signature 的
 * HMAC 约定（密钥只存设备私有配置）。
 *
 * 包格式与下发接口全文见 docs/HOT_UPDATE.md。服务端端点由总工后续下发地址后接入，
 * 不因地址缺失降级为不验签通过。
 */
object HotUpdate {

    private const val LEGACY_PREF_NAME = "hot_update"
    private const val ROOT_DIR = "hotupdate"
    private const val MANIFEST_NAME = "manifest.json"
    private const val STATE_NAME = "state.json"
    private const val TIMEOUT_MS = 10_000L
    private const val MAX_TEXT_LINES = 6

    /** 三类包：key 同时是端侧目录名与下发端点路径段 */
    enum class PackType(val key: String, val schema: String, val label: String) {
        RULES("rules", "anshou.rules.v1", "规则包"),
        MEDIA("media", "anshou.media.v1", "媒体包"),
        DIALOGUE("dialogue", "anshou.dialogue.v1", "台词包"),
    }

    /** 清单条目：文件名 + 内容摘要 + 字节数，对应 TUF targets 元数据的 TARGETPATH / HASHES / LENGTH */
    data class Entry(val name: String, val sha256: String, val size: Long)

    data class Manifest(
        val schema: String,
        val type: PackType,
        val version: Int,
        val issuedAt: Long,
        val ttlHours: Long,
        val packageSha256: String,
        val entries: List<Entry>,
        val payload: JSONObject,
        val signature: String,
        val keyId: String,
    )

    data class ApplyResult(
        val ok: Boolean,
        val message: String,
        val version: Int = 0,
        val rolledBack: Boolean = false,
    )

    /**
     * 阶段错误码，借鉴 Chromium ComponentUnpacker.Error 与 Omaha protocol_3.1 的
     * ping-back errorcat（下载 / 验签 / 解压 / 安装），写进守护层日志便于分类排查。
     */
    private enum class StageError(val label: String) {
        INVALID_FILE("包体无效"),
        MANIFEST("元数据无效"),
        SIGNATURE("验签失败"),
        ROLLBACK("版本回滚攻击"),
        FROZEN("元数据过期/冻结"),
        DOWNLOAD_HASH("下载摘要或长度不符"),
        UNZIP_PATH("解压路径穿越"),
        UNZIP("解压失败"),
        INSTALL("切换安装失败"),
        EFFECT("生效失败"),
        IO("读写失败"),
    }

    /** OkHttp 客户端：成熟 TLS、连接池、超时；禁重定向避免签名头被转发到第三方域 */
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            // 媒体包可能较大：总时长放宽到 3 分钟，单次读超时仍 10 秒（v0.1.15 中优先级修复）
            .callTimeout(3, TimeUnit.MINUTES)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private fun legacyPrefs(context: Context) =
        context.getSharedPreferences(LEGACY_PREF_NAME, Context.MODE_PRIVATE)

    private fun root(context: Context): File =
        File(context.filesDir, ROOT_DIR).apply { if (!exists()) mkdirs() }

    private fun typeDir(context: Context, type: PackType): File =
        File(root(context), type.key).apply { if (!exists()) mkdirs() }

    private fun activeDir(context: Context, type: PackType): File =
        File(typeDir(context, type), "active")

    private fun previousDir(context: Context, type: PackType): File =
        File(typeDir(context, type), "previous")

    /**
     * 版本状态用 AndroidX AtomicFile 原子提交（借鉴 AOSP AtomicFile）：
     * 首次运行从 v0.1.11 的 SharedPreferences 迁移一次，保证覆盖安装保数据。
     */
    private fun stateFile(context: Context): AtomicFile = AtomicFile(File(root(context), STATE_NAME))

    private fun readState(context: Context): JSONObject = runCatching {
        JSONObject(String(stateFile(context).readFully(), Charsets.UTF_8))
    }.getOrElse {
        val p = legacyPrefs(context)
        val migrated = JSONObject()
        PackType.values().forEach { t ->
            migrated.put(t.key, JSONObject().apply {
                put("version", p.getInt("version_${t.key}", 0))
                put("prev_version", p.getInt("prev_version_${t.key}", 0))
                put("error", p.getString("error_${t.key}", "") ?: "")
            })
        }
        runCatching { writeState(context, migrated) }
        migrated
    }

    private fun writeState(context: Context, state: JSONObject) {
        val atomic = stateFile(context)
        val out = atomic.startWrite()
        try {
            out.write(state.toString().toByteArray(Charsets.UTF_8))
            atomic.finishWrite(out)
        } catch (e: Exception) {
            atomic.failWrite(out)
            throw e
        }
    }

    private fun stateOf(context: Context, type: PackType): JSONObject =
        readState(context).optJSONObject(type.key) ?: JSONObject()

    private fun writeTypeState(context: Context, type: PackType, change: (JSONObject) -> Unit) {
        val state = readState(context)
        val o = state.optJSONObject(type.key) ?: JSONObject()
        change(o)
        state.put(type.key, o)
        writeState(context, state)
    }

    fun activeVersion(context: Context, type: PackType): Int = stateOf(context, type).optInt("version", 0)

    private fun previousVersion(context: Context, type: PackType): Int =
        stateOf(context, type).optInt("prev_version", 0)

    private fun setVersion(context: Context, type: PackType, active: Int, previous: Int) {
        writeTypeState(context, type) { o ->
            o.put("version", active)
            o.put("prev_version", previous)
        }
    }

    fun lastError(context: Context, type: PackType): String =
        stateOf(context, type).optString("error", "")

    private fun setError(context: Context, type: PackType, message: String) {
        writeTypeState(context, type) { o -> o.put("error", message) }
    }

    /** 当前生效版里的某个文件；无包或文件缺失返回 null */
    fun activeFile(context: Context, type: PackType, name: String): File? =
        File(activeDir(context, type), name).takeIf { it.isFile && it.length() > 0 }

    /** 媒体包优先文件：六条台词音频与形象图 / 视频都走这里，不发版也能换 */
    fun activeMediaFile(context: Context, name: String): File? = activeFile(context, PackType.MEDIA, name)

    /** 台词包的六条文字；无台词包或格式不对时返回 null，由固定层台词兜底 */
    fun activeDialogueTexts(context: Context): List<String>? {
        val file = activeFile(context, PackType.DIALOGUE, "dialogue.json") ?: return null
        return runCatching {
            val lines = JSONObject(file.readText()).optJSONArray("lines") ?: JSONArray()
            (0 until lines.length()).mapNotNull { lines.optString(it, "").takeIf { s -> s.isNotBlank() } }
                .take(MAX_TEXT_LINES).takeIf { it.isNotEmpty() }
        }.getOrDefault(null)
    }

    /** 版本号与清单的人话摘要，供「规则包版本」与「热更新检查」二级页显示 */
    fun status(context: Context): String = buildString {
        PackType.values().forEach { t ->
            val v = activeVersion(context, t)
            val dir = activeDir(context, t)
            val count = dir.listFiles()?.count { it.isFile } ?: 0
            append(t.label).append("：").append(if (v > 0) "v$v（$count 个文件）" else "暂无，使用内置默认")
            if (lastError(context, t).isNotBlank()) append(" · 上次失败：").append(lastError(context, t))
            append('\n')
        }
        // v0.1.16：缺地址时明确写「未配置」，且不降级为不验签通过
        append("通道：").append(ChannelConfig.status(context))
        append(" · 信任根：APK 内置公钥，不依赖外部 PKI（TUF 口径）")
    }

    /** 三类包逐一套用同一流水线，结果拼成人话；由二级页放在后台线程调用 */
    fun checkAll(context: Context): String {
        if (!ChannelConfig.configured(context)) {
            val text = context.getString(R.string.hot_update_no_channel)
            LocalLog.write(context, LocalLog.Layer.GUARD, "热更新定时/手动检查：$text（不降级为不验签通过）")
            return text
        }
        return PackType.values().joinToString("\n") { t ->
            val r = checkAndApply(context, t)
            "${t.label}：${r.message}"
        }
    }

    /** 媒体包单独检查：与三类包共用同一状态机，不另起一套（v0.1.16 媒体下发客户端收口） */
    fun checkMedia(context: Context): ApplyResult = checkAndApply(context, PackType.MEDIA)

    /**
     * Omaha protocol_3.1 的三段式会话：Update Check（manifest）→ Download（按 sha256 取包）→
     * Ping-back（守护层日志按阶段错误码分类）。hash/size 不符也算下载错误，本地版本不变。
     */
    fun checkAndApply(context: Context, type: PackType): ApplyResult {
        if (!ChannelConfig.configured(context)) {
            // 地址可配置、默认未配置态：明确显示未配置，绝不降级为不验签通过（v0.1.16）
            return ApplyResult(false, context.getString(R.string.hot_update_no_channel))
        }
        val base = ChannelConfig.url(context)
        return runCatching {
            val manifestUrl = manifestUrl(base, type)
            val manifestText = String(httpGet(context, manifestUrl, manifestUrl), Charsets.UTF_8)
            val remote = parseManifest(manifestText, type)
                ?: return stageFail(context, type, StageError.MANIFEST, "manifest 格式或包类型不符")
            if (!verifySignature(context, canonical(remote), remote.signature)) {
                return stageFail(context, type, StageError.SIGNATURE, "manifest 验签失败，已丢弃")
            }
            if (remote.version <= activeVersion(context, type)) {
                // 已是最新是正常状态，不写错误、不记攻击日志（总工审查修复 5220397）
                return ApplyResult(true, "已是最新 v${activeVersion(context, type)}，无需更新")
            }
            val zipUrl = packageUrl(base, remote.packageSha256)
            // v0.1.15 高优先级修复：包体流式落盘，不再把整个 zip（媒体包可能几十 MB）读进 ByteArray
            val zip = File(typeDir(context, type), "download.zip").apply { delete() }
            httpGetToFile(context, zipUrl, zipUrl, zip)
            if (sha256Hex(zip) != remote.packageSha256.lowercase()) {
                // 失败保留现场：坏包与原因一起归档，不静默删除（v0.1.16 媒体下发收口）
                preserveScene(context, type, remote.version, StageError.DOWNLOAD_HASH,
                    "包体 sha256 与 manifest 不符，已丢弃", zip, null)
                zip.delete()
                return stageFail(context, type, StageError.DOWNLOAD_HASH, "包体 sha256 与 manifest 不符，已丢弃")
            }
            applyZip(context, type, zip)
        }.onFailure {
            setError(context, type, "下载失败：${it.javaClass.simpleName}")
            LocalLog.write(context, LocalLog.Layer.GUARD, "热更新 ${type.label} 下载失败：${it.javaClass.simpleName}")
        }.getOrDefault(ApplyResult(false, "下载失败，本地版本不变"))
    }

    private fun stageFail(context: Context, type: PackType, e: StageError, message: String): ApplyResult {
        setError(context, type, message)
        LocalLog.write(context, LocalLog.Layer.GUARD, "热更新 ${type.label} ping-back errorcat=${e.name} ${e.label}：$message")
        return ApplyResult(false, message)
    }

    /** 本地导入验收入口（ByteArray）：与网络下载共用验签 / 解压 / 切换 / 回滚全流程 */
    fun applyLocalZip(context: Context, type: PackType, zip: ByteArray): ApplyResult {
        val file = File(typeDir(context, type), "local-import.zip").apply { delete() }
        return runCatching {
            file.writeBytes(zip)
            applyZip(context, type, file)
        }.getOrElse { ApplyResult(false, "本地包读取失败：${it.javaClass.simpleName}") }
    }

    /**
     * 本地导入验收入口（SAF Uri）：流式落盘，媒体包几十 MB 也不进内存（v0.1.16）。
     * 落盘后走与网络下载完全相同的 applyZip 状态机，不另起一套。
     */
    fun applyLocalZip(context: Context, type: PackType, uri: Uri): ApplyResult {
        val file = File(typeDir(context, type), "local-import.zip").apply { delete() }
        return runCatching {
            val src = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("无法读取所选文件")
            src.use { input ->
                file.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
            }
            if (!file.isFile || file.length() == 0L) throw IllegalStateException("所选文件为空")
            LocalLog.write(
                context, LocalLog.Layer.GUARD,
                "热更新 ${type.label} 本地包已流式落盘（${file.length()} 字节），交给统一状态机验签解压",
            )
            applyZip(context, type, file)
        }.getOrElse { ApplyResult(false, "本地包读取失败：${it.javaClass.simpleName}，本地版本不变") }
    }

    /** 媒体包本地导入专用入口：可导入已签发示例媒体包验证全链路 */
    fun importMediaZip(context: Context, uri: Uri): ApplyResult =
        applyLocalZip(context, PackType.MEDIA, uri)

    /**
     * Chromium ComponentUnpacker 状态机：Verify → Unzip → Install → Finish，
     * 任一步抛错即跳过后续并 Finish（清暂存、恢复 previous、写错误码与守护日志）。
     * 绝不把未验签的包切到 active。
     */
    private fun applyZip(context: Context, type: PackType, zip: File): ApplyResult {
        val dir = typeDir(context, type)
        val temp = zip
        val active = activeDir(context, type)
        val previous = previousDir(context, type)
        var staging: File? = null
        return try {
            // 预读 manifest 只为拿版本号以命名暂存目录；正式验签在 Verify 阶段对包内 manifest 做
            val head = readZipEntry(zip, MANIFEST_NAME)
                ?: throw StageException(StageError.MANIFEST, "包内缺少 $MANIFEST_NAME")
            val draft = parseManifest(head, type)
                ?: throw StageException(StageError.MANIFEST, "包内 manifest 格式不符")
            staging = File(dir, "staging-${draft.version}")
            staging.deleteRecursively()
            if (!staging.mkdirs()) throw StageException(StageError.IO, "暂存目录创建失败")

            // Unzip：Okio 流式 I/O + Zip Slip canonicalPath 校验
            unzipStage(zip, staging)

            // Verify：TUF 口径的签名元数据 → 有效期 → 版本单调 → targets 清单
            val manifestFile = File(staging, MANIFEST_NAME)
            if (!manifestFile.isFile) throw StageException(StageError.MANIFEST, "解压后缺少 $MANIFEST_NAME")
            val manifest = parseManifest(manifestFile.readText(), type)
                ?: throw StageException(StageError.MANIFEST, "解压后 manifest 格式不符")
            verifyStage(context, type, manifest, staging)

            // Install：active → previous，staging → active；状态用 AtomicFile 原子提交
            val oldVersion = activeVersion(context, type)
            val oldPrevVersion = previousVersion(context, type)
            previous.deleteRecursively()
            val hadActive = active.exists()
            if (hadActive && !active.renameTo(previous)) {
                throw StageException(StageError.INSTALL, "当前版本备份失败")
            }
            if (!staging.renameTo(active)) {
                if (hadActive) previous.renameTo(active)
                throw StageException(StageError.INSTALL, "切换 active 失败")
            }
            setVersion(context, type, manifest.version, oldVersion)
            setError(context, type, "")

            // Effect：规则 / 台词 / 媒体各自应用；任一步失败回滚到 previous
            val effect = runCatching { applyEffects(context, type, manifest.version) }
                .getOrElse { ApplyResult(false, it.message ?: "应用失败") }
            if (!effect.ok) {
                rollback(context, type)
                return stageFail(
                    context, type, StageError.EFFECT,
                    "${type.label} v${manifest.version} 生效失败，已回滚到 v$oldVersion：${effect.message}",
                )
            }
            LocalLog.write(
                context, LocalLog.Layer.GUARD,
                "热更新 ${type.label} v$oldVersion → v${manifest.version}：验签·解压·清单·切换通过" +
                    "，上一版 v$oldPrevVersion 已归档，清单 ${manifest.entries.size} 项（TUF targets 口径）",
            )
            ApplyResult(
                true,
                "已更新到 v${manifest.version}（${manifest.entries.size} 个文件），上一版 v$oldVersion 可回滚",
                manifest.version,
            )
        } catch (e: StageException) {
            // Finish：失败回滚 + ping-back 错误码日志
            finishFailure(context, type, staging, temp, active, previous, e.stage, e.message ?: e.stage.label)
        } catch (e: Exception) {
            finishFailure(context, type, staging, temp, active, previous, StageError.IO,
                e.message ?: e.javaClass.simpleName)
        } finally {
            temp.delete()
        }
    }

    private class StageException(val stage: StageError, message: String) : Exception(message)

    /** Unzip 阶段：Okio source/sink 流式拷贝；Zip Slip 修复用 canonicalPath 前缀校验 */
    private fun unzipStage(zip: File, staging: File) {
        val destRoot = staging.canonicalPath
        ZipInputStream(zip.inputStream()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name
                val target = File(staging, name)
                val canonical = target.canonicalPath
                // Snyk Zip Slip 修复：规范路径必须落在暂存目录内；同时显式拒绝绝对路径与穿越序列
                if (name.startsWith("/") || name.startsWith("\\") || name.contains("..") ||
                    (canonical != destRoot && !canonical.startsWith(destRoot + File.separator))
                ) {
                    zis.closeEntry()
                    throw StageException(StageError.UNZIP_PATH, "非法的压缩包路径：$name")
                }
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    // 不关闭 zis 派生的 Source，避免提前关掉 ZipInputStream 无法读后续条目
                    val src = zis.source().buffer()
                    target.sink().buffer().use { sink -> src.readAll(sink) }
                }
                zis.closeEntry()
            }
        }
    }

    /** Verify 阶段：TUF 签名元数据 → expires → 版本单调 → targets hashes/length 逐项核对 */
    private fun verifyStage(
        context: Context, type: PackType, manifest: Manifest, staging: File,
    ) {
        if (!verifySignature(context, canonical(manifest), manifest.signature)) {
            throw StageException(StageError.SIGNATURE, "验签失败，包可能被改动或非守护方签发")
        }
        val now = System.currentTimeMillis()
        if (manifest.issuedAt <= 0 || now > manifest.issuedAt + manifest.ttlHours * 3_600_000L) {
            throw StageException(StageError.FROZEN, "包已过期或签发时间无效")
        }
        if (manifest.version <= activeVersion(context, type)) {
            throw StageException(
                StageError.ROLLBACK,
                "版本号 ${manifest.version} 不高于当前 v${activeVersion(context, type)}",
            )
        }
        manifest.entries.forEach { e ->
            if (e.name == MANIFEST_NAME || e.name.contains("..") || e.name.startsWith("/")) {
                throw StageException(StageError.MANIFEST, "清单条目非法：${e.name}")
            }
            val f = File(staging, e.name)
            if (!f.isFile) throw StageException(StageError.MANIFEST, "清单文件缺失：${e.name}")
            // 流式哈希：媒体包视频可能几十 MB，绝不把整个文件 readBytes() 读进内存
            if (sha256Hex(f) != e.sha256.lowercase()) {
                throw StageException(StageError.DOWNLOAD_HASH, "清单校验失败：${e.name}")
            }
            if (e.size > 0 && f.length() != e.size) {
                throw StageException(StageError.DOWNLOAD_HASH, "清单大小不符：${e.name}")
            }
        }
    }

    /** Finish（失败分支）：清暂存、恢复 previous、写错误码与人话状态 */
    private fun finishFailure(
        context: Context, type: PackType, staging: File?, temp: File,
        active: File, previous: File, stage: StageError, message: String,
    ): ApplyResult {
        // v0.1.16：先留现场再清暂存，失败不静默消失（媒体包下发链路验收要能复盘）
        preserveScene(context, type, activeVersion(context, type), stage, message, temp, staging)
        staging?.deleteRecursively()
        temp.delete()
        if (!active.exists() && previous.exists()) previous.renameTo(active)
        setError(context, type, message)
        LocalLog.write(
            context, LocalLog.Layer.GUARD,
            "热更新 ${type.label} 失败已回滚：ping-back errorcat=${stage.name} ${stage.label} · $message",
        )
        return ApplyResult(false, "$message，本地版本不变", activeVersion(context, type), true)
    }

    /**
     * 失败现场保留（v0.1.16）：把原因、阶段错误码、包内 manifest 与包体副本归档到
     * filesDir/hotupdate/<type>/failed-<version>-<时间戳>/，并写守护层日志。
     * 现场只留一份（每次覆盖上一份），包体超过 32MB 只记摘要不复制，避免媒体包撑爆私有目录。
     */
    private fun preserveScene(
        context: Context, type: PackType, version: Int, stage: StageError,
        message: String, zip: File?, staging: File?,
    ) {
        runCatching {
            val dir = File(typeDir(context, type), "failed-$version-${System.currentTimeMillis()}")
            if (!dir.mkdirs()) return@runCatching
            typeDir(context, type).listFiles()
                ?.filter { it.isDirectory && it.name.startsWith("failed-") && it != dir }
                ?.forEach { it.deleteRecursively() }
            val manifest = staging?.let { File(it, MANIFEST_NAME) }
            if (manifest?.isFile == true) manifest.copyTo(File(dir, MANIFEST_NAME), overwrite = true)
            val entries = staging?.listFiles()?.joinToString(", ") { "${it.name}(${it.length()}B)" }.orEmpty()
            File(dir, "reason.txt").writeText(
                "type=${type.key}\nversion=$version\nstage=${stage.name} / ${stage.label}\n" +
                    "message=$message\ntime=${System.currentTimeMillis()}\nentries=$entries\n",
            )
            if (zip != null && zip.isFile) {
                val digest = sha256Hex(zip)
                File(dir, "package.sha256").writeText("$digest  ${zip.length()} bytes\n")
                if (zip.length() <= 32 * 1024 * 1024L) {
                    zip.copyTo(File(dir, "package.zip"), overwrite = true)
                } else {
                    File(dir, "package-omitted.txt").writeText("包体超过 32MB，仅保留摘要，不复制原包\n")
                }
            }
            LocalLog.write(
                context, LocalLog.Layer.GUARD,
                "热更新 ${type.label} 失败现场已保留在 ${dir.name}：ping-back errorcat=${stage.name} · $message",
            )
        }.onFailure {
            LocalLog.write(
                context, LocalLog.Layer.GUARD,
                "热更新 ${type.label} 失败现场保留未成功：${it.javaClass.simpleName}（不影响回滚）",
            )
        }
    }

    /** 显式回滚：active 与 previous 互换并重新应用上一版的效果（状态仍由 AtomicFile 提交） */
    fun rollback(context: Context, type: PackType): ApplyResult {
        val active = activeDir(context, type)
        val previous = previousDir(context, type)
        if (!previous.exists()) return ApplyResult(false, "没有可回滚的上一版")
        val current = activeVersion(context, type)
        val target = previousVersion(context, type)
        val failed = File(typeDir(context, type), "staging-rollback")
        failed.deleteRecursively()
        if (active.exists() && !active.renameTo(failed)) {
            return ApplyResult(false, "当前版本移出失败，未改动任何文件")
        }
        if (!previous.renameTo(active)) {
            if (failed.exists()) failed.renameTo(active)
            return ApplyResult(false, "上一版恢复失败，已还原现场")
        }
        // 回滚后被换下的版本成为新的 previous，保留回滚链（总工审查修复：原写 0 会丢链）
        setVersion(context, type, target, current)
        val effect = runCatching { applyEffects(context, type, target) }
            .getOrElse { ApplyResult(false, it.message ?: "回滚生效失败") }
        if (effect.ok) {
            failed.deleteRecursively()
        } else {
            // 生效失败不再把新版本目录悄悄删掉：保留现场供排查，状态仍指向已换回的旧版
            LocalLog.write(
                context, LocalLog.Layer.GUARD,
                "热更新 ${type.label} 回滚生效失败，现场保留在 staging-rollback（下次回滚会覆盖）：${effect.message}",
            )
        }
        LocalLog.write(
            context, LocalLog.Layer.GUARD,
            "热更新 ${type.label} 回滚 v$current → v$target，效果=${effect.message}",
        )
        return ApplyResult(effect.ok, "已回滚到 v$target：${effect.message}", target, true)
    }

    /** 三类包切换后的端侧生效动作；只认白名单字段，非法值抛错触发回滚 */
    private fun applyEffects(context: Context, type: PackType, version: Int): ApplyResult = when (type) {
        PackType.RULES -> applyRules(context, version)
        PackType.DIALOGUE -> applyDialogue(context)
        PackType.MEDIA -> applyMedia(context, version)
    }

    /**
     * 媒体包生效动作（v0.1.16 收口）：切换后逐项核对 active 目录里六条台词音频、
     * 形象图与形象视频是否可读，写守护层日志与人话摘要；目录为空即视为生效失败，
     * 由 applyZip 统一触发 rollback() 与 EFFECT 阶段错误码。
     * 媒体文件由 InterceptMedia 按同名覆盖规则读取，此处不做拷贝、不改 APK 内置素材。
     */
    private fun applyMedia(context: Context, version: Int): ApplyResult {
        val dir = activeDir(context, PackType.MEDIA)
        val files = dir.listFiles()?.filter { it.isFile && it.length() > 0 }.orEmpty()
        if (files.isEmpty()) throw IllegalStateException("媒体包 active 目录无有效文件")
        val audio = (1..6).count { n ->
            activeMediaFile(context, "line_%02d.mp3".format(n)) != null
        }
        val image = InterceptMedia.hotPortraitImage(context)
        val video = activeMediaFile(context, "linlin_portrait.mp4")
        val text = "媒体包 v$version 已生效：台词音频 $audio/6，形象图" +
            (if (image != null) "有" else "无") + "，形象视频" + (if (video != null) "有" else "无") +
            "，共 ${files.size} 个文件从 active 目录读取"
        LocalLog.write(context, LocalLog.Layer.GUARD, "热更新 $text")
        return ApplyResult(true, "台词音频 $audio/6，形象图/视频按媒体包目录读取，共 ${files.size} 个文件")
    }

    /** 规则包：模式 / 阈值 / 专注时段 / 开关 + 管控名单增删替换 + 自动识别排除通道 */
    private fun applyRules(context: Context, version: Int): ApplyResult {
        val file = activeFile(context, PackType.RULES, "rules.json")
            ?: throw IllegalStateException("规则包缺少 rules.json")
        val o = JSONObject(file.readText())
        val now = GuardRules.read(context)
        val mode = o.optString("mode", "")
        val next = now.copy(
            mode = if (mode == GuardRules.MODE_DAILY || mode == GuardRules.MODE_FOCUS) mode else now.mode,
            dailyLimitMinutes = o.optLong("daily_limit_minutes", now.dailyLimitMinutes)
                .takeIf { it in 1..1440 } ?: now.dailyLimitMinutes,
            focusStartHour = o.optInt("focus_start_hour", now.focusStartHour)
                .takeIf { it in 0..23 } ?: now.focusStartHour,
            focusEndHour = o.optInt("focus_end_hour", now.focusEndHour)
                .takeIf { it in 0..23 } ?: now.focusEndHour,
            interceptEnabled = if (o.has("intercept_enabled")) o.optBoolean("intercept_enabled") else now.interceptEnabled,
            source = "rules-pack-v$version",
        )
        GuardRules.save(context, next)
        val chosen = EntertainmentApps.selected(context).toMutableSet()
        stringList(o, "entertainment_replace")?.let { chosen.clear(); chosen.addAll(it) }
        chosen.addAll(stringList(o, "entertainment_add") ?: emptyList())
        chosen.removeAll((stringList(o, "entertainment_remove") ?: emptyList()).toSet())
        EntertainmentApps.save(context, chosen)
        stringList(o, "exclude_packages")?.let { InstalledAppCatalog.applyExclusionList(context, it) }
        LocalLog.write(
            context, LocalLog.Layer.INSTRUCTION,
            "规则包 v$version 已生效：模式=${GuardRules.modeLabel(next.mode)} 阈值=${next.dailyLimitMinutes}分钟 " +
                "补充名单=${chosen.size}项",
        )
        return ApplyResult(true, "模式=${GuardRules.modeLabel(next.mode)}，阈值=${next.dailyLimitMinutes} 分钟，名单 ${chosen.size} 项")
    }

    /** 台词包：六条文字，少于六条时其余沿用固定层台词 */
    private fun applyDialogue(context: Context): ApplyResult {
        val lines = activeDialogueTexts(context) ?: throw IllegalStateException("台词包缺少有效 lines")
        return ApplyResult(true, "已载入 ${lines.size} 条台词")
    }

    private fun stringList(o: JSONObject, key: String): List<String>? {
        val arr = o.optJSONArray(key) ?: return null
        return (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf { s -> s.isNotBlank() } }
    }

    /**
     * TUF 口径：签名覆盖 signed 元数据的 **Canonical JSON**（键按码点排序、无空白、
     * 字符串只转义反斜杠与引号、拒绝浮点数），与 JSON 排版无关；文件清单按文件名排序。
     * 与 python-tuf 的 CanonicalJSONSerializer / TUF 规范 §4.2 同一确定性序列化口径。
     */
    private fun canonical(m: Manifest): String {
        val signed = JSONObject().apply {
            put("schema", m.schema)
            put("type", m.type.key)
            put("version", m.version)
            put("issuedAt", m.issuedAt)
            put("ttlHours", m.ttlHours)
            put("package_sha256", m.packageSha256)
            put("files", JSONArray().apply {
                m.entries.sortedBy { it.name }.forEach { e ->
                    put(JSONObject().apply {
                        put("name", e.name)
                        put("sha256", e.sha256)
                        put("size", e.size)
                    })
                }
            })
            put("payload", m.payload)
            put("key_id", m.keyId)
        }
        return canonicalJson(signed)
    }

    private fun canonicalJson(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> {
            val keys = mutableListOf<String>()
            val it = value.keys()
            while (it.hasNext()) keys.add(it.next())
            keys.sorted().joinToString(",", "{", "}") { k ->
                canonicalJson(k) + ":" + canonicalJson(value.get(k))
            }
        }
        is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canonicalJson(value.opt(it)) }
        is String -> canonicalString(value)
        is Boolean -> value.toString()
        is Double, is Float -> throw IllegalStateException("元数据不接受浮点数（Canonical JSON）")
        is Number -> value.toString()
        else -> canonicalString(value.toString())
    }

    private fun canonicalString(s: String): String = buildString {
        append('"')
        s.forEach { c ->
            if (c == '\\' || c == '"') append('\\')
            append(c)
        }
        append('"')
    }

    private fun parseManifest(text: String, expected: PackType? = null): Manifest? = runCatching {
        val o = JSONObject(text)
        val schema = o.optString("schema", "")
        val type = PackType.values().firstOrNull { it.key == o.optString("type", "") }
            ?: return@runCatching null
        if (expected != null && (type != expected || schema != expected.schema)) return@runCatching null
        if (type.schema != schema) return@runCatching null
        val files = o.optJSONArray("files") ?: JSONArray()
        val entries = (0 until files.length()).mapNotNull { i ->
            val e = files.optJSONObject(i) ?: return@mapNotNull null
            val name = e.optString("name", "")
            if (name.isBlank() || name.contains("..")) return@mapNotNull null
            Entry(name, e.optString("sha256", ""), e.optLong("size", 0L))
        }
        Manifest(
            schema = schema,
            type = type,
            version = o.optInt("version", 0),
            issuedAt = o.optLong("issuedAt", 0L),
            ttlHours = o.optLong("ttlHours", 0L),
            packageSha256 = o.optString("package_sha256", ""),
            entries = entries,
            payload = o.optJSONObject("payload") ?: JSONObject(),
            signature = o.optString("signature", ""),
            keyId = o.optString("key_id", ""),
        ).takeIf { it.version > 0 && it.signature.isNotBlank() }
    }.getOrDefault(null)

    private fun verifySignature(context: Context, canonical: String, signatureB64: String): Boolean =
        runCatching {
            val pem = context.assets.open("anshou_public_key.pem").bufferedReader().use { it.readText() }
            val body = pem.replace(Regex("-----[^-]+-----"), "").replace(Regex("\\s"), "")
            val key = KeyFactory.getInstance("RSA")
                .generatePublic(X509EncodedKeySpec(Base64.decode(body, Base64.DEFAULT)))
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(key)
            verifier.update(canonical.toByteArray(Charsets.UTF_8))
            verifier.verify(Base64.decode(signatureB64, Base64.DEFAULT))
        }.getOrDefault(false)

    /** Okio HashingSource.sha256：成熟 I/O 库的摘要实现，不手写摘要循环 */
    private fun sha256Hex(data: ByteArray): String {
        val hashing = HashingSource.sha256(okio.Buffer().apply { write(data) })
        hashing.buffer().use { it.readAll(okio.Buffer()) }
        return hashing.hash.hex()
    }

    /** 文件版：边读边算摘要，内存占用与文件大小无关（媒体包大视频不会 OOM） */
    private fun sha256Hex(file: File): String {
        val hashing = HashingSource.sha256(file.source())
        hashing.buffer().use { it.readAll(okio.Buffer()) }
        return hashing.hash.hex()
    }

    private fun readZipEntry(zip: File, name: String): String? = runCatching {
        ZipInputStream(zip.inputStream()).use { zis ->
            var found: String? = null
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == name) {
                    found = zis.readBytes().toString(Charsets.UTF_8)
                    break
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
            found
        }
    }.getOrNull()

    /** OkHttp 同步 GET 流式落盘：响应体边读边写，内存占用与包体大小无关（v0.1.15） */
    private fun httpGetToFile(context: Context, url: String, signBody: String, target: File) {
        val request = Request.Builder()
            .url(url)
            .header(ChannelConfig.HEADER_SIGNATURE, ChannelConfig.signature(context, signBody))
            .header("X-Anshou-Schema", ChannelConfig.SCHEMA_HOT_UPDATE)
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
            val body = response.body ?: throw IllegalStateException("空响应体")
            val src = body.byteStream().source().buffer()
            target.sink().buffer().use { sink -> src.use { it.readAll(sink) } }
        }
        if (!target.isFile || target.length() == 0L) throw IllegalStateException("包体落盘为空")
    }

    /** OkHttp 同步 GET：成熟 TLS/超时/连接池；禁重定向避免把签名头转发到第三方域 */
    private fun httpGet(context: Context, url: String, signBody: String): ByteArray {
        val request = Request.Builder()
            .url(url)
            .header(ChannelConfig.HEADER_SIGNATURE, ChannelConfig.signature(context, signBody))
            .header("X-Anshou-Schema", ChannelConfig.SCHEMA_HOT_UPDATE)
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
            return response.body?.bytes() ?: throw IllegalStateException("空响应体")
        }
    }

    fun manifestUrl(base: String, type: PackType): String =
        ChannelConfig.hotUpdateManifestUrl(base, type.key)

    fun packageUrl(base: String, sha256: String): String =
        ChannelConfig.hotUpdatePackageUrl(base, sha256)
}
