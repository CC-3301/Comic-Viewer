package com.cc3301.comicviewer.core.view

/**
 * 显示前页高（dp，由 [PageDisplayHeightTest] 锁定）：**尺寸从哪来按这个顺序取**，唯一出处。
 *
 * 1. [pageAspect]：页文件自带的宽高比（宽 ÷ 高），读图头得到；
 * 2. [recentAspect]：同书最近一次画出来的页的比例；
 * 3. [viewportHeightDp]：一屏高。
 *
 * 前两级给出页高 = 页容器宽 ÷ 比例；两级都给不出（或比例/宽度算不出有限正数）时按一屏高摆，
 * 一屏高也量不到才退回固定占位高 [PAGE_PLACEHOLDER_HEIGHT_DP]。
 *
 * 用途只有两处：开书首屏与跳页落地的目标页——它们都要「先按这里的页高摆好，再显示」。
 * 其余未解码页仍走 [pagePlaceholderHeightDp]（比例未知时的口径没有变）。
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
