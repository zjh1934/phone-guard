package com.zjh1934.phoneguard.guard

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import com.zjh1934.phoneguard.core.Codes
import com.zjh1934.phoneguard.core.Decision
import com.zjh1934.phoneguard.core.Facts
import com.zjh1934.phoneguard.core.Grant
import com.zjh1934.phoneguard.core.RuleEngine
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
            allowed = Store.allowed,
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

    /** 从一段文字里取出口令放进口令匣 */
    fun redeem(context: Context, text: String): Codes.Code {
        val token = Codes.extract(text) ?: throw Codes.Invalid("没找到口令（口令以 AS1. 开头）")
        val code = Codes.verify(token, keys(context), System.currentTimeMillis())
        if (code.id in Store.spent) throw Codes.Invalid("这条口令已经用过了")
        if (Store.vault.any { it.token == token }) throw Codes.Invalid("这条口令已经在口令匣里")
        Store.vault = Store.vault + Store.Saved(token, System.currentTimeMillis(), 0L)
        EventLog.add("pass", "收到口令「${code.title}」")
        return code
    }

    fun use(context: Context, token: String): Codes.Code {
        val now = System.currentTimeMillis()
        val code = Codes.verify(token, keys(context), now)
        if (code.id in Store.spent) throw Codes.Invalid("这条口令已经用过了")
        Store.spent = Store.spent + code.id
        Store.vault = Store.vault.map { if (it.token == token) it.copy(usedAt = now) else it }
        Store.grants = Store.grants + Grant(code.scope, now + code.minutes * 60_000L, code.title)
        val who = if (code.scope == "all") "受管应用" else Apps.label(context, code.scope)
        EventLog.add("pass", "用了口令「${code.title}」：$who 放行 ${code.minutes} 分钟")
        return code
    }

    fun focus(minutes: Int, byHer: Boolean) {
        val until = System.currentTimeMillis() + minutes * 60_000L
        val r = Store.rules
        if (until <= r.focusUntil && r.focusUntil > System.currentTimeMillis()) return
        Store.rules = r.copy(focusUntil = until, focusByHer = byHer)
        EventLog.add("rule", (if (byHer) "${Store.herName}开了专注：" else "开了专注：") + "${RuleEngine.duration(minutes)}")
    }

    fun emergency(minutes: Int) {
        Store.pauseUntil = System.currentTimeMillis() + minutes * 60_000L
        EventLog.add("rule", "紧急解除 $minutes 分钟")
    }
}
