package com.zjh1934.phoneguard

import android.content.Context

/**
 * B 项：状态页「琳琳的话」数据源。
 *
 * 当前用本地占位数据；字段按 IA-DRAFT 的「琳琳下发留言 / 昨夜守护日记摘要」预留，
 * 后续由签名指令通道写入 message_id / text / sent_at / kind，端侧只读展示，
 * 哥哥在此页不做任何设置。未下发文案用人话，不出现「占位」「规划态」字样。
 */
object LinlinWords {

    private const val PREF_NAME = "linlin_words"
    private const val KEY_MESSAGE_ID = "message_id"
    private const val KEY_TEXT = "text"
    private const val KEY_SENT_AT = "sent_at"
    private const val KEY_KIND = "kind"
    private const val KEY_UNREAD = "unread"

    data class Message(val messageId: String, val text: String, val sentAt: String, val kind: String, val unread: Boolean)

    /** 本地占位：通道下发前的一句人话 */
    private const val LOCAL_TEXT = "今天也在好好守着你，早点休息，别熬太晚。"

    fun read(context: Context): Message {
        val p = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return Message(
            messageId = p.getString(KEY_MESSAGE_ID, "") ?: "",
            text = p.getString(KEY_TEXT, "")?.takeIf { it.isNotBlank() } ?: LOCAL_TEXT,
            sentAt = p.getString(KEY_SENT_AT, "") ?: "",
            kind = p.getString(KEY_KIND, "local") ?: "local",
            unread = p.getBoolean(KEY_UNREAD, false),
        )
    }

    /** 通道下发入口预留：写入留言并置未读，G 项蓝球粉点读此状态 */
    fun applyDownlink(context: Context, messageId: String, text: String, sentAt: String, kind: String) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_MESSAGE_ID, messageId)
            .putString(KEY_TEXT, text)
            .putString(KEY_SENT_AT, sentAt)
            .putString(KEY_KIND, kind)
            .putBoolean(KEY_UNREAD, true)
            .apply()
        LocalLog.write(context, LocalLog.Layer.GUARD, "琳琳的话：收到下发留言（内容不记日志、不回显）")
    }

    fun markRead(context: Context) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_UNREAD, false).apply()
    }
}
