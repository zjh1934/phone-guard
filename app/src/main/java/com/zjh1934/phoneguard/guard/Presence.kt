package com.zjh1934.phoneguard.guard

import android.annotation.SuppressLint
import android.content.Context
import android.animation.ValueAnimator
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.media.MediaMetadataRetriever
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.core.PresenceCfg
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.remote.VirtualScreen
import java.io.File
import kotlin.math.hypot

/**
 * 屏幕侧边的悬浮窗，双形态：
 * - 常驻形象：没操作时琳琳挂在那儿（素材由控制端下发，视频/动画/图片都行）
 * - 虚拟屏缩略：AI 在后台屏干活时变成那块屏的实时小画面，点一下放大、再点收回
 * 大小、位置、形态、素材等全部走 Store.presenceCfg，远端可调、改完立即生效。
 * 可拖动（位置按形态分别记），长按出菜单：收起 / 切形态 / 停止。
 */
class Presence(private val service: GuardAccessibilityService) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())

    private var view: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var thumbView: ImageView? = null
    private var signature = ""
    private var lastPing = 0L
    private var folded = false
    private var tucked = false
    private var aspectCacheKey = ""
    private var aspectCache = 0.0
    private var expanded = false
    private var menuOpen = false
    private var lastFrameAt = 0L

    init {
        Store.observe { refresh() }
        VirtualScreen.observe { main.post { refresh() } }
        main.post { refresh() }
    }

    private enum class Form { PRESENCE, THUMB }

    private fun form(cfg: PresenceCfg): Form {
        val screenLive = VirtualScreen.open
        return when (cfg.mode) {
            "presence" -> Form.PRESENCE
            "thumb" -> if (screenLive) Form.THUMB else Form.PRESENCE
            else -> {
                val active = System.currentTimeMillis() - VirtualScreen.lastUsed < ACTIVE_MS
                if (screenLive && active) Form.THUMB else Form.PRESENCE
            }
        }
    }

    /** AI 每动一下调用一次（任意线程） */
    fun ping() {
        main.post {
            val now = SystemClock.elapsedRealtime()
            if (now - lastPing > 90_000L) { folded = false; tucked = false }
            lastPing = now
            refresh()
        }
    }

    /** 服务每 5 秒叫一次：闲置隐藏、形态过期、屏失效都靠它收尾 */
    fun tick() {
        main.post {
            if (VirtualScreen.open) VirtualScreen.alive(service)
            refresh()
        }
    }

    fun hide() {
        main.post {
            removeWindow()
            folded = true
        }
    }

    /** 配置/形态/素材变了就重画；没变什么都不做（Store 任何变化都会叫到这里） */
    fun refresh() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { refresh() }
            return
        }
        val cfg = Store.presenceCfg
        val form = form(cfg)
        if (form == Form.PRESENCE) expanded = false
        val interactive = service.getSystemService(PowerManager::class.java).isInteractive
        val idleLong = cfg.idleHideSec > 0 && lastPing > 0 &&
            SystemClock.elapsedRealtime() - lastPing > cfg.idleHideSec * 1000L
        val shouldShow = cfg.enabled && interactive && !folded &&
            (cfg.resident || lastPing > 0) && !(idleLong && form == Form.PRESENCE)
        VirtualScreen.previewWanted = shouldShow && form == Form.THUMB
        VirtualScreen.previewFps = if (expanded) maxOf(cfg.thumbFps, 15) else cfg.thumbFps
        VirtualScreen.previewShortSide = if (expanded) 720 else cfg.thumbShortSide
        if (!shouldShow) {
            removeWindow()
            signature = ""
            return
        }
        val material = materialFile(cfg)
        val sig = listOf(
            cfg.toJson().toString(), form.name, expanded, menuOpen, tucked,
            material?.absolutePath.orEmpty(), material?.lastModified() ?: 0L,
        ).joinToString("|")
        if (view != null && sig == signature) {
            if (form == Form.THUMB) pushFrame()
            return
        }
        signature = sig
        show(cfg, form, material)
    }

    private fun removeWindow() {
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
        params = null
        thumbView = null
        main.removeCallbacks(frameTicker)
    }

    private fun stop() {
        Store.stoppedUntil = System.currentTimeMillis() + 5 * 60_000L
        VirtualScreen.closeAsync(service)
        EventLog.add("ai", "他点了停止")
        folded = true
        removeWindow()
        signature = ""
    }

    private fun materialFile(cfg: PresenceCfg): File? {
        val dir = Media.dir(service)
        val prefix = if (cfg.material.isEmpty()) "presence." else "presence_${cfg.material}."
        return dir.listFiles { f -> f.name.startsWith(prefix) && !f.name.endsWith(".part") }
            ?.firstOrNull()
            ?: dir.listFiles { f -> f.name.startsWith("presence.") && !f.name.endsWith(".part") }?.firstOrNull()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun show(cfg: PresenceCfg, form: Form, material: File?) {
        removeWindow()
        fun dp(v: Float) = Ui.dp(service, v)
        val metrics = service.resources.displayMetrics
        val screenW = metrics.widthPixels
        val screenH = metrics.heightPixels

        val (boxW, boxH) = when {
            form == Form.PRESENCE -> dp(cfg.widthDp.toFloat()) to
                dp(PresenceCfg.boxHeightDp(cfg.widthDp, materialAspect(material), cfg.aspectLock, cfg.heightDp).toFloat())
            expanded -> {
                val w = (screenW * cfg.expandedScale).toInt()
                val ratio = VirtualScreen.space().let { it.height.toFloat() / 540f }
                w to minOf((w * ratio).toInt(), (screenH * 0.85f).toInt())
            }
            else -> {
                // 操作中：缩到侧边小窗，不挡他看手机；点一下展开看后台
                val w = dp((if (cfg.operatingMini) cfg.miniWidthDp else cfg.thumbWidthDp).toFloat())
                val ratio = VirtualScreen.space().let { it.height.toFloat() / 540f }
                w to (w * ratio).toInt()
            }
        }

        val row = LinearLayout(service).apply { gravity = Gravity.CENTER_VERTICAL }
        val menu = Ui.column(service).apply { visibility = if (menuOpen) View.VISIBLE else View.GONE }
        val fold = Ui.pill(service, "收起", Color.rgb(41, 56, 52), Color.WHITE) {
            if (cfg.tuck) tucked = true else folded = true
            menuOpen = false
            refresh()
        }
        val smaller = Ui.pill(service, "－ 小一点", Color.rgb(41, 56, 52), Color.WHITE) {
            menuOpen = false; resize(cfg, form, 0.85)
        }
        val bigger = Ui.pill(service, "＋ 大一点", Color.rgb(41, 56, 52), Color.WHITE) {
            menuOpen = false; resize(cfg, form, 1.18)
        }
        val switch = Ui.pill(
            service,
            if (form == Form.THUMB) "看形象" else "看后台",
            Color.rgb(41, 56, 52), Color.WHITE,
        ) {
            menuOpen = false
            expanded = false
            Store.presenceCfg = cfg.copy(mode = if (form == Form.THUMB) "presence" else "thumb")
        }
        val cycle = Ui.pill(service, "换形象", Color.rgb(41, 56, 52), Color.WHITE) {
            menuOpen = false
            val names = Media.dir(service).listFiles()
                ?.mapNotNull { f ->
                    f.name.removePrefix("presence_").substringBefore('.')
                        .takeIf { f.name.startsWith("presence_") && it.isNotEmpty() }
                }?.distinct()?.sorted().orEmpty()
            if (names.isNotEmpty()) {
                val i = names.indexOf(cfg.material)
                Store.presenceCfg = cfg.copy(material = names[(i + 1) % names.size], mode = "presence")
            }
        }
        val halt = Ui.pill(service, "停止", Color.rgb(184, 67, 47), Color.WHITE) { stop() }
        E2E.mark(halt, "停止")
        menu.addView(smaller)
        menu.addView(bigger, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8f) })
        menu.addView(fold, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8f) })
        menu.addView(switch, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8f) })
        menu.addView(cycle, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8f) })
        menu.addView(halt, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8f) })
        // 菜单开在哪边看盒子贴哪边：贴右开左边，贴左开右边，不被屏幕切掉
        val savedPos = Store.presencePos(form.name.lowercase())
        val posX = dp((savedPos?.first ?: cfg.edgeInsetDp).toFloat())
        val menuOnLeft = screenW - posX - boxW / 2 > screenW / 2
        menu.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val totalW = boxW + if (menuOpen) menu.measuredWidth + dp(8f) else 0
        if (menuOnLeft) {
            row.addView(menu, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8f) })
        }

        val box = FrameLayout(service)
        val content: View = if (form == Form.THUMB) {
            ImageView(service).apply {
                scaleType = ImageView.ScaleType.FIT_XY
                setBackgroundColor(Color.rgb(16, 24, 22))
                VirtualScreen.latestFrame()?.let { setImageBitmap(it) }
                thumbView = this
            }
        } else {
            figure(cfg, material)
        }
        E2E.mark(content, if (form == Form.THUMB) "后台屏" else "形象")
        box.addView(content, FrameLayout.LayoutParams(-1, -1))
        if (form == Form.THUMB && VirtualScreen.app.isNotEmpty()) {
            val label = Ui.text(service, Apps.label(service, VirtualScreen.app), 11f, Color.WHITE, true).apply {
                setPadding(dp(8f), dp(3f), dp(8f), dp(3f))
                background = Ui.shape(Color.argb(170, 16, 24, 22), dp(10f).toFloat())
            }
            box.addView(
                label,
                FrameLayout.LayoutParams(-2, -2).apply {
                    gravity = Gravity.BOTTOM or Gravity.START
                    leftMargin = dp(6f)
                    bottomMargin = dp(6f)
                },
            )
        }
        box.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) =
                outline.setRoundRect(0, 0, v.width, v.height, dp(cfg.cornerDp.toFloat()).toFloat())
        }
        box.clipToOutline = true
        box.alpha = cfg.alpha.toFloat()
        if (cfg.statusGlow && form == Form.THUMB) {
            box.foreground = Ui.shape(Color.TRANSPARENT, dp(cfg.cornerDp.toFloat()).toFloat(), Color.rgb(46, 160, 90), dp(2f))
        }
        row.addView(box, LinearLayout.LayoutParams(boxW, boxH))
        if (!menuOnLeft) {
            row.addView(menu, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8f) })
        }

        val p = WindowManager.LayoutParams(
            -2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT,
        )
        p.gravity = Gravity.TOP or Gravity.END
        p.x = if (tucked && !menuOpen) {
            // 半收起：贴边只露 peekDp 一条，点它弹回
            val onRight = posX + totalW / 2 <= screenW / 2
            if (onRight) -(totalW - dp(cfg.peekDp.toFloat())) else screenW - dp(cfg.peekDp.toFloat())
        } else posX
        p.y = ((savedPos?.second ?: cfg.posY) * screenH).toInt()
        if (!tucked) clamp(p, totalW, boxH, screenW, screenH)
        params = p

        var startX = 0f
        var startY = 0f
        var originX = 0
        var originY = 0
        var pinchStart = 0f
        var pinchScale = 1f
        val gesture = HoldGesture(dp(6f).toFloat())
        val menuAutoClose = Runnable { if (menuOpen) { menuOpen = false; refresh() } }
        val longPress = Runnable {
            if (gesture.timeout() == HoldGesture.Kind.Hold) {
                menuOpen = !menuOpen
                if (menuOpen) main.postDelayed(menuAutoClose, 6000)
                refresh()
            }
        }
        box.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    originX = p.x
                    originY = p.y
                    gesture.down()
                    main.postDelayed(longPress, 450)
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (event.pointerCount == 2) {
                        pinchStart = hypot(
                            event.getX(0) - event.getX(1), event.getY(0) - event.getY(1),
                        )
                        pinchScale = 1f
                        main.removeCallbacks(longPress)
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount == 2 && pinchStart > 0f) {
                        val now = hypot(
                            event.getX(0) - event.getX(1), event.getY(0) - event.getY(1),
                        )
                        pinchScale = (now / pinchStart).coerceIn(0.5f, 2f)
                        row.scaleX = pinchScale
                        row.scaleY = pinchScale
                        return@setOnTouchListener true
                    }
                    val dx = event.rawX - startX
                    val dy = event.rawY - startY
                    if (gesture.move(hypot(dx, dy)) == HoldGesture.Kind.Drag) {
                        main.removeCallbacks(longPress)
                    }
                    if (gesture.kind == HoldGesture.Kind.Drag) {
                        p.x = originX - dx.toInt()
                        p.y = originY + dy.toInt()
                        clamp(p, totalW, boxH, screenW, screenH)
                        runCatching { wm.updateViewLayout(row, p) }
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    if (pinchStart > 0f && pinchScale != 1f) {
                        row.scaleX = 1f
                        row.scaleY = 1f
                        resize(cfg, form, pinchScale.toDouble())
                        pinchStart = 0f
                        pinchScale = 1f
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(longPress)
                    when {
                        gesture.kind == HoldGesture.Kind.Drag -> {
                            val save = {
                                Store.setPresencePos(
                                    form.name.lowercase(),
                                    (p.x / metrics.density).toInt(),
                                    p.y.toDouble() / screenH,
                                )
                            }
                            if (cfg.snapEdge && !expanded) {
                                // 松手吸到最近的边（Mika 弹簧吸附的轻量版）
                                val inset = dp(cfg.edgeInsetDp.toFloat())
                                val rightX = inset
                                val leftX = maxOf(inset, screenW - totalW - inset)
                                val target = if (p.x + totalW / 2 <= screenW / 2) rightX else leftX
                                ValueAnimator.ofInt(p.x, target).apply {
                                    duration = 240
                                    interpolator = DecelerateInterpolator()
                                    addUpdateListener {
                                        p.x = it.animatedValue as Int
                                        runCatching { wm.updateViewLayout(row, p) }
                                    }
                                    addListener(object : android.animation.AnimatorListenerAdapter() {
                                        override fun onAnimationEnd(a: android.animation.Animator) = save()
                                    })
                                    start()
                                }
                            } else save()
                        }
                        gesture.kind == HoldGesture.Kind.Hold -> Unit
                        event.actionMasked == MotionEvent.ACTION_UP -> {
                            when {
                                tucked -> tucked = false
                                form == Form.THUMB -> expanded = !expanded
                                else -> menuOpen = !menuOpen
                            }
                            refresh()
                        }
                    }
                }
            }
            true
        }
        if (runCatching { wm.addView(row, p) }.isSuccess) {
            view = row
            if (form == Form.THUMB) {
                lastFrameAt = 0L
                main.removeCallbacks(frameTicker)
                main.post(frameTicker)
            }
        }
    }

    /** 双指缩放/菜单大小按钮：按形态改对应尺寸字段，存配置立即生效 */
    private fun resize(cfg: PresenceCfg, form: Form, factor: Double) {
        Store.presenceCfg = when {
            form == Form.THUMB && expanded -> cfg.copy(
                expandedScale = (cfg.expandedScale * factor).coerceIn(0.4, 0.95),
            )
            form == Form.THUMB -> cfg.copy(
                thumbWidthDp = (cfg.thumbWidthDp * factor).toInt().coerceIn(64, 240),
            )
            else -> cfg.copy(widthDp = (cfg.widthDp * factor).toInt().coerceIn(40, 200))
        }
    }

    /** 素材真实宽高比（宽/高），读不到返回 0；按路径+修改时间缓存 */
    private fun materialAspect(file: File?): Double {
        if (file == null) return 0.0
        val key = file.absolutePath + ":" + file.lastModified()
        if (key == aspectCacheKey) return aspectCache
        val aspect = runCatching {
            if (file.extension == "mp4") {
                val r = MediaMetadataRetriever()
                r.setDataSource(file.absolutePath)
                val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toDouble() ?: 0.0
                val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toDouble() ?: 0.0
                r.release()
                if (h > 0) w / h else 0.0
            } else {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                if (opts.outHeight > 0) opts.outWidth.toDouble() / opts.outHeight else 0.0
            }
        }.getOrDefault(0.0)
        aspectCacheKey = key
        aspectCache = aspect
        return aspect
    }

    /** 夹紧在屏内：贴边不切一半，拖也拖不出去 */
    private fun clamp(p: WindowManager.LayoutParams, boxW: Int, boxH: Int, screenW: Int, screenH: Int) {
        p.x = p.x.coerceIn(0, maxOf(0, screenW - boxW))
        p.y = p.y.coerceIn(0, maxOf(0, screenH - boxH))
    }

    private val frameTicker = object : Runnable {
        override fun run() {
            if (view == null || thumbView == null) return
            if (VirtualScreen.open && !VirtualScreen.alive(service)) {
                refresh()
                return
            }
            pushFrame()
            val fps = VirtualScreen.previewFps.coerceIn(1, 30)
            main.postDelayed(this, 1000L / fps)
        }
    }

    private fun pushFrame() {
        val at = VirtualScreen.latestAt
        if (at == lastFrameAt) return
        lastFrameAt = at
        VirtualScreen.latestFrame()?.let { thumbView?.setImageBitmap(it) }
    }

    private fun figure(cfg: PresenceCfg, file: File?): View {
        val scale = if (cfg.scaleType == "crop") ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
        if (file != null && file.extension == "mp4") {
            return VideoStage(service).apply {
                play(Clip(null, file, muted = true, loop = true, then = null))
            }
        }
        if (file != null) {
            val drawable = runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) }.getOrNull()
            if (drawable != null) {
                return ImageView(service).apply {
                    setImageDrawable(drawable)
                    scaleType = scale
                    (drawable as? AnimatedImageDrawable)?.start()
                }
            }
        }
        return Orb(service)
    }

    private class Orb(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val r = width * 0.36f
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(230, 23, 59, 57)
            canvas.drawCircle(cx, cy, r, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = width * 0.07f
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = Color.rgb(240, 168, 64)
            val turn = (SystemClock.uptimeMillis() % 2400L) * 360f / 2400f
            canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), turn, 100f, false, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.textSize = width * 0.24f
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText("AI", cx, cy + paint.textSize * 0.35f, paint)
            postInvalidateDelayed(40)
        }
    }

    private companion object {
        /** 后台屏最近这么久内有操作，auto 形态就显示缩略 */
        const val ACTIVE_MS = 5 * 60_000L
    }
}

/**
 * 点按 / 拖动 / 长按三者互斥判别：移过触摸阈值=拖、按住不动满时限=长按、否则=点按。
 * 搬自 Mika（wangzan101/Mika，Apache-2.0，见仓库 NOTICE），逻辑未改。
 */
class HoldGesture(private val slopPx: Float) {
    enum class Kind { Tap, Drag, Hold }

    var kind = Kind.Tap
        private set

    fun down(): Kind {
        kind = Kind.Tap
        return kind
    }

    /** 手指此刻离按下处 [dist] 像素。 */
    fun move(dist: Float): Kind {
        if (kind == Kind.Tap && dist > slopPx) kind = Kind.Drag
        return kind
    }

    fun timeout(): Kind {
        if (kind == Kind.Tap) kind = Kind.Hold
        return kind
    }
}
