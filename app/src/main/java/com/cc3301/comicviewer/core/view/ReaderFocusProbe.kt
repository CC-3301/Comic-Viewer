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
 * 回前台位置量测的两类诊断行（量测协议见 `docs/SPEC.md` 的 Testing Decisions「回前台位置量测」）。
 *
 * 开关（[PerfTiming.isOn]）关着时只记两个时间戳与一份位置，不拼字符串、不碰缓冲：
 *
 * ```
 * readerFocus phase=lost|gained page=<顶部可见页> offset=<该页顶端距视口的像素> height=<该页高>
 * readerAnchor phase=afterFocus ms=<距回前台的毫秒> page=.. offset=.. height=.. scrolling=<列表是否正在滚动>
 * ```
 *
 * **判据是零位移**：失焦行与回前台行的 `page` 与 `offset` 必须完全相等，不留容差。
 * 位置同时记 `height` 与 `scrolling`，是为了把「真的滚动了」和「页高被替换」分开——
 * 只看页内比例会把两者混成同一个数，判不出是谁在动。
 *
 * `ms` 取 [clock]（单调时钟）在「窗口重新获得焦点」那一刻与「这次位置变化」那一刻的差，
 * 只报 0..[AFTER_FOCUS_WINDOW_MS] 之内的变化；窗口在下一次失焦时立即关闭。
 */
internal class ReaderFocusProbe(
    /** 单调时钟（纳秒）；用例注入假时钟 */
    private val clock: () -> Long = System::nanoTime,
) {
    /** 重新获得焦点的时刻；失焦后归 null（那段时间的变化不算「回前台之后」） */
    private var focusedAtNanos: Long? = null

    /** 上一次记下的位置：位置没变不产行 */
    private var lastPosition: ReaderViewportPosition? = null

    /**
     * 窗口焦点变化各产一行（[focused] = false 失焦、true 重新获得焦点）。
     *
     * 还没有位置（列表尚未布局出可见项）时不产行：这类行要对照的正是位置，写不出位置就没有对照。
     */
    fun onWindowFocused(focused: Boolean, position: ReaderViewportPosition?) {
        lastPosition = position
        if (!focused) {
            focusedAtNanos = null
            if (position != null) PerfTiming.log { focusLine(phase = "lost", position) }
            return
        }
        focusedAtNanos = clock()
        if (position != null) PerfTiming.log { focusLine(phase = "gained", position) }
    }

    /**
     * 位置变化一次调一次：只有落在重新获得焦点后的 [AFTER_FOCUS_WINDOW_MS] 内、且位置真的变了才产行。
     *
     * [scrolling] 取列表此刻是否正在滚动：它把「惯性/输入还在推」与「位置变了但列表没在滚（页高被替换）」区分开。
     */
    fun onPositionChanged(position: ReaderViewportPosition, scrolling: Boolean) {
        if (position == lastPosition) return
        lastPosition = position
        val gainedAt = focusedAtNanos ?: return
        val sinceMs = (clock() - gainedAt) / 1_000_000
        if (sinceMs > AFTER_FOCUS_WINDOW_MS) return
        PerfTiming.log {
            "readerAnchor phase=afterFocus ms=" + sinceMs + " " + positionFields(position) +
                " scrolling=" + scrolling
        }
    }

    /** [readerFocus] 行的唯一拼法 */
    private fun focusLine(phase: String, position: ReaderViewportPosition): String =
        "readerFocus phase=" + phase + " " + positionFields(position)

    /** 位置字段的唯一拼法（两类行共用） */
    private fun positionFields(position: ReaderViewportPosition): String =
        "page=" + position.page + " offset=" + position.offsetPx + " height=" + position.pageHeightPx
}

/** 记录回前台之后位置变化的窗口：再往后的变化与回到前台那一下无关 */
private const val AFTER_FOCUS_WINDOW_MS: Long = 10_000
