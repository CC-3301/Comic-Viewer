package com.cc3301.comicviewer.core.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 指针自动隐藏的判据（纯逻辑，由 [PointerAutoHide] 承担）。
 *
 * 这一层与 `core/input/` 其余手势同一分工：**判定不是接线**——口径全在这里，`ui/` 只做事件翻译
 * （鼠标位置 / 触摸 / 左键或右键按下）、把 dp 换算成像素并切换图标。时钟注入，下面每条口径都由用例直接驱动，
 * 不需要组合、帧时钟、真实时间。
 *
 * 钉住的口径（spec §指针自动隐藏）：
 * 1. **停满 3 秒隐藏**：鼠标停止被承认的移动满 3 秒隐藏，计时从最后一次被承认的移动起算；
 * 2. **移动死区**：指针离上一次被承认的位置不足 [DEAD_ZONE_PX] 的移动既不恢复指针、也不重置计时；
 *    判据是直线距离，来回摆动互相抵消、不累加；
 * 3. **起点**：还没观测到指针位置时，第一笔观测只作起点，不恢复指针、不重置计时；
 * 4. **点击拦截**：隐藏时的左键或右键按下恢复指针、重新开始计时，并返回 true（这一整段被消费）；
 *    可见时返回 false（点击照常），也不重置计时；抬起后的下一次点击照常；
 * 5. **其他恢复**：双击放大、阅读菜单出现、跨书条出现；恢复后重新开始计时；
 * 6. **面板在场时不隐藏**：这期间触摸面板也不隐藏，退场后重新计时；
 * 7. **立即隐藏**：没有面板在场时触摸正文；
 * 8. **滚轮不参与**：判据没有滚轮这一项输入——界面对滚轮不喂任何东西，因此它既不恢复也不重置计时。
 */
class PointerAutoHideTest {
    private var now = 0L

    private val pointer = PointerAutoHide { now }

    /** 指针当前所在位置（px） */
    private var x = 0f
    private var y = 0f

    /** 指针移到 (px, py)（px） */
    private fun moveTo(px: Float, py: Float = 0f) {
        x = px
        y = py
        pointer.onMove(x, y, DEAD_ZONE_PX)
    }

    /** 指针从当前位置移动 [dx]/[dy]（px）；判位移的用例先落一笔当起点 */
    private fun moveBy(dx: Float, dy: Float = 0f) = moveTo(x + dx, y + dy)

    private fun touch() = pointer.onTouch()

    /** 时间前进（不改变指针状态，只把时钟推过去；隐藏与否由 [PointerAutoHide.advance] 收敛） */
    private fun pass(ms: Long) {
        now += ms
        pointer.advance()
    }

    // --- 停满 3 秒隐藏 ---
    @Test
    fun `停止移动满 3 秒隐藏`() {
        pass(2_999)
        assertFalse("差 1 毫秒还不隐藏", pointer.hidden)
        pass(1)
        assertTrue("满 3 秒隐藏", pointer.hidden)
    }

    @Test
    fun `计时从最后一次被承认的移动起算`() {
        moveBy(0f)
        pass(2_000)
        moveBy(DEAD_ZONE_PX)
        pass(2_999)
        assertFalse("最后一次移动之后还没满 3 秒", pointer.hidden)
        pass(1)
        assertTrue(pointer.hidden)
    }

    // --- 移动死区 ---
    @Test
    fun `隐藏期间位移达到死区立即恢复`() {
        moveBy(0f)
        pass(3_000)
        assertTrue(pointer.hidden)
        moveBy(DEAD_ZONE_PX)
        assertFalse("位移达到死区的鼠标移动按可见处理", pointer.hidden)
    }

    @Test
    fun `隐藏期间死区内的移动不恢复`() {
        moveBy(0f)
        pass(3_000)
        assertTrue(pointer.hidden)
        moveBy(DEAD_ZONE_PX - 1f)
        assertTrue("位移不足死区的移动：保持隐藏", pointer.hidden)
    }

    @Test
    fun `死区内的抖动不重置计时`() {
        moveBy(0f)
        pass(2_000)
        moveBy(DEAD_ZONE_PX - 1f)
        pass(999)
        assertFalse("抖动不重置计时", pointer.hidden)
        pass(1)
        assertTrue("计时仍从最后一次被承认的移动起算", pointer.hidden)
    }

    @Test
    fun `来回摆动互相抵消不累加`() {
        moveBy(0f)
        pass(3_000)
        assertTrue(pointer.hidden)
        repeat(10) {
            moveTo(40f)
            moveTo(-40f)
        }
        assertTrue("路径长度累加到 800px，但离上一次被承认的位置始终 40px：保持隐藏", pointer.hidden)
    }

    @Test
    fun `斜向位移按直线距离判`() {
        moveBy(0f)
        pass(3_000)
        assertTrue(pointer.hidden)
        moveBy(30f, 39f)
        assertTrue("斜向 49.2px 不足死区：保持隐藏", pointer.hidden)
        moveBy(0f, 1f)
        assertFalse("斜向正好 50px：按可见处理", pointer.hidden)
    }

    @Test
    fun `达到死区的移动更新上一次被承认的位置`() {
        moveBy(0f)
        pass(3_000)
        assertTrue(pointer.hidden)
        moveBy(DEAD_ZONE_PX)
        assertFalse(pointer.hidden)
        pass(3_000)
        assertTrue(pointer.hidden)
        moveBy(DEAD_ZONE_PX - 1f)
        assertTrue("距上一次被承认的位置不足死区", pointer.hidden)
        moveBy(1f)
        assertFalse("距上一次被承认的位置达到死区", pointer.hidden)
    }

    @Test
    fun `还没观测到位置时第一笔只作起点`() {
        pass(3_000)
        assertTrue(pointer.hidden)
        moveBy(500f, 500f)
        assertTrue("第一笔只作起点，不算移动", pointer.hidden)
        moveBy(DEAD_ZONE_PX - 1f)
        assertTrue("距起点不足死区", pointer.hidden)
        moveBy(1f)
        assertFalse("距起点达到死区", pointer.hidden)
    }

    @Test
    fun `死区按每次传入的像素判`() {
        moveBy(0f)
        pass(3_000)
        assertTrue(pointer.hidden)
        pointer.onMove(60f, 0f, 100f)
        assertTrue("60px 不足这次传入的 100px：保持隐藏", pointer.hidden)
        pointer.onMove(100f, 0f, 100f)
        assertFalse("100px 达到这次传入的死区：按可见处理", pointer.hidden)
    }

    @Test
    fun `隐藏期间不停被承认的移动就一直可见`() {
        moveBy(0f)
        pass(3_000)
        repeat(10) {
            pass(2_999)
            moveBy(DEAD_ZONE_PX)
        }
        assertFalse("每动一次都重新计时，永远差最后 1 毫秒", pointer.hidden)
    }

    @Test
    fun `恢复后重新计时`() {
        moveBy(0f)
        pass(3_000)
        moveBy(DEAD_ZONE_PX)
        pass(2_999)
        assertFalse("恢复后从这次移动重新起算", pointer.hidden)
        pass(1)
        assertTrue("重新计满 3 秒再次隐藏", pointer.hidden)
    }

    // --- 点击拦截 ---
    @Test
    fun `隐藏时按下只唤醒并消费这一段`() {
        pass(3_000)
        assertTrue(pointer.hidden)
        assertTrue("隐藏时的左键或右键按下：这一段被消费", pointer.onWakeClick())
        assertFalse("按下立即恢复指针", pointer.hidden)
    }

    @Test
    fun `唤醒后重新计时`() {
        pass(3_000)
        pointer.onWakeClick()
        pass(2_999)
        assertFalse("唤醒时重新起算", pointer.hidden)
        pass(1)
        assertTrue("唤醒满 3 秒再次隐藏", pointer.hidden)
    }

    @Test
    fun `唤醒后的下一次点击照常`() {
        pass(3_000)
        assertTrue(pointer.onWakeClick())
        assertFalse("第二次按下时指针已可见：不再消费", pointer.onWakeClick())
        assertFalse(pointer.hidden)
    }

    @Test
    fun `可见时点击不重置计时`() {
        pass(2_000)
        assertFalse("可见时的点击照常，不消费", pointer.onWakeClick())
        pass(999)
        assertFalse("点击不重置隐藏计时", pointer.hidden)
        pass(1)
        assertTrue("计时仍从最后一次移动起算", pointer.hidden)
    }

    // --- 其他恢复 ---
    @Test
    fun `双击放大恢复并重新计时`() {
        pass(3_000)
        assertTrue(pointer.hidden)
        pointer.onDoubleTapZoom()
        assertFalse("双击放大立即恢复", pointer.hidden)
        pass(2_999)
        assertFalse("恢复后重新计时", pointer.hidden)
        pass(1)
        assertTrue(pointer.hidden)
    }

    @Test
    fun `打开阅读菜单立即恢复`() {
        pass(3_000)
        assertTrue(pointer.hidden)
        pointer.setPanelPresent(PointerPanel.MENU, true)
        assertFalse("打开菜单立即恢复", pointer.hidden)
    }

    @Test
    fun `跨书条出现立即恢复`() {
        pass(3_000)
        assertTrue(pointer.hidden)
        pointer.setPanelPresent(PointerPanel.CROSS_BOOK, true)
        assertFalse("跨书条出现立即恢复", pointer.hidden)
    }

    // --- 面板在场时不隐藏 ---
    @Test
    fun `阅读菜单在场期间到点不隐藏`() {
        pointer.setPanelPresent(PointerPanel.MENU, true)
        pass(10_000)
        assertFalse("菜单开着时鼠标不动也保持可见", pointer.hidden)
    }

    @Test
    fun `跨书条在场期间到点不隐藏`() {
        pointer.setPanelPresent(PointerPanel.CROSS_BOOK, true)
        pass(10_000)
        assertFalse("跨书条在场时鼠标不动也保持可见", pointer.hidden)
    }

    @Test
    fun `两个面板都退场后才重新计时`() {
        pointer.setPanelPresent(PointerPanel.MENU, true)
        pointer.setPanelPresent(PointerPanel.CROSS_BOOK, true)
        pass(5_000)
        pointer.setPanelPresent(PointerPanel.MENU, false)
        pass(5_000)
        assertFalse("还有一个面板在场：不安排隐藏", pointer.hidden)
        pointer.setPanelPresent(PointerPanel.CROSS_BOOK, false)
        pass(2_999)
        assertFalse("最后一个退场时重新起算", pointer.hidden)
        pass(1)
        assertTrue(pointer.hidden)
    }

    @Test
    fun `面板开着时触摸面板不隐藏`() {
        pointer.setPanelPresent(PointerPanel.MENU, true)
        touch()
        assertFalse("菜单开着时触摸（落在菜单上）不隐藏指针", pointer.hidden)
    }

    // --- 立即隐藏 ---
    @Test
    fun `触摸正文立即隐藏`() {
        assertFalse(pointer.hidden)
        touch()
        assertTrue("没有面板在场时触摸正文立即隐藏", pointer.hidden)
    }

    @Test
    fun `菜单关闭后触摸正文立即隐藏`() {
        pointer.setPanelPresent(PointerPanel.MENU, true)
        pass(1_000)
        pointer.setPanelPresent(PointerPanel.MENU, false)
        touch()
        assertTrue(pointer.hidden)
    }

    // --- 到点剩余延时（界面只等这个值）---
    @Test
    fun `剩余延时按注入时钟算出`() {
        assertEquals(POINTER_HIDE_DELAY_MILLIS, pointer.state().hideDelayMillis)
        now += 1_000
        assertEquals("剩余值出自注入的那个时钟", 2_000L, pointer.state().hideDelayMillis)
    }

    @Test
    fun `已隐藏与面板开着时没有剩余延时`() {
        pass(3_000)
        assertEquals("已隐藏：没有待处理的计时", 0L, pointer.state().hideDelayMillis)
        pointer.onDoubleTapZoom()
        assertEquals(POINTER_HIDE_DELAY_MILLIS, pointer.state().hideDelayMillis)
        pointer.setPanelPresent(PointerPanel.MENU, true)
        assertEquals("面板开着：不安排隐藏", 0L, pointer.state().hideDelayMillis)
    }

    private companion object {
        /** 移动死区（px）：判据只吃像素，界面侧按 LocalDensity 把 50dp 换算后传进来 */
        const val DEAD_ZONE_PX = 50f
    }
}
