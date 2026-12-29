package com.zjh1934.phoneguard.remote

import android.os.PowerManager
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.E2E
import com.zjh1934.phoneguard.guard.Session
import org.json.JSONObject
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** 和中继的长连接线程：亮屏时一直挂着等指令，熄屏几分钟看一次。 */
class Link(private val service: GuardAccessibilityService) : Thread("anshou-link") {
    @Volatile private var alive = true
    private val signal = Semaphore(0)
    private val replies = LinkedHashMap<String, JSONObject>()
    private var registeredAs = ""

    fun wake() = signal.release()

    fun quit() {
        alive = false
        signal.release()
        interrupt()
    }

    private fun pause(ms: Long) {
        signal.drainPermits()
        if (alive) signal.tryAcquire(ms, TimeUnit.MILLISECONDS)
    }

    override fun run() {
        val power = service.getSystemService(PowerManager::class.java)
        var backoff = 3_000L
        while (alive) {
            try {
                if (!Store.paired || Store.relay.isEmpty()) {
                    pause(60_000)
                    continue
                }
                val relay = Relay(Store.relay, Store.deviceId, Store.token)
                val who = Store.relay + Store.deviceId
                if (registeredAs != who) {
                    relay.register()
                    registeredAs = who
                    E2E.log("link:registered")
                }
                val incoming = relay.poll()
                Store.linkOkAt = System.currentTimeMillis()
                Store.linkError = ""
                backoff = 3_000L
                if (incoming != null) handle(relay, incoming)
                else if (!power.isInteractive && !Session.active) pause(4 * 60_000L)
            } catch (e: InterruptedException) {
                // 守护关闭
            } catch (e: Throwable) {
                // 任何异常都只记下来退避重试，不能把守护进程带崩
                Store.linkError = e.message ?: e.javaClass.simpleName
                if (e is Relay.Error && e.status == 404) registeredAs = ""
                runCatching { pause(backoff) }
                backoff = minOf(backoff * 2, 120_000L)
            }
        }
    }

    private fun handle(relay: Relay, incoming: Relay.Incoming) {
        val id = incoming.id
        replies[id]?.let {
            relay.reply(id, it)
            return
        }
        if (id in Store.doneCommands) {
            relay.reply(id, failure(id, "duplicate", "这条指令执行过了"))
            return
        }
        val body = incoming.body
        val result = when {
            body == null -> failure(id, "bad_key", "解不开这条指令（配对码可能换过了）")
            abs(System.currentTimeMillis() / 1000 - body.optLong("ts")) > 900 ->
                failure(id, "stale", "指令时间超过 15 分钟，丢弃（检查两边时钟）")
            else -> try {
                val data = Commands.run(service, body.optString("type"), body.optJSONObject("args") ?: JSONObject())
                JSONObject().put("id", id).put("ok", true).put("data", data)
            } catch (e: Commands.Fail) {
                failure(id, e.code, e.message.orEmpty())
            } catch (e: Exception) {
                failure(id, "internal", "${e.javaClass.simpleName}: ${e.message}")
            }
        }
        Store.doneCommands = Store.doneCommands + id
        Store.controllerAt = System.currentTimeMillis()
        replies[id] = result
        while (replies.size > 20) replies.remove(replies.keys.first())
        E2E.log("cmd:${body?.optString("type")} ok=${result.optBoolean("ok")}")
        relay.reply(id, result)
    }

    private fun failure(id: String, code: String, message: String) = JSONObject()
        .put("id", id).put("ok", false)
        .put("error", JSONObject().put("code", code).put("msg", message))
}
