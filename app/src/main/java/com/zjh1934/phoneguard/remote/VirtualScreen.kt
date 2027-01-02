package com.zjh1934.phoneguard.remote

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PixelFormat
import android.content.Context
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import com.zjh1934.phoneguard.core.Space
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.sys.Shell
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * AI 用的后台屏（虚拟屏，经 Shizuku 创建）。应用在这里打开，点按滑动只作用在这块屏，
 * 不碰机主正在用的主屏。长时间不用自动关掉。
 *
 * 画面通路与 Mika 同款：ImageReader 在 App 自己进程，shell 只拿 Surface 建屏，
 * 帧直接落本地出 Bitmap——悬浮窗缩略和控制端截图都从这里取，不再跨进程拉 JPEG。
 */
object VirtualScreen {
    private const val WIDTH = 1080
    private const val IDLE_MS = 10 * 60_000L

    @Volatile var displayId = -1
        private set
    @Volatile var app = ""
        private set
    @Volatile var lastUsed = 0L
        private set
    private var height = 2400

    val open get() = displayId > 0

    // ---- 帧（App 进程 ImageReader） ----
    private var reader: ImageReader? = null
    private var frameThread: HandlerThread? = null
    @Volatile private var latest: Bitmap? = null
    @Volatile var latestAt = 0L
        private set
    @Volatile private var lastConvertAt = 0L
    @Volatile private var forceConvert = false

    /** 悬浮窗缩略要的帧规格：短边像素与帧率，由 Presence 按配置写入；没人看时低频保底供截图 */
    @Volatile var previewShortSide = 360
    @Volatile var previewFps = 5
    @Volatile var previewWanted = false

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /** 后台屏开/关/失效时通知（悬浮窗切形态用） */
    fun observe(listener: () -> Unit) = listeners.add(listener)
    private fun notifyChanged() {
        listeners.forEach { runCatching { it() } }
        Store.changed() // 首页/AI 页的「正在后台用」靠它即时刷新
    }

    fun latestFrame(): Bitmap? = latest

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
        dropFrames()
        displayId = -1
        Shell.poke(context)
        if (!Shell.granted()) {
            throw Commands.Fail("no_shizuku", "后台屏要靠 Shizuku：让他启动 Shizuku，在安守里点过一键开通")
        }
        val (realW, realH) = realSize(context)
        height = (WIDTH.toLong() * realH / realW).toInt()
        val dpi = context.resources.displayMetrics.densityDpi * WIDTH / realW
        // 帧先在本进程备好，再把 Surface 交给 shell 建屏
        val images = ImageReader.newInstance(WIDTH, height, PixelFormat.RGBA_8888, 3)
        val looper = HandlerThread("anshou-frame").apply { start() }
        images.setOnImageAvailableListener({ onImage(it) }, Handler(looper.looper))
        val result = Shell.createDisplay(context, WIDTH, height, dpi, images.surface)
        if (result == null || !result.startsWith("ok:")) {
            images.close()
            looper.quitSafely()
            if (result == null) throw Commands.Fail("no_shizuku", "连不上 Shizuku 服务")
            if (result == "err:old_shell") {
                EventLog.add("err", "后台屏建不出来：shell 进程还是旧版")
                throw Commands.Fail(
                    "old_shell",
                    "Shizuku 里跑的还是更新前的旧服务：让机主在 Shizuku 里停止并重新启动服务（或重启 Shizuku），再试",
                )
            }
            EventLog.add("err", "后台屏建不出来：$result")
            throw Commands.Fail("vd_failed", "后台屏建不出来：${result.removePrefix("err:")}")
        }
        reader = images
        frameThread = looper
        displayId = result.split(':')[1].toInt()
        touch()
        EventLog.add("ai", "建好后台屏（$result）")
        notifyChanged()
        return displayId
    }

    /** 帧线程：只留最新一帧，按悬浮窗要的帧率/清晰度转 Bitmap；没人看时低频保底 */
    private fun onImage(source: ImageReader) {
        val image = runCatching { source.acquireLatestImage() }.getOrNull() ?: return
        try {
            val now = SystemClock.elapsedRealtime()
            val fps = if (previewWanted) previewFps.coerceIn(1, 30) else 2
            if (!forceConvert && now - lastConvertAt < 1000L / fps) return
            lastConvertAt = now
            forceConvert = false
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
            val cut = if (padded == image.width) full else Bitmap.createBitmap(full, 0, 0, image.width, image.height)
            val shortSide = minOf(cut.width, cut.height)
            // 保底 540：控制端截图按 540 宽读图，缩略窗自己再缩小显示
            val target = maxOf(previewShortSide.coerceIn(180, 1080), 540)
            val scaled = if (shortSide > target) {
                Bitmap.createScaledBitmap(cut, cut.width * target / shortSide, cut.height * target / shortSide, true)
            } else {
                cut
            }
            if (scaled !== cut) cut.recycle()
            if (cut !== full && scaled !== full) full.recycle()
            latest = scaled
            latestAt = now
        } catch (_: Throwable) {
            // 单帧坏了丢掉，下一帧再来
        } finally {
            image.close()
        }
    }

    private fun dropFrames() {
        reader?.close()
        reader = null
        frameThread?.quitSafely()
        frameThread = null
        latest = null
        latestAt = 0L
    }

    /** 屏还在不在：Shizuku 掉线/display 失效时清状态并通知悬浮窗切回形象，不冻帧装活 */
    fun alive(context: Context): Boolean {
        if (!open) return false
        val manager = context.getSystemService(DisplayManager::class.java)
        if (manager.getDisplay(displayId) != null) return true
        synchronized(this) {
            if (open && manager.getDisplay(displayId) == null) {
                displayId = -1
                app = ""
                dropFrames()
                EventLog.add("err", "后台屏没了（Shizuku 可能掉线）")
                notifyChanged()
            }
        }
        return false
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

    /** 控制端截图：从 App 侧最新帧编码 JPEG；帧太旧就催一帧新的等它到 */
    fun frame(context: Context, width: Int, quality: Int): ByteArray {
        requireOpen()
        if (!alive(context)) throw Commands.Fail("no_screen", "后台屏没了（Shizuku 可能掉线），重新 open")
        var bitmap = latest
        if (bitmap == null || SystemClock.elapsedRealtime() - latestAt > 2_000) {
            forceConvert = true
            val deadline = SystemClock.elapsedRealtime() + 1_500
            while (SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(60)
                bitmap = latest
                if (bitmap != null && SystemClock.elapsedRealtime() - latestAt <= 2_000) break
            }
        }
        val shot = bitmap ?: throw Commands.Fail("no_frame", "后台屏还没画面")
        val out = ByteArrayOutputStream()
        val scaled = if (shot.width > width) {
            Bitmap.createScaledBitmap(shot, width, shot.height * width / shot.width, true)
        } else {
            shot
        }
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        if (scaled !== shot) scaled.recycle()
        touch()
        return out.toByteArray()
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
        // 只填已聚焦的框；没聚焦时若全屏只有一个输入框才用它，多个就让 AI 先点明哪个，免得填错地方
        val focused = roots(service).firstNotNullOfOrNull { it.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }
            ?.takeIf { it.isEditable }
        val node = focused ?: nodes(service).filter { it.isEditable && it.isVisibleToUser }
            .singleOrNull() ?: return "没找到已聚焦的输入框，先 tap 一下输入框再 type"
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
        Confirms.clearPending(context)
        dropFrames()
        EventLog.add("ai", "后台屏关了")
        notifyChanged()
    }

    fun closeAsync(context: Context) {
        if (open) thread(name = "anshou-vd-close") { close(context.applicationContext) }
    }

    fun checkIdle(context: Context) {
        if (open && System.currentTimeMillis() - lastUsed > IDLE_MS) closeAsync(context)
    }
}
