package com.zjh1934.phoneguard.sys

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import com.zjh1934.phoneguard.MainActivity
import com.zjh1934.phoneguard.R
import java.util.concurrent.atomic.AtomicInteger

object Notify {
    private const val GUARD = "guard"
    private const val HER = "her"
    private const val SESSION = "session"
    private const val AUTHORIZE_ID = 7
    private const val CONFIRM_ID = 8
    private val ids = AtomicInteger(100)

    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(GUARD, "守护状态", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(HER, "AI 消息", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(SESSION, "AI 请求", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun open(context: Context, page: String): PendingIntent = PendingIntent.getActivity(
        context, page.hashCode(),
        Intent(context, MainActivity::class.java).putExtra("page", page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun action(context: Context, label: String, what: String): Notification.Action {
        val pi = PendingIntent.getBroadcast(
            context, what.hashCode(), Intent(context, ActionReceiver::class.java).setAction(what),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Action.Builder(null as Icon?, label, pi).build()
    }

    private fun builder(context: Context, channel: String, title: String, text: String, page: String) =
        Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open(context, page))
            .setAutoCancel(true)

    private fun post(context: Context, id: Int, notification: Notification) {
        runCatching { context.getSystemService(NotificationManager::class.java).notify(id, notification) }
    }

    fun info(context: Context, title: String, text: String, page: String = "home") =
        post(context, ids.incrementAndGet(), builder(context, GUARD, title, text, page).build())

    fun message(context: Context, text: String) =
        post(context, ids.incrementAndGet(), builder(context, HER, "AI", text, "home").build())

    fun authorizeRequest(context: Context) = post(
        context, AUTHORIZE_ID,
        builder(context, SESSION, "允许 AI 操作手机？", "看当前屏幕、在后台屏里办事；发消息、付款前再问你", "ai")
            .addAction(action(context, "同意", "auth_yes"))
            .addAction(action(context, "不要", "auth_no"))
            .build(),
    )

    fun confirm(context: Context, word: String, app: String) = post(
        context, CONFIRM_ID,
        builder(context, SESSION, "AI 想在${app}点「$word」", "点允许它才能点", "ai")
            .addAction(action(context, "允许", "confirm_yes"))
            .addAction(action(context, "不允许", "confirm_no"))
            .build(),
    )

    fun cancelAuthorize(context: Context) =
        context.getSystemService(NotificationManager::class.java).cancel(AUTHORIZE_ID)

    fun cancelConfirm(context: Context) =
        context.getSystemService(NotificationManager::class.java).cancel(CONFIRM_ID)
}
