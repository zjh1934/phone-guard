package com.zjh1934.phoneguard

import android.content.Context
import android.content.Intent

/**
 * 娱乐应用名单（哥哥定案，v0.1.5）：内置表 + 自动识别分类默认生效，用户勾选只作补充调整。
 * effective() = BUILT_IN ∪ InstalledAppCatalog.cached() ∪ selected()，
 * 拦截判定与今日娱乐时长统计共用此口径；清单与来源见 CODEMAP.md。
 */
object EntertainmentApps {

    /** 内置常见娱乐应用包名表（本轮写死，仅包名，不含任何外部素材） */
    val BUILT_IN: Set<String> = setOf(
        "com.ss.android.ugc.aweme",      // 抖音
        "com.ss.android.ugc.aweme.lite", // 抖音极速版
        "com.smile.gifmaker",            // 快手
        "com.kuaishou.nebula",           // 快手极速版
        "tv.danmaku.bili",               // 哔哩哔哩
        "com.google.android.youtube",    // YouTube
        "com.qiyi.video",                // 爱奇艺
        "com.tencent.qqlive",            // 腾讯视频
        "com.youku.phone",               // 优酷
        "com.mgtv.mobile",               // 芒果 TV
        "com.sina.weibo",                // 微博
        "com.xingin.xhs",                // 小红书
        "com.zhihu.android",             // 知乎
        "com.tencent.mm",                // 微信
        "com.tencent.mobileqq",          // QQ
        "com.netflix.mediaclient",       // Netflix
        "com.tencent.tmgp.pubgmhd",      // 和平精英
        "com.tencent.tmgp.sgame",        // 王者荣耀
        "com.miHoYo.Yuanshen",           // 原神
        "com.supercell.clashofclans",    // 部落冲突
    )

    private const val PREF_NAME = "entertainment_apps"
    private const val KEY_SELECTED = "selected_packages"

    /** 用户勾选并持久化的包名 */
    fun selected(context: Context): Set<String> =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_SELECTED, emptySet()) ?: emptySet()

    fun save(context: Context, packages: Set<String>) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY_SELECTED, packages).apply()
    }

    /** 默认管控口径：内置表 + 自动识别清单 + 用户补充调整，三者并集，无需用户先勾选 */
    fun effective(context: Context): Set<String> =
        BUILT_IN.toMutableSet().apply {
            addAll(InstalledAppCatalog.cached(context))
            addAll(selected(context))
        }

    data class Installed(val pkg: String, val label: String)

    /** 已安装且带启动入口的应用，供底部抽屉勾选 */
    fun installedApps(context: Context): List<Installed> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return runCatching {
            pm.queryIntentActivities(intent, 0).mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg)
                Installed(pkg, label)
            }.distinctBy { it.pkg }.sortedBy { it.label }
        }.getOrDefault(emptyList())
    }

    /** 包名对应的显示名，查不到时退回包名 */
    fun labelOf(context: Context, pkg: String): String = runCatching {
        context.packageManager.getApplicationLabel(
            context.packageManager.getApplicationInfo(pkg, 0),
        ).toString()
    }.getOrDefault(pkg)
}
