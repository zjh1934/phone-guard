package com.zjh1934.phoneguard

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * 无障碍服务占位：仅供自检读取「是否开启」状态。
 * 不处理事件、不读取窗口内容、不执行任何动作；不属于指令通道实现。
 */
class GuardAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit
}
