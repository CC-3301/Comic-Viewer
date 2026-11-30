package com.cc3301.comicviewer.core.view

/**
 * 显示前页高（dp，由 [PageDisplayHeightTest] 锁定）：取值顺序的规格出处是
 * `docs/spec/reader.md` §页高：开书与跳页，代码里只有本函数实现它。
 *
 * 1. [pageAspect]：页文件自带的宽高比（宽 ÷ 高），读图头得到；
 * 2. [recentAspect]：同书最近一次画出来的页的比例；
 * 3. [viewportHeightDp]：一屏高。
 *
 * 前两级给出页高 = 页容器宽 ÷ 比例；两级都给不出（或比例 / 宽度算不出有限正数）时按一屏高摆，
 * 一屏高也量不到才退回固定占位高 [PAGE_PLACEHOLDER_HEIGHT_DP]。
 *
 * 条漫的未解码页（首屏与滚动进来的）都用本函数；单页模式调用点把两级比例与一屏高都传 null，
 * 只剩固定占位高那一档。
 */
fun pageDisplayHeightDp(
    containerWidthDp: Float,
    pageAspect: Float?,
    recentAspect: Float?,
    viewportHeightDp: Float?,
): Float {
    val aspect = listOfNotNull(pageAspect, recentAspect).firstOrNull { it.isFinite() && it > 0f }
    if (aspect != null && containerWidthDp.isFinite() && containerWidthDp > 0f) {
        val heightDp = containerWidthDp / aspect
        if (heightDp.isFinite() && heightDp > 0f) return heightDp
    }
    return viewportHeightDp?.takeIf { it.isFinite() && it > 0f } ?: PAGE_PLACEHOLDER_HEIGHT_DP
}
