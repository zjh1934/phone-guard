package com.zjh1934.phoneguard

import java.io.File
import java.util.Base64

/**
 * R21：按 cmd_id 的 at-most-once 执行去重（借鉴 RekanBridge `Dedup.kt`，MIT）。
 *
 * 中继「取命令时不删、收到结果才删」，网络一抖同一条命令会重投；
 * 控制动作不是幂等的（点一下、输一段字、开一次应用），重投不能变成执行两次。
 * in-progress 标记必须写在执行之前：进程中途死掉后重投，宁可回「可能已执行」也不再动手机。
 * 缓存落在应用私有文件，进程重启后仍有效；纯 JVM 逻辑，便于宿主机单测。
 */
class CommandDedup(
    private val file: File,
    private val maxEntries: Int = 50,
    private val maxBytes: Long = 4_000_000L,
) {

    sealed class Lookup {
        object Miss : Lookup()
        object InProgress : Lookup()
        data class Hit(val resultJson: String) : Lookup()
    }

    /** cmd_id -> 结果 JSON；null 表示 in-progress 标记。插入顺序即淘汰顺序 */
    private val entries = LinkedHashMap<String, String?>()

    init { load() }

    @Synchronized
    fun lookup(cmdId: String): Lookup {
        if (!entries.containsKey(cmdId)) return Lookup.Miss
        val v = entries[cmdId]
        return if (v == null) Lookup.InProgress else Lookup.Hit(v)
    }

    @Synchronized
    fun markInProgress(cmdId: String) {
        entries.remove(cmdId)
        entries[cmdId] = null
        evict()
        persist()
    }

    @Synchronized
    fun storeResult(cmdId: String, resultJson: String) {
        entries.remove(cmdId)
        entries[cmdId] = resultJson
        evict()
        persist()
    }

    @Synchronized
    fun remove(cmdId: String) {
        if (entries.containsKey(cmdId)) {
            entries.remove(cmdId)
            persist()
        }
    }

    @Synchronized
    fun size(): Int = entries.size

    private fun totalBytes(): Long = entries.values.sumOf { (it?.length ?: 0).toLong() }

    private fun evict() {
        while (entries.size > maxEntries || totalBytes() > maxBytes) {
            val victim = entries.entries.firstOrNull { it.value != null }?.key ?: return
            entries.remove(victim)
        }
    }

    private fun load() {
        try {
            if (!file.exists()) return
            val dec = Base64.getDecoder()
            file.readLines(Charsets.UTF_8).forEach { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) return@forEach
                val id = line.substring(0, tab)
                val rest = line.substring(tab + 1)
                entries[id] = if (rest == "-") null
                    else String(dec.decode(rest), Charsets.UTF_8)
            }
            evict()
        } catch (e: Exception) {
            entries.clear() // 文件损坏时宁可丢去重，也不能让控制面起不来
        }
    }

    private fun persist() {
        try {
            val enc = Base64.getEncoder()
            val sb = StringBuilder()
            for ((id, result) in entries) {
                sb.append(id).append('\t')
                sb.append(if (result == null) "-" else enc.encodeToString(result.toByteArray(Charsets.UTF_8)))
                sb.append('\n')
            }
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(sb.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(sb.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        } catch (e: Exception) { /* 落盘失败不影响进程内去重 */ }
    }
}

/** 哪些结果值得缓存：执行前就被状态拒绝的属瞬态，重投时重新判定；执行过的一律缓存 */
object DedupPolicy {

    // R23：特权通道未就绪/未授权属配置态拒绝，开好后同 cmd_id 重投应重新判定
    private val TRANSIENT = setOf(
        "session_inactive", "screen_off", "a11y_off", "shell_disabled", "shizuku_not_ready",
    )

    fun isCacheable(type: String, ok: Boolean, errorCode: String?): Boolean {
        if (type == "status" || type == "cancel") return false
        if (ok) return true
        return errorCode !in TRANSIENT
    }

    fun participates(type: String): Boolean = type != "status" && type != "cancel"
}
