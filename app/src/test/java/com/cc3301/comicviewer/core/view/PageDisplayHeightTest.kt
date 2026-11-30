package com.cc3301.comicviewer.core.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 显示前页高：**页文件自带宽高 → 同书最近一次画出来的页的比例 → 一屏高**，三级都给不出才退回固定占位高。
 *
 * 判据（见 `docs/spec/reader.md` 的「页高：开书与跳页」）：开书首屏与跳页落地的目标页都先按这里的页高摆好再显示，
 * 屏上任何一页的位置因此不随真图到达而变。
 */
class PageDisplayHeightTest {

    @Test
    fun `页文件自带的宽高优先于同书最近画出来的比例`() {
        // 这一页是 2:3 竖图（宽 / 高 = 0.6667）：1080dp 宽 ⇒ 1620dp 高；
        // 同书上一页是方图（比例 1）⇒ 若被它顶替会得到 1080dp
        assertEquals(1620f, pageDisplayHeightDp(1080f, 2f / 3f, 1f, 1920f), 0.01f)
        // 反过来验一次：同一个最近比例下，页头比例一变，高度跟着页头走
        assertEquals(540f, pageDisplayHeightDp(1080f, 2f, 1f, 1920f), 0.01f)
    }

    @Test
    fun `页头读不出时用同书最近一次画出来的页的比例`() {
        // 页头 null（读不出宽高）：退回同书上一页的比例 0.5 ⇒ 2160dp
        assertEquals(2160f, pageDisplayHeightDp(1080f, null, 0.5f, 1920f), 0.01f)
        // 页头比例非法（0 / 负数 / NaN / 无穷）同样退回最近比例
        listOf(0f, -0.5f, Float.NaN, Float.POSITIVE_INFINITY).forEach { bad ->
            assertEquals("页头比例 $bad", 2160f, pageDisplayHeightDp(1080f, bad, 0.5f, 1920f), 0.01f)
        }
    }

    @Test
    fun `页头与最近比例都给不出时用一屏高`() {
        // 刚进一本没打开过的书、页头也读不出：一屏高 = 1920dp
        assertEquals(1920f, pageDisplayHeightDp(1080f, null, null, 1920f), 0.01f)
    }

    @Test
    fun `一屏高也量不到时退回固定占位高`() {
        // 布局首帧量不到视口高（null）或量到的不是正数/有限值
        assertEquals(PAGE_PLACEHOLDER_HEIGHT_DP, pageDisplayHeightDp(1080f, null, null, null), 0.01f)
        listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY).forEach { bad ->
            assertEquals("一屏高 $bad", PAGE_PLACEHOLDER_HEIGHT_DP, pageDisplayHeightDp(1080f, null, null, bad), 0.01f)
        }
    }

    @Test
    fun `容器宽量不到时按一屏高摆`() {
        // 宽度 0（布局首帧）时除法给不出可用高度：按退路落到一屏高，不给 0 / 无穷
        assertEquals(1920f, pageDisplayHeightDp(0f, 2f / 3f, null, 1920f), 0.01f)
        assertEquals(1920f, pageDisplayHeightDp(Float.NaN, 2f / 3f, null, 1920f), 0.01f)
    }

    @Test
    fun `极端比例与极端宽度都给出有限正数`() {
        // 长条漫一页可以到 1:20
        assertEquals(21600f, pageDisplayHeightDp(1080f, 0.05f, null, 1920f), 1f)
        val heights = listOf(
            Float.MIN_VALUE,
            1.1754944E-38f,
            1e-30f,
            Float.MAX_VALUE,
        ).map { aspect -> pageDisplayHeightDp(1080f, aspect, null, 1920f) }
        heights.forEach { height ->
            assertTrue("推出来的高度 $height 必须是有限正数", height.isFinite() && height > 0f)
        }
    }
}
