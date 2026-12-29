package com.zjh1934.phoneguard.sys

import android.content.Context
import kotlin.system.exitProcess

/** 跑在 Shizuku 进程里的小服务，只执行本应用发来的命令。 */
class ShellService : IShell.Stub {
    constructor() : super()

    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : super()

    override fun exec(command: String): String = runCatching {
        val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        "${process.waitFor()}\n${output.takeLast(8000)}"
    }.getOrElse { "-1\n${it.message}" }

    override fun destroy() {
        exitProcess(0)
    }
}
