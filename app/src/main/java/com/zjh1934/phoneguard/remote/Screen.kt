package com.zjh1934.phoneguard.remote

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.view.Display
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 看机主当前屏幕：只看，不动手。不能在主线程调用。 */
object Screen {
    class Shot(val bytes: ByteArray, val width: Int, val height: Int)

    private val executor by lazy { Executors.newSingleThreadExecutor() }

    fun screenshot(service: AccessibilityService, width: Int, quality: Int): Shot? =
        capture(service, width, quality) ?: run {
            Thread.sleep(1100) // 系统限制截图频率，隔一秒再试一次
            capture(service, width, quality)
        }

    private fun capture(service: AccessibilityService, width: Int, quality: Int): Shot? {
        val latch = CountDownLatch(1)
        var shot: Shot? = null
        service.takeScreenshot(
            Display.DEFAULT_DISPLAY, executor,
            object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                    shot = runCatching {
                        val buffer = screenshot.hardwareBuffer
                        val hardware = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)!!
                        val full = hardware.copy(Bitmap.Config.ARGB_8888, false)
                        hardware.recycle()
                        buffer.close()
                        val height = full.height * width / full.width
                        val out = ByteArrayOutputStream()
                        Bitmap.createScaledBitmap(full, width, height, true).compress(Bitmap.CompressFormat.JPEG, quality, out)
                        Shot(out.toByteArray(), width, height)
                    }.getOrNull()
                    latch.countDown()
                }

                override fun onFailure(errorCode: Int) = latch.countDown()
            },
        )
        latch.await(6, TimeUnit.SECONDS)
        return shot
    }
}
