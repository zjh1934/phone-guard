package com.zjh1934.phoneguard

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * 签名指令包（v0.1.6 起，v0.2.0 扩 v2 并接通网络下发）：
 * 本地文件导入与网络拉取共用同一验签落地口径。
 *
 * 包格式与规范化签名串见 docs/COMMAND_PACKET.md（v1 §1–2、v2 §6）；示例包见 docs/examples/。
 * 验签公钥随包内置于 assets/anshou_public_key.pem（X.509 SubjectPublicKeyInfo / PEM），
 * 签名私钥不进入客户端与公开仓（符合 docs/ARCHITECTURE.md「信任根与密钥」约束）。
 *
 * v1：RSA-SHA256 验签、nonce 去重、seq 单调、时间戳窗口、字段白名单式规则更新。
 * v2：一包多段（rules / message / passcodes / unlock_decision / actions），逐段落地互不阻塞；
 * 网络来源时间窗收紧到 24 小时（本地导入保留 365 天）；落地后经 /report 上报逐段回执。
 * actions 段（L3 脚本动作）本版只记时间线、暂不执行，等 ActionRunner 落地后开启。
 */
object CommandPacket {

    private const val PREF_NAME = "command_packet"
    private const val KEY_LAST_SEQ = "last_seq"
    private const val KEY_NONCES = "nonces"
    private const val KEY_UNLOCK_UNTIL = "unlock_until_ms"
    private const val KEY_UNLOCK_NOTE = "unlock_note"
    private const val KEY_UNLOCK_REQUEST = "unlock_request_id"
    // 本地文件导入放宽到 365 天；网络实时通道收紧到 24 小时（seq 单调 + nonce 去重始终是硬约束）
    private const val TIME_WINDOW_LOCAL_MS = 365L * 24 * 60 * 60 * 1000
    private const val TIME_WINDOW_NETWORK_MS = 24L * 60 * 60 * 1000
    private const val MAX_NONCES = 100

    data class Result(val ok: Boolean, val message: String)

    /** 导入入口（本地文件）：读文件文本 → 验签 → 执行，结果写指令层日志 */
    fun importAndApply(context: Context, text: String): Result {
        val result = runCatching { applyInternal(context, text, network = false) }
            .getOrElse { Result(false, "指令包解析失败：${it.javaClass.simpleName}") }
        LocalLog.write(
            context, LocalLog.Layer.INSTRUCTION,
            "导入签名指令包：${if (result.ok) "验签通过并执行" else "拒绝"} · ${result.message}",
        )
        return result
    }

    /** 网络入口（指令通道拉取）：验签 → 逐段落地 → 经 /report 上报逐段回执（回执在子线程发） */
    fun applyFromNetwork(context: Context, text: String): Result {
        val result = runCatching { applyInternal(context, text, network = true) }
            .getOrElse { Result(false, "指令包解析失败：${it.javaClass.simpleName}") }
        LocalLog.write(
            context, LocalLog.Layer.INSTRUCTION,
            "网络指令包：${if (result.ok) "验签通过并执行" else "拒绝"} · ${result.message}",
        )
        return result
    }

    private fun applyInternal(context: Context, text: String, network: Boolean): Result {
        val root = JSONObject(text)
        val version = root.optInt("version", 0)
        if (version != 1 && version != 2) return Result(false, "不支持的包版本 $version")
        val nonce = root.optString("nonce", "")
        val timestamp = root.optLong("timestamp", 0L)
        val seq = root.optLong("seq", -1L)
        val signature = root.optString("signature", "")
        val payload = root.optJSONObject("payload") ?: JSONObject()
        if (nonce.isBlank() || signature.isBlank() || seq < 0 || timestamp <= 0) {
            return Result(false, "缺少 nonce / seq / timestamp / signature")
        }

        val canonical = if (version == 1) {
            canonical(payload, nonce, timestamp, seq)
        } else {
            canonicalV2(payload, nonce, timestamp, seq)
        }
        if (!verifySignature(context, canonical, signature)) {
            return Result(false, "验签失败，包可能被改动或非守护方签发")
        }
        val windowMs = if (network) TIME_WINDOW_NETWORK_MS else TIME_WINDOW_LOCAL_MS
        val replay = checkReplay(context, nonce, timestamp, seq, windowMs)
        if (replay != null) return Result(false, replay)

        return if (version == 1) applyV1(context, payload, seq) else applyV2(context, payload, seq)
    }

    /** v1：payload 本身就是规则段（扁平字段） */
    private fun applyV1(context: Context, payload: JSONObject, seq: Long): Result {
        val summary = applyRulesSegment(context, payload)
        return Result(true, "seq=$seq，$summary")
    }

    /**
     * v2：一包多段逐段落地，互不阻塞；返回逐段人话结果，并上报回执。
     * 段缺省即跳过；单段失败只记该段，不影响其他段。
     */
    private fun applyV2(context: Context, payload: JSONObject, seq: Long): Result {
        val segments = mutableListOf<String>()

        payload.optJSONObject("rules")?.let { rules ->
            segments += runCatching { "规则：${applyRulesSegment(context, rules)}" }
                .getOrElse { "规则：失败（${it.javaClass.simpleName}）" }
        }
        payload.optJSONObject("message")?.let { msg ->
            segments += runCatching {
                val text = msg.optString("text", "")
                if (text.isBlank()) {
                    "留言：跳过（内容为空）"
                } else {
                    val kind = msg.optString("kind", "words")
                    LinlinWords.applyDownlink(
                        context,
                        msg.optString("message_id", "seq-$seq"),
                        text,
                        msg.optString("sent_at", ""),
                        kind,
                    )
                    if (kind == "reply") clearWaiting(context)
                    "留言：已送达首页（${kindLabel(kind)}）"
                }
            }.getOrElse { "留言：失败（${it.javaClass.simpleName}）" }
        }
        payload.optJSONArray("passcodes")?.let { arr ->
            segments += runCatching {
                val lines = (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf { s -> s.isNotBlank() } }
                if (lines.isEmpty()) {
                    "口令：跳过（无口令行）"
                } else {
                    val r = PasscodeVault.importText(context, lines.joinToString("\n"))
                    "口令：入匣 ${r.added} 张、重复 ${r.duplicate}、无效 ${r.invalid}"
                }
            }.getOrElse { "口令：失败（${it.javaClass.simpleName}）" }
        }
        payload.optJSONObject("unlock_decision")?.let { dec ->
            segments += runCatching { "审批：${applyUnlockDecision(context, dec)}" }
                .getOrElse { "审批：失败（${it.javaClass.simpleName}）" }
        }
        payload.optJSONArray("actions")?.let { arr ->
            // L3 动作引擎（ActionRunner）落地前只记账不执行：签名授权的编排先到时间线，能力随壳扩展
            LocalLog.write(
                context, LocalLog.Layer.INSTRUCTION,
                "脚本段：收到 ${arr.length()} 步编排，本版先记时间线、暂不执行（等动作引擎）",
            )
            segments += "脚本：已记账 ${arr.length()} 步（本版暂不执行）"
        }
        payload.optLong("wake_after_seconds", 0L).takeIf { it > 0 }?.let {
            LocalLog.write(context, LocalLog.Layer.INSTRUCTION, "包内建议 ${it} 秒后再拉一次（本版仅记录，定时拉取照常）")
        }

        val summary = if (segments.isEmpty()) "空包（无任何段）" else segments.joinToString("；")
        sendReceipt(context, seq, summary)
        return Result(true, "seq=$seq，$summary")
    }

    /** 规则段落地（v1 扁平 payload 与 v2 rules 段共用）：白名单字段 → GuardRules + 娱乐名单增删 */
    private fun applyRulesSegment(context: Context, payload: JSONObject): String {
        val update = GuardRules.CommandUpdate(
            mode = payload.optString("mode", "").takeIf { it == GuardRules.MODE_DAILY || it == GuardRules.MODE_FOCUS },
            dailyLimitMinutes = payload.optLong("daily_limit_minutes", -1L)
                .takeIf { it in 1..1440 },
            focusStartHour = payload.optInt("focus_start_hour", -1).takeIf { it in 0..23 },
            focusEndHour = payload.optInt("focus_end_hour", -1).takeIf { it in 0..23 },
            interceptEnabled = if (payload.has("intercept_enabled")) payload.optBoolean("intercept_enabled") else null,
            entertainmentAdd = stringList(payload, "entertainment_add"),
            entertainmentRemove = stringList(payload, "entertainment_remove"),
        )
        val state = GuardRules.applyCommand(context, update)
        val chosen = EntertainmentApps.selected(context).toMutableSet()
        chosen.addAll(update.entertainmentAdd)
        chosen.removeAll(update.entertainmentRemove.toSet())
        EntertainmentApps.save(context, chosen)
        LocalLog.write(
            context, LocalLog.Layer.INSTRUCTION,
            "指令包更新娱乐名单：新增 ${update.entertainmentAdd.size} 项、移除 ${update.entertainmentRemove.size} 项",
        )
        return "模式=${GuardRules.modeLabel(state.mode)}，阈值=${state.dailyLimitMinutes} 分钟，" +
            "专注=${state.focusStartHour}:00–${state.focusEndHour}:00，名单现 ${chosen.size} 项补充调整"
    }

    /** 审批段：批准 → 写放行截止时刻（GuardRules 读取豁免）；拒绝 → 存附言供状态页/拦截页展示 */
    private fun applyUnlockDecision(context: Context, dec: JSONObject): String {
        val requestId = dec.optString("request_id", "")
        val approved = dec.optBoolean("approved", false)
        val minutes = dec.optLong("minutes", 0L)
        val note = dec.optString("note", "")
        val p = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return if (approved && minutes > 0) {
            val until = System.currentTimeMillis() + minutes * 60_000L
            p.edit()
                .putLong(KEY_UNLOCK_UNTIL, until)
                .putString(KEY_UNLOCK_NOTE, note)
                .putString(KEY_UNLOCK_REQUEST, requestId)
                .apply()
            clearWaiting(context)
            LocalLog.write(context, LocalLog.Layer.INSTRUCTION, "审批通过：放行 $minutes 分钟（申请 $requestId）")
            "已批准，放行 $minutes 分钟"
        } else {
            // 拒绝只更新附言并清等待态，不动正在生效的放行窗口：
            // 已批准的放行是琳琳的决定，另一份拒绝不能顺带撤销它（审查疑点 2 定案）
            p.edit()
                .putString(KEY_UNLOCK_NOTE, note)
                .putString(KEY_UNLOCK_REQUEST, requestId)
                .apply()
            clearWaiting(context)
            LocalLog.write(context, LocalLog.Layer.INSTRUCTION, "审批未通过：${note.ifBlank { "无附言" }}（申请 $requestId）")
            "未批准${if (note.isNotBlank()) "，附言已展示" else ""}"
        }
    }

    /** 当前是否处于审批放行窗口内（供守护引擎豁免判断读取） */
    fun unlockActive(context: Context): Boolean =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_UNLOCK_UNTIL, 0L) > System.currentTimeMillis()

    /** 审批附言（拒绝原因或批准留言），供界面人话展示 */
    fun unlockNote(context: Context): String =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_UNLOCK_NOTE, "") ?: ""

    /** 琳琳已回应（留言 reply 段或审批段到达）→ 清「等琳琳回应」态 */
    private fun clearWaiting(context: Context) {
        runCatching {
            context.getSharedPreferences("linlin_words", Context.MODE_PRIVATE).edit()
                .putBoolean("waiting_reply", false).apply()
        }
    }

    private fun kindLabel(kind: String): String = when (kind) {
        "diary" -> "守护日记"
        "reply" -> "回复"
        else -> "留言"
    }

    /** 逐段回执：经既有 /report 通道上报（schema=anshou.report.v1，event=instruction_receipt），子线程发送 */
    private fun sendReceipt(context: Context, seq: Long, summary: String) {
        Thread {
            runCatching {
                val json = JSONObject().apply {
                    put("schema", ChannelConfig.SCHEMA_REPORT)
                    put("version", BuildConfig.VERSION_NAME)
                    put("event", "instruction_receipt")
                    put("seq", seq)
                    put("result", summary)
                    put(
                        "generated_at",
                        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", java.util.Locale.CHINA)
                            .format(java.util.Date()),
                    )
                }.toString()
                val sent = HttpsUploader.submit(context, json)
                LocalLog.write(
                    context, LocalLog.Layer.INSTRUCTION,
                    "指令回执：seq=$seq ${if (sent) "上报成功" else "未上报（通道未就绪或失败，本地不丢数据）"}",
                )
            }
        }.start()
    }

    private fun stringList(payload: JSONObject, key: String): List<String> {
        val arr = payload.optJSONArray(key) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf { s -> s.isNotBlank() } }
    }

    /** 规范化签名串：字段顺序写死、与 JSON 排版无关；缺失字段为空串，名单排序后逗号连接 */
    fun canonical(payload: JSONObject, nonce: String, timestamp: Long, seq: Long): String {
        val add = stringList(payload, "entertainment_add").sorted().joinToString(",")
        val remove = stringList(payload, "entertainment_remove").sorted().joinToString(",")
        return listOf(
            "1", nonce, timestamp.toString(), seq.toString(),
            payload.optString("mode", ""),
            if (payload.has("daily_limit_minutes")) payload.optLong("daily_limit_minutes").toString() else "",
            if (payload.has("focus_start_hour")) payload.optInt("focus_start_hour").toString() else "",
            if (payload.has("focus_end_hour")) payload.optInt("focus_end_hour").toString() else "",
            if (payload.has("intercept_enabled")) payload.optBoolean("intercept_enabled").toString() else "",
            add, remove,
        ).joinToString("|")
    }

    /**
     * v2 规范化签名串（docs/COMMAND_PACKET.md §6.2）：段摘要拼接，段缺省为空串。
     * 2|nonce|timestamp|seq|rules段|message_id|口令摘要|审批摘要|动作摘要
     * - rules 段 = v1 同口径的 7 个字段（mode|limit|fs|fe|intercept|add|remove）
     * - 口令摘要 = 口令行排序后以换行连接的 SHA-256 hex
     * - 审批摘要 = request_id:approved:minutes
     * - 动作摘要 = 每步 type 以逗号连接（顺序敏感，不排序）
     */
    fun canonicalV2(payload: JSONObject, nonce: String, timestamp: Long, seq: Long): String {
        val rulesPart = payload.optJSONObject("rules")?.let { rules ->
            val add = stringList(rules, "entertainment_add").sorted().joinToString(",")
            val remove = stringList(rules, "entertainment_remove").sorted().joinToString(",")
            listOf(
                rules.optString("mode", ""),
                if (rules.has("daily_limit_minutes")) rules.optLong("daily_limit_minutes").toString() else "",
                if (rules.has("focus_start_hour")) rules.optInt("focus_start_hour").toString() else "",
                if (rules.has("focus_end_hour")) rules.optInt("focus_end_hour").toString() else "",
                if (rules.has("intercept_enabled")) rules.optBoolean("intercept_enabled").toString() else "",
                add, remove,
            ).joinToString("|")
        } ?: ""
        val messageId = payload.optJSONObject("message")?.optString("message_id", "") ?: ""
        val passDigest = payload.optJSONArray("passcodes")?.let { arr ->
            val lines = (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf { s -> s.isNotBlank() } }
            if (lines.isEmpty()) "" else sha256Hex(lines.sorted().joinToString("\n"))
        } ?: ""
        val unlockPart = payload.optJSONObject("unlock_decision")?.let { dec ->
            "${dec.optString("request_id", "")}:${dec.optBoolean("approved", false)}:${dec.optLong("minutes", 0L)}"
        } ?: ""
        val actionsPart = payload.optJSONArray("actions")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("type", "") }.joinToString(",")
        } ?: ""
        return listOf(
            "2", nonce, timestamp.toString(), seq.toString(),
            rulesPart, messageId, passDigest, unlockPart, actionsPart,
        ).joinToString("|")
    }

    private fun sha256Hex(text: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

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

    /** nonce 去重 + 时间戳窗口 + seq 单调；验签通过后才写状态，避免未验签包污染 seq */
    private fun checkReplay(context: Context, nonce: String, timestamp: Long, seq: Long, windowMs: Long): String? {
        val now = System.currentTimeMillis()
        if (kotlin.math.abs(now - timestamp) > windowMs) return "时间戳超出允许窗口（${windowMs / 3_600_000} 小时）"
        val p = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (seq <= p.getLong(KEY_LAST_SEQ, -1L)) return "序列号 $seq 不单调，疑似重放"
        val nonces = (p.getStringSet(KEY_NONCES, emptySet()) ?: emptySet()).toMutableSet()
        if (nonce in nonces) return "nonce 重复，疑似重放"
        nonces.add(nonce)
        while (nonces.size > MAX_NONCES) nonces.remove(nonces.first())
        p.edit().putLong(KEY_LAST_SEQ, seq).putStringSet(KEY_NONCES, nonces).apply()
        return null
    }
}
