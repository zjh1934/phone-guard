package com.zjh1934.phoneguard.core

/** 认出「对外动作」的按钮：发消息、投递、下单、付款、删除。AI 在后台屏点到这些要机主确认。 */
object Outbound {
    private val WORDS = listOf(
        "发送", "投递", "立即沟通", "打招呼", "立即申请", "提交", "下单", "立即购买", "购买",
        "立即支付", "确认支付", "确认付款", "付款", "支付", "转账", "发布", "发表", "删除",
        "注销", "退出登录", "解绑", "send", "submit", "pay", "delete",
    )

    /** 按钮文字命中时返回命中的词。长段正文不算（超过 14 个字按内容处理）。 */
    fun risky(labels: List<String>): String? {
        for (raw in labels) {
            val label = raw.trim().lowercase()
            if (label.isEmpty() || label.length > 14) continue
            WORDS.firstOrNull { it in label }?.let { return raw.trim() }
        }
        return null
    }
}
