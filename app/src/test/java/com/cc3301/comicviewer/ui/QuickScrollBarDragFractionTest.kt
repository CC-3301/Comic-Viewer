package com.cc3301.comicviewer.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 滑条**拖动期间**本体位置的行内比例：拖动支路把落点的行内偏移折算成「行内已滚过比例」
 * （与屏内比例同一个换算），让本体在两条目之间也连续跟手，而不是按条目一格一格跳。
 *
 * 为什么钉这个纯函数而不是量渲染：本仓库没有 compose-ui-test 基建（同 [QuickScrollBarThumbAppearanceTest]
 * 的限制），拖动支路的几何取数在 `ui/QuickScrollBarOverlay.kt` 里由这个函数给出，本体位置
 * = 几何进度 × 行程，直接由它决定。
 *
 * **判别力**：拖动支路若把行内比例归零（位置只由整数行索引给出），半行落点与整行落点给出的比例相同，
 * [行内偏移与比例同一换算] 变红。
 */
class QuickScrollBarDragFractionTest {

    /**
     * 行内偏移与比例是**同一套换算**：行首 0、半行 0.5、四分之一行 0.25。
     * 行内比例恒 0 时这些落点全给 0，本条红。
     */
    @Test
    fun `行内偏移与比例同一换算`() {
        assertEquals("行首落点：比例 0（与屏内比例同口径）", 0f, quickScrollBarDragScrollFraction(rowOffsetPx = 0, rowExtentPx = 100), 1e-6f)
        assertEquals("半行落点：比例 0.5（位置落在两条目中间，不是行首）", 0.5f, quickScrollBarDragScrollFraction(rowOffsetPx = 50, rowExtentPx = 100), 1e-6f)
        assertEquals(0.25f, quickScrollBarDragScrollFraction(rowOffsetPx = 25, rowExtentPx = 100), 1e-6f)
    }

    /** 行距取不到（首帧未布局、≤0）：退回 0，不除零 */
    @Test
    fun `行距取不到时退回零`() {
        assertEquals(0f, quickScrollBarDragScrollFraction(rowOffsetPx = 50, rowExtentPx = 0), 1e-6f)
        assertEquals(0f, quickScrollBarDragScrollFraction(rowOffsetPx = 50, rowExtentPx = -100), 1e-6f)
    }
}
