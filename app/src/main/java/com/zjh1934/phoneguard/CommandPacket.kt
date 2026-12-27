package com.zjh1934.phoneguard

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * 指令下行预留（v0.1.6）：导入签名指令包文件，验签后执行。
 *
 * 包格式与规范化签名串见 docs/COMMAND_PACKET.md；示例包见 docs/examples/。
 * 验签公钥随包内置于 assets/anshou_public_key.pem（X.509 SubjectPublicKeyInfo / PEM），
 * 签名私钥不进入客户端与公开仓（符合 docs/ARCHITECTURE.md「信任根与密钥」约束）。
 *
 * 已实现：RSA-SHA256 验签、nonce 去重、seq 单调、时间戳窗口、字段白名单式规则更新。
 * 未实现：真正的网络下发通道（本轮只支持本地文件导入）。
 */
object CommandPacket {

    private const val PREF_NAME = "command_packet"
    private const val KEY_LAST_SEQ = "last_seq"
    private const val KEY_NONCES = "nonces"
    // 离线文件导入场景放宽到 365 天；接实时通道后由总工下发收紧（seq 单调 + nonce 去重仍是硬约束）
    private const val TIME_WINDOW_MS = 365L * 24 * 60 * 60 * 1000
    private const val MAX_NONCES = 100

    data class Result(val ok: Boolean, val message: String)

    /** 导入入口：读文件文本 → 验签 → 执行，结果写指令层日志 */
    fun importAndApply(context: Context, text: String): Result {
        val result = runCatching { applyInternal(context, text) }
            .getOrElse { Result(false, "指令包解析失败：${it.javaClass.simpleName}") }
        LocalLog.write(
            context, LocalLog.Layer.INSTRUCTION,
            "导入签名指令包：${if (result.ok) "验签通过并执行" else "拒绝"} · ${result.message}",
        )
        return result
    }

    private fun applyInternal(context: Context, text: String): Result {
        val root = JSONObject(text)
        val version = root.optInt("version", 0)
        if (version != 1) return Result(false, "不支持的包版本 $version")
        val nonce = root.optString("nonce", "")
        val timestamp = root.optLong("timestamp", 0L)
        val seq = root.optLong("seq", -1L)
        val signature = root.optString("signature", "")
        val payload = root.optJSONObject("payload") ?: JSONObject()
        if (nonce.isBlank() || signature.isBlank() || seq < 0 || timestamp <= 0) {
            return Result(false, "缺少 nonce / seq / timestamp / signature")
        }

        val canonical = canonical(payload, nonce, timestamp, seq)
        if (!verifySignature(context, canonical, signature)) {
            return Result(false, "验签失败，包可能被改动或非守护方签发")
        }
        val replay = checkReplay(context, nonce, timestamp, seq)
        if (replay != null) return Result(false, replay)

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
        return Result(
            true,
            "seq=$seq，模式=${GuardRules.modeLabel(state.mode)}，阈值=${state.dailyLimitMinutes} 分钟，" +
                "专注=${state.focusStartHour}:00–${state.focusEndHour}:00，名单现 ${chosen.size} 项补充调整",
        )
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
    private fun checkReplay(context: Context, nonce: String, timestamp: Long, seq: Long): String? {
        val now = System.currentTimeMillis()
        if (kotlin.math.abs(now - timestamp) > TIME_WINDOW_MS) return "时间戳超出 365 天窗口"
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
