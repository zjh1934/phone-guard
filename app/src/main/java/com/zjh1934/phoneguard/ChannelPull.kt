package com.zjh1934.phoneguard

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 指令通道客户端（v0.1.16 骨架，v0.2.0 接通）：按可配置地址拉取签名指令包，
 * 接到既有固定 00:05 闹钟、App 打开与蓝球上报后三处触发。
 *
 * 口径：地址集中在 ChannelConfig 一处；未配置时**跳过并写守护日志**，
 * 不报错、不崩、不降级为不验签通过。v0.2.0 起解析响应体：响应即指令包 JSON
 * （v1 扁平 / v2 一包多段），交 CommandPacket.applyFromNetwork 验签落地；
 * 服务端空态（seq=0、无 instructions 字段的占位 JSON）识别为「暂无新指令」直接跳过，
 * 绝不把占位体喂给验签。旧 seq 由 CommandPacket 的 seq 单调规则天然拒绝，重复拉取无副作用。
 *
 * 沿用 OkHttp 4.12.0（Apache-2.0）与热更新同一套 TLS/超时/禁重定向口径，不另起网络层。
 */
object InstructionChannel {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    fun pull(context: Context): String {
        if (!ChannelConfig.configured(context)) {
            val text = "指令通道：通道未就绪，跳过定时拉取（不报错，本地状态不变）"
            LocalLog.write(context, LocalLog.Layer.GUARD, text)
            return text
        }
        return runCatching {
            val endpoint = ChannelConfig.instructionEndpoint(context)
            val request = Request.Builder()
                .url(endpoint)
                .header(ChannelConfig.HEADER_SIGNATURE, ChannelConfig.signature(context, endpoint))
                .header("X-Anshou-Schema", ChannelConfig.SCHEMA_INSTRUCTION)
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val text = "指令通道：HTTPS 响应码 ${response.code}，本轮不落地"
                    LocalLog.write(context, LocalLog.Layer.GUARD, text)
                    return@use text
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    val text = "指令通道：响应为空，暂无新指令"
                    LocalLog.write(context, LocalLog.Layer.GUARD, text)
                    return@use text
                }
                // 服务端空态占位：{"schema": "...", "seq": 0, "instructions": []}——不是签名包，识别后跳过
                val probe = runCatching { org.json.JSONObject(body) }.getOrNull()
                if (probe != null && probe.has("instructions") && !probe.has("signature")) {
                    val text = "指令通道：服务端暂无已签发指令"
                    LocalLog.write(context, LocalLog.Layer.GUARD, text)
                    return@use text
                }
                val result = CommandPacket.applyFromNetwork(context, body)
                "指令通道：${if (result.ok) "已落地" else "已拒绝"} · ${result.message}"
            }
        }.getOrElse {
            val text = "指令通道拉取失败：${it.javaClass.simpleName}（已记守护日志，不影响守护链路）"
            LocalLog.write(context, LocalLog.Layer.GUARD, text)
            text
        }
    }
}

/** 00:05 固定闹钟的通道侧入口：指令拉取与热更新三类包共用同一份可配置地址 */
object ChannelPull {

    fun onDailyAlarm(context: Context) {
        if (!ChannelConfig.configured(context)) {
            LocalLog.write(
                context, LocalLog.Layer.GUARD,
                "定时通道拉取：通道未就绪，跳过指令拉取与热更新（不报错、不崩、不降级为不验签通过）",
            )
            return
        }
        runCatching { CatalogReport.submitOnce(context) } // H 项：目录 + 今日时长经通道回传一次
            .onFailure {
                LocalLog.write(context, LocalLog.Layer.GUARD, "目录回传异常已拦截：${it.javaClass.simpleName}")
            }
        runCatching { InstructionChannel.pull(context) }
            .onFailure {
                LocalLog.write(context, LocalLog.Layer.GUARD, "定时指令拉取异常已拦截：${it.javaClass.simpleName}")
            }
        runCatching { HotUpdate.checkAll(context) }
            .onSuccess { LocalLog.write(context, LocalLog.Layer.GUARD, "定时热更新拉取：$it") }
            .onFailure {
                LocalLog.write(context, LocalLog.Layer.GUARD, "定时热更新拉取异常已拦截：${it.javaClass.simpleName}")
            }
    }
}
