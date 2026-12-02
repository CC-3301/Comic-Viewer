package com.cc3301.comicviewer.core.view

/**
 * 显示前页高（dp，由 [PageDisplayHeightTest] 锁定）：比例的取值顺序在 [pageAspectOf] 一处，
 * 规格出处是 `docs/spec/reader.md` §页高：开书与跳页。
 *
 * [aspect] 是 [pageAspectOf] 折出来的那一份比例（宽 ÷ 高）：页高 = 页容器宽 ÷ 比例。
 * 比例给不出，或比例 / 宽度算不出有限正数时按一屏高摆，一屏高也量不到才退回固定占位高
 * [PAGE_PLACEHOLDER_HEIGHT_DP]。
 *
 * 条漫的未解码页（首屏与滚动进来的）都用本函数；单页模式调用点把比例与一屏高都传 null，
 * 只剩固定占位高那一档。
 */
fun pageDisplayHeightDp(
    containerWidthDp: Float,
    aspect: Float?,
    viewportHeightDp: Float?,
): Float {
    if (aspect != null && containerWidthDp.isFinite() && containerWidthDp > 0f) {
        val heightDp = containerWidthDp / aspect
        if (heightDp.isFinite() && heightDp > 0f) return heightDp
    }
    return viewportHeightDp?.takeIf { it.isFinite() && it > 0f } ?: PAGE_PLACEHOLDER_HEIGHT_DP
}
