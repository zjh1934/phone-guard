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
        InstalledAppCatalog.refresh(this)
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
