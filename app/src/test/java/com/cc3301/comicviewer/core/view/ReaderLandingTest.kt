package com.cc3301.comicviewer.core.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.roundToInt

/**
 * 开书落地：首帧页号与页内偏移由 [readerLanding] 一处给出，页比例的取值顺序由 [pageAspectOf] 一处给出。
 *
 * 判据（见 `docs/spec/reader.md` §重建后的位置恢复、§页高：开书与跳页）：记住的位置按**恢复那一刻的页高**
 * 折回像素；没有记住的位置时落入口页页首。
 */
class ReaderLandingTest {

    /** dp → px：屏幕密度 3 倍 */
    private val toPx: (Float) -> Int = { (it * 3f).roundToInt() }

    @Test
    fun `页比例先取页头 再取本页记住 最后取最近画出`() {
        assertEquals("页头排第一", 0.5f, pageAspectOf(0.5f, 0.6f, 0.7f))
        assertEquals("页头读不出才用本页记住的", 0.6f, pageAspectOf(null, 0.6f, 0.7f))
        assertEquals("前两级都没有才用最近画出的", 0.7f, pageAspectOf(null, null, 0.7f))
        assertNull("三级都给不出 = 交给一屏高那一档", pageAspectOf(null, null, null))
        assertEquals("算不出比例的那一级按没有处理", 0.6f, pageAspectOf(0f, 0.6f, 0.7f))
        assertEquals("算不出比例的那一级按没有处理", 0.7f, pageAspectOf(Float.NaN, -1f, 0.7f))
    }

    @Test
    fun `没有记住的位置时落入口页页首`() {
        val landing = readerLanding(
            anchor = null,
            startIndex = 4,
            widthDp = 1080f,
            viewportHeightDp = 1920f,
            toPx = toPx,
            aspectOf = { 2f / 3f },
        )
        assertEquals("页号落到入口页", 4, landing.page)
        assertEquals("偏移归零", 0, landing.offsetPx)
    }

    @Test
    fun `记住的位置按锚点页的页高折回像素`() {
        // 锚点页是 2:3 竖图：1080dp 宽 ⇒ 1620dp 高 ⇒ 4860px；页内滚过 50% ⇒ 2430px
        val landing = readerLanding(
            anchor = ReaderScrollAnchor(page = 5, percent = 0.5f),
            startIndex = 0,
            widthDp = 1080f,
            viewportHeightDp = 1920f,
            toPx = toPx,
            aspectOf = { index -> if (index == 5) 2f / 3f else null },
        )
        assertEquals("页号用记住的那一页", 5, landing.page)
        assertEquals(2430, landing.offsetPx)
    }

    @Test
    fun `锚点页没有比例时按一屏高折回像素`() {
        // 一屏高 1920dp ⇒ 5760px；页内滚过 25% ⇒ 1440px
        val landing = readerLanding(
            anchor = ReaderScrollAnchor(page = 2, percent = 0.25f),
            startIndex = 0,
            widthDp = 1080f,
            viewportHeightDp = 1920f,
            toPx = toPx,
            aspectOf = { null },
        )
        assertEquals(2, landing.page)
        assertEquals(1440, landing.offsetPx)
    }

    @Test
    fun `页高按锚点页取 不按入口页取`() {
        val asked = mutableListOf<Int>()
        readerLanding(
            anchor = ReaderScrollAnchor(page = 7, percent = 0f),
            startIndex = 1,
            widthDp = 1080f,
            viewportHeightDp = 1920f,
            toPx = toPx,
            aspectOf = { index ->
                asked += index
                1f
            },
        )
        assertEquals("只问锚点页那一页的比例", listOf(7), asked)
    }
}
