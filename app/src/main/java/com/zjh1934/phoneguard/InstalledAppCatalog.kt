package com.zjh1934.phoneguard

import android.content.Context
import android.content.pm.ApplicationInfo
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 自动应用清单（哥哥定案）：安守自己检测已安装应用并分类，内置表 + 自动识别默认管控，
 * 用户勾选页只作补充调整。清单写入应用私有目录与守护层日志，通道未通时先存本地并预留回传接口。
 *
 * 分类依据 Android 官方 ApplicationInfo.category（API 26+）：
 * CATEGORY_GAME / CATEGORY_VIDEO / CATEGORY_SOCIAL 三类视为娱乐；
 * 系统应用与永不拦截白名单（GuardEngine.isNeverIntercept）直接排除。
 * 另对包名/应用名做娱乐关键词兜底，覆盖厂商未标注 category 的常见娱乐应用。
 */
object InstalledAppCatalog {

    private const val PREF_NAME = "installed_app_catalog"
    private const val KEY_AUTO = "auto_detected_packages"
    private const val KEY_DIGEST = "catalog_digest"

    /** 娱乐关键词兜底：包名或应用名命中即视为娱乐类（仅作用于用户安装的应用） */
    private val KEYWORDS = listOf(
        "aweme", "douyin", "tiktok", "kuaishou", "gifmaker", "bili", "danmaku",
        "youtube", "qiyi", "qqlive", "youku", "mgtv", "netflix", "iqiyi", "video",
        "weibo", "xiaohongshu", "xhs", "zhihu", "wechat", "tencent.mm", "mobileqq",
        "game", "sgame", "pubgm", "yuanshen", "genshin", "clashofclans", "supercell",
        "comic", "novel", "live", "manga", "anime", "douyu", "huya", "music", "kugou",
        "qqmusic", "netease", "spotify", "steam", "minecraft", "roblox",
    )

    data class Entry(val pkg: String, val label: String, val category: String)

    /** 已安装应用全量清单（含分类标签），供本地存档与回传接口使用 */
    fun scan(context: Context): List<Entry> {
        val pm = context.packageManager
        return runCatching {
            pm.getInstalledApplications(0).mapNotNull { info ->
                val pkg = info.packageName ?: return@mapNotNull null
                val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg)
                val category = categoryName(info)
                Entry(pkg, label, category)
            }.sortedBy { it.pkg }
        }.getOrDefault(emptyList())
    }

    private fun categoryName(info: ApplicationInfo): String = when (info.category) {
        ApplicationInfo.CATEGORY_GAME -> "游戏"
        ApplicationInfo.CATEGORY_VIDEO -> "视频"
        ApplicationInfo.CATEGORY_SOCIAL -> "社交"
        ApplicationInfo.CATEGORY_AUDIO -> "音频"
        ApplicationInfo.CATEGORY_IMAGE -> "图片"
        ApplicationInfo.CATEGORY_NEWS -> "新闻"
        ApplicationInfo.CATEGORY_MAPS -> "地图"
        ApplicationInfo.CATEGORY_PRODUCTIVITY -> "效率"
        ApplicationInfo.CATEGORY_ACCESSIBILITY -> "无障碍"
        else -> "未分类"
    }

    /** 自动识别：游戏 / 视频 / 社交娱乐三类 + 关键词兜底，白名单永不纳入 */
    fun autoDetected(context: Context, entries: List<Entry> = scan(context)): Set<String> {
        val pm = context.packageManager
        return entries.filter { entry ->
            if (GuardEngine.isNeverIntercept(context, entry.pkg)) return@filter false
            if (entry.pkg in EntertainmentApps.BUILT_IN) return@filter true
            val info = runCatching { pm.getApplicationInfo(entry.pkg, 0) }.getOrNull()
            val categoryHit = info != null && (
                info.category == ApplicationInfo.CATEGORY_GAME ||
                    info.category == ApplicationInfo.CATEGORY_VIDEO ||
                    info.category == ApplicationInfo.CATEGORY_SOCIAL
                )
            val system = info != null && (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val text = (entry.pkg + " " + entry.label).lowercase(Locale.ROOT)
            categoryHit || (!system && KEYWORDS.any { text.contains(it) })
        }.mapTo(LinkedHashSet()) { it.pkg }
    }

    /** 应用启动与每次回到界面时刷新；清单变化才写日志，避免刷屏 */
    fun refresh(context: Context): Set<String> {
        val entries = scan(context)
        val auto = autoDetected(context, entries)
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putStringSet(KEY_AUTO, auto).apply()

        val report = buildReport(context, entries, auto)
        val dir = File(context.filesDir, "catalog").apply { mkdirs() }
        File(dir, "installed-apps.txt").writeText(report)
        val digest = report.hashCode().toString()
        if (prefs.getString(KEY_DIGEST, "") != digest) {
            prefs.edit().putString(KEY_DIGEST, digest).apply()
            LocalLog.write(
                context,
                LocalLog.Layer.GUARD,
                "自动应用清单：已安装 ${entries.size} 项，识别娱乐类 ${auto.size} 项，清单存 filesDir/catalog/installed-apps.txt",
            )
            // 通道未通：清单先存本地，回传接口留待接通道时调用
            CatalogChannel.submit(context, report)
        }
        return auto
    }

    /** 清单文本：一行一个应用，标注分类与是否默认管控，供日志/回传共用 */
    fun buildReport(context: Context, entries: List<Entry> = scan(context), auto: Set<String> = autoDetected(context, entries)): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())
        val sb = StringBuilder()
        sb.append("安守 已安装应用清单\n")
        sb.append("生成时间：").append(stamp).append('\n')
        sb.append("口径：内置表 + 自动识别（游戏/视频/社交娱乐类）默认管控；用户勾选为补充调整\n")
        sb.append("已安装：").append(entries.size).append(" 项，默认管控：").append(auto.size).append(" 项\n\n")
        entries.forEach { e ->
            sb.append(e.pkg).append('\t').append(e.label).append('\t').append(e.category)
                .append('\t').append(if (e.pkg in auto) "默认管控" else "不管控").append('\n')
        }
        return sb.toString()
    }

    /** 本地持久化的自动识别结果，供 EntertainmentApps.effective() 读取 */
    fun cached(context: Context): Set<String> =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_AUTO, emptySet()) ?: emptySet()
}

/** 清单回传接口预留：通道未连接时把清单存为待回传文件并记守护日志，接通道后替换此实现 */
object CatalogChannel {

    private const val PENDING = "pending-upload.txt"

    /** @return true 表示已回传；当前通道未连接，固定返回 false */
    fun submit(context: Context, report: String): Boolean {
        val dir = File(context.filesDir, "catalog").apply { mkdirs() }
        File(dir, PENDING).writeText(report)
        LocalLog.write(context, LocalLog.Layer.GUARD, "通道未连接，应用清单已存本地待回传（catalog/$PENDING）")
        return false
    }
}
