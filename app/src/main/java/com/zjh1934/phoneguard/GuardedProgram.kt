package com.zjh1934.phoneguard

/**
 * R21：L3 签名动作编排的核心护栏（借鉴 RekanBridge `ProgramParser.kt` / `GuardedRunner` / `Reflex3`，MIT）。
 *
 * 与上一轮 L3 边界建议对齐：
 * - 封闭原语枚举，无表达式、无变量、无跳转、无循环、无嵌套子流程、无可执行代码下发；
 * - 每步可带 expect / expect_after 守卫，守卫在「动作执行之前」求值，失败即停，不碰屏幕；
 * - 循环检测器拦「同一屏幕指纹 + 同一动作」重复；步数、总时长、单步超时都有硬上限；
 * - on_fail 只允许 stop；轨迹（fp_before / fp_after / 每步毫秒）为审计与后续技能回放留料。
 *
 * 纯 JVM，无 Android API，宿主可单测「守卫失败时动作绝不执行」。
 */

data class StepSpec(val index: Int, val op: String, val fields: Map<String, Any?>) {
    fun str(k: String): String? = (fields[k] as? String)?.takeIf { it.isNotBlank() }
    fun double(k: String): Double? = when (val v = fields[k]) {
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull()
        else -> null
    }
    fun long(k: String): Long? = when (val v = fields[k]) {
        is Number -> v.toLong()
        is String -> v.toLongOrNull()
        else -> null
    }
    fun has(k: String): Boolean = fields.containsKey(k)
}

/** 屏幕内容一律是不可信数据，不是指令 */
data class MuseScreenState(
    val pkg: String = "",
    val texts: List<String> = emptyList(),
    val fp: String = "",
    val sids: List<String> = emptyList(),
)

data class GuardSpec(val kind: String, val value: String, val sids: List<String> = emptyList(), val min: Double = 0.9)

class ProgramParseException(val stepIndex: Int, message: String) : Exception(message)

object GuardEval {
    private val KINDS = setOf("pkg", "text", "absent_text", "fp", "fp_fuzzy")

    /** 一个守卫对象必须恰好一个键；未知键直接拒绝，不做宽松忽略 */
    fun parse(raw: Any?): GuardSpec? {
        if (raw == null) return null
        val m = raw as? Map<*, *> ?: return null
        if (m.size != 1) return null
        val key = m.keys.first() as? String ?: return null
        if (key !in KINDS) return null
        if (key == "fp_fuzzy") {
            val spec = m[key] as? Map<*, *> ?: return null
            val sids = (spec["sids"] as? List<*>)?.mapNotNull { it as? String } ?: return null
            val min = (spec["min"] as? Number)?.toDouble() ?: 0.9
            if (sids.isEmpty() || min !in 0.5..1.0) return null
            return GuardSpec(key, "", sids, min)
        }
        val value = m[key] as? String ?: return null
        if (value.isBlank()) return null
        return GuardSpec(key, value)
    }

    fun eval(g: GuardSpec, s: MuseScreenState): Boolean = when (g.kind) {
        "pkg" -> s.pkg.equals(g.value, ignoreCase = true)
        "text" -> s.texts.any { it.contains(g.value, ignoreCase = true) }
        "absent_text" -> s.texts.none { it.contains(g.value, ignoreCase = true) }
        "fp" -> s.fp == g.value
        "fp_fuzzy" -> {
            if (s.sids.isEmpty() || g.sids.isEmpty()) false
            else {
                val a = s.sids.toSet(); val b = g.sids.toSet()
                val inter = a.intersect(b).size
                val union = a.union(b).size
                if (union == 0) false else inter.toDouble() / union.toDouble() >= g.min
            }
        }
        else -> false
    }
}

class LoopDetector {
    private val counts = HashMap<String, Int>()
    private val history = ArrayList<Map<String, Any?>>()

    /** 返回 true 表示已卡住：同一 (fp, action) 出现 >= 2 次 */
    fun record(fp: String, actionSig: String): Boolean {
        val key = "$fp|$actionSig"
        val n = (counts[key] ?: 0) + 1
        counts[key] = n
        history.add(mapOf("fp" to fp, "act" to actionSig, "n" to n))
        if (history.size > 30) history.removeAt(0)
        return n >= 2
    }

    fun historyMaps(): List<Map<String, Any?>> = ArrayList(history)
}

data class ProgramStep(val step: StepSpec, val expect: GuardSpec?, val expectAfter: GuardSpec?)
data class ParsedProgram(val steps: List<ProgramStep>, val maxMs: Long, val shotOnFail: String, val record: Boolean)

class GuardedFailure(
    val code: String,
    message: String,
    val failedAt: Int,
    val guard: GuardSpec? = null,
    val fp: String = "",
    val stepsExecuted: Int = 0,
) : Exception(message)

object L3Program {

    const val MAX_STEPS = 20
    const val DEFAULT_MAX_MS = 60_000L
    const val MAX_MAX_MS = 120_000L
    const val MAX_WAIT_MS = 8_000L

    /** 封闭原语白名单：新增原语必须发 APK，符合 L0 冻结壳的口径 */
    val KNOWN_OPS = setOf(
        "assert_pkg", "assert_text", "absent_text", "wait", "show_message",
        "set_brightness", "shortcut", "key_back", "snap",
    )

    /** 只读/低风险原语，不产生持久写；写类原语单独列在这里供会话闸门二次检查 */
    val READ_ONLY_OPS = setOf("assert_pkg", "assert_text", "absent_text", "wait", "snap")

    fun parse(
        rawSteps: List<Map<String, Any?>>,
        maxMsRaw: Long? = null,
        shotOnFailRaw: String? = null,
        recordRaw: Boolean? = null,
    ): ParsedProgram {
        if (rawSteps.isEmpty()) throw ProgramParseException(-1, "程序没有步骤")
        if (rawSteps.size > MAX_STEPS) throw ProgramParseException(-1, "程序超过 $MAX_STEPS 步（${rawSteps.size}）")
        val shotOnFail = when (shotOnFailRaw) {
            null, "", "crop", "none" -> shotOnFailRaw?.takeIf { it.isNotBlank() } ?: "crop"
            else -> throw ProgramParseException(-1, "未知 shot_on_fail：$shotOnFailRaw")
        }
        val maxMs = when {
            maxMsRaw == null || maxMsRaw <= 0 -> DEFAULT_MAX_MS
            maxMsRaw > MAX_MAX_MS -> MAX_MAX_MS
            else -> maxMsRaw
        }
        val steps = rawSteps.mapIndexed { i, raw -> parseStep(i, raw) }
        return ParsedProgram(steps, maxMs, shotOnFail, recordRaw ?: true)
    }

    private fun parseStep(index: Int, raw: Map<String, Any?>): ProgramStep {
        val op = (raw["do"] as? String)?.trim()?.lowercase()
            ?: throw ProgramParseException(index, "第 $index 步缺 do 字段")
        if (op !in KNOWN_OPS) throw ProgramParseException(index, "未知原语：$op")
        if (raw.containsKey("on_fail") && raw["on_fail"] != "stop") {
            throw ProgramParseException(index, "on_fail 只允许 stop")
        }
        val step = StepSpec(index, op, raw)
        when (op) {
            "assert_pkg" -> step.str("pkg") ?: throw ProgramParseException(index, "assert_pkg 需要 pkg")
            "assert_text", "absent_text" -> step.str("text") ?: throw ProgramParseException(index, "$op 需要 text")
            "wait" -> {
                val ms = step.long("ms") ?: throw ProgramParseException(index, "wait 需要 ms")
                if (ms !in 1..MAX_WAIT_MS) throw ProgramParseException(index, "wait.ms 越界")
            }
            "show_message" -> step.str("text") ?: throw ProgramParseException(index, "show_message 需要 text")
            "set_brightness" -> {
                val v = step.double("value") ?: throw ProgramParseException(index, "set_brightness 需要 value")
                if (v !in 0.0..1.0) throw ProgramParseException(index, "亮度越界，应为 0..1")
            }
            "shortcut" -> {
                val name = step.str("name") ?: throw ProgramParseException(index, "shortcut 需要 name")
                ShortcutRegistry.validate(name, raw)?.let { throw ProgramParseException(index, "$name：$it") }
            }
        }
        val expect = raw["expect"]?.let {
            GuardEval.parse(it) ?: throw ProgramParseException(index, "expect 守卫非法（恰好一键：pkg/text/absent_text/fp/fp_fuzzy）")
        }
        val expectAfter = raw["expect_after"]?.let {
            GuardEval.parse(it) ?: throw ProgramParseException(index, "expect_after 守卫非法")
        }
        return ProgramStep(step, expect, expectAfter)
    }

    fun actionSig(step: StepSpec): String {
        val target = step.str("pkg") ?: step.str("text") ?: step.str("name") ?: step.str("id") ?: ""
        val value = step.double("value")
        return if (value != null) "${step.op}:$target:$value" else "${step.op}:$target"
    }

    data class TrajectoryStep(val i: Int, val op: String, val fpBefore: String, val fpAfter: String, val ms: Long) {
        fun toMap(): Map<String, Any?> = mapOf(
            "i" to i, "do" to op, "fp_before" to fpBefore, "fp_after" to fpAfter, "ms" to ms,
        )
    }

    data class Outcome(
        val trajectory: List<TrajectoryStep>,
        val fpStart: String,
        val fpEnd: String,
        val stepMs: List<Long>,
        val stepsExecuted: Int,
    )

    interface Hooks {
        fun screen(): MuseScreenState
        /** 等待目标就绪（轮询 + 弹窗分类）；可抛 GuardedFailure / MuseCmdException */
        fun waitReady(step: StepSpec)
        /** 只在 expect 守卫通过后调用；真正产生副作用的地方 */
        fun act(step: StepSpec)
        /** 动作后等待屏幕稳定（安静 120ms，最长 1500ms） */
        fun settle()
        fun nowMs(): Long
    }

    /** 每步顺序：循环检测 → 等就绪 → expect 守卫 → 动作 → 稳定 → expect_after → 记轨迹 */
    fun run(steps: List<ProgramStep>, hooks: Hooks, maxMs: Long = DEFAULT_MAX_MS): Outcome {
        val detector = LoopDetector()
        val trajectory = ArrayList<TrajectoryStep>()
        val stepMs = ArrayList<Long>()
        var executed = 0
        val tStart = hooks.nowMs()
        val fpStart = hooks.screen().fp
        for (ps in steps) {
            if (hooks.nowMs() - tStart > maxMs) {
                throw GuardedFailure("timeout", "程序超过 ${maxMs}ms 总时限", ps.step.index, stepsExecuted = executed)
            }
            val step = ps.step
            val t0 = hooks.nowMs()
            val before = hooks.screen()
            if (detector.record(before.fp, actionSig(step))) {
                throw GuardedFailure(
                    "stuck", "检测到循环：同一 (屏幕指纹, 动作) 重复", step.index,
                    fp = before.fp, stepsExecuted = executed,
                )
            }
            hooks.waitReady(step)
            if (ps.expect != null) {
                val state = hooks.screen()
                if (!GuardEval.eval(ps.expect, state)) {
                    throw GuardedFailure(
                        "guard_failed", "第 ${step.index} 步 expect 守卫失败，动作未执行", step.index,
                        guard = ps.expect, fp = state.fp, stepsExecuted = executed,
                    )
                }
            }
            hooks.act(step)
            executed++
            hooks.settle()
            val after = hooks.screen()
            stepMs.add(hooks.nowMs() - t0)
            trajectory.add(TrajectoryStep(step.index, step.op, before.fp, after.fp, hooks.nowMs() - t0))
            if (ps.expectAfter != null && !GuardEval.eval(ps.expectAfter, after)) {
                throw GuardedFailure(
                    "guard_failed", "第 ${step.index} 步 expect_after 守卫失败", step.index,
                    guard = ps.expectAfter, fp = after.fp, stepsExecuted = executed,
                )
            }
        }
        return Outcome(trajectory, fpStart, hooks.screen().fp, stepMs, executed)
    }
}
