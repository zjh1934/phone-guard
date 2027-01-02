package com.zjh1934.phoneguard.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.zjh1934.phoneguard.BuildConfig
import com.zjh1934.phoneguard.core.Coupon
import com.zjh1934.phoneguard.core.Crypto
import com.zjh1934.phoneguard.core.Grant
import com.zjh1934.phoneguard.core.PresenceCfg
import com.zjh1934.phoneguard.core.Rules
import com.zjh1934.phoneguard.core.RulesJson
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/** 全部本地状态。单进程使用，读写走 SharedPreferences。 */
object Store {
    private lateinit var p: SharedPreferences
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun init(context: Context) {
        if (!::p.isInitialized) {
            p = context.applicationContext.getSharedPreferences("anshou", Context.MODE_PRIVATE)
        }
    }

    fun observe(listener: () -> Unit) = listeners.add(listener)
    fun unobserve(listener: () -> Unit) = listeners.remove(listener)
    fun changed() {
        main.post { listeners.forEach { it() } }
    }

    private fun str(key: String, def: String = "") = p.getString(key, def) ?: def
    private fun put(key: String, value: String) = p.edit().putString(key, value).apply()
    private fun put(key: String, value: Boolean) = p.edit().putBoolean(key, value).apply()
    private fun put(key: String, value: Long) = p.edit().putLong(key, value).apply()

    var rules: Rules
        get() = runCatching { RulesJson.rules(JSONObject(str("rules", "{}"))) }.getOrDefault(Rules())
        set(v) {
            put("rules", RulesJson.toJson(v).toString())
            changed()
        }

    /** 受管的应用：规则生效时才会拦 */
    var managed: Set<String>
        get() = HashSet(p.getStringSet("managed", emptySet()) ?: emptySet())
        set(v) {
            p.edit().putStringSet("managed", HashSet(v)).apply()
            changed()
        }

    /** 2.x 遗留：迁移时读一次 */
    private var allowed: Set<String>
        get() = HashSet(p.getStringSet("allowed", emptySet()) ?: emptySet())
        set(v) {
            p.edit().putStringSet("allowed", HashSet(v)).apply()
            changed()
        }

    var grants: List<Grant>
        get() {
            val arr = runCatching { JSONArray(str("grants", "[]")) }.getOrDefault(JSONArray())
            val now = System.currentTimeMillis()
            return (0 until arr.length()).map { arr.getJSONObject(it) }
                .map { Grant(it.getString("scope"), it.getLong("until"), it.optString("why")) }
                .filter { it.until > now }
        }
        set(v) {
            val arr = JSONArray(v.map { JSONObject().put("scope", it.scope).put("until", it.until).put("why", it.why) })
            put("grants", arr.toString())
            changed()
        }

    var pauseUntil: Long
        get() = p.getLong("pauseUntil", 0L)
        set(v) {
            put("pauseUntil", v)
            changed()
        }

    // ---- 卡券与申请 ----
    var coupons: List<Coupon>
        get() {
            val arr = runCatching { JSONArray(str("coupons", "[]")) }.getOrDefault(JSONArray())
            return (0 until arr.length()).map { arr.getJSONObject(it) }.map {
                Coupon(
                    id = it.getString("id"), title = it.optString("t", "放行券"), reason = it.optString("r"),
                    scope = it.optString("s", "all"), minutes = it.optInt("m"), expiresAt = it.optLong("exp"),
                    usedAt = it.optLong("u"), addedAt = it.optLong("a"), codeHash = it.optString("h"),
                    claimed = it.optBoolean("c", true),
                )
            }
        }
        set(v) {
            val arr = JSONArray(
                v.takeLast(80).map {
                    JSONObject().put("id", it.id).put("t", it.title).put("r", it.reason).put("s", it.scope)
                        .put("m", it.minutes).put("exp", it.expiresAt).put("u", it.usedAt).put("a", it.addedAt)
                        .put("h", it.codeHash).put("c", it.claimed)
                },
            )
            put("coupons", arr.toString())
            changed()
        }

    /** 他在拦截页上发出的放行申请，AI 来取并答复 */
    data class Ask(val id: String, val app: String, val label: String, val urgent: Boolean, val at: Long, val answer: String)

    var asks: List<Ask>
        get() {
            val arr = runCatching { JSONArray(str("asks", "[]")) }.getOrDefault(JSONArray())
            return (0 until arr.length()).map { arr.getJSONObject(it) }.map {
                Ask(it.getString("id"), it.optString("app"), it.optString("label"), it.optBoolean("urgent"), it.optLong("at"), it.optString("answer"))
            }
        }
        set(v) {
            val arr = JSONArray(
                v.takeLast(20).map {
                    JSONObject().put("id", it.id).put("app", it.app).put("label", it.label)
                        .put("urgent", it.urgent).put("at", it.at).put("answer", it.answer)
                },
            )
            put("asks", arr.toString())
            changed()
        }

    /** 最近一次还没答复的申请（半小时内） */
    fun pendingAsk(): Ask? = asks.lastOrNull { it.answer.isEmpty() && System.currentTimeMillis() - it.at < 30 * 60_000L }

    fun answerAsks(answer: String) {
        asks = asks.map { if (it.answer.isEmpty()) it.copy(answer = answer) else it }
    }

    var spent: Set<String>
        get() = HashSet(p.getStringSet("spent", emptySet()) ?: emptySet())
        set(v) {
            p.edit().putStringSet("spent", HashSet(v)).apply()
        }

    // ---- 配对与通道 ----
    var relay: String
        get() = str("relay", BuildConfig.RELAY_URL).trimEnd('/')
        set(v) {
            put("relay", v.trim().trimEnd('/'))
            changed()
        }

    val deviceId: String
        @Synchronized get() {
            var id = str("device")
            if (id.isEmpty()) {
                id = Crypto.random(8).joinToString("") { "%02x".format(it) }
                put("device", id)
            }
            return id
        }

    val token: ByteArray
        @Synchronized get() {
            val saved = str("token")
            if (saved.isNotEmpty()) return Crypto.unb64(saved)
            val fresh = Crypto.random(32)
            put("token", Crypto.b64(fresh))
            return fresh
        }

    @Synchronized
    fun resetPairing() {
        p.edit().remove("device").remove("token").remove("ctlKey").remove("paired").remove("ctlAt").apply()
        changed()
    }

    /** 他复制过配对码之后才开始联网 */
    var paired: Boolean
        get() = p.getBoolean("paired", false)
        set(v) {
            put("paired", v)
            changed()
        }

    var controllerKey: String
        get() = str("ctlKey")
        set(v) {
            put("ctlKey", v)
        }

    var linkOkAt: Long
        get() = p.getLong("linkOk", 0L)
        set(v) = put("linkOk", v)

    var linkError: String
        get() = str("linkErr")
        set(v) = put("linkErr", v)

    var controllerAt: Long
        get() = p.getLong("ctlAt", 0L)
        set(v) = put("ctlAt", v)

    var doneCommands: List<String>
        get() = str("done").split(',').filter { it.isNotEmpty() }
        set(v) = put("done", v.takeLast(200).joinToString(","))

    /** 最近几条指令的回执原文：守护重启后控制端重发同一条时，把原回执再发一遍 */
    var lastReplies: String
        get() = str("replies")
        set(v) = put("replies", v)

    /** 上次已记过的进程退出时刻，避免同一条退出原因反复记 */
    var lastExitAt: Long
        get() = p.getLong("exitAt", 0L)
        set(v) = put("exitAt", v)

    // ---- AI 授权与设置 ----
    /** 总开关：开着时 AI 可以看当前屏幕、在后台屏里操作 */
    var authorized: Boolean
        get() = p.getBoolean("authorized", false)
        set(v) {
            put("authorized", v)
            changed()
        }

    /** 他点了停止后，这段时间内不接受操作 */
    var stoppedUntil: Long
        get() = p.getLong("stoppedUntil", 0L)
        set(v) {
            put("stoppedUntil", v)
            changed()
        }

    /** 悬浮窗总开关（旧字段，与 presenceCfg.enabled 同步） */
    var presence: Boolean
        get() = presenceCfg.enabled
        set(v) {
            presenceCfg = presenceCfg.copy(enabled = v)
        }

    /** 悬浮窗配置：远端可调，JSON 字符串存一份，改完立即通知窗口刷新 */
    var presenceCfg: PresenceCfg
        get() {
            val saved = str("presenceCfg")
            if (saved.isEmpty()) return PresenceCfg(enabled = p.getBoolean("presence", true))
            return runCatching { PresenceCfg.fromJson(JSONObject(saved)) }.getOrDefault(PresenceCfg())
        }
        set(v) {
            put("presenceCfg", v.toJson().toString())
            put("presence", v.enabled)
            changed()
        }

    /** 悬浮窗拖动后的位置（距右边缘 dp、纵向比例），按形态分别记 */
    fun presencePos(form: String): Pair<Int, Double>? {
        val raw = str("presencePos_$form")
        if (raw.isEmpty()) return null
        val parts = raw.split(':')
        if (parts.size != 2) return null
        val x = parts[0].toIntOrNull() ?: return null
        val y = parts[1].toDoubleOrNull() ?: return null
        return x to y.coerceIn(0.0, 1.0)
    }

    fun setPresencePos(form: String, xDp: Int, yRatio: Double) {
        put("presencePos_$form", "$xDp:${yRatio.coerceIn(0.0, 1.0)}")
    }

    var keepOnline: Boolean
        get() = p.getBoolean("keepOnline", true)
        set(v) {
            put("keepOnline", v)
            changed()
        }

    var message: String
        get() = str("herText")
        set(v) = put("herText", v)

    var messageAt: Long
        get() = p.getLong("herAt", 0L)
        set(v) = put("herAt", v)

    var payOps: Boolean
        get() = p.getBoolean("payOps", false)
        set(v) {
            put("payOps", v)
            changed()
        }

    var autoHeal: Boolean
        get() = p.getBoolean("heal", true)
        set(v) {
            put("heal", v)
            changed()
        }

    var autoUpdate: Boolean
        get() = p.getBoolean("autoUpdate", true)
        set(v) {
            put("autoUpdate", v)
            changed()
        }

    var suggested: Boolean
        get() = p.getBoolean("suggested", false)
        set(v) = put("suggested", v)

    var everOn: Boolean
        get() = p.getBoolean("everOn", false)
        set(v) = put("everOn", v)

    var warnedOff: Boolean
        get() = p.getBoolean("warnedOff", false)
        set(v) = put("warnedOff", v)

    var updateCheckedAt: Long
        get() = p.getLong("updAt", 0L)
        set(v) = put("updAt", v)

    var lineCursor: Int
        get() = p.getInt("line", 0)
        set(v) = p.edit().putInt("line", v).apply()

    var peekAt: Long
        get() = p.getLong("peekAt", 0L)
        set(v) {
            put("peekAt", v)
            changed()
        }

    /** 2.x 的数据搬到 3.0：口令匣变卡券；「放行」名单并回受管名单里去掉 */
    fun migrate() {
        if (p.getBoolean("v3", false)) return
        val old = runCatching { JSONArray(str("vault", "[]")) }.getOrDefault(JSONArray())
        val moved = (0 until old.length()).mapNotNull { i ->
            runCatching {
                val saved = old.getJSONObject(i)
                val body = JSONObject(String(Crypto.unb64u(saved.getString("t").split(".")[1]), Charsets.UTF_8))
                Coupon(
                    id = body.getString("id"), title = body.optString("t", "放行券"), reason = body.optString("r"),
                    scope = body.optString("s", "all"), minutes = body.optInt("m"),
                    expiresAt = body.optLong("exp") * 1000L, usedAt = saved.optLong("u"), addedAt = saved.optLong("a"),
                )
            }.getOrNull()
        }
        if (moved.isNotEmpty()) coupons = coupons + moved
        val dropped = allowed
        if (dropped.isNotEmpty()) managed = managed - dropped
        p.edit().remove("vault").remove("allowed").remove("name").putBoolean("v3", true).apply()
    }

    private fun today() = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    val blocksToday: Int
        get() = str("blocks").split(':').let { if (it.size == 2 && it[0] == today()) it[1].toInt() else 0 }

    @Synchronized
    fun countBlock() {
        put("blocks", "${today()}:${blocksToday + 1}")
        changed()
    }

    @Synchronized
    fun nextSeq(): Long {
        val n = p.getLong("seq", 0L) + 1
        put("seq", n)
        return n
    }
}
