package com.zjh1934.phoneguard.sys

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.zjh1934.phoneguard.BuildConfig
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 从 GitHub Release 拿新版本；有 Shizuku 静默装，没有就走系统安装器（签名由系统校验）。 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/zjh1934/phone-guard/releases/latest"

    class Release(val version: String, val code: Int, val url: String)

    fun codeOf(tag: String): Int {
        val p = tag.removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }
        return p.getOrElse(0) { 0 } * 10_000 + p.getOrElse(1) { 0 } * 100 + p.getOrElse(2) { 0 }
    }

    private fun open(url: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        conn.setRequestProperty("User-Agent", "anshou")
        return conn
    }

    private fun latest(): Release? {
        val conn = open(LATEST)
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        if (conn.responseCode != 200) throw IOException("GitHub 返回 ${conn.responseCode}")
        val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val tag = json.getString("tag_name")
        val assets = json.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.getString("name").endsWith(".apk")) {
                return Release(tag.removePrefix("v"), codeOf(tag), a.getString("browser_download_url"))
            }
        }
        return null
    }

    @Synchronized
    fun checkAndInstall(context: Context): String {
        Store.updateCheckedAt = System.currentTimeMillis()
        val release = try {
            latest()
        } catch (e: Exception) {
            return "检查更新失败：${e.message}"
        }
        if (release == null || release.code <= BuildConfig.VERSION_CODE) return "已经是最新版 ${BuildConfig.VERSION_NAME}"
        val file = File(context.getExternalFilesDir(null) ?: context.cacheDir, "update.apk")
        try {
            open(release.url).inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
        } catch (e: Exception) {
            return "下载失败：${e.message}"
        }
        val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
        if (info == null || info.packageName != context.packageName || info.longVersionCode <= BuildConfig.VERSION_CODE) {
            file.delete()
            return "下载到的安装包不对，没装"
        }
        EventLog.add("sys", "开始更新到 ${release.version}")
        if (Shell.granted()) {
            val result = Shell.run(context, "cat '${file.absolutePath}' | pm install -r -S ${file.length()}")
            if (result != null && result.second.contains("Success")) return "已装好 ${release.version}"
        }
        return try {
            install(context, file)
            "正在安装 ${release.version}，弹出确认时点「安装」"
        } catch (e: Exception) {
            "安装失败：${e.message}"
        }
    }

    private fun install(context: Context, file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("anshou.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val status = PendingIntent.getBroadcast(
                context, id, Intent(context, InstallReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(status.intentSender)
        }
    }
}
