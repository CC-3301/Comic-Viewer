package com.cc3301.comicviewer.ui.session

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 阅读会话模块的接口契约：条漫预取调度与阅读进度回写。
 *
 * 预取：窗口内未缓存、不在屏的页才取；窗口变化取消还没开始的任务、不打断已开始的；离开时全停。
 * 进度：起始页不写；停顿 2000ms 才写最新页；退出时立即补写并取消挂起的计时。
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
}
