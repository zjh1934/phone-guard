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
        CheckJob.schedule(this)
    }

    companion object {
        fun prepare(context: Context) {
            Store.init(context)
            EventLog.init(context)
            Notify.channels(context)
        }
    }
}
