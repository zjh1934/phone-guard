package com.zjh1934.phoneguard

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.zjh1934.phoneguard.remote.VirtualScreen

/** 只在调试包里：模拟器自测在后台屏上打开它，试点按、填字和「发送」确认。 */
class DebugActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        VirtualScreen.forceGesture = intent.getStringExtra("gesture") == "1"
        val status = TextView(this).apply {
            text = "还没发送"
            textSize = 20f
        }
        val input = EditText(this).apply { hint = "在这里填字" }
        val normal = Button(this).apply {
            text = "普通按钮"
            setOnClickListener { status.text = "点了普通按钮" }
        }
        val send = Button(this).apply {
            text = "发送"
            setOnClickListener { status.text = "已发送：${input.text}" }
        }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(48, 160, 48, 48)
                addView(status)
                addView(input)
                addView(normal)
                addView(send)
            },
        )
    }
}
