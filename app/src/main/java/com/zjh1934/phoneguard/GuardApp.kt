package com.zjh1934.phoneguard

import android.app.Application
import java.io.PrintWriter
import java.io.StringWriter

/** 应用入口：崩溃日志接管、守护日志启动记录、日志窗口清理。 */
class GuardApp : Application() {

    override fun onCreate() {
        super.onCreate()
        installCrashHandler()
        LocalLog.trim(this)
        LocalLog.write(this, LocalLog.Layer.GUARD, "应用启动")
        // 改名查漏：记录 PackageManager 实际解析出的应用显示名，可从日志导出核对
        val label = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
        }.getOrDefault(getString(R.string.app_name))
        LocalLog.write(this, LocalLog.Layer.GUARD, "应用显示名：$label")
        // 启动性能铁律（v0.2.1 白屏修复）：Application.onCreate 在主线程执行，界面首帧
        // 依赖它返回。全量应用扫描（数百应用逐个 loadLabel / getApplicationInfo）必须
        // 放后台线程，绝不在 onCreate 同步跑——真机应用多时扫描耗时数秒，首帧出不来
        // 就是纯白屏（模拟器应用少所以测不出）。目录回传等其余启动项保持同步（均为轻量操作）。
        Thread {
            runCatching { InstalledAppCatalog.refresh(this) }
                .onFailure {
                    LocalLog.write(
                        this, LocalLog.Layer.GUARD,
                        "后台应用清单刷新异常已拦截：${it.javaClass.simpleName}",
                    )
                }
        }.start()
        ReportScheduler.schedule(this)
        ServiceLiveness.onAppStart(this)
    }

    /** 未捕获异常写入崩溃层日志，再交回系统默认处理器 */
    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                LocalLog.write(
                    this,
                    LocalLog.Layer.CRASH,
                    "未捕获异常 thread=${thread.name} ${throwable.javaClass.simpleName}: ${throwable.message}",
                )
                val stack = StringWriter()
                throwable.printStackTrace(PrintWriter(stack))
                stack.toString().lines().take(30).forEach {
                    LocalLog.write(this, LocalLog.Layer.CRASH, it)
                }
            }
            previous?.uncaughtException(thread, throwable)
        }
    }
}
