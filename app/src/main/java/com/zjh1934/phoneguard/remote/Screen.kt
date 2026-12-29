package com.zjh1934.phoneguard.remote

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 看屏幕和动手：全部走无障碍官方接口（写法参考 RekanBridge，MIT）。不能在主线程调用。 */
object Screen {
    class Shot(val bytes: ByteArray, val width: Int, val height: Int, val screenWidth: Int)

    private val executor by lazy { Executors.newSingleThreadExecutor() }

    fun screenshot(service: AccessibilityService, maxWidth: Int, quality: Int): Shot? =
        capture(service, maxWidth, quality) ?: run {
            Thread.sleep(1100) // 系统限制截图频率，隔一秒再试一次
            capture(service, maxWidth, quality)
        }

    private fun capture(service: AccessibilityService, maxWidth: Int, quality: Int): Shot? {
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
                        val width = minOf(maxWidth, full.width)
                        val height = full.height * width / full.width
                        val scaled = if (width == full.width) full else Bitmap.createScaledBitmap(full, width, height, true)
                        val out = ByteArrayOutputStream()
                        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                        Shot(out.toByteArray(), width, height, full.width)
                    }.getOrNull()
                    latch.countDown()
                }

                override fun onFailure(errorCode: Int) = latch.countDown()
            },
        )
        latch.await(6, TimeUnit.SECONDS)
        return shot
    }

    private fun nodes(service: AccessibilityService): Sequence<AccessibilityNodeInfo> = sequence {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        service.rootInActiveWindow?.let { queue.add(it) }
        var count = 0
        while (queue.isNotEmpty() && count++ < 1500) {
            val node = queue.removeFirst()
            yield(node)
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
    }

    /** 屏幕上能看到、能点、有字的东西；坐标是真实像素的中心点 */
    fun tree(service: AccessibilityService, max: Int = 150): JSONArray {
        val out = JSONArray()
        val rect = Rect()
        for (node in nodes(service)) {
            if (out.length() >= max) break
            val text = node.text?.toString().orEmpty()
            val desc = node.contentDescription?.toString().orEmpty()
            val useful = text.isNotEmpty() || desc.isNotEmpty() || node.isClickable || node.isEditable || node.isScrollable
            if (!node.isVisibleToUser || !useful) continue
            node.getBoundsInScreen(rect)
            val item = JSONObject().put("x", rect.centerX()).put("y", rect.centerY())
            if (text.isNotEmpty()) item.put("t", if (node.isPassword) "••••" else text.take(80))
            if (desc.isNotEmpty()) item.put("d", desc.take(80))
            if (node.isClickable) item.put("tap", true)
            if (node.isEditable) item.put("edit", true)
            if (node.isScrollable) item.put("scroll", true)
            out.put(item)
        }
        return out
    }

    fun find(service: AccessibilityService, query: String): AccessibilityNodeInfo? {
        var partial: AccessibilityNodeInfo? = null
        for (node in nodes(service)) {
            if (!node.isVisibleToUser) continue
            val text = node.text?.toString()
            val desc = node.contentDescription?.toString()
            if (text == query || desc == query) return node
            if (partial == null && (text?.contains(query, true) == true || desc?.contains(query, true) == true)) {
                partial = node
            }
        }
        return partial
    }

    /** 点节点：自己点不了就往上找能点的父节点，再不行按坐标点 */
    fun click(service: AccessibilityService, node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable) return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            current = current.parent
        }
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return tap(service, rect.centerX(), rect.centerY())
    }

    fun tap(service: AccessibilityService, x: Int, y: Int, duration: Long = 60): Boolean =
        gesture(service, Path().apply { moveTo(x.toFloat(), y.toFloat()) }, duration)

    fun swipe(service: AccessibilityService, x1: Int, y1: Int, x2: Int, y2: Int, duration: Long): Boolean =
        gesture(
            service,
            Path().apply { moveTo(x1.toFloat(), y1.toFloat()); lineTo(x2.toFloat(), y2.toFloat()) },
            duration,
        )

    private fun gesture(service: AccessibilityService, path: Path, duration: Long): Boolean {
        val latch = CountDownLatch(1)
        var done = false
        val description = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, duration.coerceIn(30, 5000)))
            .build()
        val accepted = service.dispatchGesture(
            description,
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    done = true
                    latch.countDown()
                }

                override fun onCancelled(gestureDescription: GestureDescription?) = latch.countDown()
            },
            null,
        )
        if (!accepted) return false
        latch.await(duration + 3000, TimeUnit.MILLISECONDS)
        return done
    }

    /** 往当前输入框填字；密码框一律不填 */
    fun type(service: AccessibilityService, text: String): String? {
        val node = service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: nodes(service).firstOrNull { it.isEditable && it.isVisibleToUser }
            ?: return "没找到输入框"
        if (node.isPassword) return "密码框不代填"
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) null else "这个输入框不让直接填"
    }
}
