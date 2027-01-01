package com.zjh1934.phoneguard.remote

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.content.Context
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import com.zjh1934.phoneguard.core.Space
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.sys.Shell
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * AI 用的后台屏（虚拟屏，经 Shizuku 创建）。应用在这里打开，点按滑动只作用在这块屏，
 * 不碰机主正在用的主屏。长时间不用自动关掉。
 */
object VirtualScreen {
    private const val WIDTH = 1080
    private const val IDLE_MS = 10 * 60_000L

    @Volatile var displayId = -1
        private set
    @Volatile var app = ""
        private set
    @Volatile private var lastUsed = 0L
    private var height = 2400

    val open get() = displayId > 0

    /** 控制端坐标（宽 540）和后台屏真实像素的换算 */
    fun space() = Space(WIDTH, height)

    fun touch() {
        lastUsed = System.currentTimeMillis()
    }

    private fun realSize(context: Context): Pair<Int, Int> {
        val bounds = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        return minOf(bounds.width(), bounds.height()) to maxOf(bounds.width(), bounds.height())
    }

    @Synchronized
    fun ensure(context: Context): Int {
        val manager = context.getSystemService(DisplayManager::class.java)
        if (displayId > 0 && manager.getDisplay(displayId) != null) return displayId
        displayId = -1
        if (!Shell.granted()) {
            throw Commands.Fail("no_shizuku", "后台屏要靠 Shizuku：让他启动 Shizuku，在安守里点过一键开通")
        }
        val (realW, realH) = realSize(context)
        height = (WIDTH.toLong() * realH / realW).toInt()
        val dpi = context.resources.displayMetrics.densityDpi * WIDTH / realW
        val result = Shell.createDisplay(context, WIDTH, height, dpi)
            ?: throw Commands.Fail("no_shizuku", "连不上 Shizuku 服务")
        if (!result.startsWith("ok:")) {
            EventLog.add("err", "后台屏建不出来：$result")
            throw Commands.Fail("vd_failed", "后台屏建不出来：${result.removePrefix("err:")}")
        }
        displayId = result.split(':')[1].toInt()
        touch()
        EventLog.add("ai", "建好后台屏（$result）")
        return displayId
    }

    fun hasClone(context: Context, pkg: String): Boolean =
        Shell.run(context, "pm list packages --user 999 $pkg")?.second
            ?.lineSequence()?.any { it.trim() == "package:$pkg" } == true

    /** 在后台屏打开应用；返回用的是「分身」还是「主应用」 */
    fun launch(context: Context, pkg: String, preferClone: Boolean): String {
        val id = ensure(context)
        val component = context.packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToString()
            ?: throw Commands.Fail("not_found", "这个应用没有能打开的界面")
        val user = if (preferClone && hasClone(context, pkg)) 999 else 0
        val out = Shell.run(context, "am start --display $id --user $user -n '$component' -f 0x10000000")
            ?: throw Commands.Fail("no_shizuku", "连不上 Shizuku 服务")
        if (out.second.contains("Error:") || out.second.contains("Exception")) {
            throw Commands.Fail("launch_failed", out.second.trim().take(200))
        }
        app = pkg
        touch()
        Thread.sleep(1500)
        return if (user == 999) "分身" else "主应用"
    }

    private fun requireOpen() {
        if (!open) throw Commands.Fail("no_screen", "后台屏还没开，先 open 一个应用")
    }

    fun frame(context: Context, width: Int, quality: Int): ByteArray {
        requireOpen()
        var bytes = Shell.frame(context, width, quality)
        if (bytes == null || bytes.isEmpty()) {
            Thread.sleep(800)
            bytes = Shell.frame(context, width, quality)
        }
        if (bytes == null || bytes.isEmpty()) throw Commands.Fail("no_frame", "后台屏还没画面")
        touch()
        return bytes
    }

    /** 调试包自测用：强制走无障碍手势，模拟小米上 shell 点不了的情况 */
    @Volatile var forceGesture = false

    private const val BLOCKED = "系统不让在后台屏点按：小米/澎湃要在开发者选项里打开「USB 调试（安全设置）」"

    /** 用 shell 注入；返回 false 表示系统拦住了注入（小米常见） */
    private fun shellInput(context: Context, args: String): Boolean {
        requireOpen()
        if (forceGesture) return false
        val out = Shell.run(context, "input -d $displayId $args")
            ?: throw Commands.Fail("no_shizuku", "连不上 Shizuku 服务")
        if (out.second.contains("INJECT_EVENTS")) return false
        if (out.first != 0 || out.second.contains("Error")) {
            throw Commands.Fail("input_failed", out.second.trim().take(200))
        }
        touch()
        return true
    }

    /** 备用路：无障碍手势直接打到后台屏上，不需要注入权限 */
    private fun gesture(service: AccessibilityService, x1: Int, y1: Int, x2: Int, y2: Int, ms: Long) {
        val path = Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            if (x1 != x2 || y1 != y2) lineTo(x2.toFloat(), y2.toFloat())
        }
        val description = GestureDescription.Builder()
            .setDisplayId(displayId)
            .addStroke(GestureDescription.StrokeDescription(path, 0, ms.coerceIn(30, 5000)))
            .build()
        val latch = CountDownLatch(1)
        var done = false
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
        if (accepted) latch.await(ms + 3000, TimeUnit.MILLISECONDS)
        if (!done) throw Commands.Fail("input_blocked", BLOCKED)
        touch()
    }

    fun tap(service: AccessibilityService, x: Int, y: Int) {
        if (!shellInput(service, "tap $x $y")) gesture(service, x, y, x, y, 60)
    }

    fun swipe(service: AccessibilityService, x1: Int, y1: Int, x2: Int, y2: Int, ms: Long) {
        if (!shellInput(service, "swipe $x1 $y1 $x2 $y2 ${ms.coerceIn(30, 5000)}")) gesture(service, x1, y1, x2, y2, ms)
    }

    fun key(context: Context, code: Int) {
        if (!shellInput(context, "keyevent $code")) throw Commands.Fail("input_blocked", BLOCKED)
    }

    // ---- 界面内容（无障碍跨屏读取） ----

    private fun roots(service: AccessibilityService): List<AccessibilityNodeInfo> {
        if (!open) return emptyList()
        val windows = service.windowsOnAllDisplays.get(displayId) ?: return emptyList()
        return windows.sortedByDescending { it.layer }.mapNotNull { it.root }
    }

    private fun nodes(service: AccessibilityService): Sequence<AccessibilityNodeInfo> = sequence {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.addAll(roots(service))
        var count = 0
        while (queue.isNotEmpty() && count++ < 1500) {
            val node = queue.removeFirst()
            yield(node)
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
    }

    fun front(service: AccessibilityService): String =
        roots(service).firstOrNull()?.packageName?.toString() ?: app

    fun tree(service: AccessibilityService, max: Int = 160): JSONArray {
        val out = JSONArray()
        val rect = Rect()
        val space = space()
        for (node in nodes(service)) {
            if (out.length() >= max) break
            val text = node.text?.toString().orEmpty()
            val desc = node.contentDescription?.toString().orEmpty()
            val useful = text.isNotEmpty() || desc.isNotEmpty() || node.isClickable || node.isEditable || node.isScrollable
            if (!node.isVisibleToUser || !useful) continue
            node.getBoundsInScreen(rect)
            val (x, y) = space.fromReal(rect.centerX(), rect.centerY())
            val item = JSONObject().put("x", x).put("y", y)
            if (text.isNotEmpty()) item.put("t", if (node.isPassword) "••••" else text.take(80))
            if (desc.isNotEmpty()) item.put("d", desc.take(80))
            if (node.isClickable) item.put("tap", true)
            if (node.isEditable) item.put("edit", true)
            if (node.isScrollable) item.put("scroll", true)
            out.put(item)
        }
        return out
    }

    /** 按文字找控件，返回它中心点的真实像素 */
    fun locate(service: AccessibilityService, query: String): Pair<Int, Int>? {
        var partial: AccessibilityNodeInfo? = null
        var exact: AccessibilityNodeInfo? = null
        for (node in nodes(service)) {
            if (!node.isVisibleToUser) continue
            val text = node.text?.toString()
            val desc = node.contentDescription?.toString()
            if (text == query || desc == query) {
                exact = node
                break
            }
            if (partial == null && (text?.contains(query, true) == true || desc?.contains(query, true) == true)) {
                partial = node
            }
        }
        val node = exact ?: partial ?: return null
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return rect.centerX() to rect.centerY()
    }

    /** 这个点上的按钮里有哪些字（用来认「发送、支付」这类对外动作） */
    fun labelsAt(service: AccessibilityService, x: Int, y: Int): List<String> {
        val rect = Rect()
        var best: AccessibilityNodeInfo? = null
        var bestArea = Long.MAX_VALUE
        for (node in nodes(service)) {
            node.getBoundsInScreen(rect)
            val area = rect.width().toLong() * rect.height()
            if (rect.contains(x, y) && area <= bestArea) {
                best = node
                bestArea = area
            }
        }
        var target = best ?: return emptyList()
        var parent: AccessibilityNodeInfo? = target
        while (parent != null && !parent.isClickable) parent = parent.parent
        if (parent != null) {
            parent.getBoundsInScreen(rect)
            // 太大的可点区域（整个列表、整页）里的字不算数
            if (rect.width().toLong() * rect.height() < WIDTH.toLong() * height / 4) target = parent
        }
        val labels = ArrayList<String>()
        fun collect(node: AccessibilityNodeInfo, depth: Int) {
            if (labels.size >= 12 || depth > 4) return
            node.text?.toString()?.let { labels.add(it) }
            node.contentDescription?.toString()?.let { labels.add(it) }
            for (i in 0 until node.childCount) node.getChild(i)?.let { collect(it, depth + 1) }
        }
        collect(target, 0)
        return labels
    }

    /** 往当前输入框填字；密码框一律不填。成功返回 null */
    fun type(service: AccessibilityService, text: String): String? {
        requireOpen()
        val node = roots(service).firstNotNullOfOrNull { it.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }
            ?: nodes(service).firstOrNull { it.isEditable && it.isVisibleToUser }
            ?: return "没找到输入框"
        if (node.isPassword) return "密码框不代填"
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        touch()
        return if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) null else "这个输入框不让直接填"
    }

    @Synchronized
    fun close(context: Context) {
        if (displayId < 0) return
        Shell.destroyDisplay(context)
        displayId = -1
        app = ""
        EventLog.add("ai", "后台屏关了")
    }

    fun closeAsync(context: Context) {
        if (open) thread(name = "anshou-vd-close") { close(context.applicationContext) }
    }

    fun checkIdle(context: Context) {
        if (open && System.currentTimeMillis() - lastUsed > IDLE_MS) closeAsync(context)
    }
}
