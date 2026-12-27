package com.zjh1934.phoneguard

/**
 * R21：可选 shell 通道的拒绝清单（借鉴 RekanBridge `ShellGuard.kt`，MIT，按安守包名改写）。
 *
 * 主闸门仍是「手机上的逐命令确认」；这份清单是确认之前的保守过滤：
 * 凭据、别的应用私有数据、破坏性系统命令，连确认弹窗都不该出现。
 * 纯 JVM，可宿主机单测。
 */
object MuseShellGuard {

    const val MAX_COMMAND_BYTES = 2048
    const val MAX_OUTPUT_BYTES = 64 * 1024
    const val DEFAULT_TIMEOUT_SEC = 30
    const val MAX_TIMEOUT_SEC = 60

    private val CREDENTIAL_PATTERNS = listOf(
        "keystore", ".jks", "keystore.properties", "shared_prefs", "local.properties",
        "anshou_token", "am1.", "pairing", "androidkeystore",
        "/data/data/com.zjh1934.phoneguard", "sign_key", "report_sign_key", "admin_sign_key",
    )

    private val DESTRUCTIVE_PATTERNS = listOf(
        "rm -rf /", "rm -rf /*", "mkfs", "dd if=", "dd of=", ">/dev/",
        "reboot", "factory", "wipe", "pm uninstall", "pm clear",
        "enabled_accessibility_services", "su -c", "su root",
    )

    private val OTHER_PRIVATE_DATA = Regex("""/data/(?:data|user/\d+)/([a-zA-Z0-9_.]+)""")

    /** 返回拒绝原因；null 表示可继续走「手机上确认」 */
    fun denyReason(cmd: String): String? {
        if (cmd.isBlank()) return "空命令"
        if (cmd.toByteArray(Charsets.UTF_8).size > MAX_COMMAND_BYTES) return "命令超过 $MAX_COMMAND_BYTES 字节"
        for (ch in cmd) {
            val c = ch.code
            if ((c < 0x20 && ch != '\t') || c in 0x202A..0x202E || c in 0x2066..0x2069) {
                return "命令含控制字符或双向控制符"
            }
        }
        val lower = cmd.lowercase()
        for (p in CREDENTIAL_PATTERNS) if (lower.contains(p)) return "命令触碰凭据（$p）"
        for (p in DESTRUCTIVE_PATTERNS) if (lower.contains(p)) return "破坏性或禁用命令（$p）"
        for (m in OTHER_PRIVATE_DATA.findAll(lower)) {
            val pkg = m.groupValues[1]
            if (pkg != "com.zjh1934.phoneguard") return "命令触碰别的应用私有数据（$pkg）"
        }
        return null
    }

    fun clampTimeout(sec: Int): Int =
        if (sec <= 0) DEFAULT_TIMEOUT_SEC else sec.coerceIn(1, MAX_TIMEOUT_SEC)

    /** 按 UTF-8 字节安全截断输出，返回 (文本, 是否截断) */
    fun truncateOutput(text: String, maxBytes: Int = MAX_OUTPUT_BYTES): Pair<String, Boolean> {
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size <= maxBytes) return text to false
        var end = maxBytes
        while (end > 0 && (bytes[end - 1].toInt() and 0xC0) == 0x80) end--
        if (end > 0) {
            val lead = bytes[end - 1].toInt() and 0xFF
            val need = when {
                lead >= 0xF0 -> 4
                lead >= 0xE0 -> 3
                lead >= 0xC0 -> 2
                else -> 1
            }
            if (need > 1) end -= 1
        }
        return String(bytes, 0, end, Charsets.UTF_8) to true
    }
}
