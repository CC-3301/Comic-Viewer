package com.cc3301.comicviewer.ui.session

import com.cc3301.comicviewer.core.input.ClickVerdict
import com.cc3301.comicviewer.core.input.ReaderTapEffect
import com.cc3301.comicviewer.core.reader.ZoomGeometry
import com.cc3301.comicviewer.core.reader.VolumeAction
import com.cc3301.comicviewer.core.source.PerfTiming
import com.cc3301.comicviewer.core.touch.TapIntent
import com.cc3301.comicviewer.core.view.ReaderViewportPosition
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 阅读会话模块的接口契约：条漫预取调度、阅读进度回写、阅读动作与跨书确认去重、回前台位置量测。
 *
 * 预取：窗口内未缓存、不在屏的页才取；窗口变化取消还没开始的任务、不打断已开始的；离开时全停。
 * 进度：起始页不写；停顿 2000ms 才写最新页；退出时立即补写并取消挂起的计时。
 * 动作：点按按三区分派、双击按落点选页放大；到边连发同方向只请求一次跨书确认；滚轮只在真的翻页时消费。
 * 量测：失焦与回前台两行都取最近喂入的位置；单页模式不产行。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReaderSessionTest {

    private fun TestScope.session(): ReaderSession = ReaderSession(
        scope = backgroundScope,
        progressScope = backgroundScope,
        ioDispatcher = StandardTestDispatcher(testScheduler),
    )

    @Test
    fun `预取只取窗口内未缓存且不在屏的页`() = runTest {
        val loaded = mutableListOf<Int>()
        val session = session()
        session.restartPrefetch(pageCount = 5, after = 2, before = 1) { loaded += it }

        session.onPrefetchPage(page = 2, visiblePages = setOf(2, 3), cached = { it == 4 })
        runCurrent()

        assertEquals("窗口 [1,3,4]：在屏 3 与缓存 4 跳过，只取 1", listOf(1), loaded)
    }

    @Test
    fun `窗口变化取消还没开始的任务`() = runTest {
        val loaded = mutableListOf<Int>()
        val session = session()
        session.restartPrefetch(pageCount = 5, after = 1, before = 0) { index -> loaded += index }
        session.onPrefetchPage(page = 0, visiblePages = emptySet(), cached = { false }) // 窗口 [1]，尚未开始
        session.onPrefetchPage(page = 1, visiblePages = emptySet(), cached = { false }) // 窗口 [2]：1 被移出
        runCurrent()

        assertEquals("1 还没开始就被移出窗口，不取；2 照新窗口取", listOf(2), loaded)
    }

    @Test
    fun `窗口变化不打断已经开始的任务`() = runTest {
        val gate = CompletableDeferred<Unit>()
        var firstFinished = false
        val session = session()
        session.restartPrefetch(pageCount = 3, after = 1, before = 0) { index ->
            if (index == 1) {
                gate.await()
                firstFinished = true
            }
        }
        session.onPrefetchPage(page = 0, visiblePages = emptySet(), cached = { false }) // 窗口 [1]
        runCurrent()
        session.onPrefetchPage(page = 1, visiblePages = emptySet(), cached = { false }) // 窗口 [2]：1 已移出
        gate.complete(Unit)
        runCurrent()

        assertTrue("已开始的任务跑完为止，不因窗口变化取消", firstFinished)
    }

    @Test
    fun `窗口设置变化与离开阅读页都会取消预取`() = runTest {
        val loaded = mutableListOf<Int>()
        val cancelled = mutableListOf<Int>()
        val gate = CompletableDeferred<Unit>()
        val session = session()
        session.restartPrefetch(pageCount = 5, after = 2, before = 0) { index ->
            loaded += index
            if (index == 2) {
                try { gate.await() } catch (c: CancellationException) { cancelled += index; throw c }
            }
        }
        session.onPrefetchPage(page = 0, visiblePages = emptySet(), cached = { false }) // 窗口 [1,2]
        runCurrent()
        session.restartPrefetch(pageCount = 5, after = 1, before = 0) { loaded += it } // 宽度/句柄变化
        runCurrent()
        session.stopPrefetch()
        runCurrent()

        assertEquals("重启时已开始的 2 照旧在跑、新窗口尚未发新页", listOf(1, 2), loaded)
        assertEquals("离开阅读页时把已开始的任务取消", listOf(2), cancelled)
    }

    @Test
    fun `进度在停顿 2 秒后写最新页 起始页不写`() = runTest {
        val writes = mutableListOf<Int>()
        val session = session()
        session.restartProgress { writes += it }
        session.onProgressPage(0) // 起始页：丢弃
        session.onProgressPage(1)
        advanceTimeBy(1_000)
        session.onProgressPage(2)
        advanceTimeBy(1_999)
        runCurrent()
        assertEquals("未满 2 秒不写", emptyList<Int>(), writes)

        advanceTimeBy(1)
        runCurrent()
        assertEquals("停顿满 2 秒只写最新页 2", listOf(2), writes)
    }

    @Test
    fun `退出时立即补写当前页并取消挂起的计时`() = runTest {
        val writes = mutableListOf<Int>()
        val session = session()
        session.restartProgress { writes += it }
        session.onProgressPage(0) // 起始页：丢弃
        session.onProgressPage(3)
        advanceTimeBy(1_000)
        session.flushProgress(4)
        runCurrent()
        assertEquals("退出时立即写当前页", listOf(4), writes)

        advanceTimeBy(5_000)
        runCurrent()
        assertEquals("退出后不再补写旧计时", listOf(4), writes)
    }

    @Test
    fun `重新开始收集丢弃旧计时与新收集的首个页码`() = runTest {
        val first = mutableListOf<Int>()
        val second = mutableListOf<Int>()
        val session = session()
        session.restartProgress { first += it }
        session.onProgressPage(0) // 起始页：丢弃
        session.onProgressPage(5)
        advanceTimeBy(1_000)
        session.restartProgress { second += it }
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals("旧收集的挂起计时被作废", emptyList<Int>(), first)

        session.onProgressPage(6) // 新收集的起始页：丢弃
        session.onProgressPage(7)
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals("新收集只写后续页", listOf(7), second)
    }

    // ---------- 阅读动作、跨书确认去重、回前台量测 ----------

    private val lines = PerfTiming.newRecordedLinesForTest()

    @Before
    fun 打开量测开关() {
        PerfTiming.forcedForTest = true
        PerfTiming.recordedLinesForTest = lines
    }

    @After
    fun 收口() {
        PerfTiming.forcedForTest = null
        PerfTiming.recordedLinesForTest = null
        lines.clear()
    }

    private class FakePort : ReaderSessionPort {
        var canMove = false
        var neighbor: String? = null
        var prevResult = true
        var nextResult = true
        var page = 7
        var width = 300f
        val moved = mutableListOf<Boolean>()
        val crossBooks = mutableListOf<Pair<Boolean, String?>>()
        val zooms = mutableListOf<Int>()
        var menuOpened = 0
        var prevCalls = 0
        var nextCalls = 0

        override fun canMoveOnePage(forward: Boolean): Boolean = canMove
        override suspend fun moveOnePage(forward: Boolean) { moved += forward }
        override suspend fun goPrev(): Boolean { prevCalls++; return prevResult }
        override suspend fun goNext(): Boolean { nextCalls++; return nextResult }
        override suspend fun neighborId(prev: Boolean): String? = neighbor
        override fun openMenu() { menuOpened++ }
        override fun onCrossBook(forward: Boolean, targetBookId: String?) { crossBooks += forward to targetBookId }
        override fun zoomGeometry(page: Int): ZoomGeometry {
            zooms += page
            return ZoomGeometry(0f, 0f, page, 0f, 0f, 0f, 0f)
        }
        override fun doubleTapScale(): Float = 1f
        override fun pageAt(x: Float, y: Float): Int = page
        override fun viewportWidth(): Float = width
    }

    @Test
    fun `到边连发同方向只请求一次 点击后复位 真翻页后也复位`() = runTest {
        val port = FakePort()
        val session = session()
        session.onVolumeAction(VolumeAction.NEXT, port)
        session.onVolumeAction(VolumeAction.NEXT, port)
        runCurrent()
        assertEquals("同方向连发只请求一次", listOf(true to null), port.crossBooks)

        session.onTapIntent(TapIntent.MENU, port)
        session.onVolumeAction(VolumeAction.NEXT, port)
        runCurrent()
        assertEquals("点击解除去重，下一次到边重新请求", 2, port.crossBooks.size)

        port.canMove = true
        session.onVolumeAction(VolumeAction.NEXT, port)
        port.canMove = false
        session.onVolumeAction(VolumeAction.NEXT, port)
        runCurrent()
        assertEquals("真的翻了一页后解除去重", 3, port.crossBooks.size)
        assertTrue("音量翻页始终消费按键", session.onVolumeAction(VolumeAction.PREV, port))
    }

    @Test
    fun `确认条被点掉后同方向可以再次请求`() = runTest {
        val port = FakePort().apply { neighbor = "next-book" }
        val session = session()
        session.onVolumeAction(VolumeAction.NEXT, port)
        runCurrent()
        session.onVolumeAction(VolumeAction.NEXT, port)
        runCurrent()
        assertEquals("有邻书时只请求一次", listOf(true to "next-book"), port.crossBooks)
        session.onCrossBookDismissed()
        session.onVolumeAction(VolumeAction.NEXT, port)
        runCurrent()
        assertEquals("点掉确认条后再次请求", 2, port.crossBooks.size)
    }

    @Test
    fun `单击按三区分派 双击按落点选页放大`() = runTest {
        val port = FakePort()
        val session = session()
        session.onTapEffect(ReaderTapEffect.SingleTap(10f, 10f), port)
        runCurrent()
        assertEquals("左区 = 上一页", 1, port.prevCalls)
        session.onTapEffect(ReaderTapEffect.SingleTap(150f, 10f), port)
        assertEquals("中区 = 呼出菜单", 1, port.menuOpened)
        session.onTapEffect(ReaderTapEffect.SingleTap(290f, 10f), port)
        runCurrent()
        assertEquals("右区 = 下一页", 1, port.nextCalls)
        session.onTapEffect(ReaderTapEffect.DoubleTap(250f, 20f), port)
        assertEquals("双击不触发翻页，只按落点所在页放大", listOf(7), port.zooms)
    }

    @Test
    fun `滚轮只有真的翻页时才消费`() = runTest {
        val port = FakePort()
        val session = session()
        assertEquals("翻不动时不消费", false, session.onWheel(forward = true, port))
        port.canMove = true
        assertEquals("翻得动时消费", true, session.onWheel(forward = true, port))
        runCurrent()
        assertEquals(listOf(true), port.moved)
    }

    @Test
    fun `点击准入与平移斜率由会话给出`() = runTest {
        val session = session()
        assertEquals(
            ClickVerdict.BottomGestureStrip,
            session.clickAdmission(bottomStripPx = 20f).atDown(y = 90f, heightPx = 100f, multiDown = false),
        )
        assertEquals(
            ClickVerdict.Admitted,
            session.clickAdmission(bottomStripPx = 20f).atDown(y = 10f, heightPx = 100f, multiDown = false),
        )
        assertEquals(100f, session.panSlop(100f, isMouse = false))
        assertEquals(100f * 0.125f / 18f, session.panSlop(100f, isMouse = true), 0.0001f)
    }

    @Test
    fun `回前台量测取最近位置 单页模式不产行`() = runTest {
        val session = session()
        session.onPosition(ReaderViewportPosition(page = 3, offsetPx = 12, pageHeightPx = 900))
        session.onWindowFocused(false, measure = true)
        session.onWindowFocused(true, measure = true)
        session.onWindowFocused(false, measure = false)
        assertEquals(
            listOf(
                "readerFocus phase=lost page=3 offset=12 height=900",
                "readerFocus phase=gained page=3 offset=12 height=900",
            ),
            lines.filter { it.startsWith("readerFocus") },
        )

        val fresh = session()
        fresh.onWindowFocused(true, measure = true)
        assertEquals("还没有位置时不产行", 2, lines.count { it.startsWith("readerFocus") })
    }
}
