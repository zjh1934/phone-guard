package com.zjh1934.phoneguard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 口令匣（v0.1.7）：未使用口令卡片、已用/过期归档、临过期提醒。
 *
 * 口令文本格式：**前面明写权限 + 时长，后面防伪编码**，例如
 * `全局·60分钟·AB12CD34XXXX`（末 4 位为设备私有 salt 的 HMAC 强校验段）；
 * 可选 `|有效期=+3天`、`|获得原因=哥哥下发`。
 * 完整口径见 docs/PASSCODE_VAULT.md。本地先支持导入口令文本入匣，云端下发下轮接通道；
 * v0.1.9 起防伪编码由端侧 `PrivilegePass.issueLocalCode()` 或后续服务端签发，公开规则不再可猜。
 *
 * 数据存设备私有 SharedPreferences(passcode_vault) 的 JSON 数组，仓库不落任何真实口令明文。
 */
object PasscodeVault {

    const val STATE_UNUSED = "UNUSED"
    const val STATE_USED = "USED"
    const val STATE_EXPIRED = "EXPIRED"

    private const val PREF_NAME = "passcode_vault"
    private const val KEY_ENTRIES = "entries"
    private const val EXPIRING_WINDOW_DAYS = 3
    // SimpleDateFormat 非线程安全：改为每次局部创建（v0.1.15），避免导入/使用并发时时间文案错乱
    private fun dateFmt(): SimpleDateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
    private fun timeFmt(): SimpleDateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)

    data class Entry(
        val code: String,
        val scope: String,
        val singlePackage: String,
        val minutes: Long,
        val validUntil: Long,
        val reason: String,
        val obtainedAt: Long,
        val state: String,
        val usedAt: Long,
    ) {
        /** 卡片主标题：权限 + 时长写在最前面，人话可读 */
        val title: String
            get() = "${PrivilegePass.scopeLabel(scope, singlePackage)}·${minutes}分钟"

        val scopeText: String
            get() = when (scope) {
                PrivilegePass.SCOPE_ALL -> "全部应用都放行"
                PrivilegePass.SCOPE_ENTERTAINMENT -> "娱乐名单内应用放行"
                PrivilegePass.SCOPE_SINGLE_APP -> "仅放行 $singlePackage"
                else -> scope
            }
    }

    data class ImportResult(val added: Int, val duplicate: Int, val invalid: Int, val reasons: List<String>)
    data class UseResult(val ok: Boolean, val message: String)

    fun entries(context: Context): List<Entry> = runCatching {
        val arr = JSONArray(
            context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_ENTRIES, "[]") ?: "[]",
        )
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Entry(
                code = o.optString("code"),
                scope = o.optString("scope", PrivilegePass.SCOPE_ALL),
                singlePackage = o.optString("single_package", ""),
                minutes = o.optLong("minutes", PrivilegePass.EXEMPTION_MINUTES),
                validUntil = o.optLong("valid_until", 0L),
                reason = o.optString("reason", "本地导入"),
                obtainedAt = o.optLong("obtained_at", 0L),
                state = o.optString("state", STATE_UNUSED),
                usedAt = o.optLong("used_at", 0L),
            )
        }.filter { it.code.isNotBlank() }
    }.getOrDefault(emptyList())

    private fun save(context: Context, list: List<Entry>) {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(JSONObject().apply {
                put("code", e.code)
                put("scope", e.scope)
                put("single_package", e.singlePackage)
                put("minutes", e.minutes)
                put("valid_until", e.validUntil)
                put("reason", e.reason)
                put("obtained_at", e.obtainedAt)
                put("state", e.state)
                put("used_at", e.usedAt)
            })
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_ENTRIES, arr.toString()).apply()
    }

    /** 有效期人话：0 表示长期 */
    fun validityText(entry: Entry): String = if (entry.validUntil == 0L) {
        "长期有效"
    } else {
        "至 ${timeFmt().format(Date(entry.validUntil))}"
    }

    fun obtainedText(entry: Entry): String =
        if (entry.obtainedAt == 0L) entry.reason else "${entry.reason} · ${timeFmt().format(Date(entry.obtainedAt))}"

    /** 把临期的未使用卡自动归档为「已过期」 */
    fun refreshStates(context: Context): List<Entry> {
        val now = System.currentTimeMillis()
        val next = entries(context).map { e ->
            if (e.state == STATE_UNUSED && e.validUntil in 1 until now) e.copy(state = STATE_EXPIRED) else e
        }
        if (next != entries(context)) save(context, next)
        return next
    }

    fun unused(context: Context): List<Entry> =
        refreshStates(context).filter { it.state == STATE_UNUSED }
            .sortedWith(compareBy({ if (it.validUntil == 0L) Long.MAX_VALUE else it.validUntil }, { it.code }))

    /**
     * 已用 / 过期归档：记录「获得原因」与使用/过期时间，最新在前。
     * 归档标题由状态推导，不会把英文状态串直接摆到界面上。
     */
    fun archive(context: Context): List<Entry> =
        refreshStates(context).filter { it.state != STATE_UNUSED }
            .sortedByDescending { if (it.usedAt > 0L) it.usedAt else it.validUntil }

    fun archiveStateText(entry: Entry): String = when (entry.state) {
        STATE_USED -> "已使用 · ${timeFmt().format(Date(entry.usedAt))}"
        STATE_EXPIRED -> "已过期 · ${validityText(entry)}"
        else -> "已归档"
    }

    /** 临过期提醒：3 天内到期的未使用卡 */
    fun expiringSoon(context: Context): List<Entry> {
        val now = System.currentTimeMillis()
        val edge = now + EXPIRING_WINDOW_DAYS * 24 * 60 * 60 * 1000L
        return unused(context).filter { it.validUntil in (now + 1)..edge }
    }

    /** 导入口令文本：一行一张卡，支持 `全局·60分钟·防伪码|有效期=…|获得原因=…` 与纯防伪码简写 */
    fun importText(context: Context, text: String): ImportResult {
        val existing = refreshStates(context).toMutableList()
        val codes = existing.map { it.code }.toMutableSet()
        var added = 0
        var duplicate = 0
        var invalid = 0
        val reasons = mutableListOf<String>()
        val now = System.currentTimeMillis()
        var lineNo = 0
        text.lines().map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("#") }.forEach { line ->
            lineNo++
            val parsed = parseLine(context, line, now)
            if (parsed == null) {
                invalid++
                // v0.1.15 高优先级修复：异常行原文可能就是口令文本，原因里绝不回显内容
                if (reasons.size < 3) reasons.add("第 $lineNo 行格式或防伪编码不符（原文不回显）")
                return@forEach
            }
            if (!codes.add(parsed.code)) {
                duplicate++
                return@forEach
            }
            existing.add(parsed)
            added++
        }
        if (added > 0) save(context, existing)
        LocalLog.write(
            context, LocalLog.Layer.INSTRUCTION,
            "导入口令文本：新增 $added 张、重复跳过 $duplicate 张、格式或防伪编码不符 $invalid 行",
        )
        return ImportResult(added, duplicate, invalid, reasons)
    }

    private fun parseLine(context: Context, line: String, now: Long): Entry? {
        val parts = line.split('|').map { it.trim() }
        val head = parts.first().split('·').map { it.trim() }
        val attrs = parts.drop(1).mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i).trim() to it.substring(i + 1).trim()
        }.toMap()

        val code: String
        val scope: String
        var singlePackage = attrs["应用包名"] ?: ""
        val minutes: Long
        when {
            head.size >= 3 -> {
                scope = normalizeScope(head[0], singlePackage)
                if (scope.isEmpty()) return null
                if (scope == PrivilegePass.SCOPE_SINGLE_APP) {
                    singlePackage = head[0].substringAfter(':', "").ifBlank { singlePackage }
                }
                if (scope == PrivilegePass.SCOPE_SINGLE_APP && singlePackage.isBlank()) return null
                minutes = parseMinutes(head[1]) ?: return null
                code = head.last().uppercase()
            }
            head.size == 1 && PrivilegePass.verifyCode(context, head[0]).accepted -> {
                // 简写：只有带强校验段的防伪编码，按「全局·30分钟」入匣
                scope = PrivilegePass.SCOPE_ALL
                minutes = PrivilegePass.EXEMPTION_MINUTES
                code = head[0].uppercase()
            }
            else -> return null
        }
        if (PrivilegePass.verifyCode(context, code).accepted.not()) return null
        val validUntil = parseValidity(attrs["有效期"], now)
        if (validUntil == Long.MIN_VALUE) return null
        val reason = attrs["获得原因"]?.takeIf { it.isNotBlank() } ?: "本地导入"
        val state = if (validUntil in 1 until now) STATE_EXPIRED else STATE_UNUSED
        return Entry(code, scope, singlePackage, minutes, validUntil, reason, now, state, 0L)
    }

    private fun normalizeScope(raw: String, pkg: String): String = when {
        raw == PrivilegePass.SCOPE_ALL -> PrivilegePass.SCOPE_ALL
        raw == PrivilegePass.SCOPE_ENTERTAINMENT -> PrivilegePass.SCOPE_ENTERTAINMENT
        raw.startsWith("${PrivilegePass.SCOPE_SINGLE_APP}:") -> PrivilegePass.SCOPE_SINGLE_APP
        raw == PrivilegePass.SCOPE_SINGLE_APP && pkg.isNotBlank() -> PrivilegePass.SCOPE_SINGLE_APP
        else -> ""
    }

    private fun parseMinutes(raw: String): Long? {
        val m = Regex("(\\d+)分钟").find(raw)
        if (m != null) return m.groupValues[1].toLongOrNull()?.takeIf { it in 1..1440 }
        val h = Regex("(\\d+)小时").find(raw)
        if (h != null) return h.groupValues[1].toLongOrNull()?.times(60)?.takeIf { it in 1..1440 }
        return null
    }

    /** @return Long.MIN_VALUE 表示有效期格式错误；0 表示长期有效 */
    private fun parseValidity(raw: String?, now: Long): Long {
        if (raw.isNullOrBlank() || raw == "长期") return 0L
        Regex("\\+(\\d+)天").find(raw)?.let {
            return now + it.groupValues[1].toLong() * 24 * 60 * 60 * 1000L
        }
        Regex("\\+(\\d+)小时").find(raw)?.let {
            return now + it.groupValues[1].toLong() * 60 * 60 * 1000L
        }
        return runCatching {
            val cal = Calendar.getInstance()
            cal.time = dateFmt().parse(raw)!!
            cal.set(Calendar.HOUR_OF_DAY, 23)
            cal.set(Calendar.MINUTE, 59)
            cal.set(Calendar.SECOND, 59)
            cal.timeInMillis
        }.getOrDefault(Long.MIN_VALUE)
    }

    /** 一键使用：验防伪编码 → 按范围/时长放行 → 归档记获得原因 → 写指令层日志 */
    fun use(context: Context, code: String): UseResult {
        val list = refreshStates(context)
        val entry = list.firstOrNull { it.code == code && it.state == STATE_UNUSED }
            ?: return UseResult(false, "这张口令已使用或已过期")
        if (!PrivilegePass.verifyCode(context, entry.code).accepted) {
            save(context, list.map { if (it.code == code) it.copy(state = STATE_EXPIRED) else it })
            return UseResult(false, "防伪编码校验未通过，已归档")
        }
        if (entry.validUntil in 1 until System.currentTimeMillis()) {
            save(context, list.map { if (it.code == code) it.copy(state = STATE_EXPIRED) else it })
            return UseResult(false, "口令已过期，已移入归档")
        }
        val usedAt = System.currentTimeMillis()
        save(context, list.map {
            if (it.code == code) it.copy(state = STATE_USED, usedAt = usedAt) else it
        })
        PrivilegePass.grantFor(
            context, entry.minutes, entry.scope, entry.singlePackage, "口令匣·${entry.title}",
        )
        LocalLog.write(
            context, LocalLog.Layer.INSTRUCTION,
            "使用口令：${entry.title}，范围=${entry.scopeText}，豁免 ${entry.minutes} 分钟，获得原因=${entry.reason}",
        )
        return UseResult(true, "已使用「${entry.title}」，豁免 ${entry.minutes} 分钟；获得原因：${entry.reason}")
    }
}
