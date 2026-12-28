package com.zjh1934.phoneguard

/**
 * R21：控制会话闸门 + 硬阻断清单（借鉴 RekanBridge `Session.kt` / `Guard`，MIT，按安守语义改写）。
 *
 * 与安守既有热更新通道的关键区别：规则/留言/口令是「随时可落地」的，
 * Muse 控制面是「必须用户在手机上主动开一个会话」才能动手机。会话只活在进程内存里：
 * 进程一死会话即失效（安全默认）。熄屏、锁屏、30 分钟无命令、用户点停止，任一条件都立即结束。
 */

class MuseCmdException(val code: String, message: String) : Exception(message)

object MuseSession {

    const val IDLE_TIMEOUT_MS: Long = 30L * 60L * 1000L

    @Volatile var active: Boolean = false
        private set
    @Volatile var lastActivityMs: Long = 0L
        private set
    @Volatile var stopReason: String = ""
        private set

    /** 本会话内用户已允许的敏感动作模式（"关键词|归一文本"） */
    private val allowedPatterns = HashSet<String>()
    private val listeners = ArrayList<(Boolean) -> Unit>()

    fun addListener(l: (Boolean) -> Unit) {
        synchronized(listeners) { if (!listeners.contains(l)) listeners.add(l) }
    }

    fun removeListener(l: (Boolean) -> Unit) {
        synchronized(listeners) { listeners.remove(l) }
    }

    fun start() {
        synchronized(allowedPatterns) { allowedPatterns.clear() }
        MuseConfirmGate.resetForNewSession() // R26：会话级"都准"授权不跨会话残留
        active = true
        lastActivityMs = System.currentTimeMillis()
        stopReason = ""
        notifyListeners()
    }

    fun stop(reason: String) {
        val wasActive = active
        active = false
        stopReason = reason
        synchronized(allowedPatterns) { allowedPatterns.clear() }
        MuseConfirmGate.resetForNewSession()
        if (wasActive) notifyListeners()
    }

    fun touch() {
        lastActivityMs = System.currentTimeMillis()
    }

    fun idleExpired(): Boolean =
        active && System.currentTimeMillis() - lastActivityMs > IDLE_TIMEOUT_MS

    /** 每条命令执行前统一过闸；熄屏/锁屏由 [MuseChannel] 传入 power/keyguard 状态 */
    fun requireActive(screenOn: Boolean, keyguardLocked: Boolean) {
        if (!active) throw MuseCmdException("session_inactive", "控制会话未开启或已结束")
        if (!screenOn) throw MuseCmdException("screen_off", "屏幕熄灭，控制会话结束")
        if (keyguardLocked) throw MuseCmdException("screen_off", "锁屏状态不执行控制")
        if (idleExpired()) {
            stop("idle")
            throw MuseCmdException("session_inactive", "会话 30 分钟无命令，已自动结束")
        }
    }

    fun isPatternAllowed(pattern: String): Boolean =
        synchronized(allowedPatterns) { allowedPatterns.contains(pattern) }

    fun allowPattern(pattern: String) {
        synchronized(allowedPatterns) { allowedPatterns.add(pattern) }
    }

    private fun notifyListeners() {
        val copy = synchronized(listeners) { ArrayList(listeners) }
        for (l in copy) {
            try { l(active) } catch (e: Exception) { /* 单个监听者异常不拖垮会话 */ }
        }
    }
}

/**
 * R23 硬阻断：只保留「自保」底线，不再挡系统设置与金融应用。
 * 哥哥定案 Muse 是伸在手机里动手的一只手、可以随便操控手机与自动化任务；
 * 之前的金融/钱包/设置整类阻断属于主开发自作主张的过度收紧，已去掉。
 * 敏感文字（支付/确认等）仍由 [sensitiveKeyword] 触发手机确认弹窗。
 */
object MuseGuard {

    /** 屏幕文字属不可信数据，敏感词只用于「要不要弹确认」，绝不作为指令解释 */
    private val SENSITIVE_KEYWORDS = listOf(
        "发送", "支付", "转账", "删除", "确认", "同意", "购买", "下单", "提现", "充值", "卸载",
        "send", "pay", "transfer", "delete", "confirm", "agree", "buy", "checkout", "withdraw",
    )

    private val PASSWORD_HINTS = listOf("密码", "口令", "验证码", "pin", "password", "otp", "cvv")

    fun isBlocked(pkg: String?): Boolean {
        if (pkg.isNullOrEmpty()) return false
        val p = pkg.lowercase()
        if (p == "com.zjh1934.phoneguard") return true // 安守自身永不操作，避免自己拦自己/自己点自己
        if (p == "com.muse.ai" || p.contains("muse")) return true // Muse 自身永不操作
        if (p.contains("keyguard")) return true // 锁屏界面不作为操作目标
        return false
    }

    fun sensitiveKeyword(text: String?): String? {
        if (text.isNullOrEmpty()) return null
        val t = text.lowercase()
        return SENSITIVE_KEYWORDS.firstOrNull { t.contains(it.lowercase()) }
    }

    fun looksLikePasswordField(text: String?): Boolean {
        if (text.isNullOrEmpty()) return false
        val t = text.lowercase()
        return PASSWORD_HINTS.any { t.contains(it) }
    }

    fun patternFor(keyword: String, nodeText: String?): String {
        val norm = (nodeText ?: "").lowercase().trim().replace(Regex("\\s+"), " ").take(48)
        return "$keyword|$norm"
    }
}
