package com.cc3301.comicviewer.core.view

/** 未解码页的固定占位高（dp）：页高退路的最后一级，见 [pageDisplayHeightDp] */
const val PAGE_PLACEHOLDER_HEIGHT_DP: Float = 400f

/**
 * 页比例的取值顺序（宽 ÷ 高）：页头 → 本页记住的比例 → 同书最近画出的那一页的比例。
 * 每一级只认有限正数，算不出比例的那一级按「没有」处理、退到下一级。
 *
 * 三级都给不出返回 null，由 [pageDisplayHeightDp] 落到一屏高、再落到固定占位高。
 * 全仓只有这一处实现该顺序：调用方把三级原始值整份交给本函数，不自行取先非空。
 */
internal fun pageAspectOf(
    pageHeadAspect: Float?,
    rememberedAspect: Float?,
    recentAspect: Float?,
): Float? = listOfNotNull(pageHeadAspect, rememberedAspect, recentAspect)
    .firstOrNull { it.isFinite() && it > 0f }

/** 开书落地的首帧：列表落在哪一页、页内偏移多少像素 */
internal data class ReaderLanding(
    /** 首帧的顶部可见页 */
    val page: Int,
    /** 该页内已滚过的像素：按恢复那一刻的页高折回来 */
    val offsetPx: Int,
)

/**
 * 开书落地：把记住的位置折成列表首帧的「页号 + 页内像素偏移」（由 [ReaderLandingTest] 锁定）。
 *
 * 页号取记住的那一页，没有记住的位置就落入口页页首；页高按 [aspectOf] 给出的比例从页容器宽推出，
 * 推不出按一屏高摆，页内百分比再按这个页高折回像素——记的是百分比而不是像素，
 * 页高与记录那一刻不必相同，折回来仍落在这一页里。
 */
internal fun readerLanding(
    anchor: ReaderScrollAnchor?,
    startIndex: Int,
    widthDp: Float,
    viewportHeightDp: Float,
    toPx: (Float) -> Int,
    aspectOf: (Int) -> Float?,
): ReaderLanding {
    val page = readerRestorePage(anchor, startIndex)
    val pageHeightPx = toPx(
        pageDisplayHeightDp(
            containerWidthDp = widthDp,
            aspect = aspectOf(page),
            viewportHeightDp = viewportHeightDp,
        ),
    )
    return ReaderLanding(page = page, offsetPx = readerRestoreOffsetPx(anchor, pageHeightPx))
}
