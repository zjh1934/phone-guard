package com.zjh1934.phoneguard.guard

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager

/** 应用清单，以及「永远不拦」和「支付类」两条安全线。 */
object Apps {
    private const val WECHAT = "com.tencent.mm"
    /** 虚拟条目：只拦微信里的视频号，聊天和支付照常 */
    const val FINDER = "com.tencent.mm#finder"

    data class App(val id: String, val pkg: String, val label: String, val category: Int)

    private val ALWAYS = setOf(
        "android", "com.android.systemui", "com.android.settings", "com.android.permissioncontroller",
        "com.google.android.permissioncontroller", "com.android.packageinstaller",
        "com.google.android.packageinstaller", "com.miui.packageinstaller", "com.miui.securitycenter",
        "com.android.phone", "com.android.incallui", "com.android.contacts", "com.android.mms",
        "com.miui.contacts", "com.android.deskclock", "com.google.android.deskclock",
        "moe.shizuku.privileged.api",
        // 沟通与支付
        WECHAT, "com.eg.android.AlipayGphone",
        // 地图
        "com.autonavi.minimap", "com.baidu.BaiduMap", "com.tencent.map", "com.google.android.apps.maps",
        // AI 所在的应用
        "com.facebook.stella", "com.meta.ai",
    )

    private val MUSE = Regex("(^|\\.)muse($|\\.)", RegexOption.IGNORE_CASE)

    private val PAY = setOf(
        "com.eg.android.AlipayGphone", "com.unionpay", "com.icbc", "cmb.pb", "com.chinamworld.main",
        "com.android.bankabc", "com.chinamworld.bocmbci", "com.bankcomm.Bankcomm", "com.yitong.mbank.psbc",
        "com.cebbank.mobile.cemb", "cn.com.spdb.mobilebank.per", "com.pingan.paces.ccms",
    )

    /** 首次使用时预先圈好的常见娱乐应用（只是圈出来，没有规则就不拦） */
    private val SUGGESTED = setOf(
        "com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme.lite", "com.ss.android.ugc.live",
        "com.smile.gifmaker", "com.kuaishou.nebula", "tv.danmaku.bili", "com.xingin.xhs",
        "com.sina.weibo", "com.zhihu.android", "com.qiyi.video", "com.qiyi.video.lite",
        "com.tencent.qqlive", "com.youku.phone", "com.hunantv.imgo.activity", "com.phoenix.read",
        "com.dragon.read", "com.ss.android.article.news", "com.ss.android.article.lite",
        "com.ss.android.article.video", "com.google.android.youtube", "com.netflix.mediaclient",
        "com.zhiliaoapp.musically", "com.duowan.kiwi", "air.tv.douyu.android",
        "com.tencent.tmgp.sgame", "com.tencent.tmgp.pubgmhd", "com.tencent.jkchess",
        "com.miHoYo.Yuanshen", "com.miHoYo.hkrpg",
    )

    @Volatile private var never: Set<String>? = null
    @Volatile private var neverAt = 0L

    fun isMuse(id: String) = MUSE.containsMatchIn(id)

    fun neverBlock(context: Context): Set<String> {
        val now = System.currentTimeMillis()
        never?.let { if (now - neverAt < 60_000L) return it }
        val set = HashSet(ALWAYS)
        set.add(context.packageName)
        set.addAll(homes(context))
        runCatching { context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage }
            .getOrNull()?.let { set.add(it) }
        runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()?.let { set.add(it) }
        set.addAll(keyboards(context))
        never = set
        neverAt = now
        return set
    }

    fun homes(context: Context): Set<String> = runCatching {
        context.packageManager
            .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .mapNotNull { it.activityInfo?.packageName }.toSet()
    }.getOrDefault(emptySet())

    fun keyboards(context: Context): Set<String> = runCatching {
        context.getSystemService(InputMethodManager::class.java)
            .enabledInputMethodList.map { it.packageName }.toSet()
    }.getOrDefault(emptySet())

    fun isPayOrBank(id: String): Boolean {
        if (id in PAY) return true
        val lower = id.lowercase()
        return "bank" in lower || "wallet" in lower || "alipay" in lower || lower.endsWith(".pay")
    }

    /** 带桌面图标的应用；装了微信就附带「视频号」 */
    fun launchables(context: Context): List<App> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val list = pm.queryIntentActivities(intent, 0)
            .mapNotNull { it.activityInfo?.applicationInfo }
            .distinctBy { it.packageName }
            .map { App(it.packageName, it.packageName, pm.getApplicationLabel(it).toString(), it.category) }
            .toMutableList()
        if (list.any { it.pkg == WECHAT }) list.add(App(FINDER, WECHAT, "视频号", ApplicationInfo.CATEGORY_VIDEO))
        return list
    }

    fun suggest(context: Context): Set<String> {
        val never = neverBlock(context)
        return launchables(context).filter {
            it.id !in never && !isMuse(it.id) && it.id != FINDER &&
                (it.pkg in SUGGESTED || it.category == ApplicationInfo.CATEGORY_GAME ||
                    it.category == ApplicationInfo.CATEGORY_VIDEO)
        }.map { it.id }.toSet()
    }

    fun label(context: Context, id: String): String {
        if (id == FINDER) return "视频号"
        return runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(id, 0)).toString()
        }.getOrDefault(id)
    }

    fun icon(context: Context, id: String): Drawable? =
        runCatching { context.packageManager.getApplicationIcon(id.substringBefore('#')) }.getOrNull()

    /** 窗口事件对应的应用标识：微信里的视频号页面单独算 */
    fun idFor(pkg: String, className: String?): String =
        if (pkg == WECHAT && className?.contains(".plugin.finder.") == true) FINDER else pkg
}
