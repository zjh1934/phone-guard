package com.zjh1934.phoneguard.sys

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.PowerManager
import com.zjh1934.phoneguard.App
import com.zjh1934.phoneguard.data.Store
import kotlin.concurrent.thread

/** 每 15 分钟：守护还在不在、要不要更新（熄屏时才自动装） */
class CheckJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        App.prepare(this)
        thread(name = "anshou-job") {
            try {
                Setup.heal(this)
                val off = Store.everOn && !Setup.a11yEnabled(this)
                if (off && !Store.warnedOff) Notify.info(this, "守护没开", "安守现在拦不了，点开看看")
                Store.warnedOff = off
                val idle = !getSystemService(PowerManager::class.java).isInteractive
                if (idle && Store.autoUpdate && System.currentTimeMillis() - Store.updateCheckedAt > 20 * 3_600_000L) {
                    Updater.checkAndInstall(this)
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(1) != null) return
            scheduler.schedule(
                JobInfo.Builder(1, ComponentName(context, CheckJob::class.java))
                    .setPeriodic(15 * 60_000L)
                    .setPersisted(true)
                    .build(),
            )
        }
    }
}
