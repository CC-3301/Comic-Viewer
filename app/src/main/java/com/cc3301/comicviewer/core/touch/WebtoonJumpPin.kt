package com.cc3301.comicviewer.core.touch

/**
 * 条漫跳页落地后的「当前页 = 这次跳页的目标页」（spec 故事 30）。
 *
 * 跳页之后列表还会自己动：未解码页的页高被真实比例替换、列表重排，两种位移都会把视口中线
 * 带到另一页上。这些位移不是用户滚动，因此中线判据只由「用户真的滚动了」解除：
 * 用户发起拖动或滚轮时用 [onUserInput] 记下此刻列表位置，列表位置真的离开它（[onScrollPosition]）才解除——
 * 只起手、列表一帧都没动（拖到头、从边上起手）不解除。位置自己变（没有输入口的事件）也不解除。
 * 点击翻页与音量键翻页属于一次新的跳页，[pin] 重新钉住。
 *
 * 与单页的 `PendingJump` 不是同一个东西：那个只覆盖动画期间，动画结束（含被取消）就回到真实页；
 * 这里要一直报目标页，直到用户真的滚一次。
 */
class WebtoonJumpPin {

    private var pinned: Int? = null

    /** 用户这次输入发起时列表所在的位置；null = 没有待判定的输入 */
    private var inputAnchor: WebtoonScrollPosition? = null

    /** 记下一次跳页的目标页：之后 [currentPage] 一直报它，直到用户真的滚动了 */
    fun pin(page: Int) {
        pinned = page
        inputAnchor = null
    }

    /** 用户真的滚了一次：解除，回到中线判据（调用方已确认这次滚动产生了非零位移） */
    fun release() {
        pinned = null
        inputAnchor = null
    }

    /**
     * 用户发起了一次输入（拖动起手 / 滚轮）：记下此刻列表所在的位置。
     * 只起手还不算滚动，要等列表位置真的变了（[onScrollPosition]）。
     */
    fun onUserInput(at: WebtoonScrollPosition) {
        if (pinned != null) inputAnchor = at
    }

    /** 列表位置更新：真的离开了输入起点的位置 = 用户滚动了，解除 */
    fun onScrollPosition(at: WebtoonScrollPosition) {
        val anchor = inputAnchor ?: return
        if (at != anchor) release()
    }

    /** 此刻该报的当前页：钉住时报这次跳页的目标页，否则报 [actual]（[webtoonCurrentPage] 的结果） */
    fun currentPage(actual: Int): Int = pinned ?: actual
}

/**
 * 列表的滚动位置：顶部可见页 + 该页内已滚过的像素。
 * 两半一起看才知道列表有没有真的移动（换页时页内偏移会归零，只看偏移会漏掉整页的位移）。
 */
data class WebtoonScrollPosition(val index: Int, val offsetPx: Int)
