package com.zjh1934.phoneguard.sys

import android.content.ClipData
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

    /**
     * 以 shell 身份经 IClipboard 写剪贴板（scrcpy 同款路子）：
     * App 在后台 setPrimaryClip 会被系统拦，shell 身份不受限。
     * 方法签名随系统版本变化，按参数个数反射试。
     */
    override fun setClipboard(text: String): String = runCatching {
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java).invoke(null, "clipboard") as IBinder
        val cb = Class.forName("android.content.IClipboard\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder)
        val clip = ClipData.newPlainText("anshou", text)
        val pkg = "com.android.shell"
        val user = android.os.Process.myUid() / 100000
        val set = cb.javaClass.methods.first { it.name == "setPrimaryClip" }
        val types = set.parameterTypes
        val args = arrayOfNulls<Any>(types.size)
        for (i in types.indices) {
            args[i] = when {
                types[i] == ClipData::class.java -> clip
                types[i] == String::class.java -> pkg
                types[i] == Int::class.javaPrimitiveType -> user
                types[i].name == "android.content.AttributionSource" ->
                    runCatching {
                        val b = Class.forName("android.content.AttributionSource\$Builder")
                            .getConstructor(Int::class.javaPrimitiveType)
                            .newInstance(android.os.Process.myUid())
                        b.javaClass.getMethod("setPackageName", String::class.java).invoke(b, pkg)
                        b.javaClass.getMethod("build").invoke(b)
                    }.getOrNull()
                else -> null
            }
        }
        set.invoke(cb, *args)
        val get = cb.javaClass.methods.firstOrNull { it.name == "getPrimaryClip" }
        val back = get?.let {
            val gtypes = it.parameterTypes
            val gargs = arrayOfNulls<Any>(gtypes.size)
            for (i in gtypes.indices) {
                gargs[i] = when {
                    gtypes[i] == String::class.java -> pkg
                    gtypes[i] == Int::class.javaPrimitiveType -> user
                    gtypes[i].name == "android.content.AttributionSource" ->
                        runCatching {
                            val b = Class.forName("android.content.AttributionSource\$Builder")
                                .getConstructor(Int::class.javaPrimitiveType)
                                .newInstance(android.os.Process.myUid())
                            b.javaClass.getMethod("setPackageName", String::class.java).invoke(b, pkg)
                            b.javaClass.getMethod("build").invoke(b)
                        }.getOrNull()
                    else -> null
                }
            }
            val got = it.invoke(cb, *gargs) as? ClipData
            got?.takeIf { c -> c.itemCount > 0 }?.getItemAt(0)?.text?.toString()
        }
        if (back == text) "ok" else "err:readback"
    }.getOrElse { "err:${it.cause?.javaClass?.simpleName ?: it.javaClass.simpleName}" }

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
