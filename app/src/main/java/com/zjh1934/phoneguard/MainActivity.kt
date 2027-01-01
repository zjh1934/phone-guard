package com.zjh1934.phoneguard

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.zjh1934.phoneguard.core.Crypto
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.guard.Apps
import com.zjh1934.phoneguard.guard.E2E
import com.zjh1934.phoneguard.sys.Setup
import com.zjh1934.phoneguard.sys.Shell
import com.zjh1934.phoneguard.ui.Kit
import com.zjh1934.phoneguard.ui.aiPage
import com.zjh1934.phoneguard.ui.appsPage
import com.zjh1934.phoneguard.ui.homePage
import com.zjh1934.phoneguard.ui.isXiaomi
import com.zjh1934.phoneguard.ui.logPage
import com.zjh1934.phoneguard.ui.walletPage
import rikka.shizuku.Shizuku
import kotlin.concurrent.thread

class MainActivity : Activity() {
    lateinit var kit: Kit
        private set
    private lateinit var host: FrameLayout
    private lateinit var nav: LinearLayout
    var page = "home"
        private set

    // 各页的现场，刷新时不丢
    var appCache: List<Apps.App>? = null
    val iconCache = HashMap<String, Drawable?>()
    var listPosition = 0
    var listOffset = 0
    var walletInput = ""
    var walletTab = 0
    var logFilter = ""

    private val handler = Handler(Looper.getMainLooper())
    private val refresh: () -> Unit = {
        // 正在输兑换码时不重画，免得键盘收起、打的字丢掉
        if (page != "wallet" || currentFocus !is EditText) render()
    }
    private val tick = object : Runnable {
        override fun run() {
            if (page == "home" || page == "ai") render()
            handler.postDelayed(this, 30_000)
        }
    }
    private val shizukuResult = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code == Shell.REQUEST_CODE && result == PackageManager.PERMISSION_GRANTED) runOneTap()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        App.prepare(this)
        kit = Kit(this)
        page = savedInstanceState?.getString("page") ?: "home"
        window.setDecorFitsSystemWindows(false)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(kit.p.bg)
        }
        host = FrameLayout(this)
        nav = LinearLayout(this).apply { setBackgroundColor(kit.p.surface) }
        root.addView(host, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(nav, LinearLayout.LayoutParams(-1, -2))
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime(),
            )
            host.setPadding(bars.left, bars.top, bars.right, 0)
            nav.setPadding(bars.left, kit.dp(8), bars.right, bars.bottom + kit.dp(8))
            insets
        }
        setContentView(root)
        val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (kit.p.dark) 0 else light, light)

        runCatching { Shizuku.addRequestPermissionResultListener(shizukuResult) }
        if (!Store.suggested) {
            thread(name = "anshou-suggest") {
                val found = Apps.suggest(applicationContext)
                Store.suggested = true
                if (found.isNotEmpty()) Store.managed = Store.managed + found
            }
        }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
        render()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        if (BuildConfig.DEBUG) {
            // 模拟器自测用：指定中继、直接配对
            intent.getStringExtra("relay")?.let { Store.relay = it }
            if (intent.getStringExtra("e2e") == "pair") {
                Store.paired = true
                E2E.log("pair:" + pairingCode())
                GuardAccessibilityService.instance?.wakeLink()
            }
        }
        intent.getStringExtra("page")?.let { page = it }
    }

    fun pairingCode() = Crypto.pairingCode(Store.deviceId, Store.token, Store.relay)

    override fun onResume() {
        super.onResume()
        GuardAccessibilityService.instance?.overlay?.dismiss()
        Store.observe(refresh)
        render()
        handler.postDelayed(tick, 30_000)
    }

    override fun onPause() {
        Store.unobserve(refresh)
        handler.removeCallbacks(tick)
        super.onPause()
    }

    override fun onDestroy() {
        runCatching { Shizuku.removeRequestPermissionResultListener(shizukuResult) }
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("page", page)
    }

    fun show(key: String) {
        page = key
        render()
    }

    fun render() {
        val scroll = (host.getChildAt(0) as? ScrollView)?.takeIf { host.tag == page }?.scrollY ?: 0
        val view = when (page) {
            "apps" -> appsPage()
            "wallet" -> walletPage()
            "ai" -> aiPage()
            "logs" -> logPage()
            else -> homePage()
        }
        host.removeAllViews()
        host.addView(view, FrameLayout.LayoutParams(-1, -1))
        host.tag = page
        if (view is ScrollView && scroll > 0) view.post { view.scrollTo(0, scroll) }
        renderNav()
    }

    private fun renderNav() {
        nav.removeAllViews()
        val current = if (page == "logs") "ai" else page
        listOf(
            Triple("home", "守护", R.drawable.nav_guard),
            Triple("apps", "应用", R.drawable.nav_apps),
            Triple("wallet", "卡券", R.drawable.nav_pass),
            Triple("ai", "AI", R.drawable.nav_ai),
        ).forEach { (key, label, icon) ->
            val selected = key == current
            val item = kit.column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setOnClickListener { show(key) }
            }
            val image = ImageView(this).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(if (selected) kit.p.brand else kit.p.muted)
                setPadding(kit.dp(16), kit.dp(4), kit.dp(16), kit.dp(4))
                if (selected) background = kit.shape(kit.p.line, 15f)
            }
            item.addView(image, LinearLayout.LayoutParams(kit.dp(58), kit.dp(30)))
            item.addView(
                kit.text(label, 12f, if (selected) kit.p.ink else kit.p.muted, selected)
                    .apply { gravity = Gravity.CENTER_HORIZONTAL },
                LinearLayout.LayoutParams(-1, -2),
            )
            E2E.mark(item, "nav-$key")
            nav.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    @Deprecated("返回键：日志页回到 AI 页")
    override fun onBackPressed() {
        if (page == "logs") show("ai") else @Suppress("DEPRECATION") super.onBackPressed()
    }

    fun runOneTap() {
        toast("正在用 Shizuku 开通…")
        thread(name = "anshou-onetap") {
            val missing = Setup.oneTap(applicationContext)
            runOnUiThread {
                if (missing.isEmpty()) {
                    toast("都开好了")
                } else {
                    val tip = if (isXiaomi()) "\n\n小米/澎湃：开发者选项里打开「USB 调试（安全设置）」后再点一次一键开通。" else ""
                    AlertDialog.Builder(this)
                        .setTitle("还差几项")
                        .setMessage(missing.joinToString("、") + "，可以在首页逐项点「去开」。" + tip)
                        .setPositiveButton("好", null)
                        .show()
                }
                render()
            }
        }
    }

    fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    fun openSettings(intent: Intent) {
        runCatching { startActivity(intent) }.onFailure { toast("打不开这个设置页") }
    }
}
