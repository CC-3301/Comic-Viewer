package com.cc3301.comicviewer.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 进度条样式常量：条高、轨道不透明度、端帽方头。三者都抽成了常量，因此用可失败断言钉住——
 * - 条高 **6dp**：网格档它同时就是条遮住封面的画面高度，列表档是名称正下方那条的厚度；
 * - 轨道 = 主题 `onSurface` 的 **30% 不透明度**（从渲染预览 4 档中选定）：固定灰度值在浅色主题
 *   偏亮、深色主题偏暗，跟主题走才能两边都合底色；本值 < 1（允许轨道透出底图）；
 * - 端帽**方头**（[StrokeCap.Butt]，不是 M3 默认的 [StrokeCap.Round]）：圆头会在条的两端留出极小空白。
 *
 * 钉的是**常量值**，不覆盖接线（把 `trackColor = MaterialTheme.colorScheme…` 从 `EntryProgressBar` 里删掉时
 * 本用例不会变红）；接线由调用点义务保证。不可测部分（写明原因）：本仓库没有 compose-ui-test 基建
 * （`androidTest` 只有一条冒烟用例），因此「条的位置」无法在此测量——落地形式是两档各自的布局代码：
 * - **列表档**：条在名称正下方，**两边都与名称列对齐**（左缘 = 名称左缘、
 *   右端到名称列右缘），条宽 = 名称列宽 = 文字盒宽（**不做内缩、也不追踪文字行末**）；
 * - **网格档**：封面盒内的 `Alignment.BottomCenter` 覆盖层，条宽 = 封面宽（暗底 `GridProgressScrim` 与条同宽）。
 */
class EntryProgressBarTest {

    @Test
    fun `进度条与暗底的规格值`() {
        // 条高 6dp
        assertEquals(6.dp, PROGRESS_BAR_HEIGHT)
        // 暗底高度 = 条高（暗底与条同宽同高，不占布局；更宽的「带感」不采用）
        assertEquals(PROGRESS_BAR_HEIGHT, GRID_PROGRESS_SCRIM_HEIGHT)
        // 轨道 = 主题 onSurface 的 30% 不透明度
        assertEquals(0.30f, PROGRESS_TRACK_ALPHA, 0f)
        // 暗底是黑 45%：Color 通道是 8 bit，0.45 会被量化成 115/255 = 0.4509804，故按容差断言「就是 45% 这一档」
        assertEquals(Color.Black.copy(alpha = 0.45f), GRID_PROGRESS_SCRIM_COLOR)
        assertEquals(0.45f, GRID_PROGRESS_SCRIM_COLOR.alpha, 0.002f)
        // 端帽方头，不是 M3 默认的圆头
        assertEquals(StrokeCap.Butt, PROGRESS_BAR_STROKE_CAP)
        assertNotEquals(StrokeCap.Round, PROGRESS_BAR_STROKE_CAP)
    }
}
