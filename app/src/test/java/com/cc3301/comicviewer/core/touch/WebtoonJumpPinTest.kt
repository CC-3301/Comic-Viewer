package com.cc3301.comicviewer.core.touch

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 条漫跳页落地后的「当前页 = 这次跳页的目标页」（spec 故事 30）：跳页之后中线判据暂停，
 * 只在用户**真的滚动了**（拖动或滚轮产生了非零位移）时解除；没有输入口事件的位置变化
 * （布局落定、页高替换、列表重排）不解除；点击翻页与音量键翻页是新的跳页，按新目标页继续钉住。
 */
class WebtoonJumpPinTest {

    /** 列表此刻的滚动位置：顶部可见页 + 页内已滚像素 */
    private fun at(index: Int, offsetPx: Int = 0) = WebtoonScrollPosition(index = index, offsetPx = offsetPx)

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
    fun `没有输入口的事件 位置自己变了不解除暂停`() {
        // 布局落定、页高替换、列表重排：位置动了，但没有用户输入
        val pin = WebtoonJumpPin()
        pin.pin(page = 10)
        pin.onScrollPosition(at = at(index = 12, offsetPx = 300))
        pin.onScrollPosition(at = at(index = 15))
        assertEquals("这些位移不是用户滚动", 10, pin.currentPage(actual = 15))
    }

    @Test
    fun `真的滚动了才解除暂停`() {
        val pin = WebtoonJumpPin()
        pin.pin(page = 10)
        pin.onUserInput(at = at(index = 10))
        // 起手那一刻位置还没变：内建滚动要先过斜率才滚
        pin.onScrollPosition(at = at(index = 10))
        assertEquals("位置没变，还不算滚动", 10, pin.currentPage(actual = 12))
        pin.onScrollPosition(at = at(index = 10, offsetPx = 240))
        assertEquals("列表真的离开了起手位置，解除之后回到中线判据", 12, pin.currentPage(actual = 12))
    }

    @Test
    fun `起手之后一帧都没滚 不解除暂停`() {
        // 滚到头、从边上起手：用户按下了也动了手指，但列表一帧都没动
        val pin = WebtoonJumpPin()
        pin.pin(page = 10)
        pin.onUserInput(at = at(index = 10))
        repeat(3) { pin.onScrollPosition(at = at(index = 10)) }
        assertEquals("没有非零位移，暂停不解除", 10, pin.currentPage(actual = 12))
    }

    @Test
    fun `鼠标拖动真的落了增量 解除暂停`() {
        // 鼠标拖动由修饰符自己落地，落地增量为零时不报（到头、带内起手）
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
        pin.onUserInput(at = at(index = 10))
        pin.onScrollPosition(at = at(index = 10, offsetPx = 240))
        pin.currentPage(actual = 12)
        pin.pin(page = 4)
        assertEquals(4, pin.currentPage(actual = 6))
    }

    @Test
    fun `翻页跳到一个新目标之后 之前那次输入不再解除`() {
        // 用户按下滚轮但列表还在旧位置，随即按音量键翻页：翻页是一次新的跳页，重新钉住
        val pin = WebtoonJumpPin()
        pin.pin(page = 10)
        pin.onUserInput(at = at(index = 10))
        pin.pin(page = 20)
        pin.onScrollPosition(at = at(index = 20, offsetPx = 500))
        assertEquals("新跳页按新目标页继续钉住", 20, pin.currentPage(actual = 22))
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
}
