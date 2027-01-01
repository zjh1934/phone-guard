package com.zjh1934.phoneguard.guard

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import com.zjh1934.phoneguard.core.Codes
import com.zjh1934.phoneguard.core.Coupon
import com.zjh1934.phoneguard.core.Decision
import com.zjh1934.phoneguard.core.Facts
import com.zjh1934.phoneguard.core.Grant
import com.zjh1934.phoneguard.core.RuleEngine
import com.zjh1934.phoneguard.core.ShortCode
import com.zjh1934.phoneguard.core.UEvent
import com.zjh1934.phoneguard.core.Usage
import com.zjh1934.phoneguard.core.Why
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.sys.Setup
import java.security.PublicKey
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 把本地状态喂给判定逻辑；口令、专注、紧急解除都从这里走。 */
object Guard {
    @Volatile private var usage: Map<String, Long> = emptyMap()
    @Volatile private var usageAt = 0L

    fun usageToday(context: Context, maxAgeMs: Long = 20_000L): Map<String, Long> {
        val now = System.currentTimeMillis()
        if (now - usageAt < maxAgeMs) return usage
        if (!Setup.usageGranted(context)) return emptyMap()
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val list = ArrayList<UEvent>()
        runCatching {
            val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(start - 3_600_000L, now)
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                val type = e.eventType
                if (type == Usage.RESUMED || type == Usage.PAUSED || type == Usage.SCREEN_OFF || type == Usage.KEYGUARD_SHOWN) {
                    list.add(UEvent(e.timeStamp, type, e.packageName ?: ""))
                }
            }
        }
        usage = Usage.perApp(list, start, now)
        usageAt = now
        return usage
    }

    fun usedTodayMinutes(context: Context): Int {
        val managed = Store.managed
        return (usageToday(context).filterKeys { it in managed }.values.sum() / 60_000L).toInt()
    }

    fun facts(context: Context, now: Long = System.currentTimeMillis()): Facts {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        return Facts(
            now = now,
            day = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7,
            minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE),
            neverBlock = Apps.neverBlock(context),
            allowed = emptySet(),
            managed = Store.managed,
            grants = Store.grants,
            pauseUntil = Store.pauseUntil,
            usedTodayMin = usedTodayMinutes(context),
        )
    }

    fun decide(context: Context, id: String): Decision =
        if (Apps.isMuse(id)) Decision(false, Why.SAFE)
        else RuleEngine.decide(id, facts(context), Store.rules)

    fun clock(at: Long): String = SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(at))

    fun describe(d: Decision): String = when (d.why) {
        Why.FOCUS -> "专注到 ${clock(d.until)}"
        Why.SCHEDULE -> "「${d.name}」到 ${clock(d.until)}"
        Why.LIMIT -> "今天的时长用完了"
        Why.GRANTED -> "放行到 ${clock(d.until)}"
        Why.PAUSED -> "紧急解除到 ${clock(d.until)}"
        Why.SAFE -> "永远不拦"
        Why.USER_ALLOWED -> "已放行"
        Why.NOT_MANAGED -> "不在受管名单"
        Why.FREE -> "现在放行"
    }

    fun keys(context: Context): List<PublicKey> {
        val list = ArrayList<PublicKey>()
        runCatching {
            Codes.publicKey(context.assets.open("trust/root.pem").bufferedReader().use { it.readText() })
        }.getOrNull()?.let { list.add(it) }
        val extra = Store.controllerKey
        if (extra.isNotEmpty()) runCatching { Codes.publicKey(extra) }.getOrNull()?.let { list.add(it) }
        return list
    }

    private var misses = 0
    private var missedAt = 0L

    /** 手输或粘贴：8 位兑换码，或一段 AS1 长口令。返回到手的那张券 */
    fun redeem(context: Context, input: String): Coupon {
        val now = System.currentTimeMillis()
        Codes.extract(input)?.let { token ->
            val code = Codes.verify(token, keys(context), now)
            if (code.id in Store.spent || Store.coupons.any { it.id == code.id }) throw Codes.Invalid("这张已经收过了")
            val coupon = Coupon(code.id, code.title, code.reason, code.scope, code.minutes, code.expiresAt, addedAt = now)
            Store.coupons = Store.coupons + coupon
            EventLog.add("pass", "导入口令「${coupon.title}」")
            return coupon
        }
        val short = ShortCode.normalize(input) ?: throw Codes.Invalid("兑换码是 8 位字母数字，或整段粘贴长口令")
        if (misses >= 5 && now - missedAt < 60_000L) throw Codes.Invalid("输错太多次，过一分钟再试")
        val hash = ShortCode.hash(short)
        val found = Store.coupons.firstOrNull { !it.claimed && it.codeHash == hash }
        if (found == null) {
            misses++
            missedAt = now
            throw Codes.Invalid("兑换码不对，或者还没送到手机上")
        }
        if (found.expiresAt <= now) throw Codes.Invalid("这张已经过期")
        misses = 0
        val claimed = found.copy(claimed = true, addedAt = now)
        Store.coupons = Store.coupons.map { if (it.id == found.id) claimed else it }
        Store.answerAsks("coupon")
        EventLog.add("pass", "兑换了「${claimed.title}」")
        return claimed
    }

    fun use(context: Context, id: String): Coupon {
        val coupon = Store.coupons.firstOrNull { it.id == id } ?: throw Codes.Invalid("找不到这张券")
        val now = System.currentTimeMillis()
        if (!coupon.usable(now)) throw Codes.Invalid(if (coupon.usedAt > 0) "这张用过了" else "这张过期了")
        Store.coupons = Store.coupons.map { if (it.id == id) it.copy(usedAt = now) else it }
        Store.spent = Store.spent + id
        Store.grants = Store.grants + Grant(coupon.scope, now + coupon.minutes * 60_000L, coupon.title)
        val who = if (coupon.scope == "all") "受管应用" else Apps.label(context, coupon.scope)
        EventLog.add("pass", "用了「${coupon.title}」：$who 放行 ${coupon.minutes} 分钟")
        return coupon
    }

    fun focus(minutes: Int, byHer: Boolean) {
        val until = System.currentTimeMillis() + minutes * 60_000L
        val r = Store.rules
        if (until <= r.focusUntil && r.focusUntil > System.currentTimeMillis()) return
        Store.rules = r.copy(focusUntil = until, focusByHer = byHer)
        EventLog.add("rule", (if (byHer) "AI 开了专注：" else "开了专注：") + "${RuleEngine.duration(minutes)}")
    }

    fun emergency(minutes: Int) {
        Store.pauseUntil = System.currentTimeMillis() + minutes * 60_000L
        EventLog.add("rule", "紧急解除 $minutes 分钟")
    }
}
