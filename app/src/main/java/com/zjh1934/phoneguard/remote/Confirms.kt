package com.zjh1934.phoneguard.remote

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.sys.Notify

/** 对外动作的确认：AI 点到「发送 / 支付」这类按钮时先问机主。 */
object Confirms {
    enum class Verdict { OK, WAITING, DENIED }

    class Pending(val key: String, val word: String, val appLabel: String, val at: Long)

    @Volatile var pending: Pending? = null
        private set
    private val approved = HashMap<String, Long>()
    private val denied = HashMap<String, Long>()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    @Synchronized
    fun check(context: Context, word: String, appLabel: String): Verdict {
        val key = "$appLabel|$word"
        val now = System.currentTimeMillis()
        if ((approved[key] ?: 0L) > now) {
            approved.remove(key) // 一次确认只管一次点击
            return Verdict.OK
        }
        if ((denied[key] ?: 0L) > now) return Verdict.DENIED
        val current = pending
        if (current == null || current.key != key || now - current.at > 60_000L) {
            pending = Pending(key, word, appLabel, now)
            EventLog.add("ai", "问他能不能在${appLabel}点「$word」")
            val app = context.applicationContext
            main.post {
                GuardAccessibilityService.instance?.prompts?.showConfirm(word, appLabel)
                Notify.confirm(app, word, appLabel)
            }
        }
        return Verdict.WAITING
    }

    /** 后台屏关了，待确认的动作作废，卡和通知一起收掉 */
    @Synchronized
    fun clearPending(context: Context) {
        if (pending == null) return
        pending = null
        val app = context.applicationContext
        main.post {
            GuardAccessibilityService.instance?.prompts?.hideConfirm()
            Notify.cancelConfirm(app)
        }
    }

    @Synchronized
    fun answer(context: Context, yes: Boolean) {
        val current = pending ?: return
        pending = null
        val now = System.currentTimeMillis()
        if (yes) approved[current.key] = now + 3 * 60_000L else denied[current.key] = now + 5 * 60_000L
        EventLog.add("ai", "他${if (yes) "允许" else "不同意"}在${current.appLabel}点「${current.word}」")
        val app = context.applicationContext
        main.post {
            GuardAccessibilityService.instance?.prompts?.hideConfirm()
            Notify.cancelConfirm(app)
        }
    }
}
