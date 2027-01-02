package com.zjh1934.phoneguard

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.Apps
import com.zjh1934.phoneguard.guard.E2E
import com.zjh1934.phoneguard.guard.Guard
import com.zjh1934.phoneguard.guard.Overlay
import com.zjh1934.phoneguard.guard.Presence
import com.zjh1934.phoneguard.guard.Prompts
import com.zjh1934.phoneguard.remote.Link
import com.zjh1934.phoneguard.remote.VirtualScreen

/**
 * 守护本体。类名沿用旧版，覆盖安装后系统里开着的无障碍开关还认得它。
 *
 * 只做三件事：看主屏换了什么应用、规则命中时盖上拦截页、承接 AI 的看屏和后台屏操作。
 */
class GuardAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: GuardAccessibilityService? = null
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    lateinit var overlay: Overlay
        private set
    lateinit var prompts: Prompts
        private set
    lateinit var presence: Presence
        private set
    private var using = "" // 正在用的受管应用，记用了多久
    private var usingSince = 0L
    private var link: Link? = null
    private var selfHomeAt = 0L // 最近一次我们自己按「回桌面」的时刻
    private var keyboards: Set<String> = emptySet()
    private var homes: Set<String> = emptySet()
    private var ticks = 0

    @Volatile
    var foreground: String = ""
        private set

    @Volatile
    var foregroundPkg: String = ""
        private set

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    overlay.dismiss()
                    track("")
                    foreground = ""
                    foregroundPkg = ""
                }
                @Suppress("DEPRECATION")
                Intent.ACTION_CLOSE_SYSTEM_DIALOGS -> {
                    val reason = intent.getStringExtra("reason")
                    // 拦截时我们自己按的「回桌面」也会发这个广播，宽限期内不理（慢机器上广播能迟到好几秒）
                    val late = SystemClock.elapsedRealtime() - selfHomeAt > 10_000
                    if (late && (reason == "homekey" || reason == "recentapps")) overlay.dismiss()
                }
                else -> link?.wake()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        App.prepare(this)
        instance = this
        overlay = Overlay(this)
        prompts = Prompts(this)
        presence = Presence(this)
        keyboards = Apps.keyboards(this)
        homes = Apps.homes(this)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            @Suppress("DEPRECATION")
            addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
        }
        link = Link(this).also { it.start() }
        handler.post(ticker)
        Store.everOn = true
        logLastExit()
        EventLog.add("sys", "守护开启")
        Store.changed()
        E2E.log("guard:connected")
    }

    /** 论坛请教学到的定位法：读系统记录的上次进程退出原因，分清被杀还是自崩 */
    private fun logLastExit() {
        runCatching {
            val am = getSystemService(ActivityManager::class.java) ?: return
            val info = am.getHistoricalProcessExitReasons(packageName, 0, 1).firstOrNull() ?: return
            if (info.timestamp <= Store.lastExitAt) return
            Store.lastExitAt = info.timestamp
            val reason = when (info.reason) {
                1 -> "自退" ; 2 -> "信号杀" ; 3 -> "低内存" ; 4 -> "崩溃" ; 5 -> "原生崩溃"
                6 -> "ANR" ; 7 -> "初始化失败" ; 8 -> "权限变更" ; 9 -> "过度耗资源"
                10 -> "用户请求" ; 11 -> "依赖方死" ; 12 -> "其他" ; 13 -> "冻结" ; 14 -> "包状态变更"
                15 -> "包更新" ; 16 -> "包更新"
                else -> "原因${info.reason}"
            }
            EventLog.add("sys", "上次进程退出：$reason（${info.description ?: ""}）")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        // 只管主屏：以后在虚拟屏上代办的操作，不算他在用
        if (Build.VERSION.SDK_INT >= 33 && runCatching { event.displayId }.getOrDefault(0) > Display.DEFAULT_DISPLAY) return
        val pkg = event.packageName?.toString()?.takeIf { it.isNotEmpty() } ?: return
        if (pkg == "com.android.systemui" || pkg in keyboards) return
        val cls = event.className?.toString()
        val isPage = cls != null && runCatching {
            packageManager.getActivityInfo(ComponentName(pkg, cls), 0)
        }.isSuccess
        if (!isPage) {
            // 弹窗、浮层之类：自己的拦截层忽略；别人的只有确实在最前面才认
            if (pkg == packageName || pkg == foregroundPkg) return
            if (rootInActiveWindow?.packageName?.toString() != pkg) return
        }
        foregroundPkg = pkg
        foreground = Apps.idFor(pkg, cls.takeIf { isPage })
        onForeground(foreground)
    }

    /** 记受管应用每次用了多久（给日志看他实际怎么用手机） */
    private fun track(id: String) {
        if (id == using) return
        val now = SystemClock.elapsedRealtime()
        val seconds = (now - usingSince) / 1000
        if (using.isNotEmpty() && seconds >= 20) {
            EventLog.add("use", "用了${Apps.label(this, using)} ${if (seconds >= 60) "${seconds / 60} 分钟" else "$seconds 秒"}")
        }
        using = if (id in Store.managed) id else ""
        usingSince = now
    }

    private fun onForeground(id: String) {
        track(id)
        if (overlay.showing) {
            if (foregroundPkg == packageName) {
                overlay.dismiss()
                return
            }
            if (foregroundPkg in homes) {
                // 拦截时的「回桌面」也会到这里，慢机器上能迟到好几秒；宽限期外再到桌面才是他自己划走的
                if (SystemClock.elapsedRealtime() - selfHomeAt > 10_000) overlay.dismiss()
                return
            }
            if (id != overlay.blockedId && !Guard.decide(this, id).blocked) {
                overlay.dismiss()
                return
            }
        }
        check(id)
    }

    /** 规则命中就回桌面并盖上拦截页 */
    fun check(id: String) {
        if (id.isEmpty() || id == packageName) return
        if (overlay.showing && overlay.blockedId == id) return
        val d = Guard.decide(this, id)
        if (!d.blocked) return
        selfHomeAt = SystemClock.elapsedRealtime()
        performGlobalAction(if (id == Apps.FINDER) GLOBAL_ACTION_BACK else GLOBAL_ACTION_HOME)
        overlay.show(id, d)
        Store.countBlock()
        EventLog.add("block", "拦下${Apps.label(this, id)}（${Guard.describe(d)}）")
    }

    /** 配对或改了中继地址后，让连接线程马上干活 */
    fun wakeLink() {
        link?.wake()
    }

    /** 把应用拉起来（放行后或遥控打开） */
    fun openApp(id: String): Boolean {
        val intent = packageManager.getLaunchIntentForPackage(id.substringBefore('#')) ?: return false
        return runCatching {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (++ticks % 12 == 0) {
                keyboards = Apps.keyboards(this@GuardAccessibilityService)
                homes = Apps.homes(this@GuardAccessibilityService)
            }
            if (getSystemService(PowerManager::class.java).isInteractive) {
                val id = foreground
                // 规则可能在用着用着的时候生效（到点、时长用完），所以要定时复查
                // 只看主屏的窗口：后台屏上的东西不算他在用
                val top = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                    .maxByOrNull { it.layer }?.root?.packageName?.toString()
                if (id.isNotEmpty() && foregroundPkg !in homes && (top == null || top == foregroundPkg)) check(id)
            }
            presence.tick()
            VirtualScreen.checkIdle(this@GuardAccessibilityService)
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        if (instance !== this) return
        VirtualScreen.closeAsync(this)
        instance = null
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(screenReceiver) }
        link?.quit()
        link = null
        overlay.dismiss()
        prompts.clear()
        presence.hide()
        EventLog.add("sys", "守护被关闭")
        Store.changed()
    }
}
