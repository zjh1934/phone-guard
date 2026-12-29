package com.zjh1934.phoneguard.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.zjh1934.phoneguard.BuildConfig
import com.zjh1934.phoneguard.core.Crypto
import com.zjh1934.phoneguard.core.Grant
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

    /** 他亲手放行的应用：优先级高于任何下发名单 */
    var allowed: Set<String>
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

    // ---- 口令匣 ----
    data class Saved(val token: String, val addedAt: Long, val usedAt: Long)

    var vault: List<Saved>
        get() {
            val arr = runCatching { JSONArray(str("vault", "[]")) }.getOrDefault(JSONArray())
            return (0 until arr.length()).map { arr.getJSONObject(it) }
                .map { Saved(it.getString("t"), it.optLong("a"), it.optLong("u")) }
        }
        set(v) {
            val arr = JSONArray(v.takeLast(60).map { JSONObject().put("t", it.token).put("a", it.addedAt).put("u", it.usedAt) })
            put("vault", arr.toString())
            changed()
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

    // ---- 设置 ----
    var herName: String
        get() = str("name", "琳琳")
        set(v) {
            put("name", v.trim().ifEmpty { "琳琳" })
            changed()
        }

    var herText: String
        get() = str("herText")
        set(v) = put("herText", v)

    var herAt: Long
        get() = p.getLong("herAt", 0L)
        set(v) = put("herAt", v)

    var spotCheck: Boolean
        get() = p.getBoolean("spot", true)
        set(v) {
            put("spot", v)
            changed()
        }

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

    var nextShotAt: Long
        get() = p.getLong("nextShot", 0L)
        set(v) = put("nextShot", v)

    var updateCheckedAt: Long
        get() = p.getLong("updAt", 0L)
        set(v) = put("updAt", v)

    var lineCursor: Int
        get() = p.getInt("line", 0)
        set(v) = p.edit().putInt("line", v).apply()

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
