package com.cc3301.comicviewer.core.touch

/**
 * 条漫跳页落地后的「当前页 = 这次跳页的目标页」（spec 故事 30）。
 *
 * 跳页之后列表还会自己动：未解码页的页高被真实比例替换、列表重排，两种位移都会把视口中线
 * 带到另一页上。这些位移不是用户滚动，因此 [currentPage] 只由用户自己产生的一次滚动（[release]）解除，
 * 位移换了多少次页都不解除。
 *
 * 与单页的 `PendingJump` 不是同一个东西：那个只覆盖动画期间，动画结束（含被取消）就回到真实页；
 * 这里要一直报目标页，直到用户滚一次。
 */
class WebtoonJumpPin {

    private var pinned: Int? = null

    /** 记下一次跳页的目标页：之后 [currentPage] 一直报它，直到 [release] */
    fun pin(page: Int) {
        pinned = page
    }

    /** 用户自己产生了一次滚动：解除，回到中线判据 */
    fun release() {
        pinned = null
    }

    /**
     * 此刻该报的当前页：钉住时报这次跳页的目标页，否则报 [actual]（[webtoonCurrentPage] 的结果）。
     */
    fun currentPage(actual: Int): Int = pinned ?: actual
}
