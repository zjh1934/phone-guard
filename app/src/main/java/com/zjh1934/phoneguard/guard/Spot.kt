package com.zjh1934.phoneguard.guard

import com.zjh1934.phoneguard.GuardAccessibilityService
import com.zjh1934.phoneguard.data.EventLog
import com.zjh1934.phoneguard.data.Store
import com.zjh1934.phoneguard.remote.Screen
import com.zjh1934.phoneguard.sys.Notify
import java.io.File
import kotlin.concurrent.thread
import kotlin.random.Random

/** 随机抽查：只在刷受管应用时、隔一阵截一张，截完会告诉他。支付、银行类永远不截。 */
object Spot {
    fun dir(service: GuardAccessibilityService) = File(service.filesDir, "shots").apply { mkdirs() }

    fun maybe(service: GuardAccessibilityService, id: String) {
        if (!Store.spotCheck || !Store.paired || Session.active || service.overlay.showing) return
        if (id.isEmpty() || id !in Store.managed || Apps.isPayOrBank(id)) return
        val now = System.currentTimeMillis()
        val next = Store.nextShotAt
        if (next == 0L || now - next > 2 * 3_600_000L) {
            Store.nextShotAt = now + Random.nextLong(3, 12) * 60_000L
            return
        }
        if (now < next) return
        Store.nextShotAt = now + Random.nextLong(20, 45) * 60_000L
        thread(name = "anshou-spot") {
            val jpg = Screen.screenshot(service, 540, 60) ?: return@thread
            File(dir(service), "$now.jpg").writeBytes(jpg.bytes)
            dir(service).listFiles()?.sortedByDescending { it.name }?.drop(6)?.forEach { it.delete() }
            val label = Apps.label(service, id)
            EventLog.add("shot", "抽查了一张（正在用$label）")
            Notify.info(service, "刚抽查了一张", "你在用$label，这张会给${Store.herName}看")
        }
    }
}
