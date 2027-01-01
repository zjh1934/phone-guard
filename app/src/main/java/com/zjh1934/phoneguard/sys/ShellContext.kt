package com.zjh1934.phoneguard.sys

import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.os.Build

/**
 * 在 Shizuku 进程里（uid = shell）调系统服务时，包名必须对得上 com.android.shell，
 * 否则建虚拟屏会报「packageName must match the owner uid」。写法同 Genymobile/scrcpy 的 FakeContext（Apache-2.0）。
 */
class ShellContext(base: Context) : ContextWrapper(base) {
    override fun getPackageName(): String = SHELL

    override fun getOpPackageName(): String = SHELL

    override fun getApplicationContext(): Context = this

    override fun getAttributionSource(): AttributionSource {
        check(Build.VERSION.SDK_INT >= 31)
        return AttributionSource.Builder(SHELL_UID).setPackageName(SHELL).build()
    }

    private companion object {
        const val SHELL = "com.android.shell"
        const val SHELL_UID = 2000
    }
}
