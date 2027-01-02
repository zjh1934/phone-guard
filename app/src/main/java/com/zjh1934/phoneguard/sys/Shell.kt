package com.zjh1934.phoneguard.sys

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.os.Process
import android.os.SystemClock
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.view.Surface
import com.zjh1934.phoneguard.BuildConfig
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Shizuku 提权通道。run() 会阻塞，只能在后台线程调用。 */
object Shell {
    const val REQUEST_CODE = 4021

    @Volatile private var service: IShell? = null
    @Volatile private var ready: CountDownLatch? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = if (binder != null && binder.pingBinder()) IShell.Stub.asInterface(binder) else null
            ready?.countDown()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
        }
    }

    @Volatile private var listening = false

    /** Shizuku 服务比安守晚启动时，binder 到了要能接上，不用强停安守 */
    fun ensureBinderListener() {
        if (listening) return
        listening = true
        runCatching {
            Shizuku.addBinderReceivedListenerSticky { service = null }
            Shizuku.addBinderDeadListener { service = null }
        }
    }

    @Volatile private var lastPoke = 0L

    /** Shizuku 服务晚于安守启动时，主动向它要 binder，不用强停安守重开。节流 10 秒一次。 */
    fun poke(context: Context) {
        if (running()) return
        val now = System.currentTimeMillis()
        if (now - lastPoke < 10_000L) return
        lastPoke = now
        runCatching { ShizukuProvider.requestBinderForNonProviderProcess(context.applicationContext) }
    }

    /**
     * Shizuku 晚于安守启动时 binder 不会自己送上门（虚拟机实测：监听和主动索要都不行）。
     * 重启安守进程，ShizukuProvider 重新创建时就能接上。闹钟拉起主界面后自杀。
     */
    fun restartApp(context: Context) {
        val intent = Intent(context, Class.forName("com.zjh1934.phoneguard.MainActivity"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val pending = PendingIntent.getActivity(
            context, 4022, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        context.getSystemService(AlarmManager::class.java)
            ?.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 800, pending)
        Process.killProcess(Process.myPid())
    }

    fun running(): Boolean {
        ensureBinderListener()
        return runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    }

    fun granted(): Boolean = running() && runCatching {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun requestPermission() {
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
    }

    @Synchronized
    private fun connect(context: Context): IShell? {
        service?.takeIf { it.asBinder().pingBinder() }?.let { return it }
        if (!granted()) return null
        val latch = CountDownLatch(1)
        ready = latch
        val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, ShellService::class.java.name))
            .daemon(false)
            .processNameSuffix("shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
        val bound = runCatching { Shizuku.bindUserService(args, connection) }.isSuccess
        if (!bound) return null
        latch.await(8, TimeUnit.SECONDS)
        return service
    }

    /** 以 shell 身份执行，返回 (退出码, 输出)；Shizuku 不可用返回 null */
    fun run(context: Context, command: String): Pair<Int, String>? {
        val shell = connect(context) ?: return null
        val raw = runCatching { shell.exec(command) }.getOrNull() ?: return null
        return (raw.substringBefore('\n').toIntOrNull() ?: -1) to raw.substringAfter('\n', "")
    }

    /**
     * 建后台屏，画面进 App 传过去的 surface。
     * 先握手协议版本：旧 shell 进程（更新前残留的）没有 version()，对不上就明确报
     * err:old_shell，让上层提示机主重启 Shizuku 服务，不静默失败。
     */
    fun createDisplay(context: Context, width: Int, height: Int, dpi: Int, surface: Surface): String? {
        val shell = connect(context) ?: return null
        val protocol = runCatching { shell.version() }.getOrNull()
        if (protocol == null || protocol < PROTOCOL) return "err:old_shell"
        return runCatching { shell.vCreate(width, height, dpi, surface) }
            .getOrElse { "err:old_shell" }
    }

    /** 以 shell 身份写剪贴板，返回 ok / err:原因 / null（Shizuku 不可用） */
    fun setClipboard(context: Context, text: String): String? {
        val shell = connect(context) ?: return null
        return runCatching { shell.setClipboard(text) }.getOrElse { "err:old_shell" }
    }

    fun destroyDisplay(context: Context) {
        connect(context)?.let { runCatching { it.vDestroy() } }
    }
}
