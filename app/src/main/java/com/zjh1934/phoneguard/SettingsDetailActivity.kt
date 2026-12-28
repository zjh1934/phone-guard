package com.zjh1934.phoneguard

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 设置二级页（v0.1.8）：「我的」页每项点击进入本页的独立实例，带返回键；
 * 内容按设置项展示，不再用底部弹出卡片。信息类直接写在页面上，输入与操作在本页完成。
 */
class SettingsDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_KEY = "setting_key"
        const val KEY_CHANNEL = "channel"
        const val KEY_RULE = "rule"
        const val KEY_LOG = "log"
        const val KEY_PASSCODE = "passcode"
        const val KEY_SCREENSHOT = "screenshot"
        const val KEY_REPORT = "report"
        const val KEY_COMMAND = "command"
        const val KEY_CHANNEL_CONFIG = "channel_config"
        const val KEY_TEST_INTERCEPT = "test_intercept"
        const val KEY_HOT_UPDATE = "hot_update"
        const val KEY_MEDIA_IMPORT = "media_import"
        const val KEY_ABOUT = "about"

        private const val REQUEST_CODE_IMPORT_COMMAND = 2401
        private const val REQUEST_CODE_IMPORT_MEDIA = 2402
    }

    private enum class Kind {
        INFO, PASSCODE, CHANNEL_CONFIG, ACTION_DIAGNOSE,
        ACTION_LOG, ACTION_REPORT, ACTION_COMMAND, ACTION_SCREENSHOT, ACTION_TEST,
        ACTION_HOT_UPDATE, ACTION_MEDIA_IMPORT,
    }

    private data class Spec(
        val title: String, val body: String, val icon: String,
        val kind: Kind, val action: String?,
    )

    private val dp: Float get() = resources.displayMetrics.density
    private var current: Spec? = null
    private var passcodeInput: EditText? = null
    private var urlInput: EditText? = null
    private var keyInput: EditText? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings_detail)
        findViewById<View>(R.id.detailBack).setOnClickListener { finish() }
        val key = intent.getStringExtra(EXTRA_KEY) ?: KEY_CHANNEL
        val spec = specOf(key)
        current = spec
        findViewById<TextView>(R.id.detailHeaderTitle).text = spec.title
        findViewById<TextView>(R.id.detailIcon).text = spec.icon
        findViewById<TextView>(R.id.detailTitle).text = spec.title
        findViewById<TextView>(R.id.detailBody).text = spec.body
        bindExtra(spec.kind)
        val action = findViewById<Button>(R.id.detailAction)
        if (spec.action != null) {
            action.visibility = View.VISIBLE
            action.text = spec.action
            action.setOnClickListener { runAction(spec.kind) }
        }
    }

    /** 每项的人话说明与形态，集中在此，方便逐项对照传令 */
    private fun specOf(key: String): Spec = when (key) {
        KEY_CHANNEL -> Spec(
            getString(R.string.mine_channel), getString(R.string.info_channel_body), "通",
            Kind.ACTION_DIAGNOSE, getString(R.string.detail_action_diagnose),
        )
        KEY_RULE -> Spec(
            getString(R.string.mine_rule_version),
            getString(R.string.info_rule_body) + "\n\n" + HotUpdate.status(this), "规",
            Kind.INFO, getString(R.string.detail_action_refresh),
        )
        KEY_ABOUT -> Spec(
            getString(R.string.mine_about),
            getString(R.string.info_about_body, "v${BuildConfig.VERSION_NAME}"), "我",
            Kind.INFO, getString(R.string.detail_action_refresh),
        )
        KEY_LOG -> Spec(
            getString(R.string.mine_log_export), getString(R.string.detail_log_body), "志",
            Kind.ACTION_LOG, getString(R.string.detail_action_export),
        )
        KEY_PASSCODE -> Spec(
            getString(R.string.mine_passcode), getString(R.string.detail_passcode_body), "码",
            Kind.PASSCODE, getString(R.string.passcode_submit),
        )
        KEY_SCREENSHOT -> Spec(
            getString(R.string.mine_screenshot), getString(R.string.detail_screenshot_body), "查",
            Kind.ACTION_SCREENSHOT, getString(R.string.detail_action_capture),
        )
        KEY_REPORT -> Spec(
            getString(R.string.mine_report), getString(R.string.detail_report_body), "传",
            Kind.ACTION_REPORT, getString(R.string.detail_action_export),
        )
        KEY_COMMAND -> Spec(
            getString(R.string.mine_command_import), getString(R.string.detail_command_body), "令",
            Kind.ACTION_COMMAND, getString(R.string.detail_action_import),
        )
        KEY_CHANNEL_CONFIG -> Spec(
            getString(R.string.mine_channel_config), getString(R.string.detail_channel_config_body), "址",
            Kind.CHANNEL_CONFIG, getString(R.string.channel_config_save),
        )
        KEY_TEST_INTERCEPT -> Spec(
            getString(R.string.mine_test_intercept), getString(R.string.detail_test_body), "测",
            Kind.ACTION_TEST, getString(R.string.detail_action_test),
        )
        KEY_HOT_UPDATE -> Spec(
            getString(R.string.mine_hot_update),
            getString(R.string.detail_hot_update_body) + "\n\n" + HotUpdate.status(this), "更",
            Kind.ACTION_HOT_UPDATE, getString(R.string.detail_action_hot_update),
        )
        KEY_MEDIA_IMPORT -> Spec(
            getString(R.string.mine_media_import),
            getString(R.string.detail_media_import_body) + "\n\n" + HotUpdate.status(this), "媒",
            Kind.ACTION_MEDIA_IMPORT, getString(R.string.detail_action_import_media),
        )
        else -> Spec(
            getString(R.string.mine_channel), getString(R.string.info_channel_body), "通",
            Kind.INFO, getString(R.string.detail_action_refresh),
        )
    }

    /** 二级页内嵌输入区：口令 / 回传地址不用弹窗 */
    private fun bindExtra(kind: Kind) {
        val box = findViewById<LinearLayout>(R.id.detailExtra)
        when (kind) {
            Kind.PASSCODE -> {
                passcodeInput = makeInput(getString(R.string.passcode_hint), true)
                passcodeInput?.let { box.addView(it) }
            }
            Kind.CHANNEL_CONFIG -> {
                urlInput = makeInput(getString(R.string.channel_config_url_hint), false)
                keyInput = makeInput(getString(R.string.channel_config_key_hint), true)
                urlInput?.let { box.addView(it) }
                keyInput?.let {
                    box.addView(it, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = (12 * dp).toInt() })
                }
                showResult(
                    getString(
                        if (HttpsUploader.url(this).isBlank()) {
                            R.string.mine_channel_config_value
                        } else {
                            R.string.mine_channel_config_set
                        },
                    ),
                )
            }
            else -> Unit
        }
    }

    private fun makeInput(hint: String, secret: Boolean): EditText = EditText(this).apply {
        setHint(hint)
        setBackgroundResource(R.drawable.bg_search)
        setTextColor(getColor(R.color.text_primary))
        setHintTextColor(getColor(R.color.text_caption))
        textSize = 15f
        inputType = if (secret) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        maxLines = 1
        setPadding((36 * dp).toInt(), (26 * dp).toInt(), (36 * dp).toInt(), (26 * dp).toInt())
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = (12 * dp).toInt() }
    }

    private fun runAction(kind: Kind) {
        when (kind) {
            Kind.PASSCODE -> {
                val result = PrivilegePass.verify(this, passcodeInput?.text?.toString().orEmpty())
                if (result.accepted) {
                    PrivilegePass.grant(this, result)
                    showResult(getString(R.string.passcode_ok))
                } else {
                    LocalLog.write(this, LocalLog.Layer.GUARD, "特权口令校验未通过：${result.reason}")
                    showResult(getString(R.string.passcode_bad))
                }
            }
            Kind.CHANNEL_CONFIG -> {
                val url = urlInput?.text?.toString()?.trim().orEmpty()
                if (url.isNotBlank() && !url.startsWith("https://")) {
                    showResult(getString(R.string.channel_config_invalid))
                    return
                }
                HttpsUploader.setUrl(this, url)
                val key = keyInput?.text?.toString().orEmpty()
                if (key.isNotBlank()) HttpsUploader.setSignKey(this, key)
                showResult(getString(R.string.channel_config_saved))
            }
            Kind.ACTION_LOG -> exportLogs()
            Kind.ACTION_REPORT -> {
                showResult(getString(R.string.report_export_running))
                ReportExporter.exportAndShare(this) { result ->
                    if (!isFinishing && !isDestroyed) {
                        showResult(
                            getString(
                                if (result != null) R.string.report_export_done else R.string.report_export_failed,
                            ),
                        )
                    }
                }
            }
            Kind.ACTION_COMMAND -> pickCommandFile()
            Kind.ACTION_MEDIA_IMPORT -> pickMediaFile()
            Kind.ACTION_SCREENSHOT -> {
                val started = GuardAccessibilityService.captureScreenshot(this)
                showResult(
                    getString(
                        if (started) R.string.screenshot_start else R.string.screenshot_unavailable,
                    ),
                )
            }
            Kind.ACTION_TEST -> {
                val ok = GuardAccessibilityService.simulateIntercept(this)
                showResult(
                    getString(
                        if (ok) R.string.test_intercept_done else R.string.test_intercept_failed,
                    ),
                )
            }
            Kind.ACTION_HOT_UPDATE -> {
                showResult(getString(R.string.hot_update_running))
                Thread {
                    val text = HotUpdate.checkAll(this)
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) showResult(text)
                    }
                }.start()
            }
            Kind.ACTION_DIAGNOSE -> {
                showResult(getString(R.string.muse_probe_running))
                val local = ChannelConfig.status(this) + "\n\n" + MuseChannel.diagnose(this)
                Thread {
                    val text = local + "\n\n" + MuseChannel.probe(this)
                    runOnUiThread { if (!isFinishing && !isDestroyed) showResult(text) }
                }.apply { isDaemon = true; name = "anshou-diagnose" }.start()
            }
            Kind.INFO -> {
                // 刷新：重新取一次真值（规则版本 / 关于页都有可点反馈，不再是冻结页）
                val s = current ?: return
                findViewById<TextView>(R.id.detailBody).text = when (s.title) {
                    getString(R.string.mine_rule_version) ->
                        getString(R.string.info_rule_body) + "\n\n" + HotUpdate.status(this)
                    else -> s.body
                }
                showResult(getString(R.string.detail_refreshed))
            }
        }
    }

    /** 一键导出分享文本文件：合并三层日志，经 FileProvider 发出 ACTION_SEND */
    private fun exportLogs() {
        runCatching {
            LocalLog.trim(this)
            val dir = File(cacheDir, "export").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(Date())
            val file = File(dir, "anshou-log-$stamp.txt")
            file.writeText(LocalLog.exportText(this))
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, getString(R.string.export_subject))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, getString(R.string.export_chooser)))
            showResult(getString(R.string.export_done))
        }
    }

    private fun pickCommandFile() {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain"))
        }
        showResult(getString(R.string.command_import_title))
        runCatching { startActivityForResult(pick, REQUEST_CODE_IMPORT_COMMAND) }
    }

    /** 导入示例媒体包：SAF 选 zip，走 HotUpdate.applyLocalZip 的流式落盘 + 统一状态机 */
    private fun pickMediaFile() {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/octet-stream"))
        }
        showResult(getString(R.string.media_import_title))
        runCatching { startActivityForResult(pick, REQUEST_CODE_IMPORT_MEDIA) }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        if (requestCode == REQUEST_CODE_IMPORT_MEDIA) {
            showResult(getString(R.string.media_import_running))
            Thread {
                val result = HotUpdate.importMediaZip(this, uri)
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        showResult(
                            getString(
                                if (result.ok) R.string.media_import_done else R.string.media_import_failed,
                                result.message,
                            ) + "\n\n" + HotUpdate.status(this),
                        )
                    }
                }
            }.start()
            return
        }
        if (requestCode != REQUEST_CODE_IMPORT_COMMAND) return
        val text = runCatching {
            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        val result = if (text == null) {
            CommandPacket.Result(false, "读取文件失败")
        } else {
            CommandPacket.importAndApply(this, text)
        }
        showResult(
            getString(
                if (result.ok) R.string.command_import_done else R.string.command_import_failed,
                result.message,
            ),
        )
        Toast.makeText(this, getString(R.string.detail_command_recheck), Toast.LENGTH_SHORT).show()
    }

    private fun showResult(text: String) {
        findViewById<TextView>(R.id.detailResult).text = text
    }
}
