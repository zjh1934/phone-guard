package com.zjh1934.phoneguard

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * 口令匣页面：未使用口令卡片列（范围 / 时长 / 有效期 / 获得原因，一键使用）、
 * 已用与过期归档、临过期提醒；本地导入口令文本入匣，云端下发下轮接。
 * 卡片与状态胶囊按 docs/UI_SPEC.md 统一 24dp 白卡、36dp 图标块、17/15/13sp 字号。
 */
class PasscodeVaultActivity : AppCompatActivity() {

    companion object {
        private const val REQUEST_CODE_IMPORT_TEXT = 2201
    }

    private var showArchive = false
    private val dp: Float get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_passcode_vault)
        findViewById<View>(R.id.vaultBack).setOnClickListener { finish() }
        findViewById<Button>(R.id.vaultImport).setOnClickListener { showImportDialog() }
        findViewById<View>(R.id.vaultChipUnused).setOnClickListener { select(false) }
        findViewById<View>(R.id.vaultChipArchive).setOnClickListener { select(true) }
        select(false)
    }

    private fun select(archive: Boolean) {
        showArchive = archive
        val unused = findViewById<TextView>(R.id.vaultChipUnused)
        val archived = findViewById<TextView>(R.id.vaultChipArchive)
        unused.setBackgroundResource(if (archive) R.drawable.bg_chip else R.drawable.bg_chip_selected)
        archived.setBackgroundResource(if (archive) R.drawable.bg_chip_selected else R.drawable.bg_chip)
        unused.setTextColor(getColor(if (archive) R.color.text_secondary else R.color.tab_text_selected))
        archived.setTextColor(getColor(if (archive) R.color.tab_text_selected else R.color.text_secondary))
        render()
    }

    private fun render() {
        PasscodeVault.refreshStates(this)
        renderReminder()
        val list = findViewById<LinearLayout>(R.id.vaultList)
        list.removeAllViews()
        val items = if (showArchive) PasscodeVault.archive(this) else PasscodeVault.unused(this)
        findViewById<TextView>(R.id.vaultSectionTitle).text = getString(
            if (showArchive) R.string.vault_section_archive else R.string.vault_section_unused,
            items.size,
        )
        val empty = findViewById<TextView>(R.id.vaultEmpty)
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        empty.text = getString(
            if (showArchive) R.string.vault_empty_archive else R.string.vault_empty_unused,
        )
        items.forEach { e -> list.addView(cardOf(e)) }
    }

    /** 临过期提醒：3 天内到期的未使用卡，写清张数与第一张的人话标题 */
    private fun renderReminder() {
        val soon = PasscodeVault.expiringSoon(this)
        val card = findViewById<View>(R.id.vaultReminderCard)
        card.visibility = if (soon.isEmpty()) View.GONE else View.VISIBLE
        if (soon.isEmpty()) return
        val first = soon.first()
        findViewById<TextView>(R.id.vaultReminderText).text =
            getString(R.string.vault_reminder_text, soon.size, first.title, first.reason)
    }

    /** 一张口令卡：图标块 + 「范围·时长」主标题 + 有效期/获得原因/防伪码 + 状态胶囊 + 一键使用 */
    private fun cardOf(e: PasscodeVault.Entry): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_row_card)
            setPadding((18 * dp).toInt(), (14 * dp).toInt(), (18 * dp).toInt(), (14 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, (10 * dp).toInt(), 0, 0) }
        }
        val icon = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                resources.getDimensionPixelSize(R.dimen.icon_block_size),
                resources.getDimensionPixelSize(R.dimen.icon_block_size),
            )
            setBackgroundResource(R.drawable.bg_icon_block)
            gravity = Gravity.CENTER
            text = when (e.scope) {
                PrivilegePass.SCOPE_ENTERTAINMENT -> "娱"
                PrivilegePass.SCOPE_SINGLE_APP -> "单"
                else -> "全"
            }
            setTextColor(getColor(R.color.tab_text_selected))
            textSize = 13f
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = (10 * dp).toInt() }
        }
        texts.addView(TextView(this).apply {
            text = e.title
            setTextColor(getColor(R.color.text_primary))
            textSize = 15f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        texts.addView(TextView(this).apply {
            text = getString(R.string.vault_card_scope, e.scopeText, PasscodeVault.validityText(e))
            setTextColor(getColor(R.color.text_secondary))
            textSize = 13f
        })
        texts.addView(TextView(this).apply {
            text = getString(R.string.vault_card_reason, e.reason)
            setTextColor(getColor(R.color.text_caption))
            textSize = 13f
        })
        texts.addView(TextView(this).apply {
            text = getString(R.string.vault_card_code, e.code)
            setTextColor(getColor(R.color.text_caption))
            textSize = 13f
        })
        val side = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        side.addView(TextView(this).apply {
            text = when {
                e.state == PasscodeVault.STATE_USED -> getString(R.string.vault_state_used)
                e.state == PasscodeVault.STATE_EXPIRED -> getString(R.string.vault_state_expired)
                else -> getString(R.string.vault_state_unused)
            }
            val ready = e.state == PasscodeVault.STATE_UNUSED
            setBackgroundResource(
                if (ready) R.drawable.bg_status_pill_ready else R.drawable.bg_status_pill_hint,
            )
            setTextColor(getColor(if (ready) R.color.status_ready else R.color.status_hint))
            textSize = 13f
            setPadding((10 * dp).toInt(), (5 * dp).toInt(), (10 * dp).toInt(), (5 * dp).toInt())
        })
        if (e.state == PasscodeVault.STATE_UNUSED) {
            side.addView(Button(this).apply {
                text = getString(R.string.vault_use)
                setBackgroundResource(R.drawable.bg_small_button)
                setTextColor(getColor(R.color.tab_text_selected))
                textSize = 13f
                setMinWidth(0)
                setMinimumWidth(0)
                setMinHeight(0)
                setMinimumHeight(0)
                setPadding((14 * dp).toInt(), (8 * dp).toInt(), (14 * dp).toInt(), (8 * dp).toInt())
                stateListAnimator = null
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = (8 * dp).toInt() }
                setOnClickListener {
                    Haptic.key(this@PasscodeVaultActivity) // 口令使用：关键动作双段震
                    val r = PasscodeVault.use(this@PasscodeVaultActivity, e.code)
                    Toast.makeText(this@PasscodeVaultActivity, r.message, Toast.LENGTH_LONG).show()
                    render()
                }
            })
        } else {
            side.addView(TextView(this).apply {
                text = PasscodeVault.archiveStateText(e)
                setTextColor(getColor(R.color.text_caption))
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = (8 * dp).toInt() }
            })
        }
        row.addView(icon)
        row.addView(texts)
        row.addView(side)
        return row
    }

    /** 导入口令文本：多行粘贴，或从文件选择器读 .txt；云端下发下轮接 */
    private fun showImportDialog() {
        val input = EditText(this).apply {
            hint = getString(R.string.vault_import_hint)
            setTextColor(getColor(R.color.text_primary))
            setHintTextColor(getColor(R.color.text_caption))
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 5
            maxLines = 10
            gravity = Gravity.TOP or Gravity.START
            setBackgroundResource(R.drawable.bg_search)
            setPadding((20 * dp).toInt(), (18 * dp).toInt(), (20 * dp).toInt(), (18 * dp).toInt())
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.vault_import_title)
            .setView(ScrollView(this).apply { addView(input) })
            .setPositiveButton(R.string.vault_import) { _, _ -> applyImport(input.text.toString()) }
            .setNeutralButton(R.string.vault_import_file) { _, _ -> pickTextFile() }
            .setNegativeButton(R.string.cancel, null)
            .create()
        makeCenteredDialog(dialog)
        dialog.show()
    }

    private fun pickTextFile() {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/plain", "application/json"))
        }
        runCatching { startActivityForResult(pick, REQUEST_CODE_IMPORT_TEXT) }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CODE_IMPORT_TEXT || resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        val text = runCatching {
            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (text == null) {
            Toast.makeText(this, getString(R.string.vault_import_read_failed), Toast.LENGTH_SHORT).show()
        } else {
            applyImport(text)
        }
    }

    private fun applyImport(text: String) {
        val r = PasscodeVault.importText(this, text)
        val msg = getString(
            R.string.vault_import_result, r.added, r.duplicate, r.invalid,
            r.reasons.firstOrNull() ?: getString(R.string.vault_import_no_error),
        )
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        select(false)
    }

    /** F 项：底部抽屉改居中弹窗卡（左右 inset 16dp + 白底 24dp 圆角），无底部滑入动画 */
    private fun makeCenteredDialog(dialog: AlertDialog) {
        dialog.setOnShowListener {
            dialog.window?.setGravity(Gravity.CENTER)
            dialog.window?.setBackgroundDrawableResource(R.drawable.bg_dialog_card)
        }
    }
}
