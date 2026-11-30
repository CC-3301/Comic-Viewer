package com.cc3301.comicviewer.core.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 鼠标拖动的系统手势禁区（spec §底边系统手势带）：
 * 带高每边取 `systemGestures` 与 `systemBars` 在该边上的较大值；
 * 判定看**按下点**（窗口坐标），四条边都算，落在带内即整段作废。
 */
class SystemGestureBandsTest {

    /** 1080×2400 的窗口；默认只有底边 48px 禁区 */
    private fun bands(
        top: Float = 0f,
        bottom: Float = 48f,
        left: Float = 0f,
        right: Float = 0f,
    ) = SystemGestureBands(top = top, bottom = bottom, left = left, right = right)

    private fun hit(x: Float, y: Float, bands: SystemGestureBands = bands()): Boolean =
        inSystemGestureBands(
            x = x,
            y = y,
            windowWidthPx = 1080f,
            windowHeightPx = 2400f,
            bands = bands,
        )

    // ---------- 底边：带内（含带的内边界）与带外 ----------
    @Test
    fun `底边带内（含带的内边界）算禁区`() {
        assertTrue(hit(x = 540f, y = 2400f - 48f))
        assertTrue(hit(x = 540f, y = 2399f))
    }

    @Test
    fun `底边带外不算禁区`() {
        assertFalse(hit(x = 540f, y = 2400f - 49f))
    }

    // ---------- 四条边都算 ----------
    @Test
    fun `顶边带内算禁区`() {
        assertTrue(hit(x = 540f, y = 20f, bands = bands(top = 48f, bottom = 0f)))
        assertFalse(hit(x = 540f, y = 49f, bands = bands(top = 48f, bottom = 0f)))
    }

    @Test
    fun `左右两条边各算各的`() {
        val side = bands(bottom = 0f, left = 24f, right = 32f)
        assertTrue(hit(x = 10f, y = 1200f, bands = side))
        assertTrue(hit(x = 1080f - 20f, y = 1200f, bands = side))
        assertFalse(hit(x = 30f, y = 1200f, bands = side))
        assertFalse(hit(x = 1080f - 40f, y = 1200f, bands = side))
    }

    // ---------- 每边取手势区与系统栏的较大值 ----------
    @Test
    fun `每边取手势区与系统栏的较大值`() {
        val gestures = bands(top = 0f, bottom = 24f, left = 24f, right = 24f)
        val bars = bands(top = 48f, bottom = 48f, left = 0f, right = 0f)
        assertEquals(
            bands(top = 48f, bottom = 48f, left = 24f, right = 24f),
            gestures.union(bars),
        )
    }

    @Test
    fun `三键导航手势区为 0 时底边靠系统栏兜住`() {
        // 三键导航：systemGestures 四边全 0，systemBars 底边 48px
        val threeButton = bands(top = 0f, bottom = 0f, left = 0f, right = 0f)
            .union(bands(top = 0f, bottom = 48f, left = 0f, right = 0f))
        assertTrue("带高不许塌成 0", hit(x = 540f, y = 2390f, bands = threeButton))
    }

    @Test
    fun `两份 inset 都为 0 时中间起手不算禁区`() {
        val none = bands(top = 0f, bottom = 0f, left = 0f, right = 0f)
            .union(bands(top = 0f, bottom = 0f, left = 0f, right = 0f))
        assertFalse(hit(x = 540f, y = 1200f, bands = none))
    }
}
