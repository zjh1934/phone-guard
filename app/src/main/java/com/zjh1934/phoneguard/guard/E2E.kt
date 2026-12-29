package com.zjh1934.phoneguard.guard

import android.util.Log
import android.view.View
import com.zjh1934.phoneguard.BuildConfig

/** 调试包专用：把按钮坐标打到日志里，模拟器自测按这个点。正式包什么都不做。 */
object E2E {
    fun mark(view: View, name: String) {
        if (!BuildConfig.DEBUG) return
        view.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val at = IntArray(2)
            v.getLocationOnScreen(at)
            Log.i("ANSHOU_E2E", "btn:$name ${at[0] + v.width / 2} ${at[1] + v.height / 2}")
        }
    }

    fun log(message: String) {
        if (BuildConfig.DEBUG) Log.i("ANSHOU_E2E", message)
    }
}
