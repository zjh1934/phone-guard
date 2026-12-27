package com.zjh1934.phoneguard

import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import rikka.shizuku.Shizuku

/**
 * 第 25 项（自启动 / 后台保活真实读数）接口实测探针（v0.1.16）。
 *
 * 只回答「哪些接口能读到什么」，**绝不把探针输出当成小米自启动开关的读数**，
 * 也不改权限页的用户确认态。口径与实测依据见 docs/PERMISSIONS.md 与 STATUS.md：
 * - Shizuku 官方 API：`pingBinder()` / `getUid()` / `checkSelfPermission()` / `isPreV11()`，
 *   用来判定特权身份是 shell(2000) 还是 root(0)（Shizuku 官方 demo / 集成指南）；
 *   ADB 启动的 Shizuku 只是 shell UID，不自动获得小米 signatureOrSystem 私有权限。
 * - AOSP 公开状态：`AppOpsManager.OPSTR_RUN_IN_BACKGROUND` / `OPSTR_RUN_ANY_IN_BACKGROUND`
 *   与 `PowerManager.isIgnoringBatteryOptimizations()`，只反映 AOSP 后台/Doze 豁免，
 *   不等价于小米自启动、省电档位或最近任务锁。
 * - 小米私有 provider：用 AOSP 官方 `content` 命令试探（等同 Shizuku UserService / rish 里
 *   执行 shell 命令的口径），以应用自身 UID 运行，失败即记「不可验证」。
 *
 * 所有结果写守护层日志，供总工在「日志导出」里核对；不采集、不上传完整 dumpsys 或他包信息。
 */
object AutostartProbe {

    data class Line(val label: String, val result: String)
    data class Report(val lines: List<Line>, val verdict: String) {
        /** 人话摘要，供权限页显示，不含任何凭据 */
        fun humanText(): String = buildString {
            append(verdict)
            append('\n')
            lines.forEach { append("· ").append(it.label).append("：").append(it.result).append('\n') }
        }
    }

    private const val PRIVATE_PROVIDER = "content://com.lbe.security.miui.permmgr/active"

    fun run(context: Context): Report {
        val lines = mutableListOf<Line>()

        // 1) Shizuku 官方身份与授权口径
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val uid = if (alive) runCatching { Shizuku.getUid() }.getOrDefault(-1) else -1
        val shizukuGranted = alive && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val preV11 = alive && runCatching { Shizuku.isPreV11() }.getOrDefault(false)
        lines += Line("Shizuku.pingBinder()", if (alive) "服务存活" else "服务未运行")
        lines += Line(
            "Shizuku.getUid()",
            when {
                !alive -> "不可读（服务未运行）"
                uid == 0 -> "0（root 身份；仍属私有实现，不是稳定 API）"
                uid == 2000 -> "2000（ADB shell 身份，不自动获得小米私有权限）"
                else -> "$uid"
            },
        )
        lines += Line("Shizuku.checkSelfPermission()", if (shizukuGranted) "已授权" else "未授权/不可读")
        lines += Line("Shizuku.isPreV11()", if (!alive) "不可读" else if (preV11) "预 v11" else "v11+")

        // 2) AOSP 公开相邻状态：能读，但语义明确写成「不等价于小米自启动」
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val myUid = Process.myUid()
        val pkg = context.packageName
        // AOSP AppOpsManager 的 OPSTR_RUN_IN_BACKGROUND / OPSTR_RUN_ANY_IN_BACKGROUND 是 @hide 常量，
        // 公开 SDK stubs 不暴露；checkOpNoThrow(String, uid, pkg) 接受其官方 op 字符串（Android 后台优化文档口径）。
        listOf(
            "RUN_IN_BACKGROUND" to "android:run_in_background",
            "RUN_ANY_IN_BACKGROUND" to "android:run_any_in_background",
        ).forEach { (label, op) ->
            val mode = runCatching { ops.checkOpNoThrow(op, myUid, pkg) }.getOrDefault(-1)
            lines += Line(
                "AppOpsManager.$label",
                "${modeName(mode)}（AOSP 后台限制，不等价于小米自启动）",
            )
        }
        val doze = runCatching {
            (context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager)
                .isIgnoringBatteryOptimizations(pkg)
        }.getOrDefault(false)
        lines += Line("isIgnoringBatteryOptimizations()", if (doze) "已豁免" else "未豁免")

        // 3) 厂商私有 provider 试探：官方 content 命令，应用自身 UID，只读且结果不入库
        val probe = runCatching {
            val proc = Runtime.getRuntime().exec(
                arrayOf("content", "query", "--uri", PRIVATE_PROVIDER),
            )
            val out = (proc.inputStream.bufferedReader().use { it.readText() } + "\n" +
                proc.errorStream.bufferedReader().use { it.readText() })
                .replace(Regex("\\s+"), " ").trim()
            val code = runCatching { proc.waitFor() }.getOrDefault(-1)
            "退出码=$code · ${out.take(140).ifBlank { "无输出" }}"
        }.getOrElse { "命令不可用：${it.javaClass.simpleName}" }
        lines += Line("content query 私有 provider 试探", probe)
        lines += Line("小米自启动 / 省电档位 / 最近任务锁", "无公开读取 API（小米官方文档只给跳转入口）")

        val verdict = "实测结论：Shizuku 只能给出特权身份与 AOSP 相邻状态，HyperOS 自启动/省电档位/最近任务锁" +
            "没有可信的三方读取接口；权限页按「路径引导 + 用户确认」降级，不伪造读数、不把确认态冒充系统读数。"

        LocalLog.write(
            context, LocalLog.Layer.GUARD,
            "第25项接口实测（诊断，不作为开关读数）：" +
                lines.joinToString("；") { "${it.label}=${it.result}" } + " · $verdict",
        )
        return Report(lines, verdict)
    }

    private fun modeName(mode: Int): String = when (mode) {
        AppOpsManager.MODE_ALLOWED -> "allow"
        AppOpsManager.MODE_IGNORED -> "ignore"
        AppOpsManager.MODE_ERRORED -> "deny"
        AppOpsManager.MODE_DEFAULT -> "default"
        else -> "不可读(mode=$mode)"
    }
}
