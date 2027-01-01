package com.zjh1934.phoneguard

import android.app.Application
import android.content.Context
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.sys.CheckJob
import com.zjh1934.phoneguard.sys.Notify

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        prepare(this)
        // 崩溃也记进日志，AI 和他都能看到
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { EventLog.add("err", "崩溃：${error.stackTraceToString().take(500)}") }
            previous?.uncaughtException(thread, error)
        }
        CheckJob.schedule(this)
    }

    companion object {
        fun prepare(context: Context) {
            Store.init(context)
            EventLog.init(context)
            Store.migrate()
            Notify.channels(context)
        }
    }
}
