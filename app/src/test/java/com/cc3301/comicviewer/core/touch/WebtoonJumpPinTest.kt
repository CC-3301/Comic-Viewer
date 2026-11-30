package com.cc3301.comicviewer.core.touch

import com.cc3301.comicviewer.core.input.MouseDragEffect
import com.cc3301.comicviewer.core.input.MouseDragInput
import com.cc3301.comicviewer.core.input.MouseDragScrollGesture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 条漫跳页落地后的「当前页 = 这次跳页的目标页」（spec 故事 30）：跳页之后中线判据暂停，
 * 只有用户自己产生的一次滚动解除；布局落定、页高替换、列表重排造成的位移不解除。
 */
class WebtoonJumpPinTest {

    @Test
    fun `没跳页时报中线判据的结果`() {
        val pin = WebtoonJumpPin()
        assertEquals(3, pin.currentPage(actual = 3))
    }

    @Test
    fun `跳页之后报目标页 而不是中线落到的页`() {
        val pin = WebtoonJumpPin()
        pin.pin(page = 10)
        // 落地后列表自己动：页高被真实比例替换、列表重排，中线判据这时落到 12
        assertEquals("落地后报的是这次跳页的目标页", 10, pin.currentPage(actual = 12))
    }

    @Test
    fun `位移换了多少次页都不解除暂停`() {
        val pin = WebtoonJumpPin()
        pin.pin(page = 10)
        assertEquals(10, pin.currentPage(actual = 12))
        assertEquals(10, pin.currentPage(actual = 15))
        assertEquals(10, pin.currentPage(actual = 10))
    }

    @Test
    fun `用户自己滚动一次解除暂停`() {
        val pin = WebtoonJumpPin()
        pin.pin(page = 10)
        pin.release()
        assertEquals("解除之后回到中线判据", 12, pin.currentPage(actual = 12))
    }

    @Test
    fun `连续两次跳页 报后一次的目标页`() {
        val pin = WebtoonJumpPin()
        pin.pin(page = 10)
        // 上一次还在落地就把中线带到了 12，这时再跳一次
        pin.currentPage(actual = 12)
        pin.pin(page = 20)
        assertEquals(20, pin.currentPage(actual = 22))
    }

    @Test
    fun `解除之后再次跳页 重新钉住`() {
        val pin = WebtoonJumpPin()
        pin.pin(page = 10)
        pin.release()
        pin.currentPage(actual = 12)
        pin.pin(page = 4)
        assertEquals(4, pin.currentPage(actual = 6))
    }

    @Test
    fun `跳到首页报首页`() {
        val pin = WebtoonJumpPin()
        pin.pin(page = 0)
        assertEquals(0, pin.currentPage(actual = 2))
    }

    @Test
    fun `跳到末页报末页`() {
        val pin = WebtoonJumpPin()
        pin.pin(page = 9)
        assertEquals(9, pin.currentPage(actual = 7))
    }

    @Test
    fun `边带内起手的鼠标拖动一帧都不滚 因此不解除暂停`() {
        // 按下点落在边的系统手势带内：这一段整段作废（不滚、也不给惯性）
        val gesture = MouseDragScrollGesture(touchSlopPx = 10f)
        gesture.handle(
            MouseDragInput.Down(
                y = 2000f,
                fromMousePrimary = true,
                focusEpoch = 0,
                inSystemGestureBand = true,
            ),
        )
        val scrolled = gesture.handle(
            MouseDragInput.Drag(y = 1500f, consumed = false, focusEpoch = 0),
        ).any { it is MouseDragEffect.ScrollBy && it.deltaPx != 0f }

        val pin = WebtoonJumpPin()
        pin.pin(page = 10)
        if (scrolled) pin.release()

        assertFalse("这种拖动会被系统接走，用户自己没有滚动", scrolled)
        assertEquals("没有发生用户滚动，暂停不解除", 10, pin.currentPage(actual = 12))
    }
}
