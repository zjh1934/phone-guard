package com.zjh1934.phoneguard

import android.os.Process
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/**
 * R23 · Muse 特权服务（由 Shizuku UserService 以 shell UID 2000 / root 0 拉起）。
 *
 * 借鉴 rootremon/RekanBridge `PrivilegedService.kt`（MIT）的 runShell 口径：
 * ProcessBuilder("sh","-c") + 双线程读流 + waitFor 超时 + 强制销毁 + 输出字节上限。
 * 本服务只提供 shell，调用方（MuseExecutor）先过：用户开关 → ShellGuard 拒绝清单 → 手机确认。
 */
class MusePrivilegedService : IMusePrivileged.Stub() {

    override fun probe(): Int = Process.myUid()

    override fun shell(cmd: String, timeoutSec: Int): String {
        val timeout = MuseShellGuard.clampTimeout(timeoutSec)
        val (exit, out, err, timedOut) = runShell(cmd, timeout)
        val (stdout, outTrunc) = MuseShellGuard.truncateOutput(out)
        val (stderr, errTrunc) = MuseShellGuard.truncateOutput(err)
        return JSONObject()
            .put("exit", exit)
            .put("stdout", stdout)
            .put("stderr", stderr)
            .put("truncated", outTrunc || errTrunc)
            .put("timedOut", timedOut)
            .put("uid", Process.myUid())
            .toString()
    }

    private data class Result(val exit: Int, val out: String, val err: String, val timedOut: Boolean)

    private fun runShell(cmd: String, timeoutSec: Int): Result = try {
        val proc = ProcessBuilder("sh", "-c", cmd).start()
        val outBuf = StringBuilder()
        val errBuf = StringBuilder()
        val tOut = Thread { readInto(proc.inputStream, outBuf) }.apply { isDaemon = true; start() }
        val tErr = Thread { readInto(proc.errorStream, errBuf) }.apply { isDaemon = true; start() }
        val finished = proc.waitFor(timeoutSec.toLong(), TimeUnit.SECONDS)
        if (!finished) {
            proc.destroyForcibly()
            tOut.join(1000); tErr.join(1000)
            Result(-1, outBuf.toString(), errBuf.toString(), true)
        } else {
            tOut.join(2000); tErr.join(2000)
            Result(proc.exitValue(), outBuf.toString(), errBuf.toString(), false)
        }
    } catch (e: Exception) {
        Result(-1, "", "failed to run: ${e.message}", false)
    }

    private fun readInto(stream: java.io.InputStream, buf: StringBuilder) {
        try {
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                val chunk = CharArray(4096)
                while (true) {
                    val n = reader.read(chunk)
                    if (n < 0) break
                    synchronized(buf) {
                        if (buf.length < MuseShellGuard.MAX_OUTPUT_BYTES * 2) buf.append(chunk, 0, n)
                    }
                }
            }
        } catch (e: Exception) { /* 超时强制关闭流 */ }
    }
}
