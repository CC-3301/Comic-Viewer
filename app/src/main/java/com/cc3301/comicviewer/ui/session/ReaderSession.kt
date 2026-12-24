package com.cc3301.comicviewer.ui.session

import com.cc3301.comicviewer.core.view.PagePrefetch
import com.cc3301.comicviewer.core.view.PagePrefetchLedger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * 阅读会话：一次打开的书里与页面渲染无关的两块行为——条漫预取调度与阅读进度回写。
 *
 * 界面只负责喂入窗口设置、当前页与离开事件；「取消谁、何时写」的规则都在这里。
 * 模块不依赖 Compose，规则可以直接在接口上测。
 */
internal class ReaderSession(
    /** 组合级作用域：预取任务与进度节流计时都挂在这里，离开阅读页随组合取消 */
    private val scope: CoroutineScope,
    /** APP 级作用域：进度写入 fire-and-forget，不随组合取消 */
    private val progressScope: CoroutineScope,
    /** 预取取数与解码跑在这里；生产用 IO，测试可换成受控调度器 */
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    // ---------- 条漫预取 ----------

    private val prefetchLedger = PagePrefetchLedger()
    private val prefetchJobs = ConcurrentHashMap<Int, Job>()
    private var prefetchPageCount = 0
    private var prefetchAfter = 0
    private var prefetchBefore = 0
    private var loadPage: (suspend (Int) -> Unit)? = null

    /** 窗口设置就位或变化（句柄、视口宽度、档位）：还没开始的任务直接丢，已经开始的跑完 */
    fun restartPrefetch(
        pageCount: Int,
        after: Int,
        before: Int,
        loadPage: suspend (Int) -> Unit,
    ) {
        prefetchPageCount = pageCount
        prefetchAfter = after
        prefetchBefore = before
        this.loadPage = loadPage
        dropPending(keep = emptySet())
    }

    /** 当前页变了：按新窗口领取要预取的页并启动；窗口外还没开始的任务取消 */
    fun onPrefetchPage(page: Int, visiblePages: Set<Int>, cached: (Int) -> Boolean) {
        val load = loadPage ?: return
        val window = PagePrefetch.pages(
            currentPage = page,
            pageCount = prefetchPageCount,
            after = prefetchAfter,
            before = prefetchBefore,
        )
        dropPending(keep = window.toSet())
        // 这一批任务的令牌：同一页被下一批重新领取时令牌不同，旧任务迟到的收尾不会动新任务的账
        val owner = Any()
        val starts = prefetchLedger.begin(
            owner = owner,
            pages = window,
            excluded = visiblePages,
            cached = cached,
        )
        for (index in starts) {
            val job = scope.launch(ioDispatcher, start = CoroutineStart.LAZY) {
                try {
                    // 已经被下一次窗口变化丢掉：任务还没开始，直接返回（不白取一页）
                    if (!prefetchLedger.start(index, owner)) return@launch
                    load(index)
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Throwable) {
                    // 同一批次内不重试：失败结算后，要不要再解由下一次窗口变化决定
                }
            }
            prefetchJobs[index] = job
            job.invokeOnCompletion {
                if (prefetchJobs.remove(index, job)) prefetchLedger.settle(index, owner)
            }
            job.start()
        }
    }

    private fun dropPending(keep: Set<Int>) {
        prefetchLedger.dropPending(keep).forEach { stale ->
            prefetchJobs.remove(stale)?.cancel()
        }
    }

    /** 离开阅读页 / 切到单页：取消全部预取任务 */
    fun stopPrefetch() {
        prefetchJobs.values.forEach { it.cancel() }
        prefetchJobs.clear()
    }

    // ---------- 进度回写 ----------

    private var progressWriter: (suspend (Int) -> Unit)? = null
    private var progressJob: Job? = null
    private var skipFirstProgress = false

    /**
     * 一次进度收集开始（换书 / 换阅读模式）：起始页不写，丢弃紧接着喂来的第一个页码；
     * 上一次还没到点的节流计时一并作废。
     */
    fun restartProgress(writer: suspend (Int) -> Unit) {
        progressWriter = writer
        progressJob?.cancel()
        progressJob = null
        skipFirstProgress = true
    }

    /** 当前页变了：2000ms 内没有新页才写这一页；再来新页就从头计时 */
    fun onProgressPage(page: Int) {
        if (skipFirstProgress) {
            skipFirstProgress = false
            return
        }
        progressJob?.cancel()
        progressJob = scope.launch {
            delay(PROGRESS_DEBOUNCE_MILLIS)
            saveProgress(page)
        }
    }

    /** 退出兜底写：补上节流尾窗里的停留页，并取消还没到点的节流计时 */
    fun flushProgress(page: Int) {
        progressJob?.cancel()
        progressJob = null
        saveProgress(page)
    }

    private fun saveProgress(page: Int) {
        val write = progressWriter ?: return
        progressScope.launch {
            runCatching { write(page) }
        }
    }

    private companion object {
        /** 阅读中节流保存的时间窗：停顿后才落盘最新页 */
        const val PROGRESS_DEBOUNCE_MILLIS = 2000L
    }
}
