package com.zjh1934.phoneguard.core

import org.json.JSONObject

/**
 * 悬浮窗配置：全部远端可调，不写死在代码里。
 * 控制端发 presence_cfg 部分字段合并更新，逐字段校验夹紧后存 Store，窗口立即刷新。
 */
data class PresenceCfg(
    val enabled: Boolean = true,
    val resident: Boolean = true,
    val idleHideSec: Int = 0,
    val widthDp: Int = 72,
    val heightDp: Int = 96,
    val aspectLock: Boolean = true,
    val edgeInsetDp: Int = 8,
    val posY: Double = 0.33,
    val cornerDp: Int = 18,
    val alpha: Double = 1.0,
    val scaleType: String = "fit",
    val material: String = "",
    val mode: String = "auto",
    val thumbFps: Int = 5,
    val thumbShortSide: Int = 360,
    val thumbWidthDp: Int = 108,
    val expandedScale: Double = 0.7,
    val snapEdge: Boolean = true,
    val tuck: Boolean = true,
    val peekDp: Int = 18,
    val statusGlow: Boolean = true,
    val operatingMini: Boolean = true,
    val miniWidthDp: Int = 56,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("version", VERSION)
        .put("enabled", enabled)
        .put("resident", resident)
        .put("idleHideSec", idleHideSec)
        .put("widthDp", widthDp)
        .put("heightDp", heightDp)
        .put("aspectLock", aspectLock)
        .put("edgeInsetDp", edgeInsetDp)
        .put("posY", posY)
        .put("cornerDp", cornerDp)
        .put("alpha", alpha)
        .put("scaleType", scaleType)
        .put("material", material)
        .put("mode", mode)
        .put("thumbFps", thumbFps)
        .put("thumbShortSide", thumbShortSide)
        .put("thumbWidthDp", thumbWidthDp)
        .put("expandedScale", expandedScale)
        .put("snapEdge", snapEdge)
        .put("tuck", tuck)
        .put("peekDp", peekDp)
        .put("statusGlow", statusGlow)
        .put("operatingMini", operatingMini)
        .put("miniWidthDp", miniWidthDp)

    /** 把控制端给的部分字段合并进来；不认识的字段忽略，数值逐个夹紧 */
    fun merged(patch: JSONObject): PresenceCfg {
        var next = copy(
            enabled = patch.optBoolean("enabled", enabled),
            resident = patch.optBoolean("resident", resident),
            idleHideSec = patch.optInt("idleHideSec", idleHideSec).coerceIn(0, 3600),
            widthDp = patch.optInt("widthDp", widthDp).coerceIn(40, 200),
            heightDp = patch.optInt("heightDp", heightDp).coerceIn(40, 300),
            aspectLock = patch.optBoolean("aspectLock", aspectLock),
            edgeInsetDp = patch.optInt("edgeInsetDp", edgeInsetDp).coerceIn(0, 64),
            posY = patch.optDouble("posY", posY).coerceIn(0.0, 1.0),
            cornerDp = patch.optInt("cornerDp", cornerDp).coerceIn(0, 48),
            alpha = patch.optDouble("alpha", alpha).coerceIn(0.3, 1.0),
            scaleType = patch.optString("scaleType", scaleType).takeIf { it == "fit" || it == "crop" } ?: scaleType,
            material = patch.optString("material", material).filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(24),
            mode = patch.optString("mode", mode).takeIf { it in MODES } ?: mode,
            thumbFps = patch.optInt("thumbFps", thumbFps).coerceIn(1, 15),
            thumbShortSide = patch.optInt("thumbShortSide", thumbShortSide).coerceIn(180, 720),
            thumbWidthDp = patch.optInt("thumbWidthDp", thumbWidthDp).coerceIn(64, 240),
            expandedScale = patch.optDouble("expandedScale", expandedScale).coerceIn(0.4, 0.95),
            snapEdge = patch.optBoolean("snapEdge", snapEdge),
            tuck = patch.optBoolean("tuck", tuck),
            peekDp = patch.optInt("peekDp", peekDp).coerceIn(8, 48),
            statusGlow = patch.optBoolean("statusGlow", statusGlow),
            operatingMini = patch.optBoolean("operatingMini", operatingMini),
            miniWidthDp = patch.optInt("miniWidthDp", miniWidthDp).coerceIn(36, 96),
        )
        // 比例锁定：只改了宽或只改了高时，另一边按原比例跟随
        if (next.aspectLock) {
            val ratio = if (heightDp > 0) widthDp.toDouble() / heightDp else 0.75
            next = when {
                patch.has("widthDp") && !patch.has("heightDp") ->
                    next.copy(heightDp = (next.widthDp / ratio).toInt().coerceIn(40, 300))
                patch.has("heightDp") && !patch.has("widthDp") ->
                    next.copy(widthDp = (next.heightDp * ratio).toInt().coerceIn(40, 200))
                else -> next
            }
        }
        return next
    }

    companion object {
        const val VERSION = 1
        val MODES = setOf("auto", "presence", "thumb")

        /**
         * 形象盒子高度：比例锁定时跟着素材真实长宽比走（整张放得下、不裁不拉伸，
         * Mika 小窗同款思路），素材比例未知或没锁定时用配置高度。
         */
        fun boxHeightDp(widthDp: Int, materialAspect: Double, aspectLock: Boolean, heightDp: Int): Int =
            if (aspectLock && materialAspect > 0.05 && materialAspect < 20.0) {
                (widthDp / materialAspect).toInt().coerceIn(40, 300)
            } else heightDp

        fun fromJson(json: JSONObject?): PresenceCfg =
            if (json == null) PresenceCfg() else PresenceCfg().merged(json)
    }
}
