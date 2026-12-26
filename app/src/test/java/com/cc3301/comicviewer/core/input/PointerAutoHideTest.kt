package com.cc3301.comicviewer.core.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 阅读器指针自动隐藏判据（规格见 `docs/spec/reader.md` §鼠标指针）：
 * 停满 3 秒隐藏、50dp 移动死区、起点只作起点、按下恢复、触摸立即隐藏、
 * 面板在场不隐藏、双击放大恢复。
 */
class PointerAutoHideTest {
    private var now = 0L
    private val autoHide = PointerAutoHide { now }

    private fun advanceTo(millis: Long) {
        now = millis
        autoHide.advance()
    }

    @Test
    fun `停止移动满 3 秒隐藏`() {
        advanceTo(POINTER_HIDE_DELAY_MILLIS - 1)
        assertFalse(autoHide.hidden)
        advanceTo(POINTER_HIDE_DELAY_MILLIS)
        assertTrue(autoHide.hidden)
    }

    @Test
    fun `计时从最后一次被承认的移动起算`() {
        autoHide.onMove(0f, 0f, 10f)
        autoHide.onMove(100f, 100f, 10f)
        now = 2_000L
        autoHide.onMove(200f, 200f, 10f)
        advanceTo(4_999L)
        assertFalse(autoHide.hidden)
        advanceTo(5_000L)
        assertTrue(autoHide.hidden)
    }

    @Test
    fun `隐藏期间位移达到死区立即恢复`() {
        autoHide.onMove(0f, 0f, 10f)
        autoHide.onMove(100f, 100f, 10f)
        advanceTo(POINTER_HIDE_DELAY_MILLIS)
        assertTrue(autoHide.hidden)
        autoHide.onMove(150f, 100f, 10f)
        assertFalse(autoHide.hidden)
    }

    @Test
    fun `死区内的抖动不重置计时`() {
        autoHide.onMove(0f, 0f, 10f)
        autoHide.onMove(100f, 100f, 10f)
        now = 2_000L
        autoHide.onMove(105f, 104f, 10f)
        advanceTo(POINTER_HIDE_DELAY_MILLIS)
        assertTrue(autoHide.hidden)
    }

    @Test
    fun `来回摆动互相抵消不累加`() {
        autoHide.onMove(0f, 0f, 10f)
        autoHide.onMove(100f, 100f, 10f)
        repeat(5) {
            now += 500L
            autoHide.onMove(107f, 100f, 10f)
            autoHide.onMove(100f, 100f, 10f)
            autoHide.advance()
            assertFalse(autoHide.hidden)
        }
        advanceTo(3_000L + 2_500L)
        assertTrue(autoHide.hidden)
    }

    @Test
    fun `斜向位移按直线距离判`() {
        autoHide.onMove(0f, 0f, 10f)
        autoHide.onMove(100f, 100f, 10f)
        now = 2_000L
        // dx、dy 各 8px 都不足 10，但直线距离约 11.3px 达到死区
        autoHide.onMove(108f, 108f, 10f)
        advanceTo(4_999L)
        assertFalse(autoHide.hidden)
        advanceTo(5_000L)
        assertTrue(autoHide.hidden)
    }

    @Test
    fun `达到死区的移动更新上一次被承认的位置`() {
        autoHide.onMove(0f, 0f, 10f)
        autoHide.onMove(100f, 100f, 10f)
        now = 2_000L
        autoHide.onMove(120f, 100f, 10f)
        now = 3_000L
        // 离新位置 5px（不足死区）；若仍按旧位置 100 算会误判为 25px 的移动
        autoHide.onMove(125f, 100f, 10f)
        advanceTo(4_999L)
        assertFalse(autoHide.hidden)
        advanceTo(5_000L)
        assertTrue(autoHide.hidden)
    }

    @Test
    fun `隐藏期间死区内的抖动不恢复`() {
        autoHide.onMove(0f, 0f, 10f)
        autoHide.onMove(100f, 100f, 10f)
        advanceTo(POINTER_HIDE_DELAY_MILLIS)
        assertTrue(autoHide.hidden)
        autoHide.onMove(105f, 105f, 10f)
        assertTrue(autoHide.hidden)
    }

    @Test
    fun `还没观测到位置时第一笔只作起点`() {
        autoHide.onMove(500f, 500f, 10f)
        assertFalse(autoHide.hidden)
        advanceTo(POINTER_HIDE_DELAY_MILLIS)
        assertTrue(autoHide.hidden)
    }

    @Test
    fun `死区按每次传入的像素判`() {
        autoHide.onMove(0f, 0f, 10f)
        autoHide.onMove(100f, 100f, 10f)
        autoHide.onMove(112f, 100f, 20f)
        advanceTo(POINTER_HIDE_DELAY_MILLIS)
        assertTrue(autoHide.hidden)
    }

    @Test
    fun `隐藏期间不停被承认的移动就一直可见`() {
        autoHide.onMove(0f, 0f, 10f)
        autoHide.onMove(100f, 100f, 10f)
        now = 2_000L
        autoHide.onMove(200f, 100f, 10f)
        now = 4_000L
        autoHide.onMove(300f, 100f, 10f)
        advanceTo(6_999L)
        assertFalse(autoHide.hidden)
    }

    @Test
    fun `隐藏时按下恢复指针并重新计时`() {
        autoHide.onMove(0f, 0f, 10f)
        autoHide.onMove(100f, 100f, 10f)
        advanceTo(POINTER_HIDE_DELAY_MILLIS)
        assertTrue(autoHide.hidden)
        now = 4_000L
        autoHide.onPress()
        assertFalse(autoHide.hidden)
        advanceTo(6_999L)
        assertFalse(autoHide.hidden)
        advanceTo(7_000L)
        assertTrue(autoHide.hidden)
    }

    @Test
    fun `可见时按下不重置计时`() {
        autoHide.onMove(0f, 0f, 10f)
        autoHide.onMove(100f, 100f, 10f)
        now = 2_000L
        autoHide.onPress()
        advanceTo(POINTER_HIDE_DELAY_MILLIS)
        assertTrue(autoHide.hidden)
    }

    @Test
    fun `触摸立即隐藏`() {
        autoHide.onMove(0f, 0f, 10f)
        autoHide.onMove(100f, 100f, 10f)
        autoHide.onTouch()
        assertTrue(autoHide.hidden)
    }

    @Test
    fun `面板出现恢复指针并暂停隐藏`() {
        autoHide.onMove(0f, 0f, 10f)
        autoHide.onMove(100f, 100f, 10f)
        advanceTo(POINTER_HIDE_DELAY_MILLIS)
        assertTrue(autoHide.hidden)
        now = 4_000L
        autoHide.setPanelPresent(PointerPanel.MENU, true)
        assertFalse(autoHide.hidden)
        advanceTo(100_000L)
        assertFalse(autoHide.hidden)
        autoHide.onTouch()
        assertFalse(autoHide.hidden)
    }

    @Test
    fun `面板全部退场后重新计时`() {
        autoHide.setPanelPresent(PointerPanel.MENU, true)
        autoHide.setPanelPresent(PointerPanel.CROSS_BOOK, true)
        now = 10_000L
        autoHide.setPanelPresent(PointerPanel.MENU, false)
        advanceTo(12_999L)
        assertFalse(autoHide.hidden)
        now = 20_000L
        autoHide.setPanelPresent(PointerPanel.CROSS_BOOK, false)
        advanceTo(22_999L)
        assertFalse(autoHide.hidden)
        advanceTo(23_000L)
        assertTrue(autoHide.hidden)
    }

    @Test
    fun `双击放大恢复并重新计时`() {
        autoHide.onMove(0f, 0f, 10f)
        autoHide.onMove(100f, 100f, 10f)
        advanceTo(POINTER_HIDE_DELAY_MILLIS)
        assertTrue(autoHide.hidden)
        now = 4_000L
        autoHide.onDoubleTapZoom()
        assertFalse(autoHide.hidden)
        advanceTo(6_999L)
        assertFalse(autoHide.hidden)
        advanceTo(7_000L)
        assertTrue(autoHide.hidden)
    }

    @Test
    fun `状态给出显隐与剩余延时`() {
        autoHide.onMove(0f, 0f, 10f)
        autoHide.onMove(100f, 100f, 10f)
        now = 1_000L
        assertEquals(PointerAutoHideState(hidden = false, hideDelayMillis = 2_000L), autoHide.state())
        advanceTo(POINTER_HIDE_DELAY_MILLIS)
        assertEquals(PointerAutoHideState(hidden = true, hideDelayMillis = 0L), autoHide.state())
    }
}
