package com.cc3301.comicviewer.core.view

import com.cc3301.comicviewer.core.source.PerfTiming

/** 顶部可见页在某一帧的位置：页号、该页顶端距视口的像素、该页高 */
internal data class ReaderViewportPosition(
    /** 顶部可见页（0 起） */
    val page: Int,
    /** 该页顶端被滚出视口上缘的像素；0 = 页首贴视口顶端 */
    val offsetPx: Int,
    /** 该页此刻的布局高（px）；页还没量出来时为 0 */
    val pageHeightPx: Int,
)

/**
 * 回前台位置量测的诊断行（量测协议见 `docs/SPEC.md` 的 Testing Decisions「回前台位置量测」）。
 *
 * 开关（[PerfTiming.isOn]）关着时只记一份位置，不拼字符串、不碰缓冲：
 *
 * ```
 * readerFocus phase=lost|gained page=<顶部可见页> offset=<该页顶端距视口的像素> height=<该页高>
 * ```
 *
 * **判据是零位移**：失焦行与回前台行的 `page` 与 `offset` 必须完全相等，不留容差。
 * 位置同时记 `height`，是为了把「真的滚动了」和「页高被替换」分开——只看页内比例会把两者混成同一个数。
 */
internal class ReaderFocusProbe {

    /**
     * 窗口焦点变化各产一行（[focused] = false 失焦、true 重新获得焦点）。
     *
     * 还没有位置（列表尚未布局出可见项）时不产行：这类行要对照的正是位置，写不出位置就没有对照。
     */
    fun onWindowFocused(focused: Boolean, position: ReaderViewportPosition?) {
        if (position == null) return
        val phase = if (focused) "gained" else "lost"
        PerfTiming.log {
            "readerFocus phase=" + phase + " page=" + position.page +
                " offset=" + position.offsetPx + " height=" + position.pageHeightPx
        }
    }
}
