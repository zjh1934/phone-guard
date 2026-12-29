package com.zjh1934.phoneguard

import android.accessibilityservice.AccessibilityService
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
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.Apps
import com.zjh1934.phoneguard.guard.E2E
import com.zjh1934.phoneguard.guard.Guard
import com.zjh1934.phoneguard.guard.Overlay
import com.zjh1934.phoneguard.guard.Session
import com.zjh1934.phoneguard.guard.SessionUi
import com.zjh1934.phoneguard.guard.Spot
import com.zjh1934.phoneguard.remote.Link

/**
 * 守护本体。类名沿用旧版，覆盖安装后系统里开着的无障碍开关还认得它。
 *
 * 只做三件事：看前台换了什么应用、规则命中时盖上拦截页、承接遥控会话里的操作。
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
    lateinit var sessionUi: SessionUi
        private set
    private var link: Link? = null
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
                    Session.end(context, "熄屏")
                    overlay.dismiss()
                    foreground = ""
                    foregroundPkg = ""
                }
                @Suppress("DEPRECATION")
                Intent.ACTION_CLOSE_SYSTEM_DIALOGS -> {
                    val reason = intent.getStringExtra("reason")
                    // 拦截时我们自己按的「回桌面」也会发这个广播，所以刚弹出的两秒内不理
                    val late = SystemClock.elapsedRealtime() - overlay.shownAt > 2_000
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
        sessionUi = SessionUi(this)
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
        EventLog.add("sys", "守护开启")
        Store.changed()
        E2E.log("guard:connected")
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

    private fun onForeground(id: String) {
        if (overlay.showing) {
            if (foregroundPkg == packageName) {
                overlay.dismiss()
                return
            }
            if (foregroundPkg in homes) {
                // 拦截时的「回桌面」也会到这里；过了一会儿再到桌面，说明是他自己划走的
                if (SystemClock.elapsedRealtime() - overlay.shownAt > 2_000) overlay.dismiss()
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
                val top = rootInActiveWindow?.packageName?.toString()
                if (id.isNotEmpty() && (top == null || top == foregroundPkg)) check(id)
                Spot.maybe(this@GuardAccessibilityService, id)
                Session.checkIdle(this@GuardAccessibilityService)
            }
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
        Session.end(this, "守护关闭")
        instance = null
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(screenReceiver) }
        link?.quit()
        link = null
        overlay.dismiss()
        sessionUi.clear()
        EventLog.add("sys", "守护被关闭")
        Store.changed()
    }
}
