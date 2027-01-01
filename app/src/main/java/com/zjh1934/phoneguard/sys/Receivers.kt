package com.zjh1934.phoneguard.sys

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.zjh1934.phoneguard.App
import com.zjh1934.phoneguard.BuildConfig
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.remote.Confirms
import kotlin.concurrent.thread

/** 开机和自身更新后：恢复守护、重新排后台检查 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        App.prepare(context)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            EventLog.add("sys", "已更新到 ${BuildConfig.VERSION_NAME}")
            Notify.info(context, "安守已更新", "现在是 ${BuildConfig.VERSION_NAME}")
        }
        CheckJob.schedule(context)
        val pending = goAsync()
        thread(name = "anshou-boot") {
            try {
                Setup.heal(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}

/** 通知栏上的按钮 */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        App.prepare(context)
        val prompts = GuardAccessibilityService.instance?.prompts
        when (intent.action) {
            "auth_yes", "auth_no" -> {
                val yes = intent.action == "auth_yes"
                if (prompts != null) {
                    prompts.decide(yes)
                } else if (yes) {
                    Store.authorized = true
                }
                Notify.cancelAuthorize(context)
            }
            "confirm_yes" -> Confirms.answer(context, true)
            "confirm_no" -> Confirms.answer(context, false)
        }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        App.prepare(context)
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                confirm?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> EventLog.add(
                "sys", "更新没装上（$status）：${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}",
            )
        }
    }
}
