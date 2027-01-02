package com.zjh1934.phoneguard

import com.zjh1934.phoneguard.core.PresenceCfg
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PresenceCfgTest {
    @Test
    fun defaultsAreResidentAndNeverAutoHide() {
        val cfg = PresenceCfg()
        assertTrue(cfg.enabled)
        assertTrue(cfg.resident)
        assertEquals(0, cfg.idleHideSec)
        assertEquals(72, cfg.widthDp)
        assertEquals(96, cfg.heightDp)
        assertEquals("auto", cfg.mode)
    }

    @Test
    fun mergeClampsAndIgnoresUnknown() {
        val cfg = PresenceCfg().merged(
            JSONObject()
                .put("widthDp", 999)
                .put("idleHideSec", -5)
                .put("alpha", 0.01)
                .put("mode", "bogus")
                .put("scaleType", "crop")
                .put("whatever", 1),
        )
        assertEquals(200, cfg.widthDp)
        assertEquals(0, cfg.idleHideSec)
        assertEquals(0.3, cfg.alpha, 0.0001)
        assertEquals("auto", cfg.mode)
        assertEquals("crop", cfg.scaleType)
    }

    @Test
    fun aspectLockFollowsWidth() {
        val cfg = PresenceCfg().merged(JSONObject().put("widthDp", 96))
        assertEquals(128, cfg.heightDp)
        val free = PresenceCfg(aspectLock = false).merged(JSONObject().put("widthDp", 96))
        assertEquals(96, free.heightDp)
    }

    @Test
    fun materialNameIsSanitized() {
        val cfg = PresenceCfg().merged(JSONObject().put("material", "../working set!"))
        assertEquals("workingset", cfg.material)
    }

    @Test
    fun snapTuckGlowMergeAndClamp() {
        val cfg = PresenceCfg().merged(
            JSONObject().put("snapEdge", false).put("tuck", false)
                .put("peekDp", 999).put("statusGlow", false),
        )
        assertFalse(cfg.snapEdge)
        assertFalse(cfg.tuck)
        assertEquals(48, cfg.peekDp)
        assertFalse(cfg.statusGlow)
        val back = PresenceCfg.fromJson(cfg.toJson())
        assertFalse(back.snapEdge)
        assertEquals(48, back.peekDp)
    }

    @Test
    fun boxHeightFollowsMaterialAspect() {
        // 素材 3:4（宽高比 0.75），宽 72 → 高 96
        assertEquals(96, PresenceCfg.boxHeightDp(72, 0.75, true, 50))
        // 方图宽 100 → 高 100
        assertEquals(100, PresenceCfg.boxHeightDp(100, 1.0, true, 50))
        // 没锁定或比例未知 → 用配置高度
        assertEquals(50, PresenceCfg.boxHeightDp(72, 0.75, false, 50))
        assertEquals(50, PresenceCfg.boxHeightDp(72, 0.0, true, 50))
        // 极端比例夹紧
        assertEquals(300, PresenceCfg.boxHeightDp(200, 0.1, true, 50))
    }

    @Test
    fun jsonRoundTrip() {
        val cfg = PresenceCfg(enabled = false, mode = "thumb", material = "working", thumbFps = 10)
        val back = PresenceCfg.fromJson(cfg.toJson())
        assertFalse(back.enabled)
        assertEquals("thumb", back.mode)
        assertEquals("working", back.material)
        assertEquals(10, back.thumbFps)
    }
}
