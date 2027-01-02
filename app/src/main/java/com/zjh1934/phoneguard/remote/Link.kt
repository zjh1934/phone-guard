package com.zjh1934.phoneguard.remote

import android.os.PowerManager
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.E2E
import org.json.JSONObject
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * 和中继的长轮询线程。亮屏时一直挂着；授权 AI 且开着「熄屏保持在线」时，熄屏也挂着（拿一个部分唤醒锁）。
 */
class Link(private val service: GuardAccessibilityService) : Thread("anshou-link") {
    @Volatile private var alive = true
    private val signal = Semaphore(0)
    private val replies = LinkedHashMap<String, JSONObject>().apply {
        runCatching {
            val saved = JSONObject(Store.lastReplies.ifEmpty { "{}" })
            saved.keys().forEach { put(it, saved.getJSONObject(it)) }
        }
    }
    private var registeredAs = ""
    private val wakeLock by lazy {
        service.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "anshou:link")
            .apply { setReferenceCounted(false) }
    }

    private fun hold(on: Boolean) {
        if (on) wakeLock.acquire(10 * 60_000L) else if (wakeLock.isHeld) wakeLock.release()
    }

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
                val awake = power.isInteractive
                val online = Store.authorized && Store.keepOnline
                hold(!awake && online)
                val incoming = relay.poll()
                Store.linkOkAt = System.currentTimeMillis()
                Store.linkError = ""
                backoff = 3_000L
                if (incoming != null) handle(relay, incoming)
                else if (!power.isInteractive && !online) pause(4 * 60_000L)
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
        hold(false)
    }

    private fun handle(relay: Relay, incoming: Relay.Incoming) {
        val id = incoming.id
        replies[id]?.let {
            relay.reply(id, it)
            return
        }
        if (id in Store.doneCommands) {
            // 执行过但回执丢了（多半是守护重启）：如实报，不假装没执行
            relay.reply(id, failure(id, "duplicate", "这条指令执行过了，回执已过期；用 status 对一下现状"))
            return
        }
        val body = incoming.body
        val type = body?.optString("type").orEmpty()
        val started = System.currentTimeMillis()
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
        while (replies.size > 5) replies.remove(replies.keys.first())
        runCatching {
            val saved = JSONObject()
            replies.forEach { (k, v) -> if (v.toString().length < 60_000) saved.put(k, v) }
            Store.lastReplies = saved.toString()
        }
        E2E.log("cmd:$type ok=${result.optBoolean("ok")}")
        if (type != "ping") {
            val outcome = if (result.optBoolean("ok")) "成功" else result.optJSONObject("error")?.optString("code")
            EventLog.add("ai", "指令 $type：$outcome（${System.currentTimeMillis() - started} 毫秒）")
        }
        relay.reply(id, result)
    }

    private fun failure(id: String, code: String, message: String) = JSONObject()
        .put("id", id).put("ok", false)
        .put("error", JSONObject().put("code", code).put("msg", message))
}
