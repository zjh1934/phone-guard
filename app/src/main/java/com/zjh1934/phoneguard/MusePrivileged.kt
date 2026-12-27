package com.zjh1934.phoneguard

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * R23 · Shizuku UserService 绑定层（借鉴 RekanBridge `ShizukuBridge.kt`，MIT）。
 *
 * 端上已有 Shizuku-API 13.1.5 + ShizukuProvider；这里只做「绑定一次、进程内复用」，
 * 不自己起进程、不绕过授权。命令要走到这儿，先过 MuseExecutor 的三道闸门：
 * ① 用户在会话页打开「允许特权命令」开关；② MuseShellGuard 拒绝清单；③ 手机确认弹窗。
 */
object MusePrivileged {

    const val MANAGER_PACKAGE = "moe.shizuku.privileged.api"

    enum class State { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, READY }

    @Volatile private var service: IMusePrivileged? = null
    private var connection: ServiceConnection? = null

    fun state(ctx: Context): State {
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!running) return if (managerInstalled(ctx)) State.NOT_RUNNING else State.NOT_INSTALLED
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return if (granted) State.READY else State.NO_PERMISSION
    }

    private fun managerInstalled(ctx: Context): Boolean = runCatching {
        ctx.packageManager.getPackageInfo(MANAGER_PACKAGE, 0)
        true
    }.getOrDefault(false)

    fun uid(): Int = runCatching { Shizuku.getUid() }.getOrDefault(-1)

    fun uidLabel(): String = when (uid()) {
        0 -> "root (UID 0)"
        2000 -> "shell (UID 2000)"
        else -> "UID ${uid()}"
    }

    /** 返回可调用的服务；未就绪返回 null，由调用方转成明确错误码 */
    @Synchronized
    fun get(ctx: Context): IMusePrivileged? {
        service?.let { svc ->
            if (runCatching { svc.probe(); true }.getOrDefault(false)) return svc
            service = null
        }
        if (state(ctx) != State.READY) return null
        val args = Shizuku.UserServiceArgs(
            ComponentName(ctx.packageName, MusePrivilegedService::class.java.name),
        ).daemon(false).tag("anshou-muse-priv").processNameSuffix("privileged").version(1)
        val latch = CountDownLatch(1)
        var binder: IBinder? = null
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, svc: IBinder?) {
                binder = svc; latch.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                synchronized(this@MusePrivileged) { service = null }
            }
        }
        connection = conn
        if (runCatching { Shizuku.bindUserService(args, conn) }.isFailure) return null
        if (!latch.await(20, TimeUnit.SECONDS)) return null
        val b = binder ?: return null
        val svc = IMusePrivileged.Stub.asInterface(b)
        service = svc
        return svc
    }
}
