package com.zjh1934.phoneguard

import android.content.Context
import org.json.JSONObject

/**
 * H 项验收硬项：已装应用目录 + 今日时长回传闭环。
 *
 * 沿用既有链路不另起协议：ReportExporter.buildJson() 已含 installed_apps（逐条 pkg/label/
 * category/default_managed）、installed_count、today_usage_minutes、today_usage_text、
 * usage_permission_granted；HttpsUploader.submit() 走 ChannelConfig 的可配置地址与
 * X-Anshou-Signature（HmacSHA256(body, 密钥)），与 Worker 的 /report 契约同口径。
 *
 * 未配置地址或密钥时按既有降级跳过并写守护日志，不报错、不崩、不降级为不验签通过。
 * 由 ReportReceiver 的 00:05 固定闹钟自动触发一次；也可由后续下发指令主动触发。
 */
object CatalogReport {

    data class Result(val appCount: Int, val minutes: Int?, val sent: Boolean)

    /** 只组装事件，供本地核对与通道上报共用同一份 JSON 原文 */
    fun buildEvent(context: Context): Pair<String, JSONObject> {
        val json = ReportExporter.buildJson(context)
        return json to JSONObject(json)
    }

    /** 经通道真发一条 report 事件；返回目录条数、今日时长与是否 2xx */
    fun submitOnce(context: Context): Result {
        val (json, obj) = buildEvent(context)
        val count = obj.optInt("installed_count", 0)
        val minutes = (obj.opt("today_usage_minutes") as? Int)
        if (!ChannelConfig.configured(context)) {
            LocalLog.write(
                context, LocalLog.Layer.GUARD,
                "目录回传：通道未就绪，跳过（目录 $count 条，今日时长 ${minutes ?: "需权限"}，本地不丢数据）",
            )
            return Result(count, minutes, false)
        }
        val sent = HttpsUploader.submit(context, json)
        LocalLog.write(
            context, LocalLog.Layer.GUARD,
            "目录回传：目录 $count 条、今日时长 ${minutes ?: "需权限"} 分钟，" +
                "经通道${if (sent) "上报成功" else "上报失败（JSON 已本地落盘）"}",
        )
        return Result(count, minutes, sent)
    }
}
