package com.cc3301.comicviewer.core.view

import com.cc3301.comicviewer.core.source.PerfTiming
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * 回前台位置量测的诊断行（位置口径与阅读页记账同源，行格式见 [ReaderFocusProbe] 的 KDoc）。
 */
class ReaderFocusProbeTest {

    private val lines = PerfTiming.newRecordedLinesForTest()
    private var nowNanos = 0L
    private val probe = ReaderFocusProbe { nowNanos }

    @Before
    fun setUp() {
        PerfTiming.forcedForTest = true
        PerfTiming.recordedLinesForTest = lines
    }

    @After
    fun tearDown() {
        PerfTiming.forcedForTest = null
        PerfTiming.recordedLinesForTest = null
    }

    @Test
    fun `失焦与重新获得焦点各一行 位置是页号加页内像素加页高`() {
        val position = ReaderViewportPosition(page = 3, offsetPx = 480, pageHeightPx = 960)
        probe.onWindowFocused(focused = false, position = position)
        nowNanos = 7_000_000L
        probe.onWindowFocused(focused = true, position = position)

        assertEquals(
            listOf(
                "readerFocus phase=lost page=3 offset=480 height=960",
                "readerFocus phase=gained page=3 offset=480 height=960",
            ),
            lines.toList(),
        )
    }

    @Test
    fun `回前台后十秒内位置每变化一次一行 ms 从回前台起算 并带滚动标志`() {
        probe.onWindowFocused(focused = true, position = ReaderViewportPosition(1, 240, 960))
        lines.clear()
        nowNanos = 42_000_000L
        probe.onPositionChanged(ReaderViewportPosition(1, 480, 960), scrolling = true)
        nowNanos = 1_500_000_000L
        probe.onPositionChanged(ReaderViewportPosition(2, 0, 900), scrolling = false)

        assertEquals(
            listOf(
                "readerAnchor phase=afterFocus ms=42 page=1 offset=480 height=960 scrolling=true",
                "readerAnchor phase=afterFocus ms=1500 page=2 offset=0 height=900 scrolling=false",
            ),
            lines.toList(),
        )
    }

    @Test
    fun `超过十秒的位置变化不产行`() {
        probe.onWindowFocused(focused = true, position = ReaderViewportPosition(1, 0, 960))
        lines.clear()
        nowNanos = 10_001_000_000L
        probe.onPositionChanged(ReaderViewportPosition(2, 0, 960), scrolling = true)

        assertEquals(emptyList<String>(), lines.toList())
    }

    @Test
    fun `位置没变不产行`() {
        val position = ReaderViewportPosition(4, 480, 960)
        probe.onWindowFocused(focused = true, position = position)
        lines.clear()
        nowNanos = 10_000_000L
        probe.onPositionChanged(position, scrolling = true)

        assertEquals(emptyList<String>(), lines.toList())
    }

    @Test
    fun `还没有可见页时焦点行写不出位置 不产行`() {
        probe.onWindowFocused(focused = false, position = null)
        nowNanos = 10_000_000L
        probe.onWindowFocused(focused = true, position = null)

        assertEquals(emptyList<String>(), lines.toList())
    }

    @Test
    fun `开关关着时一行都不记`() {
        PerfTiming.forcedForTest = false
        probe.onWindowFocused(focused = false, position = ReaderViewportPosition(1, 0, 960))
        nowNanos = 10_000_000L
        probe.onWindowFocused(focused = true, position = ReaderViewportPosition(1, 0, 960))
        probe.onPositionChanged(ReaderViewportPosition(2, 480, 960), scrolling = true)

        assertEquals(emptyList<String>(), lines.toList())
    }
}
