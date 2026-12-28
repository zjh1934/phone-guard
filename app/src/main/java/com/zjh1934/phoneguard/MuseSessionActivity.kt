package com.zjh1934.phoneguard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * R21：Muse 控制会话页（借鉴 RekanBridge 的「用户主动开会话 + 可一键 Stop」安全默认，MIT）。
 *
 * 只做三件事：开/关控制会话、管理与注册配对码、显示审计摘要。
 * 配对码默认遮住；显示时也不写日志、不回传；重新生成会立刻结束当前会话。
 * 界面里没有任何「控制手机」的动作，动作只在端上封闭原语程序里按守卫执行。
 */
class MuseSessionActivity : AppCompatActivity() {

    private var codeVisible = false
    private val stateListener: (Boolean) -> Unit = { _ -> runOnUiThread { render() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_muse_session)
        findViewById<View>(R.id.museBack).setOnClickListener { finish() }
        findViewById<View>(R.id.museToggle).setOnClickListener {
            Haptic.tap(this)
            if (MuseSession.active) {
                MuseChannel.stopLoop()
                LocalLog.write(this, LocalLog.Layer.GUARD, "Muse 控制会话：用户点了停止")
            } else {
                MuseSession.start()
                setResultText(getString(R.string.muse_registering))
                Thread {
                    // R24：注册结果回显到页面，不再静默跳过；注册失败也照常开轮询，
                    // 服务端稍后恢复时 4 秒一轮会自动接上，用户不必再点一次。
                    val text = MuseChannel.register(this@MuseSessionActivity)
                    runOnUiThread { if (!isFinishing && !isDestroyed) setResultText(text) }
                    MuseChannel.startLoop(this@MuseSessionActivity)
                }.apply { isDaemon = true; name = "anshou-muse-register" }.start()
                LocalLog.write(this, LocalLog.Layer.GUARD, "Muse 控制会话：用户主动开启")
            }
            render()
        }
        findViewById<View>(R.id.museShowCode).setOnClickListener {
            codeVisible = !codeVisible
            render()
        }
        findViewById<View>(R.id.museRegen).setOnClickListener {
            Haptic.key(this)
            MusePairing.regenerate(this)
            codeVisible = false
            setResultText(getString(R.string.muse_code_regen_done))
            render()
        }
        findViewById<View>(R.id.museShellSwitch).setOnClickListener {
            Haptic.tap(this)
            MuseShellSwitch.set(this, !MuseShellSwitch.enabled(this))
            render()
        }
        findViewById<View>(R.id.museRegister).setOnClickListener {
            setResultText(getString(R.string.muse_registering))
            Thread {
                val text = MuseChannel.register(this@MuseSessionActivity)
                runOnUiThread { if (!isFinishing && !isDestroyed) setResultText(text) }
            }.apply { isDaemon = true }.start()
        }
        findViewById<View>(R.id.museProbe).setOnClickListener {
            setResultText(getString(R.string.muse_probe_running))
            Thread {
                val text = MuseChannel.diagnose(this@MuseSessionActivity) + "\n\n" +
                    MuseChannel.probe(this@MuseSessionActivity)
                runOnUiThread { if (!isFinishing && !isDestroyed) setResultText(text) }
            }.apply { isDaemon = true; name = "anshou-muse-probe" }.start()
        }
        // R26：配对码 / CLI 配对指令 / 自检结果一键复制。内容只进剪贴板，不进日志、不回显。
        findViewById<View>(R.id.museCopyCode).setOnClickListener {
            copyText(MusePairing.code(this))
        }
        findViewById<View>(R.id.museCopyCli).setOnClickListener {
            copyText(cliPairCommand())
        }
        findViewById<View>(R.id.museCopyResult).setOnClickListener {
            val text = findViewById<TextView>(R.id.museResult).text?.toString().orEmpty()
            if (text.isBlank() || text == getString(R.string.muse_probe_running)) {
                Toast.makeText(this, getString(R.string.muse_copy_empty), Toast.LENGTH_SHORT).show()
            } else copyText(text)
        }
        MuseSession.addListener(stateListener)
        render()
    }

    override fun onDestroy() {
        MuseSession.removeListener(stateListener)
        super.onDestroy()
    }

    private fun setResultText(text: String) {
        findViewById<TextView>(R.id.museResult).text = text
    }

    /** CLI 配对指令：粘贴到守护方终端即可，relay 与端上当前通道地址一致，不写死域名 */
    private fun cliPairCommand(): String {
        val relay = ChannelConfig.url(this).trimEnd('/')
        return "./tools/muse_ctl.py pair \"${MusePairing.code(this)}\" --relay $relay"
    }

    private fun copyText(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (cm == null) {
            Toast.makeText(this, getString(R.string.muse_copy_failed), Toast.LENGTH_SHORT).show()
            return
        }
        cm.setPrimaryClip(ClipData.newPlainText("anshou-muse", text))
        Toast.makeText(this, getString(R.string.muse_copied), Toast.LENGTH_SHORT).show()
    }

    private fun render() {
        val on = MuseSession.active
        val pill = findViewById<TextView>(R.id.museStatusPill)
        pill.text = getString(if (on) R.string.muse_status_on else R.string.muse_status_off)
        pill.setBackgroundResource(
            if (on) R.drawable.bg_status_pill_ready else R.drawable.bg_status_pill_hint,
        )
        pill.setTextColor(getColor(if (on) R.color.status_ready else R.color.status_hint))
        findViewById<Button>(R.id.museToggle).text =
            getString(if (on) R.string.muse_btn_stop else R.string.muse_btn_start)
        findViewById<Button>(R.id.museShellSwitch).text = getString(
            if (MuseShellSwitch.enabled(this)) R.string.muse_shell_on else R.string.muse_shell_off,
        )
        findViewById<TextView>(R.id.museCode).text =
            if (codeVisible) MusePairing.code(this) else getString(R.string.muse_code_hidden)
        // 审计摘要只读指令层最近若干条，日志里本来就只有命令类型与结果码，没有内容
        val lines = LocalLog.instructionLines(this)
            .filter { it.contains("Muse") }
            .take(5)
        findViewById<TextView>(R.id.museAudit).text =
            if (lines.isEmpty()) getString(R.string.muse_audit_empty) else lines.joinToString("\n")
    }
}
