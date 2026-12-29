package com.zjh1934.phoneguard.guard

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.sys.Notify

/**
 * 遥控会话：只有他点了同意（或自己开）才算数。熄屏、锁屏、点停止、15 分钟没动静就结束。
 * 会话只活在内存里，进程一退就失效。
 */
object Session {
    private const val IDLE_MS = 15 * 60_000L
    private const val PROMPT_MS = 90_000L
    private val main by lazy { Handler(Looper.getMainLooper()) }

    @Volatile var active = false
        private set
    @Volatile private var lastAt = 0L
    @Volatile private var requestedAt = 0L

    /** 最近一次请求的结果：accepted / rejected / expired / 空 */
    @Volatile var lastAnswer = ""
        private set

    val pending get() = !active && requestedAt > 0 && System.currentTimeMillis() - requestedAt < PROMPT_MS

    fun request(context: Context): String {
        if (active) return "active"
        if (pending) return "pending"
        requestedAt = System.currentTimeMillis()
        lastAnswer = ""
        val app = context.applicationContext
        val stamp = requestedAt
        main.post {
            GuardAccessibilityService.instance?.sessionUi?.showPrompt()
            Notify.sessionRequest(app)
        }
        main.postDelayed({
            if (requestedAt == stamp && !active) {
                requestedAt = 0L
                lastAnswer = "expired"
                GuardAccessibilityService.instance?.sessionUi?.hidePrompt()
                Notify.cancelSession(app)
                EventLog.add("session", "遥控请求没有回应")
                Store.changed()
            }
        }, PROMPT_MS)
        EventLog.add("session", "${Store.herName}请求操作手机")
        Store.changed()
        return "pending"
    }

    fun accept(context: Context) {
        if (GuardAccessibilityService.instance == null) return
        requestedAt = 0L
        active = true
        lastAt = System.currentTimeMillis()
        lastAnswer = "accepted"
        val app = context.applicationContext
        main.post {
            val ui = GuardAccessibilityService.instance?.sessionUi
            ui?.hidePrompt()
            ui?.showPill()
            Notify.sessionActive(app)
        }
        EventLog.add("session", "遥控会话开始")
        Store.changed()
    }

    fun reject(context: Context) {
        requestedAt = 0L
        lastAnswer = "rejected"
        val app = context.applicationContext
        main.post {
            GuardAccessibilityService.instance?.sessionUi?.hidePrompt()
            Notify.cancelSession(app)
        }
        EventLog.add("session", "没同意遥控请求")
        Store.changed()
    }

    fun end(context: Context, why: String) {
        if (!active && requestedAt == 0L) return
        val was = active
        active = false
        requestedAt = 0L
        val app = context.applicationContext
        main.post {
            val ui = GuardAccessibilityService.instance?.sessionUi
            ui?.hidePrompt()
            ui?.hidePill()
            Notify.cancelSession(app)
        }
        if (was) EventLog.add("session", "遥控结束：$why")
        Store.changed()
    }

    fun touch() {
        lastAt = System.currentTimeMillis()
    }

    fun checkIdle(context: Context) {
        if (active && System.currentTimeMillis() - lastAt > IDLE_MS) end(context, "15 分钟没动静")
    }
}
