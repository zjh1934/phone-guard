package com.zjh1934.phoneguard.remote

import com.zjh1934.phoneguard.core.Chunks
import com.zjh1934.phoneguard.core.Crypto
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 中继客户端。服务端是 rootremon/RekanBridge（MIT）的 Cloudflare Worker：
 * 按设备分的队列，只存密文；指令 60 秒、结果 120 秒过期。
 */
class Relay(private val base: String, private val deviceId: String, token: ByteArray) {
    class Error(val status: Int, message: String) : Exception(message)
    class Incoming(val id: String, val body: JSONObject?)

    private val verifier = Crypto.verifier(token, deviceId)
    private val key = Crypto.encKey(token, deviceId)

    fun register() {
        call("POST", "/v1/register", JSONObject().put("device_id", deviceId).put("verifier_b64", Crypto.b64(verifier)))
    }

    /** 长轮询一次，没有指令时服务端最多挂十几秒 */
    fun poll(): Incoming? {
        val cmd = call("GET", "/v1/poll?device_id=$deviceId", null).optJSONObject("cmd") ?: return null
        val body = runCatching {
            val plain = Crypto.decrypt(key, Crypto.unb64(cmd.getString("iv")), Crypto.unb64(cmd.getString("ct")))
            JSONObject(String(plain, Charsets.UTF_8))
        }.getOrNull()
        return Incoming(cmd.getString("cmd_id"), body)
    }

    /** 回执超过一块就切开传：控制端网络差时，断一块只重取那一块 */
    fun reply(commandId: String, result: JSONObject) {
        val plain = result.toString().toByteArray(Charsets.UTF_8)
        if (plain.size <= Chunks.SIZE) {
            post(commandId, plain)
            return
        }
        val parts = Chunks.split(plain)
        parts.forEachIndexed { i, part -> post("$commandId.$i", part) }
        val index = JSONObject().put("id", commandId).put("chunks", parts.size).put("sha256", Chunks.sha256(plain))
        post(commandId, index.toString().toByteArray(Charsets.UTF_8))
    }

    private fun post(commandId: String, plain: ByteArray) {
        val (iv, ct) = Crypto.encrypt(key, plain)
        val body = JSONObject().put("device_id", deviceId).put("cmd_id", commandId)
            .put("iv", Crypto.b64(iv)).put("ct", Crypto.b64(ct))
        var failure: IOException? = null
        repeat(4) { attempt ->
            try {
                call("POST", "/v1/result", body)
                return
            } catch (e: IOException) {
                failure = e
                Thread.sleep(1000L * (attempt + 1))
            }
        }
        throw failure!!
    }

    private fun call(method: String, path: String, body: JSONObject?): JSONObject {
        val conn = URL(base + path).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        val ts = System.currentTimeMillis() / 1000
        conn.setRequestProperty("X-RB-Ts", ts.toString())
        conn.setRequestProperty("X-RB-Auth", Crypto.authHex(verifier, deviceId, ts))
        conn.setRequestProperty("User-Agent", "anshou")
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        val status = conn.responseCode
        val stream = if (status in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (status !in 200..299) throw Error(status, "中继返回 $status ${text.take(120)}")
        return JSONObject(text.ifEmpty { "{}" })
    }
}
