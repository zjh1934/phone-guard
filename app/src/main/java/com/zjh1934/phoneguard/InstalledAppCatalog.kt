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
    private const val KEY_EXCLUDED = "excluded_packages"

    /**
     * 排除通道（v0.1.9 修复测试审查岗高优先级项）：
     * 关键词兜底里的 "video"/"live"/"music"/"game" 等过宽，容易把壁纸、图库、编辑器、
     * 录屏工具误判为娱乐应用。命中下列词的包名/应用名一律不纳入自动识别；
     * 另提供设备私有可持久化排除名单，供用户或后续服务端下发使用。
     */
    private val EXCLUDE_KEYWORDS = listOf(
        "wallpaper", "gallery", "camera", "editor", "studio", "launcher", "keyboard",
        "picker", "theme", "cleaner", "manager", "recorder", "downloader", "cast",
        "mirror", "screenshot", "相册", "相机", "壁纸", "编辑器", "录屏", "清理",
    )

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

    /**
     * 自动识别：白名单 → 排除通道 → 内置表 → 游戏 / 视频 / 社交娱乐三类 + 关键词兜底。
     * 排除通道 = 用户/服务端下发的精确包名名单 + 内置易误伤关键词，白名单永不纳入。
     */
    fun autoDetected(context: Context, entries: List<Entry> = scan(context)): Set<String> {
        val pm = context.packageManager
        val excluded = exclusions(context)
        return entries.filter { entry ->
            if (GuardEngine.isNeverIntercept(context, entry.pkg)) return@filter false
            if (entry.pkg in excluded) return@filter false
            // R27：用户在应用详情页显式放行的包，刷新清单后不再被自动识别算回娱乐类
            if (entry.pkg in EntertainmentApps.explicitAllowed(context)) return@filter false
            if (entry.pkg in EntertainmentApps.BUILT_IN) return@filter true
            val text = (entry.pkg + " " + entry.label).lowercase(Locale.ROOT)
            if (EXCLUDE_KEYWORDS.any { text.contains(it) }) return@filter false
            val info = runCatching { pm.getApplicationInfo(entry.pkg, 0) }.getOrNull()
            val categoryHit = info != null && (
                info.category == ApplicationInfo.CATEGORY_GAME ||
                    info.category == ApplicationInfo.CATEGORY_VIDEO ||
                    info.category == ApplicationInfo.CATEGORY_SOCIAL
                )
            val system = info != null && (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            categoryHit || (!system && KEYWORDS.any { text.contains(it) })
        }.mapTo(LinkedHashSet()) { it.pkg }
    }

    /** 排除通道：设备私有持久化的精确包名名单 */
    fun exclusions(context: Context): Set<String> =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_EXCLUDED, emptySet()) ?: emptySet()

    private fun saveExclusions(context: Context, next: Set<String>) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY_EXCLUDED, next).apply()
    }

    fun addExclusion(context: Context, pkg: String) {
        if (pkg.isBlank() || pkg in exclusions(context)) return
        saveExclusions(context, exclusions(context) + pkg)
        LocalLog.write(context, LocalLog.Layer.GUARD, "自动识别排除通道：加入 $pkg")
    }

    fun removeExclusion(context: Context, pkg: String) {
        if (pkg !in exclusions(context)) return
        saveExclusions(context, exclusions(context) - pkg)
        LocalLog.write(context, LocalLog.Layer.GUARD, "自动识别排除通道：移除 $pkg")
    }

    /**
     * 服务端/指令包下发排除名单的端侧接口预留：清洗后整体替换并写守护日志；
     * 本轮通道未接，只留函数口径，不联网、不在界面直接暴露名单内容。
     */
    fun applyExclusionList(context: Context, packages: Collection<String>): Int {
        val clean = packages.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        saveExclusions(context, clean)
        LocalLog.write(context, LocalLog.Layer.GUARD, "自动识别排除通道：下发名单已应用，共 ${clean.size} 项")
        return clean.size
    }

    /** 刷新在跑标记：多入口（进程启动/界面打开/回到界面）并发触发时只跑一份（v0.2.1） */
    private val refreshRunning = java.util.concurrent.atomic.AtomicBoolean(false)

    /** 应用启动与每次回到界面时刷新；清单变化才写日志，避免刷屏。已在跑则直接返回缓存 */
    fun refresh(context: Context): Set<String> {
        if (!refreshRunning.compareAndSet(false, true)) return cached(context)
        try {
            return refreshLocked(context)
        } finally {
            refreshRunning.set(false)
        }
    }

    private fun refreshLocked(context: Context): Set<String> {
        val entries = scan(context)
        val auto = autoDetected(context, entries)
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().putStringSet(KEY_AUTO, auto).apply()

        val report = buildReport(context, entries, auto)
        val dir = File(context.filesDir, "catalog").apply { mkdirs() }
        File(dir, "installed-apps.txt").writeText(report)
        // v0.1.15：摘要不能含生成时间戳，否则每次 refresh 都"变化"、日志刷屏并重复写待回传文件
        val digest = stableDigest(context, entries, auto)
        if (prefs.getString(KEY_DIGEST, "") != digest) {
            prefs.edit().putString(KEY_DIGEST, digest).apply()
            LocalLog.write(
                context,
                LocalLog.Layer.GUARD,
                "自动应用清单：已安装 ${entries.size} 项，识别娱乐类 ${auto.size} 项，排除通道 ${exclusions(context).size} 项，清单存 filesDir/catalog/installed-apps.txt",
            )
            // 通道未通：清单先存本地，回传接口留待接通道时调用
            CatalogChannel.submit(context, report)
        }
        return auto
    }

    /** 稳定摘要：只由已装清单、自动识别结果与排除名单决定，与生成时间无关 */
    private fun stableDigest(context: Context, entries: List<Entry>, auto: Set<String>): String = buildString {
        entries.forEach {
            append(it.pkg).append('\t').append(it.label).append('\t').append(it.category).append('\n')
        }
        append("AUTO|").append(auto.sorted().joinToString(",")).append('\n')
        append("EXCLUDED|").append(exclusions(context).sorted().joinToString(","))
    }.hashCode().toString()

    /** 清单文本：一行一个应用，标注分类与是否默认管控，供日志/回传共用 */
    fun buildReport(context: Context, entries: List<Entry> = scan(context), auto: Set<String> = autoDetected(context, entries)): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())
        val sb = StringBuilder()
        sb.append("安守 已安装应用清单\n")
        sb.append("生成时间：").append(stamp).append('\n')
        sb.append("口径：内置表 + 自动识别（游戏/视频/社交娱乐类）默认管控；用户勾选为补充调整\n")
        sb.append("排除通道：用户/下发排除名单 ").append(exclusions(context).size)
            .append(" 项，另有内置易误伤关键词排除\n")
        sb.append("已安装：").append(entries.size).append(" 项，默认管控：").append(auto.size).append(" 项\n\n")
        val excluded = exclusions(context)
        entries.forEach { e ->
            val state = when {
                e.pkg in auto -> "默认管控"
                e.pkg in excluded -> "已排除"
                else -> "不管控"
            }
            sb.append(e.pkg).append('\t').append(e.label).append('\t').append(e.category)
                .append('\t').append(state).append('\n')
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
