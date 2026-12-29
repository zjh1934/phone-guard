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
import com.zjh1934.phoneguard.data.Store
import java.util.concurrent.atomic.AtomicInteger

object Notify {
    private const val GUARD = "guard"
    private const val HER = "her"
    private const val SESSION = "session"
    private const val SESSION_ID = 7
    private val ids = AtomicInteger(100)

    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(GUARD, "守护状态", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(HER, "她的消息", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(SESSION, "遥控会话", NotificationManager.IMPORTANCE_HIGH))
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

    fun info(context: Context, title: String, text: String) =
        post(context, ids.incrementAndGet(), builder(context, GUARD, title, text, "home").build())

    fun message(context: Context, name: String, text: String) =
        post(context, ids.incrementAndGet(), builder(context, HER, name, text, "home").build())

    fun sessionRequest(context: Context) {
        val name = Store.herName
        post(
            context, SESSION_ID,
            builder(context, SESSION, "${name}想操作你的手机", "同意后她能看屏幕、点和输入", "her")
                .addAction(action(context, "同意", "accept"))
                .addAction(action(context, "不要", "reject"))
                .build(),
        )
    }

    fun sessionActive(context: Context) {
        post(
            context, SESSION_ID,
            builder(context, SESSION, "${Store.herName}在操作手机", "熄屏、锁屏或点停止就结束", "her")
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .addAction(action(context, "停止", "stop"))
                .build(),
        )
    }

    fun cancelSession(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(SESSION_ID)
    }
}
