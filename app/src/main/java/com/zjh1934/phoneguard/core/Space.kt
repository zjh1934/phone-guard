package com.zjh1934.phoneguard.core

/**
 * 控制端用的唯一坐标系：画面宽 540，高按屏幕比例。截图、界面节点、点按、滑动全是这一套，
 * 换手机、重新配对都不用换算。
 */
class Space(private val realWidth: Int, private val realHeight: Int) {
    val width = WIDTH
    val height = (realHeight.toLong() * WIDTH / realWidth.coerceAtLeast(1)).toInt()

    fun toReal(x: Int, y: Int): Pair<Int, Int> =
        (x.toLong() * realWidth / WIDTH).toInt().coerceIn(0, realWidth - 1) to
            (y.toLong() * realWidth / WIDTH).toInt().coerceIn(0, realHeight - 1)

    fun fromReal(x: Int, y: Int): Pair<Int, Int> =
        (x.toLong() * WIDTH / realWidth.coerceAtLeast(1)).toInt() to
            (y.toLong() * WIDTH / realWidth.coerceAtLeast(1)).toInt()

    companion object {
        const val WIDTH = 540
    }
}
