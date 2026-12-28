package com.zjh1934.phoneguard

import android.content.Context
import java.util.Calendar

/**
 * 守护规则层（v0.1.6）：把「什么时候拦」写死成可读、可解释、可下发的一条规则。
 *
 * 旧实现只有一个「名单命中即拦」的裸判定，界面上的「日常」也只是个静态字符串，
 * 没有任何模式/阈值/时段对象支撑 —— 这是「打开抖音不拦」的业务根因。
 *
 * 哥哥定案：**日常模式默认只统计不拦截**；满足下面任一条件才进入拦截态：
 *   (a) 今日娱乐累计 >= dailyLimitMinutes（默认 60 分钟）；或
 *   (b) 当前处于专注时段 focusStartHour..focusEndHour（默认 22:00–07:00，支持跨夜）。
 * 专注模式 FOCUS 下始终拦截（仍受豁免与白名单约束）。
 */
object GuardRules {

    const val MODE_DAILY = "DAILY"
    const val MODE_FOCUS = "FOCUS"

    private const val PREF_NAME = "guard_rules"
    private const val KEY_MODE = "mode"
    private const val KEY_LIMIT = "daily_limit_minutes"
    private const val KEY_FOCUS_START = "focus_start_hour"
    private const val KEY_FOCUS_END = "focus_end_hour"
    private const val KEY_ENABLED = "intercept_enabled"
    private const val KEY_SOURCE = "source"
    /** R27：覆盖安装时把旧版默认打开的开关一次性收回，绝不静默保留"装上就全锁"的旧状态 */
    private const val KEY_MIGRATED = "r27_default_off_migrated"

    const val DEFAULT_LIMIT_MINUTES = 60L
    const val DEFAULT_FOCUS_START = 22
    const val DEFAULT_FOCUS_END = 7

    /** 缓存今日时长，避免每个窗口事件都读一次 UsageEvents */
    private const val USAGE_CACHE_MS = 30_000L
    @Volatile
    private var cachedMinutes: Long? = null
    @Volatile
    private var cachedAt: Long = 0L

    data class State(
        val mode: String,
        val dailyLimitMinutes: Long,
        val focusStartHour: Int,
        val focusEndHour: Int,
        val interceptEnabled: Boolean,
        val source: String,
    )

    /** 一次可解释的拦截决策：是否拦截 + 为什么（人话） */
    data class Decision(
        val intercepting: Boolean,
        val reason: String,
        val mode: String,
        val todayMinutes: Long?,
        val limitMinutes: Long,
        val inFocusWindow: Boolean,
        val exempt: Boolean,
        val usageUnknown: Boolean,
    )

    fun read(context: Context): State {
        val p = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (!p.getBoolean(KEY_MIGRATED, false)) {
            // R27 成品止血：旧版 interceptEnabled 默认 true，配合自动识别的宽泛名单与 60 分钟阈值，
            // 会出现"装上安守、娱乐应用立刻全打不开"。覆盖安装后统一收回为关，且只做一次，
            // 之后用户/守护方指令显式开启的状态不再被覆盖。
            p.edit().putBoolean(KEY_ENABLED, false).putBoolean(KEY_MIGRATED, true).apply()
            LocalLog.write(context, LocalLog.Layer.GUARD, "规则：拦截总开关已按新默认收回为关（只统计不拦），需显式开启才会拦")
        }
        return State(
            mode = p.getString(KEY_MODE, MODE_DAILY) ?: MODE_DAILY,
            dailyLimitMinutes = p.getLong(KEY_LIMIT, DEFAULT_LIMIT_MINUTES),
            focusStartHour = p.getInt(KEY_FOCUS_START, DEFAULT_FOCUS_START),
            focusEndHour = p.getInt(KEY_FOCUS_END, DEFAULT_FOCUS_END),
            interceptEnabled = p.getBoolean(KEY_ENABLED, false),
            source = p.getString(KEY_SOURCE, "local") ?: "local",
        )
    }

    /** 界面上的一键总开关：开/关都走同一份状态并写守护日志，不绕过规则层 */
    fun setInterceptEnabled(context: Context, enabled: Boolean) {
        save(context, read(context).copy(interceptEnabled = enabled))
        LocalLog.write(
            context, LocalLog.Layer.GUARD,
            if (enabled) "规则：拦截总开关已显式开启（名单 / 阈值 / 专注时段 / 豁免仍全部生效）"
            else "规则：拦截总开关已关闭，安守只统计不拦，任何应用都能正常打开",
        )
    }

    fun save(context: Context, state: State) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_MODE, state.mode)
            .putLong(KEY_LIMIT, state.dailyLimitMinutes)
            .putInt(KEY_FOCUS_START, state.focusStartHour)
            .putInt(KEY_FOCUS_END, state.focusEndHour)
            .putBoolean(KEY_ENABLED, state.interceptEnabled)
            .putString(KEY_SOURCE, state.source)
            .apply()
        cachedMinutes = null
        cachedAt = 0L
    }

    /** 指令包下行：只更新包里带了的字段，其余沿用本地值 */
    fun applyCommand(context: Context, update: CommandUpdate): State {
        val now = read(context)
        val next = now.copy(
            mode = update.mode ?: now.mode,
            dailyLimitMinutes = update.dailyLimitMinutes ?: now.dailyLimitMinutes,
            focusStartHour = update.focusStartHour ?: now.focusStartHour,
            focusEndHour = update.focusEndHour ?: now.focusEndHour,
            interceptEnabled = update.interceptEnabled ?: now.interceptEnabled,
            source = "command",
        )
        save(context, next)
        LocalLog.write(
            context, LocalLog.Layer.INSTRUCTION,
            "指令包已应用规则：模式=${next.mode} 阈值=${next.dailyLimitMinutes} 分钟 专注=${next.focusStartHour}:00–${next.focusEndHour}:00 拦截开关=${next.interceptEnabled}",
        )
        return next
    }

    data class CommandUpdate(
        val mode: String? = null,
        val dailyLimitMinutes: Long? = null,
        val focusStartHour: Int? = null,
        val focusEndHour: Int? = null,
        val interceptEnabled: Boolean? = null,
        val entertainmentAdd: List<String> = emptyList(),
        val entertainmentRemove: List<String> = emptyList(),
    )

    /** 当前小时是否落在专注时段（start>end 表示跨夜） */
    fun inFocusWindow(state: State, now: Calendar = Calendar.getInstance()): Boolean {
        if (state.focusStartHour == state.focusEndHour) return false
        val hour = now.get(Calendar.HOUR_OF_DAY)
        return if (state.focusStartHour < state.focusEndHour) {
            hour in state.focusStartHour until state.focusEndHour
        } else {
            hour >= state.focusStartHour || hour < state.focusEndHour
        }
    }

    /** 今日娱乐分钟数，30 秒缓存；null（权限未授予/读取失败）同样缓存，避免每个窗口事件重扫 UsageEvents */
    fun todayMinutes(context: Context): Long? {
        val now = System.currentTimeMillis()
        if (now - cachedAt < USAGE_CACHE_MS) return cachedMinutes
        val value = UsageStatsReader.todayEntertainmentMinutes(context)
        cachedMinutes = value
        cachedAt = now
        return value
    }

    /** 完整决策，供规则页人话展示与事件判定共用 */
    fun evaluate(context: Context): Decision {
        val s = read(context)
        val minutes = todayMinutes(context)
        val focus = inFocusWindow(s)
        // v0.2.0：琳琳远程审批放行与口令匣豁免同级，任一生效即豁免
        val exempt = PrivilegePass.isExempt(context) || CommandPacket.unlockActive(context)
        val limitReached = minutes != null && minutes >= s.dailyLimitMinutes
        return Decision(
            intercepting = s.interceptEnabled && !exempt &&
                (s.mode == MODE_FOCUS || focus || limitReached),
            reason = explain(context, s, minutes, focus, exempt, limitReached),
            mode = s.mode,
            todayMinutes = minutes,
            limitMinutes = s.dailyLimitMinutes,
            inFocusWindow = focus,
            exempt = exempt,
            usageUnknown = minutes == null,
        )
    }

    private fun explain(
        context: Context, s: State, minutes: Long?, focus: Boolean, exempt: Boolean, limitReached: Boolean,
    ): String {
        val scope = PrivilegePass.scopeLabel(
            PrivilegePass.exemptScope(context), PrivilegePass.exemptPackage(context),
        )
        return when {
            !s.interceptEnabled -> "拦截开关已关，安守只统计不拦"
            exempt && CommandPacket.unlockActive(context) && !PrivilegePass.isExempt(context) ->
                "琳琳已批准放行，暂时不拦"
            exempt -> "口令匣豁免中（$scope），暂时不拦"
            s.mode == MODE_FOCUS -> "专注模式下，娱乐应用一打开就拦"
            focus -> "现在是专注时段（${s.focusStartHour}:00–${s.focusEndHour}:00），娱乐应用一打开就拦"
            minutes == null -> "还没拿到使用情况访问，读不到今日时长，暂不按阈值拦"
            limitReached -> "今日娱乐已累计 ${UsageStatsReader.format(minutes ?: 0L)}，达到 ${s.dailyLimitMinutes} 分钟阈值，开始拦"
            else -> {
                val used = minutes ?: 0L
                "日常模式只统计不拦：今日 ${UsageStatsReader.format(used)}，离 ${s.dailyLimitMinutes} 分钟阈值还差 ${s.dailyLimitMinutes - used} 分钟；到阈值或进专注时段才拦"
            }
        }
    }

    /** 事件到达时的轻量判定：规则层是否放行拦截（名单、白名单与范围豁免由 GuardEngine 负责） */
    fun interceptAllowed(context: Context): Boolean {
        val s = read(context)
        if (!s.interceptEnabled) return false
        // v0.2.0：琳琳远程审批放行窗口内不拦（与 evaluate 的豁免口径一致）
        if (CommandPacket.unlockActive(context)) return false
        if (s.mode == MODE_FOCUS || inFocusWindow(s)) return true
        val minutes = todayMinutes(context) ?: return false
        return minutes >= s.dailyLimitMinutes
    }

    fun modeLabel(mode: String): String = when (mode) {
        MODE_FOCUS -> "专注"
        else -> "日常"
    }
}
