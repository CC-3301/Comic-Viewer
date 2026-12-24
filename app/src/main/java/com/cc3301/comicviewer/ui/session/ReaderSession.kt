package com.cc3301.comicviewer.ui.session

import com.cc3301.comicviewer.core.input.ClickAdmission
import com.cc3301.comicviewer.core.input.ForegroundClickGate
import com.cc3301.comicviewer.core.input.ReaderTapEffect
import com.cc3301.comicviewer.core.reader.VolumeAction
import com.cc3301.comicviewer.core.touch.TapIntent
import com.cc3301.comicviewer.core.touch.tapIntentAt
import com.cc3301.comicviewer.core.view.PagePrefetch
import com.cc3301.comicviewer.core.view.PagePrefetchLedger
import com.cc3301.comicviewer.core.view.ReaderFocusProbe
import com.cc3301.comicviewer.core.view.ReaderViewportPosition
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
 * 阅读会话：一次打开的书里与页面渲染无关的行为——条漫预取调度、阅读进度回写、
 * 点击/按键/滚轮的阅读动作与跨书确认去重、回前台位置量测。
 *
 * 界面只负责喂入窗口设置、当前页、事件与测量帧；「取消谁、何时写、谁先谁后」的规则都在这里。
 * 模块不依赖 Compose，规则可以直接在接口上测。
 */
internal interface ReaderSessionPort {
    /** 这一方向还能翻一页吗 */
    fun canMoveOnePage(forward: Boolean): Boolean

    suspend fun moveOnePage(forward: Boolean)

    suspend fun goPrev(): Boolean

    suspend fun goNext(): Boolean

    /** 相邻书的 id：没有邻书时为 null */
    suspend fun neighborId(prev: Boolean): String?

    /** 呼出阅读菜单 */
    fun openMenu()

    /** 跨书请求的结果：[targetBookId] 为 null 表示没有邻书，否则为可请求确认的目标 */
    fun onCrossBook(forward: Boolean, targetBookId: String?)

    /** 双击放大：作用页由会话按落点选定，界面按该页几何放大 */
    fun zoomAt(page: Int, x: Float, y: Float)

    /** 落点所在页（在屏页里按页框命中） */
    fun pageAt(x: Float, y: Float): Int

    /** 视口宽度（触摸三区的分母） */
    fun viewportWidth(): Float
}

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

    // ---------- 点击 / 按键 / 滚轮与跨书确认 ----------

    /** 到边（书首/书末）已请求过跨书确认的**方向**；null = 下一次到边按键可以再请求 */
    private var edgeConfirmSent: Boolean? = null

    /**
     * 一次点击（菜单 / 翻页区 / 跨书确认）：任何点击都解除到边去重。
     * 复位口径（不复位会把该方向的按键变成永久静默键）：① 真的翻了一页 ② 确认条被点掉 ③ 任何一次点击。
     */
    fun onTapIntent(intent: TapIntent, port: ReaderSessionPort) {
        edgeConfirmSent = null
        when (intent) {
            TapIntent.MENU -> port.openMenu()
            TapIntent.PREV_PAGE -> scope.launch { if (!port.goPrev()) requestCrossBook(forward = false, port) }
            TapIntent.NEXT_PAGE -> scope.launch { if (!port.goNext()) requestCrossBook(forward = true, port) }
        }
    }

    /** 点按识别器给出的效果：双击放大、单击按三区分派；其余信号不在这里落动作 */
    fun onTapEffect(effect: ReaderTapEffect, port: ReaderSessionPort) {
        when (effect) {
            is ReaderTapEffect.DoubleTap -> port.zoomAt(port.pageAt(effect.x, effect.y), effect.x, effect.y)
            is ReaderTapEffect.SingleTap -> onTapIntent(tapIntentAt(effect.x, port.viewportWidth()), port)
            else -> Unit
        }
    }

    /** 音量键：可翻就翻并解除到边去重；到边时同一方向只请求一次；始终消费按键 */
    fun onVolumeAction(action: VolumeAction, port: ReaderSessionPort): Boolean {
        val forward = action == VolumeAction.NEXT
        if (port.canMoveOnePage(forward)) {
            edgeConfirmSent = null
            scope.launch { port.moveOnePage(forward) }
        } else if (edgeConfirmSent != forward) {
            edgeConfirmSent = forward
            scope.launch { requestCrossBook(forward, port) }
        }
        return true
    }

    /** 滚轮：能翻就翻；返回是否已消费 */
    fun onWheel(forward: Boolean, port: ReaderSessionPort): Boolean {
        val moved = port.canMoveOnePage(forward)
        if (moved) scope.launch { port.moveOnePage(forward) }
        return moved
    }

    /** 跨书确认条被点掉：解除到边去重 */
    fun onCrossBookDismissed() {
        edgeConfirmSent = null
    }

    private suspend fun requestCrossBook(forward: Boolean, port: ReaderSessionPort) {
        port.onCrossBook(forward, port.neighborId(prev = !forward))
    }

    // ---------- 手势准入 ----------

    private val clickGate = ForegroundClickGate()

    /** 一次按下算不算点击的准入判据：回前台屏蔽与底边系统手势带由会话持有 */
    fun clickAdmission(bottomStripPx: Float): ClickAdmission =
        ClickAdmission(foregroundAllowsClick = clickGate::allowsClick, bottomStripPx = bottomStripPx)

    /**
     * 单指平移斜率 = 触摸斜率 × 本系数（指针设备斜率比值，乘出来落在 1px 以内）：
     * 鼠标没有误触，跟手即动；触摸用触摸斜率。
     */
    fun panSlop(touchSlopPx: Float, isMouse: Boolean): Float =
        if (isMouse) touchSlopPx * MOUSE_PAN_SLOP_RATIO else touchSlopPx

    // ---------- 回前台位置量测 ----------

    private val focusProbe = ReaderFocusProbe()
    private var latestPosition: ReaderViewportPosition? = null

    /** 当前顶部可见页位置变了（只在条漫模式喂） */
    fun onPosition(position: ReaderViewportPosition) {
        latestPosition = position
    }

    /** 窗口焦点变化：回前台点击屏蔽与（条漫模式）位置量测都在这里起算 */
    fun onWindowFocused(hasFocus: Boolean, measure: Boolean) {
        if (hasFocus) clickGate.onWindowFocused()
        if (measure) focusProbe.onWindowFocused(hasFocus, latestPosition)
    }

    private companion object {
        /** 阅读中节流保存的时间窗：停顿后才落盘最新页 */
        const val PROGRESS_DEBOUNCE_MILLIS = 2000L

        /** 鼠标单指平移斜率与触摸斜率的比值（Compose `ViewConfiguration.pointerSlop` 口径） */
        const val MOUSE_PAN_SLOP_RATIO: Float = 0.125f / 18f
    }
}
