package com.zjh1934.phoneguard

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 本地日志系统：指令 / 守护 / 崩溃三层，写入应用私有目录 filesDir/logs/。
 * 按天分文件（层-yyyy-MM-dd.log），环形保留最近 14 天；导出时按层合并为文本。
 * 日志写入失败不影响主流程。
 */
object LocalLog {

    enum class Layer(val tag: String) {
        INSTRUCTION("instruction"),
        GUARD("guard"),
        CRASH("crash"),
    }

    const val KEEP_DAYS = 14

    private val nameRegex = Regex("(instruction|guard|crash)-(\\d{4}-\\d{2}-\\d{2})\\.log")

    /** SimpleDateFormat 非线程安全、多路径并发写同一文件：写操作串行化 + 格式局部创建（v0.1.15） */
    private val writeLock = Any()
    private fun dayText(now: Date): String = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(now)
    private fun fullText(now: Date): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(now)

    private fun dir(context: Context): File =
        File(context.filesDir, "logs").apply { if (!exists()) mkdirs() }

    private fun fileOf(context: Context, layer: Layer, day: String): File =
        File(dir(context), "${layer.tag}-$day.log")

    fun write(context: Context, layer: Layer, message: String) {
        synchronized(writeLock) {
            runCatching {
                val now = Date()
                val line = "${fullText(now)} [${layer.tag}] ${message.replace('\n', ' ')}\n"
                fileOf(context, layer, dayText(now)).appendText(line)
            }
        }
    }

    /** 环形保留：清理 14 天窗口之外的日志文件 */
    fun trim(context: Context) {
        runCatching {
            val cutoff = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -KEEP_DAYS) }.time
            val cutoffDay = dayText(cutoff)
            dir(context).listFiles()?.forEach { f ->
                val match = nameRegex.matchEntire(f.name) ?: return@forEach
                if (match.groupValues[2] < cutoffDay) f.delete()
            }
        }
    }

    data class Summary(val totalLines: Int, val perLayer: Map<String, Int>, val recent: List<String>)

    /** 守护日志摘要：三层行数 + 最近若干条，供回传 JSON 使用 */
    fun summary(context: Context, recentLimit: Int = 20): Summary {
        val perLayer = LinkedHashMap<String, Int>()
        val all = mutableListOf<String>()
        Layer.values().forEach { layer ->
            val files = runCatching {
                dir(context).listFiles()
                    ?.filter { it.name.startsWith(layer.tag + "-") && it.name.endsWith(".log") }
                    ?.sortedBy { it.name } ?: emptyList()
            }.getOrDefault(emptyList())
            val lines = files.flatMap { f -> runCatching { f.readLines() }.getOrDefault(emptyList()) }
                .filter { it.isNotBlank() }
            perLayer[layer.tag] = lines.size
            all.addAll(lines)
        }
        // v0.1.15：按日志行首时间戳跨层排序，"最近 N 条"不再是按层拼接后的尾部
        val recent = all.sortedWith(compareBy<String> { line ->
            runCatching {
                java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA)
                    .parse(line.take(19))?.time ?: 0L
            }.getOrDefault(0L)
        }.thenBy { it }).takeLast(recentLimit)
        return Summary(all.size, perLayer, recent)
    }

    /** 指令层全部记录，最新在前 */
    fun instructionLines(context: Context): List<String> {
        val lines = mutableListOf<String>()
        runCatching {
            val files = dir(context).listFiles()
                ?.filter { it.name.startsWith("instruction-") && it.name.endsWith(".log") }
                ?.sortedBy { it.name } ?: emptyList()
            files.forEach { lines.addAll(it.readLines().filter { line -> line.isNotBlank() }) }
        }
        return lines.asReversed()
    }

    /** 导出文本：三层日志按层分节合并 */
    fun exportText(context: Context): String {
        val sb = StringBuilder()
        sb.append("安守 本地日志导出\n")
        sb.append("导出时间：").append(fullText(Date())).append('\n')
        sb.append("保留范围：最近 ").append(KEEP_DAYS).append(" 天\n")
        Layer.values().forEach { layer ->
            sb.append('\n').append("==== ").append(layer.tag).append(" ====\n")
            val files = runCatching {
                dir(context).listFiles()
                    ?.filter { it.name.startsWith(layer.tag + "-") && it.name.endsWith(".log") }
                    ?.sortedBy { it.name } ?: emptyList()
            }.getOrDefault(emptyList())
            if (files.isEmpty()) {
                sb.append("（无记录）\n")
            } else {
                files.forEach { f -> runCatching { sb.append(f.readText()) } }
            }
        }
        return sb.toString()
    }
}
