package com.zjh1934.phoneguard

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 链路打通第一步（回传）：已装应用清单 + 今日娱乐时长 + 守护日志摘要 → JSON。
 * 手动一键：系统分享（FileProvider） + 写入下载目录「安守回传」文件夹；
 * 定时：ReportReceiver 每日触发后同样落盘并交 HttpsUploader 尝试上报。
 * 组织 JSON 用 Android 平台自带 org.json，不引入第三方解析库。
 */
object ReportExporter {

    private const val DOWNLOAD_FOLDER = "安守回传"

    // SimpleDateFormat 非线程安全：改为每次局部创建（v0.1.15）
    private fun stampFmt(): SimpleDateFormat = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA)
    private fun isoTmp(): SimpleDateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.CHINA)

    data class ExportResult(val file: File, val downloadUri: Uri?, val uploaded: Boolean)

    fun buildJson(context: Context): String {
        val entries = InstalledAppCatalog.scan(context)
        val auto = InstalledAppCatalog.cached(context)
        val rules = GuardRules.read(context)
        val decision = GuardRules.evaluate(context)
        val minutes = decision.todayMinutes
        val summary = LocalLog.summary(context)

        val root = JSONObject()
        root.put("schema", "anshou.report.v1")
        root.put("version", BuildConfig.VERSION_NAME)
        root.put("generated_at", isoTmp().format(Date()))
        root.put("package_name", context.packageName)
        root.put("app_name", context.getString(R.string.app_name))

        val apps = JSONArray()
        entries.forEach { e ->
            apps.put(JSONObject().apply {
                put("package_name", e.pkg)
                put("label", e.label)
                put("category", e.category)
                put("default_managed", e.pkg in auto || e.pkg in EntertainmentApps.BUILT_IN ||
                    e.pkg in EntertainmentApps.selected(context))
            })
        }
        root.put("installed_apps", apps)
        root.put("installed_count", entries.size)
        root.put("default_managed_count", EntertainmentApps.effective(context).size)

        root.put("today_usage_minutes", minutes ?: JSONObject.NULL)
        root.put("today_usage_text", if (minutes == null) "需要开启使用情况访问" else UsageStatsReader.format(minutes))
        // v0.1.15 中优先级修复：真实权限状态，权限已开但 UsageEvents 读取失败也不误报为未授权
        root.put("usage_permission_granted", SelfCheck.usageStatsGranted(context))

        root.put("rules", JSONObject().apply {
            put("mode", rules.mode)
            put("mode_label", GuardRules.modeLabel(rules.mode))
            put("daily_limit_minutes", rules.dailyLimitMinutes)
            put("focus_start_hour", rules.focusStartHour)
            put("focus_end_hour", rules.focusEndHour)
            put("intercept_enabled", rules.interceptEnabled)
            put("intercepting_now", decision.intercepting)
            put("reason", decision.reason)
            put("exempt_until", PrivilegePass.exemptUntil(context))
            put("rule_source", rules.source)
        })

        root.put("guard_log_summary", JSONObject().apply {
            put("total_lines", summary.totalLines)
            val per = JSONObject()
            summary.perLayer.forEach { (k, v) -> per.put(k, v) }
            put("per_layer", per)
            val recent = JSONArray()
            summary.recent.forEach { recent.put(it) }
            put("recent", recent)
        })

        return root.toString(2)
    }

    /**
     * 手动一键（v0.1.9 修复）：清单扫描、JSON 组装、文件写入与 HTTPS 上报全部放后台线程，
     * 系统分享 chooser 与结果回调回主线程；不在 UI 线程做 IO / 网络，避免界面卡顿。
     * @param onResult 主线程回调，null 表示导出过程异常（已写守护日志）
     */
    fun exportAndShare(context: Context, onResult: (ExportResult?) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        Thread {
            val result = runCatching { exportOnly(context) }.onFailure {
                LocalLog.write(
                    context, LocalLog.Layer.GUARD,
                    "手动回传导出失败：${it.javaClass.simpleName}",
                )
            }.getOrNull()
            main.post {
                // v0.1.15：Activity 已结束时不再弹系统分享，也不把「文件已生成」误报成分享成功
                val alive = context !is Activity || (!context.isFinishing && !context.isDestroyed)
                if (result != null && alive) {
                    val uri = FileProvider.getUriForFile(
                        context, "${context.packageName}.fileprovider", result.file,
                    )
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.report_share_subject))
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching {
                        context.startActivity(
                            Intent.createChooser(send, context.getString(R.string.report_share_chooser)),
                        )
                    }
                }
                onResult(result)
            }
        }.start()
    }

    /** 后台线程执行：写 cacheDir/export/ → 下载目录「安守回传」 → 尝试 HTTPS 上报 */
    private fun exportOnly(context: Context): ExportResult {
        LocalLog.trim(context)
        val json = buildJson(context)
        val stamp = stampFmt().format(Date())
        val name = "anshou-report-$stamp.json"
        val dir = File(context.cacheDir, "export").apply { mkdirs() }
        val file = File(dir, name)
        file.writeText(json)
        val downloadUri = writeToDownloads(context, json, name)
        val uploaded = HttpsUploader.submit(context, json)
        LocalLog.write(
            context, LocalLog.Layer.GUARD,
            "回传导出：$name，下载目录=${if (downloadUri != null) "已写入 $DOWNLOAD_FOLDER" else "写入失败/回退"}，HTTPS 上报=${if (uploaded) "成功" else "未配置或失败"}",
        )
        return ExportResult(file, downloadUri, uploaded)
    }

    /** 定时导出：只落盘 + 上报，不弹分享（后台无界面） */
    fun exportScheduled(context: Context): ExportResult {
        LocalLog.trim(context)
        val json = buildJson(context)
        val name = "anshou-report-${stampFmt().format(Date())}.json"
        val dir = File(context.cacheDir, "export").apply { mkdirs() }
        val file = File(dir, name)
        file.writeText(json)
        val downloadUri = writeToDownloads(context, json, name)
        val uploaded = HttpsUploader.submit(context, json)
        LocalLog.write(context, LocalLog.Layer.GUARD, "定时回传导出：$name，HTTPS 上报=${if (uploaded) "成功" else "未配置或失败"}")
        return ExportResult(file, downloadUri, uploaded)
    }

    /** 写入公开下载目录 Download/安守回传；API 29+ 走 MediaStore，低版本走公共目录，失败回退应用专属外部目录 */
    fun writeToDownloads(context: Context, json: String, name: String): Uri? {
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            writeViaMediaStore(context, json, name)
        } else {
            writeLegacy(context, json, name)
        }
        return uri ?: writeFallback(context, json, name)
    }

    /** Android 10+ 分区存储：MediaStore.Downloads 的 RELATIVE_PATH 落到 Download/安守回传 */
    private fun writeViaMediaStore(context: Context, json: String, name: String): Uri? =
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/json")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOAD_FOLDER")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching null
            resolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                ?: return@runCatching null
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        }.getOrNull()

    private fun writeLegacy(context: Context, json: String, name: String): Uri? =
        runCatching {
            val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val folder = File(base, DOWNLOAD_FOLDER).apply { mkdirs() }
            val f = File(folder, name)
            f.writeText(json)
            Uri.fromFile(f)
        }.getOrNull()

    /** 回退：应用专属外部目录无需任何存储权限 */
    private fun writeFallback(context: Context, json: String, name: String): Uri? =
        runCatching {
            val folder = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), DOWNLOAD_FOLDER)
                .apply { mkdirs() }
            val f = File(folder, name)
            f.writeText(json)
            Uri.fromFile(f)
        }.getOrNull()
}
