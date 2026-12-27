package com.zjh1934.phoneguard

import android.content.Context

/**
 * 指令页人话喂给层：把指令层裸日志（`时间 [instruction] 内容`）翻成
 * 「时间 / 做了什么 / 结果」三段的中文卡片，并把同类记录合并计数。
 * 界面不再出现 `[instruction]` 等英文标记，也不再直接铺原始日志行。
 */
object InstructionFeed {

    enum class Tone { READY, PENDING, HINT }

    data class Item(
        val time: String,
        val action: String,
        val result: String,
        val shortResult: String,
        val tone: Tone,
        val count: Int,
        val icon: String,
        val latestAt: Long,
    )

    private val lineRegex = Regex("^(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2})\\s*\\[([a-z]+)\\]\\s*(.*)$")
    private val bracketTag = Regex("\\[[A-Za-z0-9_-]+\\]")

    /** 已知语义 → 中文「做了什么 / 结果 / 短标签 / 色调 / 图标字」 */
    private fun classify(message: String): List<String> = when {
        message.contains("申请解锁") ->
            listOf("申请解锁", "已提交给守护方，等批准", "已提交", "READY", "申")
        message.contains("导入签名指令包：验签通过") ->
            listOf("导入指令包", "验签通过，规则已更新", "已生效", "READY", "令")
        message.contains("导入签名指令包：拒绝") ->
            listOf("导入指令包", "验签未通过，已拒绝且规则不变", "已拒绝", "PENDING", "令")
        message.contains("指令包已应用规则") ->
            listOf("规则更新", "模式、阈值与专注时段已生效", "已生效", "READY", "规")
        message.contains("指令包更新娱乐名单") ->
            listOf("名单更新", "补充调整名单已改动", "已生效", "READY", "名")
        message.contains("使用口令") ->
            listOf("使用口令匣口令", "按范围与时长放行，已归档", "已放行", "READY", "口")
        message.contains("导入口令文本") ->
            listOf("导入口令文本", "口令已入匣，可一键使用", "已入匣", "READY", "口")
        message.contains("口令") && message.contains("归档") ->
            listOf("口令归档", "临期或已用口令已移入归档", "已归档", "HINT", "口")
        else -> listOf(
            humanize(message).ifBlank { "收到一条指令" },
            "已记录到本地指令日志",
            "已记录",
            "HINT",
            "令",
        )
    }

    /** 去掉英文标记与内部键名，避免界面出现裸英文日志 */
    private fun humanize(raw: String): String = raw
        .replace(bracketTag, "")
        .replace(Regex("\\b(instruction|guard|crash|schema|seq|nonce|payload|ok|true|false)\\b", RegexOption.IGNORE_CASE), "")
        .replace(Regex("[|=_]{2,}"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(28)

    /** 解析时间；取不到时用空串由界面显示「本地记录」 */
    private fun parse(line: String): Triple<String, String, Long>? {
        val m = lineRegex.find(line) ?: return Triple("", humanize(line), 0L)
        val time = m.groupValues[1]
        val message = m.groupValues[3]
        val at = runCatching {
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA)
                .parse(time)?.time ?: 0L
        }.getOrDefault(0L)
        return Triple(time.take(16), message, at)
    }

    /** 同类（同一「做了什么 + 结果」）合并计数，最新在前，最多保留 maxGroups 组 */
    fun build(context: Context, maxGroups: Int = 30): List<Item> {
        data class Acc(
            var time: String, var action: String, var result: String,
            var short: String, var tone: Tone, var icon: String,
            var count: Int, var latestAt: Long,
        )
        val acc = LinkedHashMap<String, Acc>()
        LocalLog.instructionLines(context).forEach { line ->
            val (time, message, at) = parse(line) ?: return@forEach
            val c = classify(message)
            val tone = runCatching { Tone.valueOf(c[3]) }.getOrDefault(Tone.HINT)
            val key = "${c[0]}|${c[1]}"
            val a = acc[key]
            if (a == null) {
                acc[key] = Acc(time.ifBlank { "本地记录" }, c[0], c[1], c[2], tone, c[4], 1, at)
            } else {
                a.count++
                if (at >= a.latestAt) {
                    a.latestAt = at
                    a.time = time.ifBlank { "本地记录" }
                }
            }
        }
        return acc.values.sortedByDescending { it.latestAt }.take(maxGroups).map { a ->
            Item(a.time, a.action, a.result, a.short, a.tone, a.count, a.icon, a.latestAt)
        }
    }
}
