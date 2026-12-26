package com.zjh1934.phoneguard

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * M1+M2 起步：单 Activity 自检页占位。
 * 只展示骨架信息，不承载任何业务逻辑、不申请权限、不访问网络。
 */
class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<TextView>(R.id.selfCheckText).text = buildSelfCheckText()
    }

    private fun buildSelfCheckText(): String = buildString {
        appendLine("phone-guard · 工程骨架自检页")
        appendLine("阶段：M1+M2 起步 / 仅骨架，无业务代码")
        appendLine()
        appendLine("包名：$packageName")
        appendLine("版本：${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("构建类型：${BuildConfig.BUILD_TYPE}")
        appendLine()
        appendLine("组件接入状态（本轮全部为占位）")
        appendLine("[ ] Shizuku 守护通道")
        appendLine("[ ] 无障碍服务")
        appendLine("[ ] UsageStats 采集")
        appendLine("[ ] 设备管理员")
        appendLine("[ ] Workers 实时指令中继")
        appendLine("[ ] ntfy 唤醒通道")
        appendLine("[ ] 邮件兜底")
        appendLine("[ ] 私有仓状态归档")
        appendLine("[ ] 指令全签名 / 规则包验签回滚")
        appendLine()
        appendLine("构建：GitHub Actions CI → debug APK artifact")
        appendLine("覆盖安装保数据：固定包名 + 固定签名（发布签名待后续接入）")
    }
}
