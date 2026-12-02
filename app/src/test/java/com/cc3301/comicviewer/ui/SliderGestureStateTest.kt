package com.cc3301.comicviewer.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跳页滑动条手势状态：钉住 [SliderGestureState] 自身的「值 → 页」口径与「预览以哪一页为中心」。
 *
 * 覆盖范围说明：本用例直接驱动状态持有者，**不经过** `ReaderMenu` 的 Compose 接线（`Slider` 的三个参数）；
 * 接线退回「取组合期旧值」的写法时本用例仍全绿——那部分按 `docs/SPEC.md` 的手动验收清单在设备上覆盖。
 * 成因（Material3 点击轨道的调用序列，未在设备复核）见 [SliderGestureState] 的说明。
 *
 * 「点滑动条行任意位置都跳到对应页」在本文件里有**两条**口径：
 * ① 滑块**值** → 页（[SliderGestureState.onValueChange] / `ReaderMenuLayout.seekTargetPage`）——
 *    由 Material3 自己换算值的那条路径用；
 * ② 按下**比例** → 页（[SliderGestureState.onTapFraction]）——`SeekSlider` 自接的点按手势用。
 * 为什么不给 ② 写 Robolectric 端到端触摸用例：同一套用例整套跑时，指针事件在这套 Harness 里
 * **时好时坏**（单跑本类能过、整套跑会丢按下），那种用例是「会闪的门」——因此把可判定的部分
 * 收在纯状态层，端到端留给设备验收。
 */
class SliderGestureStateTest {

    @Test
    fun `点击轨道 抬手前那次值变化就是跳页目标`() {
        val bar = SliderGestureState(initialPage = 10, pageCount = 200)
        bar.onValueChange(150f) // 点击路径只有这一次值变化，之后直接是手势结束
        assertEquals("点击必须跳到该值对应的页，不是点击前的页", 150, bar.onGestureFinished())
    }

    @Test
    fun `拖动多帧 松手跳到最后一帧的值对应的页`() {
        val bar = SliderGestureState(initialPage = 10, pageCount = 200)
        for (page in 20..40) bar.onValueChange(page.toFloat())
        assertEquals(40, bar.onGestureFinished())
    }

    @Test
    fun `拖动中手势被系统取消 按收尾处理`() {
        // 手势被系统取消（指针从事件里消失）不是丢弃：值必须照发，否则页码冻在拖动起点
        val bar = SliderGestureState(initialPage = 10, pageCount = 200)
        for (page in 20..40) bar.onValueChange(page.toFloat())
        assertEquals(40, bar.onGestureCancelled())
        assertFalse("取消后手势结束", bar.gestureActive)
    }

    @Test
    fun `拖动中预览跟随滑块 拖回当前页松手仍是当前页`() {
        val bar = SliderGestureState(initialPage = 10, pageCount = 200)
        assertFalse("手势未开始", bar.gestureActive)
        assertEquals("没有未落地的目标时预览就是滑块所在页", 10, bar.previewTarget)
        bar.onValueChange(42.6f)
        assertTrue("值变化即进入手势中（点击轨道那一次也一样）", bar.gestureActive)
        assertEquals("目标页四舍五入", 43, bar.targetPage)
        assertEquals("手势中预览跟滑块", 43, bar.previewTarget)
        bar.onGestureFinished()
        assertFalse("抬手后手势结束", bar.gestureActive)

        // 拖出去又拖回起点页：值没变 ⇒ 不发跳页（本来就停在这一页，再 goTo 一次是多余动作）
        val roundTrip = SliderGestureState(initialPage = 40, pageCount = 200)
        roundTrip.onValueChange(90f)
        roundTrip.onValueChange(40f)
        assertEquals("没挪动值的手势不发跳页", null, roundTrip.onGestureFinished())
        assertEquals("拖回当前页松手：预览就是那一页，滑块也停在那一页", 40, roundTrip.previewTarget)
    }

    @Test
    fun `点击后跳页还没落地 预览已经以点击页为中心`() {
        val bar = SliderGestureState(initialPage = 10, pageCount = 200)
        bar.onValueChange(150f)
        bar.onGestureFinished()
        // 生产接线里 currentPage 要等 goTo 落地才变：此刻预览必须已经跟到点击位置对应的页
        assertEquals(150, bar.previewTarget)
    }


    @Test
    fun `滑块值越界仍夹在首末页`() {
        val bar = SliderGestureState(initialPage = 10, pageCount = 200)
        bar.onValueChange(500f)
        assertEquals(199, bar.onGestureFinished())
        bar.onValueChange(-12f)
        assertEquals(0, bar.onGestureFinished())
    }

    @Test
    fun `单页书点击轨道不会跳到第二页`() {
        val bar = SliderGestureState(initialPage = 0, pageCount = 1)
        bar.onValueChange(1f)
        assertEquals(0, bar.onGestureFinished())
        assertEquals(0, bar.previewTarget)
    }

    @Test
    fun `菜单外翻页让滑块跟上 手势中不回写`() {
        val bar = SliderGestureState(initialPage = 10, pageCount = 200)
        bar.syncToPage(30)
        assertEquals(30f, bar.value, 0.001f)
        assertEquals("菜单外翻页落地后预览跟到该页", 30, bar.previewTarget)
        bar.onValueChange(90f)
        bar.syncToPage(5) // 手势中：音量键/滚轮翻页不得把滑块闪回旧页
        assertEquals(90f, bar.value, 0.001f)
        assertEquals(90, bar.onGestureFinished())
    }

    @Test
    fun `初值越界时夹回合法页`() {
        assertEquals(199, SliderGestureState(initialPage = 999, pageCount = 200).targetPage)
        assertEquals(0, SliderGestureState(initialPage = -3, pageCount = 200).targetPage)
        assertEquals(0, SliderGestureState(initialPage = 0, pageCount = 0).targetPage)
    }

    // ---------- 页数少的书（点滑动条任意位置都能跳到对应页）----------

    @Test
    fun `没挪动值的手势与取消都不发跳页`() {
        // Material3 自己的点按换算在「按下与抬起之间发生重组」时会退回滑块当前位置：那条通路只报
        // 「没变的值」，此时不能跳页（真跳页由自接手势那条负责）
        val bar = SliderGestureState(initialPage = 4, pageCount = 20)
        bar.onValueChange(4f)
        assertEquals("值没变的手势不发跳页", null, bar.onGestureFinished())
        assertFalse("但手势确实结束了", bar.gestureActive)

        // 点了一下又没挪动：与松手同一判据（值没变就不发），取消支路也一样
        val cancelled = SliderGestureState(initialPage = 4, pageCount = 20)
        cancelled.onValueChange(4f)
        assertEquals(null, cancelled.onGestureCancelled())
        assertFalse("取消也把手势结束了", cancelled.gestureActive)
    }

    @Test
    fun `同一次点按里两条通路算出同一页时只发一次`() {
        // 一次点按：① Material3 先跑（值变了）→ 发出该页；② 自接手势随后按按下位置再算一次同一页 → 不重发
        val bar = SliderGestureState(initialPage = 0, pageCount = 3)
        bar.onValueChange(1.4f)
        assertEquals("第一条通路发出第二页", 1, bar.onGestureFinished())
        assertEquals("第二条通路算出同一页 → 幂等丢掉", null, bar.onTapFraction(0.7f))
        // 真正换一页时仍要发
        assertEquals("换页照发", 2, bar.onTapFraction(0.9f))
    }

    @Test
    fun `菜单外改页后可以再发回同一页`() {
        // 防「跳第 2 页 → 音量键到第 3 页 → 再点第 2 页被静默吞掉」
        val bar = SliderGestureState(initialPage = 0, pageCount = 3)
        assertEquals(1, bar.onTapFraction(0.5f))
        assertEquals("同一页重按不重发", null, bar.onTapFraction(0.5f))
        bar.syncToPage(2)
        assertEquals("页面被菜单外改过后，再点回第 2 页必须照发", 1, bar.onTapFraction(0.5f))
    }

    @Test
    fun `点按比例越界时夹回首末页`() {
        val bar = SliderGestureState(initialPage = 1, pageCount = 3)
        assertEquals("按下位置在行左外侧也落到第一页", 0, bar.onTapFraction(-0.4f))
        assertEquals("按下位置在行右外侧也落到最后一页", 2, bar.onTapFraction(1.7f))
        // 长书：比例直接换算成页位（线性比例）
        val long = SliderGestureState(initialPage = 0, pageCount = 301)
        assertEquals(300, long.lastPage)
        assertEquals(150, long.onTapFraction(0.5f))
        assertEquals(0, long.onTapFraction(0f))
        assertEquals(300, long.onTapFraction(1f))
    }
}

/** 测试便利：一次「值变化 + 手势结束」（点击轨道那一次调用的调用序列），返回要跳的页（可能为 null） */
private fun SliderGestureState.onValueChangeAndFinish(value: Float): Int? {
    onValueChange(value)
    return onGestureFinished()
}
