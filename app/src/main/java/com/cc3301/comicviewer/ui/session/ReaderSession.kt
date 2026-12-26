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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import com.cc3301.comicviewer.core.input.ClickVerdict
import com.cc3301.comicviewer.core.input.PointerFrame
import com.cc3301.comicviewer.core.input.PointerLedger
import com.cc3301.comicviewer.core.input.ReaderTapGestureState
import com.cc3301.comicviewer.core.input.doubleTapMinIntervalMillis
import com.cc3301.comicviewer.core.reader.ZoomController
import com.cc3301.comicviewer.core.reader.ZoomFrame
import com.cc3301.comicviewer.core.reader.ZoomGeometry
import com.cc3301.comicviewer.core.reader.ZoomState
import com.cc3301.comicviewer.ui.ReaderTapGesture
import com.cc3301.comicviewer.ui.awaitFreshPointerDown
import com.cc3301.comicviewer.ui.toPointerFrame
import kotlinx.coroutines.withTimeoutOrNull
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
 * 界面只负责挂载手势输入、喂入窗口设置、位置与焦点事件、渲染状态；
 * 「取消谁、何时写、谁先谁后、消费与否」的规则都在这里。
 * 手势的 Compose 指针事件循环也由本类持有（界面只把 PointerInputScope 交进来），其余规则不依赖 Compose。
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

    /** 某页此刻的放大几何（视口与页显示矩形）：界面喂测量帧 */
    fun zoomGeometry(page: Int): ZoomGeometry

    /** 双击放大的目标比例（读当下设置） */
    fun doubleTapScale(): Float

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
    /** 放大过渡的渲染节拍（单调纳秒）：生产交给组合的帧时钟，测试可挂起不推进 */
    frameClock: suspend () -> Long = { 0L },
    /** 某页放大状态变化：界面据此重画 */
    onZoomState: (Int, ZoomState) -> Unit = { _, _ -> },
    /** 双击放大发生：界面据此恢复指针显隐计时 */
    private val onDoubleTapZoom: () -> Unit = {},
) {
    private val zoom = ZoomController(scope = scope, frameClock = frameClock, onState = onZoomState)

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
            is ReaderTapEffect.DoubleTap -> {
                onDoubleTapZoom()
                val page = port.pageAt(effect.x, effect.y)
                zoom.onDoubleTap(port.zoomGeometry(page), effect.x, effect.y, port.doubleTapScale())
            }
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

    // ---------- 手势事件循环（界面只把 PointerInputScope 交进来） ----------

    /** 视口变了（旋转/多窗口）：按新页框重新钳制已有放大状态；几何按页现取 */
    fun onViewportChanged(geometryOf: (Int) -> ZoomGeometry) {
        zoom.onViewportChanged(geometryOf)
    }

    /**
     * 单击 / 双击（spec 故事 26/36）：准入、时间口径与效果判定都在本类；
     * 双击窗口见 [ReaderTapGesture.DOUBLE_TAP_WINDOW_MILLIS]，指针事件只在这里翻译。
     */
    internal suspend fun runTapInput(scope: PointerInputScope, port: ReaderSessionPort, bottomStripPx: Float) {
        val admission = clickAdmission(bottomStripPx)
        with(scope) {
            val tapSlopPx = viewConfiguration.touchSlop
            val platformMinIntervalMillis = viewConfiguration.doubleTapMinTimeMillis
            val heightPx = size.height.toFloat()

            fun apply(effect: ReaderTapEffect) {
                when (effect) {
                    is ReaderTapEffect.SingleTap, is ReaderTapEffect.DoubleTap -> onTapEffect(effect, port)
                    ReaderTapEffect.None, ReaderTapEffect.SecondDownAccepted, ReaderTapEffect.WaitForAnotherDown -> Unit
                }
            }

            awaitEachGesture {
                val down = awaitFreshPointerDown()
                val startFrame = currentEvent.toPointerFrame()
                val verdict = admission.atDown(
                    y = down.position.y,
                    heightPx = heightPx,
                    multiDown = startFrame.multiDown,
                )
                // 回前台屏蔽、底边系统手势带：这一段不归点按通道，按下也不消费
                if (verdict == ClickVerdict.ForegroundGate || verdict == ClickVerdict.BottomGestureStrip) {
                    return@awaitEachGesture
                }
                down.consume()
                if (verdict != ClickVerdict.Admitted) return@awaitEachGesture
                val ledger = PointerLedger()
                ledger.start(startFrame)
                val gesture = ReaderTapGestureState(
                    doubleTapWindowMillis = ReaderTapGesture.DOUBLE_TAP_WINDOW_MILLIS,
                    doubleTapMinIntervalMillis = doubleTapMinIntervalMillis(
                        fromMouse = down.type == PointerType.Mouse,
                        touchMinIntervalMillis = platformMinIntervalMillis,
                        mouseMinIntervalMillis = ReaderTapGesture.MOUSE_DOUBLE_TAP_MIN_INTERVAL_MILLIS,
                    ),
                )
                apply(gesture.onDown())
                val firstUp = awaitTapUp(admission, ledger, down.id, down.position, tapSlopPx)
                if (firstUp == null) {
                    apply(gesture.onCancel())
                    return@awaitEachGesture
                }
                firstUp.consume()
                apply(gesture.onFirstUp(firstUp.position.x, firstUp.position.y, firstUp.uptimeMillis))
                val secondDown = awaitSecondDown(gesture) { apply(it) } ?: return@awaitEachGesture
                ledger.start(secondDown.frame)
                val secondUp = awaitTapUp(admission, ledger, secondDown.change.id, secondDown.change.position, tapSlopPx)
                if (secondUp == null) {
                    apply(gesture.onCancel())
                } else {
                    secondUp.consume()
                    apply(gesture.onSecondUp(secondUp.position.x, secondUp.position.y))
                }
            }
        }
    }

    /**
     * 放大态的平移 + 双指缩放（spec 故事 33/34）：消费与否由 [ZoomController] 的判定给出，
     * 这里只把指针帧喂进去，并按结论消费。读 `PointerEventPass.Initial` 抢在列表内建滚动之前。
     */
    internal suspend fun runZoomPanInput(scope: PointerInputScope, port: ReaderSessionPort, pageAt: (Float, Float) -> Int) {
        with(scope) {
            awaitEachGesture {
                val down = awaitFreshPointerDown(pass = PointerEventPass.Initial)
                val page = pageAt(down.position.x, down.position.y)
                val slopPx = panSlop(viewConfiguration.touchSlop, isMouse = down.type == PointerType.Mouse)
                val consumed = zoom.onGestureFrame(zoomFrame(port, page, true, 1, down.position, 0f, slopPx))
                if (consumed) down.consume()
                val ledger = PointerLedger()
                ledger.start(currentEvent.toPointerFrame())
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val ownIds = ledger.advance(event.toPointerFrame())
                    val own = event.changes.filter { it.id.value in ownIds }
                    if (own.isEmpty()) {
                        zoom.onGestureFrame(zoomFrame(port, page, false, 0, Offset.Zero, 0f, slopPx))
                        return@awaitEachGesture
                    }
                    val centroid = centroidOf(own)
                    val stepConsumed = zoom.onGestureFrame(
                        zoomFrame(port, page, false, own.size, centroid, centroidSizeOf(own, centroid), slopPx),
                    )
                    if (stepConsumed) own.forEach { it.consume() }
                }
            }
        }
    }

    private fun zoomFrame(port: ReaderSessionPort, page: Int, segmentStart: Boolean, count: Int, pos: Offset, spanPx: Float, slopPx: Float): ZoomFrame =
        ZoomFrame(
            geometry = port.zoomGeometry(page),
            segmentStart = segmentStart,
            pointerCount = count,
            centroidX = pos.x,
            centroidY = pos.y,
            spanPx = spanPx,
            panSlopPx = slopPx,
        )

    private companion object {
        /** 阅读中节流保存的时间窗：停顿后才落盘最新页 */
        const val PROGRESS_DEBOUNCE_MILLIS = 2000L

        /** 鼠标单指平移斜率与触摸斜率的比值（Compose `ViewConfiguration.pointerSlop` 口径） */
        const val MOUSE_PAN_SLOP_RATIO: Float = 0.125f / 18f
    }
}

/**
 * 等这一次按下抬起。返回 null = 本次点按被别的手势接管：本段期间新落下的第二指，或位移越过点击容差。
 * 下层手势消费了事件、或按下那一刻就已经按着别的指针，都不算接管。
 */
private suspend fun AwaitPointerEventScope.awaitTapUp(
    admission: ClickAdmission,
    ledger: PointerLedger,
    pointerId: PointerId,
    downPosition: Offset,
    slopPx: Float,
): PointerInputChange? {
    while (true) {
        val event = awaitPointerEvent()
        val frame = event.toPointerFrame()
        val own = ledger.advance(frame)
        val change = event.changes.firstOrNull { it.id == pointerId } ?: return null
        if (pointerId.value !in own) return change
        val verdict = admission.whileHeld(
            x = change.position.x,
            y = change.position.y,
            downX = downPosition.x,
            downY = downPosition.y,
            slopPx = slopPx,
            foreignNewDown = ledger.foreignNewDown(frame),
        )
        if (verdict != ClickVerdict.Admitted) return null
    }
}

/** 受理的第二下：指针本身 + 受理那一帧（第二步簿记的起点） */
private class AcceptedSecondDown(val change: PointerInputChange, val frame: PointerFrame)

/**
 * 等第二下按下：窗口长度取状态机的 secondDownTimeoutMillis，超时即判单击；
 * 返回受理那一击（null = 本次手势已就地结束）。
 */
private suspend fun AwaitPointerEventScope.awaitSecondDown(
    gesture: ReaderTapGestureState,
    onEffect: (ReaderTapEffect) -> Unit,
): AcceptedSecondDown? {
    var accepted: AcceptedSecondDown? = null
    var ended = false
    val timedOut = withTimeoutOrNull(gesture.secondDownTimeoutMillis) {
        while (!ended && accepted == null) {
            val down = awaitFreshPointerDown()
            val frame = currentEvent.toPointerFrame()
            // 同一帧里一起落下的多指：本段不是点按（双指缩放），就地结束、不发单击
            if (frame.multiDown) {
                onEffect(gesture.onCancel())
                ended = true
            } else {
                when (val effect = gesture.onSecondDown(down.uptimeMillis)) {
                    ReaderTapEffect.WaitForAnotherDown -> Unit
                    ReaderTapEffect.SecondDownAccepted -> accepted = AcceptedSecondDown(down, frame)
                    else -> {
                        onEffect(effect)
                        ended = true
                    }
                }
            }
        }
    } == null
    if (timedOut) onEffect(gesture.onWindowExpired())
    return accepted
}

/** 本段指针的质心（容器本地 px）：只算本段自己的指针 */ 
private fun centroidOf(changes: List<PointerInputChange>): Offset {
    var sum = Offset.Zero
    changes.forEach { sum += it.position }
    return sum / changes.size.toFloat()
}

/** 本段指针的双指缩放幅度 = 质心到各指针的平均距离 */
private fun centroidSizeOf(changes: List<PointerInputChange>, centroid: Offset): Float {
    if (changes.size < 2) return 0f
    var sum = 0f
    changes.forEach { sum += (it.position - centroid).getDistance() }
    return sum / changes.size
}
