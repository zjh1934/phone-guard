package com.zjh1934.phoneguard.sys

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.system.exitProcess

/** 跑在 Shizuku 进程里：执行命令，以及持有 AI 用的后台虚拟屏。 */
class ShellService : IShell.Stub {
    constructor() : super()

    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : super()

    private val lock = Any()
    private var thread: HandlerThread? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var held: Image? = null

    override fun exec(command: String): String = runCatching {
        val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        "${process.waitFor()}\n${output.takeLast(8000)}"
    }.getOrElse { "-1\n${it.message}" }

    override fun vCreate(width: Int, height: Int, dpi: Int): String {
        vDestroy()
        var last = "没有可用的参数组合"
        return try {
            val ctor = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
            ctor.isAccessible = true
            val manager = ctor.newInstance(ShellContext(systemContext()))
            val looper = HandlerThread("anshou-vd").apply { start() }
            val images = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
            images.setOnImageAvailableListener({ keep(it) }, Handler(looper.looper))
            for (flags in flagSets()) {
                val created = runCatching {
                    manager.createVirtualDisplay("anshou", width, height, dpi, images.surface, flags)
                }.onFailure { last = "${it.javaClass.simpleName}: ${it.message}" }.getOrNull() ?: continue
                thread = looper
                reader = images
                display = created
                val id = created.display.displayId
                return "ok:$id:$flags:ime=${hideKeyboard(id)}"
            }
            images.close()
            looper.quitSafely()
            "err:$last"
        } catch (e: Throwable) {
            val cause = e.cause ?: e
            "err:${cause.javaClass.simpleName}: ${cause.message}"
        }
    }

    /** 只留最新一帧，要截图时才转 JPEG */
    private fun keep(source: ImageReader) = synchronized(lock) {
        val next = runCatching { source.acquireLatestImage() }.getOrNull()
        if (next != null) {
            held?.close()
            held = next
        }
    }

    override fun vFrame(width: Int, quality: Int): ByteArray = synchronized(lock) {
        val image = held ?: return ByteArray(0)
        runCatching {
            val plane = image.planes[0]
            val buffer = plane.buffer.apply { rewind() }
            val padded = plane.rowStride / plane.pixelStride
            val need = padded * image.height * 4
            val pixels = if (buffer.remaining() >= need) buffer else ByteBuffer.allocateDirect(need).apply {
                put(buffer)
                rewind()
            }
            val full = Bitmap.createBitmap(padded, image.height, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(pixels)
            val cut = Bitmap.createBitmap(full, 0, 0, image.width, image.height)
            val out = ByteArrayOutputStream()
            Bitmap.createScaledBitmap(cut, width, cut.height * width / cut.width, true)
                .compress(Bitmap.CompressFormat.JPEG, quality, out)
            out.toByteArray()
        }.getOrDefault(ByteArray(0))
    }

    override fun vDestroy() {
        synchronized(lock) {
            held?.close()
            held = null
        }
        display?.release()
        display = null
        reader?.close()
        reader = null
        thread?.quitSafely()
        thread = null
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
