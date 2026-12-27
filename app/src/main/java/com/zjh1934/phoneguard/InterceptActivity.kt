package com.zjh1934.phoneguard

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/** 安守提示页：娱乐应用被拦截时由无障碍服务拉起；只做查看、申请与口令豁免。 */
class InterceptActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PACKAGE = "blocked_package"
        const val EXTRA_REASON = "blocked_reason"
        const val EXTRA_TEST = "test_intercept"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_intercept)

        val pkg = intent.getStringExtra(EXTRA_PACKAGE) ?: ""
        val isTest = intent.getBooleanExtra(EXTRA_TEST, false)
        val reason = intent.getStringExtra(EXTRA_REASON)
        val label = if (pkg.isEmpty()) "" else EntertainmentApps.labelOf(this, pkg)
        val shown = if (pkg.isEmpty()) {
            getString(R.string.today_guard_no_exempt)
        } else if (label == pkg) {
            pkg
        } else {
            "$label（$pkg）"
        }
        findViewById<TextView>(R.id.interceptApp).text =
            getString(R.string.intercept_app, shown)
        findViewById<TextView>(R.id.interceptTitle).text = getString(
            if (isTest) R.string.intercept_test_title else R.string.intercept_title,
        )
        findViewById<TextView>(R.id.interceptReason).text = getString(
            R.string.intercept_reason,
            reason ?: GuardRules.evaluate(this).reason,
        )
        if (isTest) {
            LocalLog.write(this, LocalLog.Layer.GUARD, "测试拦截：安守提示页已弹出")
        }
        refreshRemaining()

        findViewById<Button>(R.id.interceptRequest).setOnClickListener {
            LocalLog.write(this, LocalLog.Layer.INSTRUCTION, "申请解锁 · 拦截页提交")
            Toast.makeText(this, getString(R.string.intercept_request_done), Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.interceptPasscode).setOnClickListener { showPasscodeDialog() }
    }

    private fun refreshRemaining() {
        findViewById<TextView>(R.id.interceptRemaining).text =
            if (PrivilegePass.isExempt(this)) {
                getString(R.string.intercept_remaining_exempt, PrivilegePass.remainingMinutes(this))
            } else {
                getString(R.string.intercept_remaining_none)
            }
    }

    /** 拦截页可输入特权口令：本地规则通过即临时豁免 30 分钟并放行 */
    private fun showPasscodeDialog() {
        val input = EditText(this).apply {
            hint = getString(R.string.passcode_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setPadding(32, 24, 32, 8)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.passcode_title)
            .setView(input)
            .setPositiveButton(R.string.passcode_submit) { _, _ ->
                val result = PrivilegePass.verify(input.text.toString())
                if (result.accepted) {
                    PrivilegePass.grant(this, result)
                    Toast.makeText(this, getString(R.string.passcode_ok), Toast.LENGTH_SHORT).show()
                    refreshRemaining()
                    finish()
                } else {
                    LocalLog.write(this, LocalLog.Layer.GUARD, "特权口令校验未通过：${result.reason}")
                    Toast.makeText(this, getString(R.string.passcode_bad), Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setGravity(Gravity.BOTTOM)
            dialog.window?.setBackgroundDrawableResource(R.drawable.bg_sheet)
        }
        dialog.show()
    }
}
