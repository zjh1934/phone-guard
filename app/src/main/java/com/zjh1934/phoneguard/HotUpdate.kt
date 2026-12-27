package com.zjh1934.phoneguard

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.zip.ZipInputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 统一热更新底层（v0.1.11）：规则包 / 媒体包 / 台词包共用一条
 * **下载 → 验签 → 解压 → 切换 → 失败回滚** 流水线，版本号单调、逐文件清单核对。
 *
 * - 三类包：规则包 anshou.rules.v1（管控名单 / 阈值 / 模式）、媒体包 anshou.media.v1
 *   （六条台词音频 + 形象图 / 视频）、台词包 anshou.dialogue.v1（六条台词文字）。
 * - 包 = manifest.json + 若干文件，打成 zip 下发；manifest 内含 schema / type / version /
 *   issuedAt / ttlHours / package_sha256 / files[]（name + sha256 + size）/ payload /
 *   signature / key_id。签名用 APK 内置 RSA 验签公钥（与指令包同一信任根），
 *   `SHA256withRSA` 验签规范化串，签名私钥不进客户端与公开仓。
 * - 端侧目录：filesDir/hotupdate/<type>/{active, previous, staging-<version>}；
 *   active 为当前生效版、previous 为可回滚上一版，切换用目录重命名，失败即恢复 previous。
 * - 通道地址来自「我的 → 回传地址」（HttpsUploader.url()，只认 https://），
 *   地址未下发时不做任何网络动作、本地版本不变；签名头沿用 X-Anshou-Signature 的
 *   HMAC 约定（密钥只存设备私有配置）。
 *
 * 包格式与下发接口全文见 docs/HOT_UPDATE.md。本轮端侧实现完整流水线与本地导入验收入口，
 * 服务端端点由总工后续下发地址后接入，不因地址缺失降级为不验签通过。
 */
object HotUpdate {

    private const val PREF_NAME = "hot_update"
    private const val ROOT_DIR = "hotupdate"
    private const val MANIFEST_NAME = "manifest.json"
    private const val HEADER_SIGNATURE = "X-Anshou-Signature"
    private const val TIMEOUT_MS = 10_000
    private const val MAX_TEXT_LINES = 6

    /** 三类包：key 同时是端侧目录名与下发端点路径段 */
    enum class PackType(val key: String, val schema: String, val label: String) {
        RULES("rules", "anshou.rules.v1", "规则包"),
        MEDIA("media", "anshou.media.v1", "媒体包"),
        DIALOGUE("dialogue", "anshou.dialogue.v1", "台词包"),
    }

    /** 清单条目：文件名 + 内容摘要 + 字节数，三者都要核对 */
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

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    private fun root(context: Context): File =
        File(context.filesDir, ROOT_DIR).apply { if (!exists()) mkdirs() }

    private fun typeDir(context: Context, type: PackType): File =
        File(root(context), type.key).apply { if (!exists()) mkdirs() }

    private fun activeDir(context: Context, type: PackType): File =
        File(typeDir(context, type), "active")

    private fun previousDir(context: Context, type: PackType): File =
        File(typeDir(context, type), "previous")

    fun activeVersion(context: Context, type: PackType): Int =
        prefs(context).getInt("version_${type.key}", 0)

    private fun previousVersion(context: Context, type: PackType): Int =
        prefs(context).getInt("prev_version_${type.key}", 0)

    private fun setVersion(context: Context, type: PackType, active: Int, previous: Int) {
        prefs(context).edit()
            .putInt("version_${type.key}", active)
            .putInt("prev_version_${type.key}", previous)
            .apply()
    }

    fun lastError(context: Context, type: PackType): String =
        prefs(context).getString("error_${type.key}", "") ?: ""

    private fun setError(context: Context, type: PackType, message: String) {
        prefs(context).edit().putString("error_${type.key}", message).apply()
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
        append("通道：").append(
            if (HttpsUploader.url(context).isBlank()) "地址未下发，本地版本不变" else "已配置，可检查更新",
        )
    }

    /** 三类包逐一套用同一流水线，结果拼成人话；由二级页放在后台线程调用 */
    fun checkAll(context: Context): String {
        if (HttpsUploader.url(context).isBlank() || !HttpsUploader.url(context).startsWith("https://")) {
            return context.getString(R.string.hot_update_no_channel)
        }
        return PackType.values().joinToString("\n") { t ->
            val r = checkAndApply(context, t)
            "${t.label}：${r.message}"
        }
    }

    /** 下载：先取 manifest，再按 package_sha256 取 zip；两步都带签名头 */
    fun checkAndApply(context: Context, type: PackType): ApplyResult {
        val base = HttpsUploader.url(context)
        if (base.isBlank() || !base.startsWith("https://")) {
            return ApplyResult(false, "通道地址未下发，热更新未执行")
        }
        return runCatching {
            val manifestText = String(
                httpGet(context, manifestUrl(base, type), manifestUrl(base, type)),
                Charsets.UTF_8,
            )
            val remote = parseManifest(manifestText, type)
                ?: return ApplyResult(false, "manifest 格式或包类型不符")
            if (!verifySignature(context, canonical(remote), remote.signature)) {
                return ApplyResult(false, "manifest 验签失败，已丢弃")
            }
            if (remote.version <= activeVersion(context, type)) {
                return ApplyResult(false, "已是最新 v${activeVersion(context, type)}，无需更新", remote.version)
            }
            val zipUrl = packageUrl(base, remote.packageSha256)
            val zip = httpGet(context, zipUrl, zipUrl)
            if (sha256Hex(zip) != remote.packageSha256.lowercase()) {
                return ApplyResult(false, "包体 sha256 与 manifest 不符，已丢弃")
            }
            applyZip(context, type, zip)
        }.onFailure {
            setError(context, type, "下载失败：${it.javaClass.simpleName}")
            LocalLog.write(context, LocalLog.Layer.GUARD, "热更新 ${type.label} 下载失败：${it.javaClass.simpleName}")
        }.getOrDefault(ApplyResult(false, "下载失败，本地版本不变"))
    }

    /** 本地导入验收入口：与网络下载共用验签 / 解压 / 切换 / 回滚全流程 */
    fun applyLocalZip(context: Context, type: PackType, zip: ByteArray): ApplyResult =
        applyZip(context, type, zip)

    /**
     * 验签 → 解压 → 切换 → 失败回滚。任何一步抛错都删掉暂存目录、恢复 previous，
     * 并把失败原因写守护层日志与本地状态；绝不把未验签的包切到 active。
     */
    private fun applyZip(context: Context, type: PackType, zip: ByteArray): ApplyResult {
        val dir = typeDir(context, type)
        val temp = File(dir, "staging.zip")
        val active = activeDir(context, type)
        val previous = previousDir(context, type)
        var staging: File? = null
        return try {
            temp.writeBytes(zip)
            // 预读 manifest 只为拿版本号以命名暂存目录；正式验签在解压后对包内 manifest 做
            val head = readZipEntry(zip, MANIFEST_NAME)
                ?: throw IllegalStateException("包内缺少 $MANIFEST_NAME")
            val draft = parseManifest(head, type) ?: throw IllegalStateException("包内 manifest 格式不符")
            staging = File(dir, "staging-${draft.version}")
            staging.deleteRecursively()
            if (!staging.mkdirs()) throw IllegalStateException("暂存目录创建失败")

            // 解压：逐条目落盘，禁止 ../ 路径穿越，禁止绝对路径
            ZipInputStream(ByteArrayInputStream(zip)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name
                    if (name.contains("..") || name.startsWith("/") || name.startsWith("\\")) {
                        zis.closeEntry()
                        throw IllegalStateException("非法的压缩包路径：$name")
                    }
                    val target = File(staging, name)
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        target.outputStream().use { zis.copyTo(it) }
                    }
                    zis.closeEntry()
                }
            }

            val manifestFile = File(staging, MANIFEST_NAME)
            if (!manifestFile.isFile) throw IllegalStateException("解压后缺少 $MANIFEST_NAME")
            val manifest = parseManifest(manifestFile.readText(), type)
                ?: throw IllegalStateException("解压后 manifest 格式不符")

            // 验签：规范化串覆盖 schema/type/版本/有效期/包体摘要/文件清单/payload/keyId
            if (!verifySignature(context, canonical(manifest), manifest.signature)) {
                throw IllegalStateException("验签失败，包可能被改动或非守护方签发")
            }
            val now = System.currentTimeMillis()
            if (manifest.issuedAt <= 0 || now > manifest.issuedAt + manifest.ttlHours * 3_600_000L) {
                throw IllegalStateException("包已过期或签发时间无效")
            }
            if (manifest.version <= activeVersion(context, type)) {
                throw IllegalStateException("版本号 ${manifest.version} 不高于当前 v${activeVersion(context, type)}")
            }
            // 清单：逐文件核对 sha256 与字节数
            manifest.entries.forEach { e ->
                if (e.name == MANIFEST_NAME || e.name.contains("..")) throw IllegalStateException("清单条目非法：${e.name}")
                val f = File(staging, e.name)
                if (!f.isFile) throw IllegalStateException("清单文件缺失：${e.name}")
                if (sha256Hex(f.readBytes()) != e.sha256.lowercase()) {
                    throw IllegalStateException("清单校验失败：${e.name}")
                }
                if (e.size > 0 && f.length() != e.size) throw IllegalStateException("清单大小不符：${e.name}")
            }

            // 切换：active → previous，staging → active；中途失败立即恢复
            val oldVersion = activeVersion(context, type)
            val oldPrevVersion = previousVersion(context, type)
            previous.deleteRecursively()
            val hadActive = active.exists()
            if (hadActive && !active.renameTo(previous)) {
                throw IllegalStateException("当前版本备份失败")
            }
            if (!staging.renameTo(active)) {
                if (hadActive) previous.renameTo(active)
                throw IllegalStateException("切换 active 失败")
            }
            setVersion(context, type, manifest.version, oldVersion)
            setError(context, type, "")

            // 生效：规则 / 台词 / 媒体各自应用；任一步失败回滚到 previous
            val effect = runCatching { applyEffects(context, type, manifest.version) }
                .getOrElse { ApplyResult(false, it.message ?: "应用失败") }
            if (!effect.ok) {
                rollback(context, type)
                return ApplyResult(
                    false,
                    "${type.label} v${manifest.version} 生效失败，已回滚到 v$oldVersion：${effect.message}",
                    oldVersion, true,
                )
            }
            LocalLog.write(
                context, LocalLog.Layer.GUARD,
                "热更新 ${type.label} v$oldVersion → v${manifest.version}：验签·解压·清单·切换通过" +
                    "，上一版 v$oldPrevVersion 已归档，清单 ${manifest.entries.size} 项",
            )
            ApplyResult(
                true,
                "已更新到 v${manifest.version}（${manifest.entries.size} 个文件），上一版 v$oldVersion 可回滚",
                manifest.version,
            )
        } catch (e: Exception) {
            // 失败回滚：清暂存，若 active 已丢失则用 previous 恢复
            staging?.deleteRecursively()
            temp.delete()
            if (!active.exists() && previous.exists()) previous.renameTo(active)
            val message = e.message ?: e.javaClass.simpleName
            setError(context, type, message)
            LocalLog.write(context, LocalLog.Layer.GUARD, "热更新 ${type.label} 失败已回滚：$message")
            ApplyResult(false, "$message，本地版本不变", activeVersion(context, type), true)
        } finally {
            temp.delete()
        }
    }

    /** 显式回滚：active 与 previous 互换并重新应用上一版的效果 */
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
        setVersion(context, type, target, 0)
        failed.deleteRecursively()
        val effect = runCatching { applyEffects(context, type, target) }
            .getOrElse { ApplyResult(false, it.message ?: "回滚生效失败") }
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
        PackType.MEDIA -> ApplyResult(true, "六条台词音频与形象素材从媒体包目录读取")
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

    /** 规范化签名串：字段顺序写死，与 JSON 排版无关；文件清单按文件名排序 */
    private fun canonical(m: Manifest): String {
        val files = m.entries.sortedBy { it.name }.joinToString(",") { "${it.name}:${it.sha256}:${it.size}" }
        val payload = m.payload.keys().asSequence().sorted().joinToString(",") { k ->
            "$k=${stringOf(m.payload.get(k))}"
        }
        return listOf(
            m.schema, m.type.key, m.version.toString(), m.issuedAt.toString(), m.ttlHours.toString(),
            m.packageSha256, files, payload, m.keyId,
        ).joinToString("|")
    }

    private fun stringOf(value: Any?): String = when (value) {
        null -> ""
        else -> value.toString()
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

    private fun sha256Hex(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    private fun readZipEntry(zip: ByteArray, name: String): String? = runCatching {
        ZipInputStream(ByteArrayInputStream(zip)).use { zis ->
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

    private fun httpGet(context: Context, url: String, signBody: String): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.setRequestProperty(HEADER_SIGNATURE, hmac(context, signBody))
            conn.setRequestProperty("X-Anshou-Schema", "anshou.hotupdate.v1")
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    private fun hmac(context: Context, body: String): String {
        val key = context.getSharedPreferences("channel_config", Context.MODE_PRIVATE)
            .getString(HttpsUploader.KEY_SIGN_KEY, "") ?: ""
        if (key.isBlank()) return ""
        return runCatching {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
            Base64.encodeToString(mac.doFinal(body.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        }.getOrDefault("")
    }

    fun manifestUrl(base: String, type: PackType): String =
        base.trimEnd('/') + "/hotupdate/manifest/" + type.key

    fun packageUrl(base: String, sha256: String): String =
        base.trimEnd('/') + "/hotupdate/package/" + sha256
}
