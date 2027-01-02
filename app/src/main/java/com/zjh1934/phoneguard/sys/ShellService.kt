package com.zjh1934.phoneguard.sys

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.view.Surface
import kotlin.system.exitProcess

/**
 * 跑在 Shizuku 进程里：执行命令，以及建 AI 用的后台虚拟屏。
 * 画面不经这里：ImageReader 在 App 进程，建屏时把它的 Surface 传进来。
 */
class ShellService : IShell.Stub {
    constructor() : super()

    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : super()

    private var display: VirtualDisplay? = null

    override fun version(): Int = PROTOCOL

    override fun exec(command: String): String = runCatching {
        val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        "${process.waitFor()}\n${output.takeLast(8000)}"
    }.getOrElse { "-1\n${it.message}" }

    override fun vCreate(width: Int, height: Int, dpi: Int, surface: Surface): String {
        vDestroy()
        var last = "没有可用的参数组合"
        return try {
            val ctor = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
            ctor.isAccessible = true
            val manager = ctor.newInstance(ShellContext(systemContext()))
            for (flags in flagSets()) {
                val created = runCatching {
                    manager.createVirtualDisplay("anshou", width, height, dpi, surface, flags)
                }.onFailure { last = "${it.javaClass.simpleName}: ${it.message}" }.getOrNull() ?: continue
                display = created
                val id = created.display.displayId
                return "ok:$id:$flags:ime=${hideKeyboard(id)}"
            }
            "err:$last"
        } catch (e: Throwable) {
            val cause = e.cause ?: e
            "err:${cause.javaClass.simpleName}: ${cause.message}"
        }
    }

    /** 画面在 App 进程的 ImageReader 里，这里不再出帧 */
    override fun vFrame(width: Int, quality: Int): ByteArray = ByteArray(0)

    override fun vDestroy() {
        display?.release()
        display = null
    }

    override fun destroy() {
        vDestroy()
        exitProcess(0)
    }

    /** 从全到简依次尝试；标志位含义见 scrcpy 的 NewDisplayCapture */
    private fun flagSets(): List<Int> {
        val basic = 1 or 8 or (1 shl 6) or (1 shl 7) or (1 shl 8) // 公开、只显示自己的内容、可触摸、随内容旋转、销毁时一起结束
        val presentation = basic or 2
        val trusted = presentation or (1 shl 10) or (1 shl 11) or (1 shl 12) or (1 shl 13) // 受信、独立显示组、免解锁
        val focused = trusted or (1 shl 14) or (1 shl 15) // 自己的焦点，不抢主屏输入
        val list = ArrayList<Int>()
        if (Build.VERSION.SDK_INT >= 34) list.add(focused)
        if (Build.VERSION.SDK_INT >= 33) list.add(trusted)
        list.add(presentation)
        list.add(basic)
        list.add(1 or 8)
        return list
    }

    private fun systemContext(): Context {
        val type = Class.forName("android.app.ActivityThread")
        val current = type.getMethod("currentActivityThread").invoke(null) ?: run {
            if (Looper.getMainLooper() == null) @Suppress("DEPRECATION") Looper.prepareMainLooper()
            type.getMethod("systemMain").invoke(null)
        }
        return type.getMethod("getSystemContext").invoke(current) as Context
    }

    /** 后台屏里聚焦输入框时不弹键盘（否则可能弹到他正在用的主屏上） */
    private fun hideKeyboard(displayId: Int): Boolean = runCatching {
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java).invoke(null, "window") as IBinder
        val wm = Class.forName("android.view.IWindowManager\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder)
        Class.forName("android.view.IWindowManager")
            .getMethod("setDisplayImePolicy", Int::class.java, Int::class.java)
            .invoke(wm, displayId, 2) // 2 = 隐藏
    }.isSuccess
}

/** shell 协议版本：2 起 vCreate 带 Surface、画面在 App 侧。App 握手对不上就提示重启 Shizuku */
const val PROTOCOL = 2
