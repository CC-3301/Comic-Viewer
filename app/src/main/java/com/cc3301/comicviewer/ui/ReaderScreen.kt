package com.cc3301.comicviewer.ui

import android.view.ViewTreeObserver
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.MutatePriority
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cc3301.comicviewer.core.concurrent.catchingNonCancellation
import com.cc3301.comicviewer.core.input.ClickAdmission
import com.cc3301.comicviewer.core.input.ForegroundClickGate
import com.cc3301.comicviewer.core.input.POINTER_MOVE_DEAD_ZONE_DP
import com.cc3301.comicviewer.core.input.PointerAutoHide
import com.cc3301.comicviewer.core.input.PointerLedger
import com.cc3301.comicviewer.core.input.PointerPanel
import com.cc3301.comicviewer.core.input.ReaderTapEffect
import com.cc3301.comicviewer.core.input.WheelHandler
import com.cc3301.comicviewer.core.input.readerEntryPhase
import com.cc3301.comicviewer.core.input.readerLoadingLayerHidesPointer
import com.cc3301.comicviewer.core.reader.ReadingMode
import com.cc3301.comicviewer.core.reader.VolumeAction
import com.cc3301.comicviewer.core.reader.ZoomController
import com.cc3301.comicviewer.core.reader.ZoomFrame
import com.cc3301.comicviewer.core.reader.ZoomGeometry
import com.cc3301.comicviewer.core.reader.ZoomState
import com.cc3301.comicviewer.core.reader.wheelSurface
import com.cc3301.comicviewer.core.source.BookHandle
import com.cc3301.comicviewer.core.source.BookLanding
import com.cc3301.comicviewer.core.source.PerfTiming
import com.cc3301.comicviewer.core.source.Source
import com.cc3301.comicviewer.core.touch.TapIntent
import com.cc3301.comicviewer.core.touch.VisiblePage
import com.cc3301.comicviewer.core.touch.WebtoonJumpPin
import com.cc3301.comicviewer.core.touch.WebtoonScrollPosition
import com.cc3301.comicviewer.core.touch.pagedNextTarget
import com.cc3301.comicviewer.core.touch.pagedPrevTarget
import com.cc3301.comicviewer.core.touch.tapIntentAt
import com.cc3301.comicviewer.core.touch.webtoonCurrentPage
import com.cc3301.comicviewer.core.touch.webtoonTapTarget
import com.cc3301.comicviewer.core.touch.webtoonVolumeTarget
import com.cc3301.comicviewer.core.view.CoverBytePriority
import com.cc3301.comicviewer.core.view.CrossBookBarLayout
import com.cc3301.comicviewer.core.view.PagePrefetch
import com.cc3301.comicviewer.core.view.PagePrefetchLedger
import com.cc3301.comicviewer.core.view.ReaderFocusProbe
import com.cc3301.comicviewer.core.view.ReaderPageFirstAppearance
import com.cc3301.comicviewer.core.view.ReaderScrollAnchor
import com.cc3301.comicviewer.core.view.ReaderViewportPosition
import com.cc3301.comicviewer.core.view.pageAspectOf
import com.cc3301.comicviewer.core.view.pageDisplayHeightDp
import com.cc3301.comicviewer.ui.nav.NavTransitionTimeline
import com.cc3301.comicviewer.ui.session.LocalOpenBookRequests
import com.cc3301.comicviewer.ui.session.LocalSessionState
import com.cc3301.comicviewer.core.view.pageDecodeWidthPx
import com.cc3301.comicviewer.core.view.readerScrollAnchor
import com.cc3301.comicviewer.core.view.readerLanding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * 跨书两段式确认状态（3.jpg 风格确认条）。
 *
 * [forward] = 到边方向（true = 末页方向「下一本书」）：确认条的版式按它选按钮格——
 * 首页方向在左格、末页方向在右格（见 [CrossBookBarLayout.actionZone]）。
 */
internal data class CrossBookConfirm(
    val targetBookId: String,
    val currentLabel: String,
    val actionLabel: String,
    val forward: Boolean,
)

/**
 * 「最近一次画出来的页的比例」（宽 / 高）：未解码页的占位高的来源。
 *
 * 普通持有对象，**不是快照状态**：每页的比例在首次组合时就锁死了，比例再变也不需要重画任何已组合的页；
 * 进快照状态只会让每画出一页都把已组合的页各重组一次（滚动时最不该有的开销）。
 */
private class LatestPageAspect {
    /** 最近一次上报的页比例；null = 这本书还没有任何一页画出来 */
    var aspect: Float? = null
}

/**
 * 阅读页宿主：把条漫（LazyListState）与单页（PagerState）的差异收敛到这一层，
 * 使触摸区域、进度保存、跨书确认在两模式下共用同一份实现。
 */
private interface PageHost {
    /**
     * 当前页（条漫 = 视口中线所在的页，见 [webtoonCurrentPage]；单页 = 当前页）。
     * 菜单预览/页码、进度写入、按页缩放都读这一份：页位只有一个拼法。
     */
    fun currentPage(): Int

    /**
     * 此刻**在屏上**的页（条漫 = 列表可见项；单页 = 当前那一页）。
     * 只给「指针落在哪一页」用（见 [readerPageIndexAt]）：离屏页的矩形是旧值，不能参与命中。
     */
    fun visiblePages(): Set<Int>

    /** 上一页/上一张；返回 false = 已在书首（交由跨书两段式确认） */
    suspend fun goPrev(): Boolean

    /** 下一页/下一张；返回 false = 已在书末（交由跨书两段式确认） */
    suspend fun goNext(): Boolean

    /** 直接定位（阅读菜单跳页） */
    suspend fun goTo(index: Int)

    /**
     * 音量键能否翻一页（spec 故事 39；条漫的翻页 = 跳到下一页/上一页页首）。
     * 到书首/书末返回 false；阅读页据此就地弹跨书确认，且按键照旧被消费。
     */
    fun canMoveOnePage(forward: Boolean): Boolean

    /** 执行一次翻页（调用前须先确认 [canMoveOnePage]） */
    suspend fun moveOnePage(forward: Boolean)
}

/** 条漫宿主：连续滚动，当前页按视口中线判定，书末与中间页同一判据 */
private class WebtoonHost(
    private val state: LazyListState,
    private val pageCount: Int,
    /** 跳页落地后的目标页（见 [WebtoonJumpPin]） */
    private val jumpPin: WebtoonJumpPin,
) : PageHost {

    override fun currentPage(): Int = jumpPin.currentPage(midlinePage())

    /** 中线判据：正常阅读时的唯一口径（spec 故事 30） */
    private fun midlinePage(): Int {
        val layout = state.layoutInfo
        return webtoonCurrentPage(
            visiblePages = layout.visibleItemsInfo.map { VisiblePage(it.index, it.offset) },
            viewportCenterPx = (layout.viewportStartOffset + layout.viewportEndOffset) / 2f,
        )
    }

    override fun visiblePages(): Set<Int> = state.visibleIndices.toSet()

    override suspend fun goPrev(): Boolean {
        // 触摸区左区：目标跟音量键同一套**页位**口径（[webtoonTapTarget]），基准是视口中线所在的页。
        // 书首（滚不动）= null → 跨书两段式确认（既有语义）。
        val target = tapTarget(forward = false) ?: return false
        goToPinned(target, animate = true)
        return true
    }

    override suspend fun goNext(): Boolean {
        // 触摸区右区：同上，基准是页位；书末（滚不动）= null → 跨书两段式确认
        val target = tapTarget(forward = true) ?: return false
        goToPinned(target, animate = true)
        return true
    }

    override suspend fun goTo(index: Int) {
        // 阅读菜单跳页：与触摸区翻页同一条落地路径，只是不带动画
        goToPinned(index, animate = false)
    }

    /**
     * 触摸区左/右区目标：与音量键共用**页位**口径（[webtoonTapTarget]，见那里为什么基准必须是页位）。
     * 两个方向共用一份判定，不在这里重算一遍页位。
     */
    private fun tapTarget(forward: Boolean): Int? = webtoonTapTarget(
        page = currentPage(),
        pageCount = pageCount,
        canScrollForward = state.canScrollForward,
        canScrollBackward = state.canScrollBackward,
        forward = forward,
    )

    /**
     * 音量键目标（spec 故事 39）：下一页/上一页页首；null = 本方向上无页可翻（书首/书末）。
     * 两个方向共用 [webtoonVolumeTarget] 一份判定，不在这里重算一遍页位。
     */
    private fun volumeTarget(forward: Boolean): Int? = webtoonVolumeTarget(
        page = currentPage(),
        pageCount = pageCount,
        canScrollForward = state.canScrollForward,
        canScrollBackward = state.canScrollBackward,
        forward = forward,
    )

    override fun canMoveOnePage(forward: Boolean): Boolean = volumeTarget(forward) != null

    override suspend fun moveOnePage(forward: Boolean) {
        val target = volumeTarget(forward) ?: return
        goToPinned(target, animate = true)
    }

    /**
     * 跳页的唯一入口：先钉住目标页，再按 [animate] 落地（落点是目标页顶对齐视口顶端）。
     * 钉住必须在落地之前：落地后页高被真实比例替换、列表重排都会把中线带到别的页上。
     */
    private suspend fun goToPinned(index: Int, animate: Boolean) {
        jumpPin.pin(index)
        if (animate) state.animateScrollToItem(index) else state.scrollToItem(index)
    }
}

/** 列表此刻的滚动位置：判「用户真的滚了」的位置基准（见 [WebtoonJumpPin]） */
private fun LazyListState.scrollPosition(): WebtoonScrollPosition =
    WebtoonScrollPosition(index = firstVisibleItemIndex, offsetPx = firstVisibleItemScrollOffset)

/**
 * 单页跳页动画期间的「在飞目标页」：动画期间报目标页（`animateScrollToPage` 过半前
 * `PagerState.currentPage` 仍是旧值，连点两次会算出同一目标并互相取消），
 * 动画结束——正常完成或被系统取消——都清空，否则当前页会长期停在目标页。
 */
internal class PendingJump {

    private var target by mutableStateOf<Int?>(null)

    /** 此刻该报的当前页：有在飞目标就报它，否则报 Pager 的真实页 */
    fun currentPage(actual: Int): Int = target ?: actual

    /** 跑一次跳页：期间报 [page]，结束（完成或被取消）后回到真实页 */
    suspend fun run(page: Int, animate: suspend (Int) -> Unit) {
        target = page
        try {
            animate(page)
        } finally {
            target = null
        }
    }
}

/** 单页宿主：一次一页横向翻页（方向由 Pager 的 reverseLayout 决定，不影响点击区语义） */
private class PagedHost(
    private val state: PagerState,
    private val pageCount: Int,
) : PageHost {

    /** 在飞目标页（见 [PendingJump]） */
    private val pendingJump = PendingJump()

    override fun currentPage(): Int = pendingJump.currentPage(state.currentPage)

    /** 单页一屏一页：在屏的是当前页；滑动途中还露出目标页，两者都算 */
    override fun visiblePages(): Set<Int> = setOf(currentPage(), state.targetPage)

    override suspend fun goPrev(): Boolean {
        val target = pagedPrevTarget(pendingJump.currentPage(state.currentPage), pageCount) ?: return false
        pendingJump.run(target) { state.animateScrollToPage(it) }
        return true
    }

    override suspend fun goNext(): Boolean {
        val target = pagedNextTarget(pendingJump.currentPage(state.currentPage), pageCount) ?: return false
        pendingJump.run(target) { state.animateScrollToPage(it) }
        return true
    }

    override suspend fun goTo(index: Int) {
        pendingJump.run(index) { state.scrollToPage(it) }
    }

    override fun canMoveOnePage(forward: Boolean): Boolean {
        val from = pendingJump.currentPage(state.currentPage)
        val target = if (forward) pagedNextTarget(from, pageCount) else pagedPrevTarget(from, pageCount)
        return target != null
    }

    override suspend fun moveOnePage(forward: Boolean) {
        if (forward) goNext() else goPrev()
    }
}

/**
 * 阅读器进场后的邻位后台补齐：让 `Source.warmNeighbors` 的调用**可单测**且行为固定：
 * - 只调一次 [Source.warmNeighbors]（不碰 `neighbors`/`listEntries`，因此不构成任何同步探测）；
 * - 失败只吞掉（离线/传输故障时邻位保持未知，与「确实到头」同一条提示），**不重试、不轮询**，也不给界面加转圈；
 * - 协程取消照常传播（[catchingNonCancellation]：裸 `runCatching` 会把取消当失败）。
 *
 * 调用点在阅读页的 `LaunchedEffect(bookId)` 里：不阻塞打开书/首帧（与打开态是两个互不等待的协程），
 * 离开阅读页/换书随组合取消（不白列一层）。界面层不需要感知补齐有没有发生：`neighbors` 照旧瞬时返回。
 */
internal suspend fun warmNeighborsQuietly(source: Source, bookId: String) {
    withContext(Dispatchers.IO) {
        catchingNonCancellation { source.warmNeighbors(bookId) }
    }
}

/**
 * 阅读器打开失败的界面文案（由 [ReaderOpenErrorTest] 锁定）：沿用异常自带的中文 message
 * （`SourceReadTimeoutException` 就是设计成可直接展示的），无 message 时退回「打开失败」。
 *
 * 「不是一本书」不走这里：它是打开书的结果类型（[BookLanding.NotABook]），显示固定提示
 * [NOT_READABLE_HINT]——异常原文与路径因此不会进界面。
 * 启动还原那条路的同类问题已在导航层拦掉（见 `resolveStartupRead`）：这里兑的是其余入口
 * （抽屉「阅读器」、浏览列表里的陈旧行、菜单换书）。
 */
internal fun readerOpenErrorMessage(t: Throwable): String = t.message ?: "打开失败"

/** 不是一本书时的中文提示（带下一步）：不出现异常原文、绝对路径或 id */
internal const val NOT_READABLE_HINT = "这本书已不是一个可读的书（目录结构可能已变化）；返回上一页可继续浏览"

/** 页就绪后整屏内容的淡入时长（毫秒）：**150ms** */
private const val CONTENT_FADE_MILLIS: Int = 150

/**
 * 未解码页的占位内容（进度圈 / 失败文案）距**页顶**的内边距。
 * 条漫一页可以比一屏高得多：内容锚在页顶才在任何页高下都留在可见范围里（失败页的「点此重试」因此点得到）。
 */
private val PAGE_PLACEHOLDER_TOP_INSET = 28.dp

/**
 * 本段指针的质心（容器本地 px）。自写而不用 Compose 的 `calculateCentroid`：那两个扩展挂在
 * `PointerEvent` 上、算的是**事件里所有按下指针**，而这里只要本段自己那几个（见调用点的 `ownIds`）。
 */
private fun centroidOf(changes: List<PointerInputChange>): Offset {
    var sum = Offset.Zero
    changes.forEach { sum += it.position }
    return sum / changes.size.toFloat()
}

/** 本段指针的「双指缩放幅度」= 质心到各指针的平均距离（与 Compose `calculateCentroidSize` 同一口径，只是只算本段的） */
private fun centroidSizeOf(changes: List<PointerInputChange>, centroid: Offset): Float {
    if (changes.size < 2) return 0f
    var sum = 0f
    changes.forEach { sum += (it.position - centroid).getDistance() }
    return sum / changes.size
}

/**
 * 鼠标的单指平移斜率 = 触摸斜率 × 本系数。系数取 Compose `ViewConfiguration.pointerSlop` 里指针设备那条
 * 比值（`0.125.dp / 18.dp`，乘出来是 px，与设备 touchSlop 无关地落在 1px 以内）：
 * 鼠标没有误触，要求挪过手指级斜率（≈8dp）才跟手就是「拖不动」。
 */
private const val MOUSE_PAN_SLOP_RATIO: Float = 0.125f / 18f

/**
 * 首批窗口里**这一页**是不是还在等：只有入口页在这一段里走「空占位 + 主题背景色」。
 *
 * 三条边界（逐条都用例钉住）：
 * - **空书**（[pageCount] == 0）不开窗：没有任何页会报到，[entryPageSettled] 恒假；
 * - **入口页自己到位**（可画**或**确定失败）即关窗——失败之后要回黑底、照旧画圈，白字文案才读得到；
 * - 其余页（`index != startIndex`）**永远不开窗**：入口页 effect 被取消（永不报到）时只影响它自己，
 *   别的未解码页照旧画进度圈。
 */
internal fun readerPageWaitsForFirstPaint(
    index: Int,
    startIndex: Int,
    pageCount: Int,
    entryPageSettled: Boolean,
): Boolean = pageCount > 0 && index == startIndex && !entryPageSettled

/**
 * 「整屏内容可以显示了吗」的状态。
 *
 * 为什么要兜底：就绪信号原先只接在**首页**那一页，而回调在那一页自己的 `LaunchedEffect` 里——用户开屏
 * 就甩动 / 切阅读模式时那一页在解码完成前离开组合，effect 被取消 ⇒ 信号永不触发 ⇒ `contentAlpha` 恒 0
 * ⇒ 阅读器整屏（含失败文案与占位）不可见，只能退出重进。现在**任一页**到位（可画**或**失败）都算就绪。
 *
 * 两个事实分开记（两件事的后果不同，不能合成一个布尔）：`ready` 只看「有没有任何一页到位」（含失败页），
 * `settledWithImage` 只在真的画出位图时置真。
 *
 * 两套读法（同一个事实、两个粒度）：
 * - **整屏淡入读的那一个口**：[contentFadeMillisFor]——按**入口页那一页**（`opening.startIndex`）判，
 *   不按任意页聚合：一屏里可以同时有「首帧命中缓存、秒出」的页与「解码后才到、自己会淡」的页，
 *   按任意页聚合时后者会替前者决定，秒出的那一页（往往正是入口页）就变成硬切
 *   （见 [readerContentFadeMillis]）；
 * - **聚合读法**（**生产已不再读**，只被既有用例读；留着是为了不删既有断言）：[settledWithImage] /
 *   [imageFadesItself] = 「屏上有没有图 / 有没有一张自己会淡的图」。按页那两个事实
 *   （`showsImageAt` / `imageFadesItselfAt`）是私有实现。
 *
 * 重入路径（换书 / 重试 / 切模式）不靠本类复位：换书与重试由调用方的 `remember` 键换实例；切模式不换实例，
 * 因此已就绪的不会因「换了一批页去组合」而退回未就绪（这正是兜底要保住的）。
 */
internal class ReaderContentReadiness(private val pageCount: Int) {
    /**
     * 已到位的页（可画**或**确定失败）。用 `Set` 而不是计数器：同一页的 effect 重跑 / 切阅读模式重入
     * 会**重复上报**同一个 index，计数会失真，而本类只关心「有没有」。
     */
    var settledPages: Set<Int> by mutableStateOf(emptySet())
        private set

    /** 已**画出位图**的页（只累加事实、同页重复上报幂等） */
    private var pagesWithImage: Set<Int> by mutableStateOf(emptySet())

    /**
     * 其中**图是「刚到、自己会慢慢显」**的页（本页首帧无图、位图是后来解码到的，而它又是本次打开里
     * 第一次真的画出图 ⇒ 自己有一条 150ms 淡入；首帧就命中解码缓存的那一页、以及回看时重新解码的那一页
     * **不在**里面——它们根本没有那条斜坡）。
     */
    private var pagesWithOwnFade: Set<Int> by mutableStateOf(emptySet())

    /**
     * 有没有任何一页到位（可画或确定失败）；**空书**（[pageCount] == 0）直接算就绪，否则那句中文空态永远浮不出来。
     *
     * **前置条件**：本类只在书已落地（调用方的 `opening != null`）时才被读——未落地时调用方根本不画内容分支，
     * `pageCount` 也还没得可读（构造时的 `?: 0` 不与「空书」同义，判定点见 `ReaderScreen` 的 `contentReady`）。
     */
    val ready: Boolean get() = settledPages.isNotEmpty() || pageCount == 0

    /**
     * 到位的页里**有没有真的画出图**（聚合读法：屏上到底有没有图）。
     *
     * **生产已不再读它**（整屏淡入走 [contentFadeMillisFor]，按入口页那一页判）；目前只被既有用例读，
     * 留着是为了不删既有断言。
     */
    val settledWithImage: Boolean get() = pagesWithImage.isNotEmpty()

    /**
     * 有没有哪一页的图是「自己会淡」的（聚合读法）。
     *
     * **生产已不再读它**（同 [settledWithImage]：整屏淡入走 [contentFadeMillisFor]）；目前只被既有用例读，
     * 留着是为了不删既有断言。
     */
    val imageFadesItself: Boolean get() = pagesWithOwnFade.isNotEmpty()

    /** [index] 那一页的图到位了吗（整屏淡入的判据之一：看的是**入口页**那一页） */
    private fun showsImageAt(index: Int): Boolean = index in pagesWithImage

    /** [index] 那一页的图是不是「刚到、自己会慢慢显」（解码后才到 ⇒ 会；首帧命中解码缓存 ⇒ 不会） */
    private fun imageFadesItselfAt(index: Int): Boolean = index in pagesWithOwnFade

    /**
     * 整屏淡入的时长（毫秒）：**判据取入口页那一页的图**——[entryIndex] = 调用方给的 `opening.startIndex`；
     * 书还没落地 / 还没有入口页时传 null ⇒ 按「入口页还没有图」那一档取 150ms。
     *
     * **生产接线只此一处**（`ReaderScreen` 的 `animateFloatAsState`）；纯函数本身仍由 `ReaderBackgroundTest`
     * 直钉（它直接调 [readerContentFadeMillis] 的三档）。判据不按任意页聚合；为什么必须按入口页：见
     * [readerContentFadeMillis] 的 KDoc（并存场景会硬切）。
     */
    fun contentFadeMillisFor(entryIndex: Int?): Int = readerContentFadeMillis(
        settledWithImage = entryIndex != null && showsImageAt(entryIndex),
        imageFadesItself = entryIndex != null && imageFadesItselfAt(entryIndex),
    )

    /**
     * 一页到位：[index] = 页号、[hasImage] = 本页真的画出了位图、[hasOwnFade] = 本页那张图是后来解码到的
     * （它自己有一条淡入；首帧就命中解码缓存时为假）。
     * 可重复调用：同页重报与切模式重入都幂等，不会把「一页到位」算成多页。
     */
    fun onPageSettled(index: Int, hasImage: Boolean, hasOwnFade: Boolean) {
        settledPages = settledPages + index
        if (hasImage) {
            pagesWithImage = pagesWithImage + index
            if (hasOwnFade) pagesWithOwnFade = pagesWithOwnFade + index
        }
    }
}

/**
 * 整屏内容淡入的时长（毫秒）：屏幕从主题背景色切到正文那一刻，**只有一条斜坡**。
 *
 * **两个入参说的是同一页：入口页**（用户进屏看到的那一页 = `opening.startIndex`）的图——
 * [settledWithImage] = 那一页画出图了吗、[imageFadesItself] = 那一页那张图会不会自己淡。
 * **不是「任意已到位页」的聚合**：一屏里可以同时有「首帧命中解码缓存、秒出」的页与
 * 「解码后才到、自己会淡」的页，两页在同一帧报到时后者会替前者决定 ⇒ 取 0ms ⇒ 那张**秒出的页**（往往正是
 * 入口页、屏幕上正对着用户的那一张）在一帧内全亮 = 硬切，正是本口径要消掉的东西。
 *
 * 三档：
 * - 入口页的图**已经在首帧就到手**（命中解码缓存）⇒ 图片那条 `animateFloatAsState` 的初值就是目标值、
 *   **不会自己淡**（`hasOwnFade` = 假）⇒ 整屏补一条 [CONTENT_FADE_MILLIS]；
 * - 入口页的图**是刚到**（解码后置入，自己有一条同长的淡入）⇒ 整屏保持**立即**（0ms），只要两条斜坡同时
 *   起跑就会 alpha 相乘、「先暗后亮」的二段式；
 * - 入口页**还没有图**（失败文案 / 空书 / 首图还没到）⇒ 文案也走 [CONTENT_FADE_MILLIS]，不让它硬切。
 *   **这一档不看别的页**：别的页有图、别的页会自己淡，都不算（它们不在用户看的地方）；入口页在整屏淡入
 *   **启动那一下**可能还没报到（它的图比别的页晚到），那时按这一档取 150ms——这是安全的一边
 *   （宁可多一条斜坡，也不要硬切）。
 *
 * 沿革：只看「有没有图」时，命中缓存那一屏被当作「有图可画、让位给图片自己那条」⇒ 整屏 0ms，
 * 而那屏的图片根本没有斜坡（它就是秒出的）；补上「图片到底会不会自己淡」这个事实后又按**任意页**聚合；
 * 现在把这两个事实收到**入口页那一页**（判据的唯一入口是
 * [ReaderContentReadiness.contentFadeMillisFor]）。图片自己那条 150ms（`imageAlpha`）从头到尾未动。
 */
internal fun readerContentFadeMillis(settledWithImage: Boolean, imageFadesItself: Boolean): Int = when {
    settledWithImage && !imageFadesItself -> CONTENT_FADE_MILLIS
    settledWithImage -> 0
    else -> CONTENT_FADE_MILLIS
}

/**
 * 页图淡入的时长（毫秒，`readerPageImageFade` 的 animationSpec）：
 * 只给**本次打开里第一次真的画出图**的页；回看 / 重进（页条目被回收后重新组合）直接上屏
 * （0ms，alpha 一帧落到 1，不走动画）。首见记录见 [ReaderPageFirstAppearance]。
 */
internal fun readerPageImageFadeMillis(firstAppearance: Boolean): Int =
    if (firstAppearance) CONTENT_FADE_MILLIS else 0

/**
 * 停掉条漫列表上正在进行的滚动，并把下一次测量钉在 [index]（首个可见页）与 [offset]（该页内已滚过的像素）上。
 *
 * 取消取 `PreventUserInput`：触摸拖动、滚轮与键盘用 `UserInput`，内建惯性与定位动画用 `Default`，
 * 只有它能把两者一并打断。`requestScrollToItem` 直接写滚动位置并安排下一次测量，不强制同步测量。
 */
internal suspend fun LazyListState.freezeScrollAt(index: Int, offset: Int) {
    scroll(MutatePriority.PreventUserInput) { }
    requestScrollToItem(index, offset)
}

/** 系统的无图标（`TYPE_NULL`）：指针隐藏时挂的悬停图标 */
@Composable
private fun rememberNullPointerIcon(): PointerIcon {
    val context = LocalContext.current
    return remember(context) {
        PointerIcon(android.view.PointerIcon.getSystemIcon(context, android.view.PointerIcon.TYPE_NULL))
    }
}

/**
 * 阅读器：
 * 黑底、无返回按钮；触摸区域类型 3 在两种模式下规则统一（左=上一页、中=菜单、右=下一页）。
 *
 * 换书＝按新书重新定位：打开态与宿主态都按书 id 分槽重建，上一本的页位/缩放/菜单一律不带过来。
 */
@OptIn(ExperimentalFoundationApi::class) // 关掉边界拉伸的 LocalOverscrollConfiguration 是实验 API
@Suppress("DEPRECATION") // 该 API 在 foundation 1.7.2 已废弃，1.8 起改名 LocalOverscrollFactory
@Composable
internal fun ReaderScreen(bookId: String, source: Source, connId: Long?, onOpenBook: (String) -> Unit) {
    var error by remember(bookId) { mutableStateOf<String?>(null) }
    // 打开失败的重试（断链/超时后不必退出重进）
    var reloadTick by remember(bookId) { mutableStateOf(0) }
    // 「进入阅读器后隐藏指针」：进档这一刻读一次，加载层与正文共用这一份（开关改动下次进阅读器生效）
    val hidePointerOnEntry = remember(bookId) { AppSettings.hidePointerOnEntry }
    // 进入即隐藏只执行一次：正文第一次组合后置位，加载层与正文共用这个门。置位后窗口重建
    // （旋转、切主题、分屏）什么都不隐藏，指针保持可见、之后按判据照常 3 秒隐藏。
    // 门坐在本层是因为加载层在正文之外。
    var entryHideDone by rememberSaveable { mutableStateOf(false) }

    // 打开态按书分槽：换书 = 换一本书的打开态，上一本的句柄与落点一律不带过来，
    // 新书打开完成前停在「准备打开…」（spinner + 文案，不残留上一本页面；四条入口共用这一分支）。
    // 承重机制在**导航层**：换书/打开某本书都走 `newReaderNavOptions()` 换一条 back stack entry
    // （书 id 变了、entry id 也变），本 destination 整棵子树连同保存态桶一起重建。
    // 这里的 bookId 槽位是兜底（同一 destination 内书 id 再变：同书重开等），reloadTick 也在这一槽上承接
    // 「打开失败重试」——重试是同书重开，不能靠换 entry。
    // 发起那一屏在点击时就开始把书打开、首批也解好（[ReaderPrelude]），但**导航已提前到
    // 点击那一帧**，因此这里组合期取到的通常是「还没到货」——取到就直接用（首帧命中解码缓存，见 PageImage 的初始值），
    // 取不到就在下面的效果里有界等它（到点自己开书，见 [openReaderForLanding]）。
    // 前置槽的键是「连接 id + 书 id」，因此取用也带连接 id（[connId] 由导航层从会话来源取）；
    // 取到的那份（句柄 + 落点）交给下面的落地。
    val prelude = remember(bookId, reloadTick) { connId?.let { ServiceLocator.readerPrelude.take(it, bookId) } }
    var loaded by remember(bookId, reloadTick) { mutableStateOf(prelude) }
    // 落地票号从会话级的开书请求模块领（提供点在 MainActivity，见 ui/session/OpenBookRequests.kt）
    val openBookRequests = LocalOpenBookRequests.current

    // 页就绪后的淡入。
    // 起点是「**任一页就绪**」（可画或失败），不再是「书打开完成」——书先淡进来（占位框）、图晚到再硬切
    // 一下，「一整套下来感觉不连贯」就是这么来的；而信号原先只接在首页那一页上，开屏就甩动 /
    // 切模式时那一页提前离开组合 ⇒ 永远不就绪、**整屏不可见**（只能退出重进），所以现在任一页都算。
    // 淡入只有**一条**斜坡：整屏要不要自己补一条，看**入口页那一页**（用户进屏看到的
    // 第一张图）有没有一条自己的斜坡可以躲——图已经在首帧就到手（命中解码缓存）时它自己不会淡 ⇒ 整屏补
    // 150ms；刚到（自己会淡）⇒ 整屏立即。**不按「任意已到位页」聚合**：同一屏里可以同时有秒出的页与
    // 自己会淡的页，聚合时后者会替前者决定，秒出的那一页（往往正是入口页）就变成硬切。判据只在
    // [ReaderContentReadiness.contentFadeMillisFor] 一处（见 [readerContentFadeMillis]）。
    val opening = loaded
    val readiness = remember(bookId, reloadTick, opening?.handle?.pageCount) {
        ReaderContentReadiness(pageCount = opening?.handle?.pageCount ?: 0)
    }
    val contentReady = opening != null && readiness.ready
    val entryIndex = opening?.startIndex
    val contentAlpha: State<Float> = animateFloatAsState(
        targetValue = if (contentReady) 1f else 0f,
        animationSpec = tween(readiness.contentFadeMillisFor(entryIndex)),
        label = "readerContentFade",
    )
    // 黑帧取数：整屏闸门**第一次打开**（= 正文开始可见）——与 `navTransitionDetail` 的其余
    // 时刻同一份日志，用差值把「滑行期间屏上是空的」与「滑之前就黑了一帧」分开（判读规则见 `NavTransitionTimeline`）。
    LaunchedEffect(contentReady) {
        if (contentReady) {
            NavTransitionTimeline.mark("contentReady", onceKey = "contentReady:" + bookId) { "book=" + bookId }
        }
    }
    // 首批窗口：兜底就绪与「用户正看的那一页」是**解耦**的（别的页先到位
    // ⇒ 整屏 0ms 亮起，而入口那一页还在解码）。那个窗口里**只有入口页**走「空占位」、不画进度圈，
    // 其余页照旧画进度圈——抑制不能用一个全局布尔洩到每一页：
    // 入口页自己的 effect 可能在解码完成前被取消（永不报到），那个布尔会恒假，整场会话所有未解码页都会
    // 失去指示。判定收在纯函数 [readerPageWaitsForFirstPaint] 里（含空书与两条终点）。
    // 根背景不读它：屏上从进档到就绪**一路黑底**（见下面的根背景）。
    val entryPageSettled = entryIndex?.let { it in readiness.settledPages } == true

    // 打开 + 落地：前置在手就用它，否则自己开书；两条分支都在
    // [openReaderForLanding] 里一次走完（取前置 → 开书 → 落地），阅读页只调它一次。
    // 导航已经在点击那一帧发生，前置常常**还在飞**——那一处用 [ReaderPrelude.await] 有界等它
    // （≤1.5s，与前置闸门同一个上限；没有在飞的前置则立即不等），等的过程中本页仍是主题背景色纯色、
    // 不显示加载指示；到点/没有前置就走兜底分支自己开书。落地仍只发生在本页在屏幕上时
    // （阅读页离开/换书 → 本效果取消，不落地）——这就是「取消不导航」在新形状下的对应。
    // 不是一本书给固定提示，其余打开失败照旧显示失败提示与重试；
    // 落地写失败在那一处被吞掉，不影响打开。
    LaunchedEffect(bookId, reloadTick) {
        // 取前置（拿不到就退役这次打开、本页自己开书）→ 开书 → 落地，
        // 全在 [openReaderForLanding] 这一次调用里（票号、判据读取、与阅读中节流写的关系都在那一处）。
        // 取消（换书取消上一本的加载）由 [catchingNonCancellation] 原样抛出：不是打开失败
        catchingNonCancellation {
            openReaderForLanding(
                requests = openBookRequests,
                source = source,
                preludeSlot = ServiceLocator.readerPrelude,
                connId = connId,
                bookId = bookId,
                taken = prelude,
            )
        }.fold(
            onSuccess = { landing ->
                when (landing) {
                    is BookLanding.Opened -> loaded = landing.opening
                    // 不是一本书：固定提示（与其余打开失败同一块失败界面）。不显示路径/id
                    BookLanding.NotABook -> error = NOT_READABLE_HINT
                }
            },
            onFailure = { error = readerOpenErrorMessage(it) },
        )
    }

    // 根背景：**恒黑**——从进档（书还没落地）到就绪一路黑底，不随就绪变。
    // 等页期间因此不会有整屏翻色（「未就绪用主题背景色」会在就绪前后的黑底之间闪一下）。
    // 空态与失败文案都是白字：压在黑底上读得到。
    // 加载层（进入阅读页到书落地之间的黑底）是除正文根容器外唯一挂指针图标的地方：
    // 开关打开、且这次进入还没执行过隐藏时它挂无图标（`overrideDescendants = false`），书落地后由根容器接管。
    val nullPointerIcon = rememberNullPointerIcon()
    val entryPhase = readerEntryPhase(
        opened = loaded != null,
        failed = error != null,
        pageCount = loaded?.handle?.pageCount ?: 0,
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .then(
                if (readerLoadingLayerHidesPointer(hidePointerOnEntry, entryPhase, entryHideDone)) {
                    Modifier.pointerHoverIcon(nullPointerIcon)
                } else {
                    Modifier
                },
            ),
    ) {
        when {
            error != null -> Column(
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("打开失败：$error", color = Color.White)
                Text(
                    "点此重试",
                    color = ACCENT_ORANGE,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .clickable {
                            error = null
                            reloadTick++
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
            // 打开中：本分支是**四条入口共用**（浏览页点击 / 启动还原 / 抽屉「阅读器」/
            // 读内换书，调用点 `AppNav`）。书还没打开时**不画任何东西**（屏上是根背景那一张纯色），
            // 首图就绪直接呈现（正文挂上后按「等页期间的呈现」口径走：首批窗口 / 整屏淡入 / 页面自身的慢显见）。
            // 前置闸门与超时兜底未改（1.5s 上限 / 到点放行 / 失败放行 / 取消不导航）：它决定的是
            // 「前置结果是否入槽、何时导航」，不再是本屏的加载指示。
            loaded == null -> Unit
            else -> {
                val opening = loaded!!
                if (opening.handle.pageCount == 0) {
                    // 空书：整屏就这一句白字，淡入那条斜坡由这里给（不经过页内容那一层）
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = contentAlpha.value },
                    ) {
                        Text("此书没有可显示的页面", color = Color.White, modifier = Modifier.align(Alignment.Center))
                    }
                } else {
                    // 宿主态的随书重建在 ReaderContent 内部（那里是页位/缩放/菜单的家，分槽点只有一处）。
                    // 淡入那一层**只包页内容**：菜单、跨书条在它之外，否则页面还没出来时点中区
                    // 呼出菜单会「什么都没发生」，等页到位又多出来一个东西。
                    // 阅读器内不做边界拉伸：Android 12+ 的 overscroll 会把画面拉长（条漫上下端、单页左右端）
                    CompositionLocalProvider(LocalOverscrollConfiguration provides null) {
                        ReaderContent(
                            source,
                            bookId,
                            opening.handle,
                            opening.startIndex,
                            onOpenBook,
                            contentAlpha = contentAlpha,
                            onPageSettled = readiness::onPageSettled,
                            entryPageSettled = entryPageSettled,
                            hidePointerOnEntry = hidePointerOnEntry,
                            entryHideDone = entryHideDone,
                            onEntryHideApplied = { entryHideDone = true },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 阅读页宿主态：
 * 页位、页边界表、按页缩放表、菜单与跨书确认条都在这里。
 *
 * 整棵子树按书 id 分槽：**承重机制在导航层**——换书（菜单上/下一本、跨书确认条）与抽屉入口打开
 * 某本书都走 `newReaderNavOptions()` 换一条 back stack entry，新 entry id ⇒ 新组合槽位 + 新保存态桶，
 * 宿主态因此整体重建，不依赖 Compose 分槽键。这里的 `key(bookId)` 是同一 destination 内书 id 再变时的**兜底**
 * （同书重开等路径），不是「唯一的保证」。
 * 分槽点按状态归属各一处、不重叠也不嵌套：宿主态全在这里（`key(bookId)` 之内），
 * 打开态（loaded/error，必须先于本子树存在）在调用方。
 */
@Composable
private fun ReaderContent(
    source: Source,
    bookId: String,
    handle: BookHandle,
    startIndex: Int,
    onOpenBook: (String) -> Unit,
    /** 整屏内容的淡入进度（只包页内容，见 `ReaderScreen` 的调用点） */
    contentAlpha: State<Float>,
    /**
     * 任一页到位（可画**或**失败）时回调一次（页号 + 本页是否画出图 + 那张图是不是「自己会淡」的）
     */
    onPageSettled: (Int, Boolean, Boolean) -> Unit,
    /** 入口页（= 下面那个 [startIndex]）到位了吗：与 [startIndex] 一起构成**每页**自己的判据 */
    entryPageSettled: Boolean,
    /** 「进入阅读器后隐藏指针」：进档时读一次，加载层与正文共用 */
    hidePointerOnEntry: Boolean,
    /** 这次进入是否已执行过隐藏（加载层与正文共用的门） */
    entryHideDone: Boolean,
    /** 正文第一次组合后置位：此后窗口重建不再隐藏 */
    onEntryHideApplied: () -> Unit,
) {
    key(bookId) {
        ReaderSessionContent(
            source,
            bookId,
            handle,
            startIndex,
            onOpenBook,
            contentAlpha,
            onPageSettled,
            entryPageSettled,
            hidePointerOnEntry,
            entryHideDone,
            onEntryHideApplied,
        )
    }
}

@Composable
private fun ReaderSessionContent(
    source: Source,
    bookId: String,
    handle: BookHandle,
    startIndex: Int,
    onOpenBook: (String) -> Unit,
    /** 整屏内容的淡入进度：**只包页内容**（菜单与跨书条在外），见下面的那层 `graphicsLayer` */
    contentAlpha: State<Float>,
    /**
     * 任一页到位（可画**或**失败）时回调一次（页号 + 本页是否画出图 + 图是否自己会淡），**每一页都接**
     * （不再只接首页）
     */
    onPageSettled: (Int, Boolean, Boolean) -> Unit,
    /** 入口页（= 上面的 [startIndex]）到位了吗（首批窗口里只有它走空占位） */
    entryPageSettled: Boolean,
    /** 「进入阅读器后隐藏指针」：进档时读一次，加载层与正文共用 */
    hidePointerOnEntry: Boolean,
    /** 这次进入是否已执行过隐藏（加载层与正文共用的门） */
    entryHideDone: Boolean,
    /** 正文第一次组合后置位：此后窗口重建不再隐藏 */
    onEntryHideApplied: () -> Unit,
) {
    // 恢复位置要把记住的页比例按**页容器宽**折成页高，宽度只在布局约束里有；这里量一次交给正文，
    // 正文因此能在组合期算出 LazyListState 的初值（首帧就落在离开时那一处，不必先落页首再滚一次）。
    BoxWithConstraints(Modifier.fillMaxSize()) {
        ReaderSessionBody(
            source = source,
            bookId = bookId,
            handle = handle,
            startIndex = startIndex,
            onOpenBook = onOpenBook,
            contentAlpha = contentAlpha,
            onPageSettled = onPageSettled,
            entryPageSettled = entryPageSettled,
            hidePointerOnEntry = hidePointerOnEntry,
            entryHideDone = entryHideDone,
            onEntryHideApplied = onEntryHideApplied,
            containerWidthPx = constraints.maxWidth,
            containerHeightPx = constraints.maxHeight,
        )
    }
}

@OptIn(FlowPreview::class, ExperimentalFoundationApi::class)
@Composable
private fun ReaderSessionBody(
    source: Source,
    bookId: String,
    handle: BookHandle,
    startIndex: Int,
    onOpenBook: (String) -> Unit,
    /** 整屏内容的淡入进度：**只包页内容**（菜单与跨书条在外），见下面的那层 `graphicsLayer` */
    contentAlpha: State<Float>,
    /**
     * 任一页到位（可画**或**失败）时回调一次（页号 + 本页是否画出图 + 图是否自己会淡），**每一页都接**
     * （不再只接首页）
     */
    onPageSettled: (Int, Boolean, Boolean) -> Unit,
    /** 入口页（= 上面的 [startIndex]）到位了吗（首批窗口里只有它走空占位） */
    entryPageSettled: Boolean,
    /** 「进入阅读器后隐藏指针」：进档时读一次，加载层与正文共用 */
    hidePointerOnEntry: Boolean,
    /** 这次进入是否已执行过隐藏（加载层与正文共用的门） */
    entryHideDone: Boolean,
    /** 正文第一次组合后置位：此后窗口重建不再隐藏 */
    onEntryHideApplied: () -> Unit,
    /** 页容器宽（px）：恢复时把记住的页比例换成页高，占位高也用同一个宽度 */
    containerWidthPx: Int,
    /** 页容器高（px）：一屏高——首屏要取几页页头、以及页高退路的第三级都用它 */
    containerHeightPx: Int,
) {
    // 菜单标题要读会话级的条目名缓存（提供点在 MainActivity）
    val session = LocalSessionState.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 取数/解码两个模块沿组合树取（提供点在 MainActivity）：预取接线用，页自己仍各取各的
    val images = LocalPageImages.current
    val pageBytes = LocalPageBytes.current

    // 阅读模式在设置里切换（spec 故事 25）；回到阅读器时重新读取，全局生效
    val mode = remember { AppSettings.readingMode }
    val direction = remember { AppSettings.pageDirection }

    // 本次打开的阅读位置与**每页**比例：挂在阅读页条目级的 ViewModel 上（`ReaderSessionState`），
    // 内容写进条目保存态——Activity 重建与进程被系统杀掉后都回来（spec §重建后的位置恢复）
    val sessionState: ReaderSessionState = viewModel()
    val density = LocalDensity.current

    /** 一屏高（dp）：首屏要取几页页头、页高退路都用它 */
    val oneScreenHeightDp = with(density) { containerHeightPx.toDp().value }
    /** 页容器宽（dp）：页高按比例折算时的分子 */
    val pageWidthDp = with(density) { containerWidthPx.toDp().value }

    // 恢复位置：首帧落在哪一页、页内偏移多少像素，都由 [readerLanding] 一处折出来（spec §重建后的位置恢复）。
    // 页高按**记住的页比例**推——与未解码页的占位高同一份比例来源（`ReaderSessionState.pageAspect`），
    // 首帧的页高与偏移因此互相吻合：不必先落页首再滚一次，也就没有中间帧。
    // 没有记住的位置时从入口页页首开始，且**不**读 LazyList 自己的像素保存态——那串像素是按离开那一刻的页高
    // 记的，套在占位页上会越界，把顶部页整页顶掉。
    val restoreAnchor = remember(bookId) { sessionState.scrollAnchor }
    val landing = readerLanding(
        anchor = restoreAnchor,
        startIndex = startIndex,
        widthDp = pageWidthDp,
        viewportHeightDp = oneScreenHeightDp,
        toPx = { with(density) { it.dp.roundToPx() } },
    ) { index ->
        // 组合期还没读页头，也还没有「最近画出的页」：首帧只有锚点页记住的那一级
        sessionState.pageAspect(index)
    }
    // 列表首帧落在哪一页：列表初值与首屏取页头的起点共用这一个值
    val restorePage = landing.page

    // 换书必须重建这两处：否则 B 会沿用 A 的页位。保证机制 = 导航层每次打开某本书都换
    // 新 entry（`newReaderNavOptions()`），整棵子树随之重建；外层的 key(bookId) 是同一 destination 内书 id 再变
    // 时的兜底 —— 书 id 一变，本子树全部 remember（含页位、页边界表、按页缩放表、菜单）同样作废重建。
    val listState = remember(bookId) {
        LazyListState(
            firstVisibleItemIndex = landing.page,
            firstVisibleItemScrollOffset = landing.offsetPx,
        )
    }
    val pagerState = rememberPagerState(initialPage = startIndex) { handle.pageCount }

    // 放大状态按页记忆（spec 故事 32）：翻页/回翻不复位；退出阅读器即丢弃（不持久化）。
    // 这一份是**渲染投影**——权威状态在 [ZoomController] 内，每次变化推一份到这里供组合层重画。
    val zoomByPage = remember { mutableStateMapOf<Int, ZoomState>() }

    // 放大状态的唯一写入者：喂帧与状态算式都在模块内（`core/reader/ZoomController`）。
    // 帧循环也由它跑，这里只把渲染节拍（`withFrameNanos`）交给它
    val zoom = remember {
        ZoomController(
            scope = scope,
            frameClock = { withFrameNanos { it } },
            onState = { page, state -> zoomByPage[page] = state },
        )
    }

    // 视口尺寸 + 页在窗口中的位置：把双击点换算成「页内坐标」需要（条漫长图节点远高于视口）
    var viewportW by remember { mutableStateOf(0f) }
    var viewportH by remember { mutableStateOf(0f) }
    var viewportLeft by remember { mutableStateOf(0f) }
    var viewportTop by remember { mutableStateOf(0f) }
    val pageBounds = remember { mutableStateMapOf<Int, Rect>() }

    // 条漫未解码页的占位比例（宽 / 高）：同一本书里**最近一次真正画出来的页**给出的那一份。
    // 来源只有一处——每页画出来时上报的页矩形（[reportPageRect]），不为此多取一次页、多解一次码。
    // 分槽与页边界表不同：pageBounds 是无键 remember、只随外层 key(bookId) 一起重建；
    // 这份比例另按「书 id + 书句柄 + 阅读模式」分槽——打开失败重试换新句柄、切阅读模式换新页版式，
    // 两者都不把上一份比例带过来。
    // 它**不进快照状态**：比例变了不需要重画任何已组合的页（每页的比例在首次组合时就锁死了），
    // 用快照状态只会让每画出一页都把已组合的页各重组一次。
    val latestPageAspect = remember(bookId, handle, mode) { LatestPageAspect() }

    /**
     * 一页画出来时上报的页矩形，三件事一起做：
     * - 写页边界表 [pageBounds]（双击锚点与「指针落在哪一页」的命中判定用）；
     * - 把这一页的比例记成「最近一次画出来的页的比例」，供**还没有比例**的未解码页推占位高；
     * - 把这一页自己的比例记进 [ReaderSessionState]：重建后这一页即便还没解码，也按它摆高。
     *
     * 比例只从**真的画出了图**的那一页来：占位页不上报 bounds，因此这里读到的都是真实页框。
     */
    fun reportPageRect(index: Int, rect: Rect) {
        if (pageBounds[index] != rect) pageBounds[index] = rect
        if (rect.width > 0f && rect.height > 0f) {
            val aspect = rect.width / rect.height
            latestPageAspect.aspect = aspect
            sessionState.recordPageAspect(index, aspect)
        }
    }

    // 页文件自带的宽高（只读图头，按页各一份）：开书首屏与跳页落地都**先取头、再摆位**。
    // 摆出来的就是真实页高，真图到达不改高 ⇒ 屏上已显示的内容不被顶动。
    // 值 null = 这一页读不出宽高（已知失败，不重复取）。
    val pageHeadAspects = remember(bookId, handle) { mutableStateMapOf<Int, Float?>() }

    /** 取这一页的页头宽高比：取过（含读不出）就直接给，否则读一次开头一段字节。 */
    suspend fun ensurePageHeadAspect(index: Int): Float? {
        if (pageHeadAspects.containsKey(index)) return pageHeadAspects[index]
        val aspect = withContext(Dispatchers.IO) {
            catchingNonCancellation { pageHeadAspect(handle.loadPageHead(index, PAGE_HEAD_BYTES)) }.getOrNull()
        }
        pageHeadAspects[index] = aspect
        return aspect
    }

    /**
     * 从 [from] 起取够**一屏**的页头：这一屏各页的位置 = [from] 之前那些页的页高之和，
     * 因此要摆到屏上最后一页之前，页高都得是真实的（页头读不出就按 [pageAspectOf] 的顺序退一级）。
     * 开书首屏与跳页落地共用这一处；[from] 是**列表首帧那一页**（恢复时不是入口页）。
     */
    suspend fun ensureScreenHeads(from: Int) {
        var filledDp = 0f
        var index = from
        // 至少取到起点页：一屏高量成 0（布局首帧）时也不能空手放行
        while (index < handle.pageCount && (index == from || filledDp < oneScreenHeightDp)) {
            // 三级比例的顺序只在 [pageAspectOf] 一处：页头先取到手，它在顺序里排第一
            val headAspect = ensurePageHeadAspect(index)
            filledDp += pageDisplayHeightDp(
                containerWidthDp = pageWidthDp,
                aspect = pageAspectOf(headAspect, sessionState.pageAspect(index), latestPageAspect.aspect),
                viewportHeightDp = oneScreenHeightDp,
            )
            index++
        }
    }

    // 开书首屏（条漫）：各页尺寸到手之前**整屏不上屏**，不得先画占位盒再改高。
    // 单页模式一屏一页、页高由视口定，不参与这套（不改单页模式）。
    var firstScreenSized by remember(bookId, handle) { mutableStateOf(mode != ReadingMode.WEBTOON) }
    LaunchedEffect(bookId, handle, restorePage, containerWidthPx, containerHeightPx) {
        if (mode == ReadingMode.WEBTOON && handle.pageCount > 0) ensureScreenHeads(restorePage)
        firstScreenSized = true
    }

    /**
     * 跳页落地后的目标页（spec 故事 30）：跳页之后「当前页」报这次跳页的目标页，
     * 直到用户真的滚动了（拖动或滚轮产生了非零位移）。布局落定、页高替换、列表重排造成的位移
     * 不经过下面那两处输入口，因此不解除；点击翻页与音量键翻页是新的跳页，按新目标页继续钉住。
     */
    val jumpPin = remember { WebtoonJumpPin() }

    val host: PageHost = remember(mode, listState, pagerState, handle.pageCount) {
        when (mode) {
            ReadingMode.WEBTOON -> WebtoonHost(listState, handle.pageCount, jumpPin)
            ReadingMode.PAGED -> PagedHost(pagerState, handle.pageCount)
        }
    }

    // 用户真的滚动了才解除跳页暂停（spec 故事 30）。
    // 拖动起手与滚轮事件只记下此刻列表的位置；列表位置真的离开它才解除——起手后一帧都没滚
    // （拖到头、从边上起手）不解除。布局落定、页高替换、列表重排也会动位置，但它们不经过这两处输入口。
    // 单页模式没有中线判据，不接这两条。
    LaunchedEffect(mode, listState, jumpPin) {
        if (mode != ReadingMode.WEBTOON) return@LaunchedEffect
        launch {
            snapshotFlow { listState.scrollPosition() }.collect { jumpPin.onScrollPosition(it) }
        }
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) jumpPin.onUserInput(listState.scrollPosition())
        }
    }

    // 回前台位置量测（行格式见 `ReaderFocusProbe` 的 KDoc）：锚点从下面这份记账里现读，焦点由再往下的窗口焦点监听翻译。
    // 单页模式不记位置锚点，那里因此也不产行。
    val focusProbe = remember { ReaderFocusProbe() }
    val latestPosition = remember { mutableStateOf<ReaderViewportPosition?>(null) }

    /**
     * 条漫位置记账：顶部可见页 + 该页内已滚过的百分比（换算唯一出处 [readerScrollAnchor]）。
     *
     * 持续记账而不是离开时记一次：Activity 重建与进程被杀时组合先被拆掉，那一刻读不到列表布局。
     * 每次滚动都把位置写进条目级的 [ReaderSessionState]（保存态随条目走），重建后由上面 LazyListState 的
     * 初值一次定位，不再有「先落页首再滚偏移」的中间帧。
     * 记的是**两个**页号：位置锚点取顶部可见页（恢复时对应列表首个可见项），
     * 页比例窗口取「位置锚点页」与「当前页」（视口中线所在的页，与菜单同一口径）两侧的并集——
     * 一屏装得下四页以上时两者可能相距超过一个窗口，只按一侧取会漏掉顶部页。
     * 页高取**顶部那一页自己的**尺寸：百分比按页折算，页高怎么变都还落在这一页里。
     */
    LaunchedEffect(host) {
        if (mode != ReadingMode.WEBTOON) return@LaunchedEffect
        snapshotFlow {
            val first = listState.layoutInfo.visibleItemsInfo.firstOrNull()
            // 位置记顶部可见页；比例窗口的两颗锚是它自己与**当前页**（视口中线所在页，与菜单同一口径）。
            // 两者差一页是常态，因此分开算、一起记。
            first?.let {
                ReaderViewportPosition(it.index, -it.offset, it.size) to host.currentPage()
            }
        }.filterNotNull().collect { (position, currentPage) ->
            sessionState.recordScrollAnchor(
                readerScrollAnchor(position.page, position.offsetPx, position.pageHeightPx),
                currentPage,
            )
            latestPosition.value = position
        }
    }

    // 菜单显隐不随组合丢失：挂在阅读页条目级的 ViewModel 上（`ReaderMenuState`），
    // Activity 重建保持、换书与退出阅读器随 entry 一起重置（spec §阅读菜单的显隐状态）
    val menuState: ReaderMenuState = viewModel()
    var confirm by remember { mutableStateOf<CrossBookConfirm?>(null) }

    // 回前台点击屏蔽（spec §回前台点击屏蔽）：窗口重新获得焦点起算 300ms 内的点击一律丢弃。
    // 判据在 `core/input/ForegroundClickGate`（时钟注入，单测锁定）；这里只把窗口焦点翻译成判据的起点。
    // 起点取**窗口焦点**而不是「是否从后台回来」：点通知、来电、弹窗关闭后回到前台都走同一次焦点回调。
    val clickGate = remember { ForegroundClickGate() }
    val hostView = LocalView.current
    // 指针自动隐藏（spec §指针自动隐藏）：判据在 `core/input/PointerAutoHide`（时钟注入，单测锁定），
    // 这里只做事件翻译与图标切换。
    // 进入即隐藏（spec §指针自动隐藏）：开关打开时，正文这一层组合出来的当帧就进入隐藏态，
    // 页面出现时不会先闪一帧箭头。门由阅读页给（加载层与正文共用）：这次进入已执行过隐藏就不再来一次，
    // 窗口重建后指针保持可见，之后按判据照常 3 秒隐藏。
    val autoHide = remember {
        PointerAutoHide().apply { if (hidePointerOnEntry && !entryHideDone) onEnterReader() }
    }
    LaunchedEffect(Unit) { onEntryHideApplied() }
    val deadZonePx by rememberUpdatedState(with(density) { POINTER_MOVE_DEAD_ZONE_DP.dp.toPx() })
    // 界面侧的指针状态只有一个出处：判据类每次改完，界面从同一时刻重读一次（剩余延时由判据类按同一时钟算）。
    // 图标只订阅 hidden；剩余延时只在 effect 里读——在组合体里读它会让整棵正文随每一次鼠标移动重组。
    var pointerState by remember { mutableStateOf(autoHide.state()) }
    val pointerHidden by remember { derivedStateOf { pointerState.hidden } }
    // 驱动判据的唯一入口：界面各处事件只经这里改状态，改完立刻重读。返回值透传给调用点（唤醒要看判据结果）
    fun <T> feedPointer(action: PointerAutoHide.() -> T): T {
        val result = autoHide.action()
        pointerState = autoHide.state()
        return result
    }
    // 到点收敛：只留一个等待中的协程，鼠标每动一次用新的剩余延时换掉旧的等待（collectLatest）。
    // 剩余延时只在 snapshotFlow 里读：在组合体里读它会让整棵正文随每一次鼠标移动重组。
    LaunchedEffect(autoHide) {
        snapshotFlow { pointerState.hideDelayMillis }.collectLatest { remaining ->
            if (remaining > 0L) delay(remaining)
            feedPointer { advance() }
        }
    }
    // 面板（阅读菜单 / 跨书条）在场触发恢复 / 重新计时：显隐本身各自承载，这里只消费它们
    LaunchedEffect(menuState.menuVisible) {
        feedPointer { setPanelPresent(PointerPanel.MENU, menuState.menuVisible) }
    }
    LaunchedEffect(confirm != null) {
        feedPointer { setPanelPresent(PointerPanel.CROSS_BOOK, confirm != null) }
    }
    // 根容器的悬停图标（spec §指针自动隐藏）：隐藏＝系统的无图标（TYPE_NULL），恢复＝系统箭头。
    // 图标只在这里构造一次，不随重组重取。
    val hiddenPointerIcon = rememberNullPointerIcon()
    DisposableEffect(hostView) {
        val observer = hostView.viewTreeObserver
        val listener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) clickGate.onWindowFocused()
            // 回前台位置量测只在条漫模式生效：单页没有位置锚点
            if (mode == ReadingMode.WEBTOON) focusProbe.onWindowFocused(hasFocus, latestPosition.value)
            // 条漫的所有滚动都在失焦时冻结（单页模式与浏览页不变）。位置在失焦这一刻同步取；
            // 取消必须以 UNDISPATCHED 起：`AndroidUiDispatcher` 只把协程体排队、下一调度才跑，
            // 等它的话旧惯性与定位动画会再推进一帧。
            if (!hasFocus && mode == ReadingMode.WEBTOON) {
                val index = listState.firstVisibleItemIndex
                val offset = listState.firstVisibleItemScrollOffset
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    listState.freezeScrollAt(index, offset)
                }
            }
        }
        observer.addOnWindowFocusChangeListener(listener)
        onDispose {
            observer.removeOnWindowFocusChangeListener(listener)
        }
    }

    val currentPage by remember(host) { derivedStateOf { host.currentPage() } }

    // 本次打开里第一次真的画出图的页：页图淡入只给它（回看 / 重进直接上屏）。
    // 记录按书重建：换书 = 新的一次打开。
    val firstAppearance = remember(bookId) { ReaderPageFirstAppearance() }

    // 解码宽度的**唯一出处**：预取与页解码共用这一个值（宽度进缓存键，两处差 1px 预取就整批白解）。
    // 视口宽还没测到的首帧记 0：页解码退回本页容器宽（见 [ReaderPage]）。
    val decodeWidthPx = if (viewportW > 0f) pageDecodeWidthPx(viewportW) else 0

    // 条漫滚动预取：窗口随当前页滑动（档位见 [ReaderPageTier]），只在条漫模式且阅读页在组合里时跑。
    // 作废口径与预览条、封面预取同一套：窗口一变 → 还没开始的任务直接丢，已经在取/解的跑完。
    // 句柄也进 effect 的键：同书重开 / 打开失败重试会换新句柄，新发出的任务改用新句柄取数
    //（已经在解的那几张仍跑完——内存键只有书与宽度，它们落进同一把键）。
    val prefetchLedger = remember(bookId, mode) { PagePrefetchLedger() }
    // 任务在完成回调里（IO 线程）要把自己摘掉，因此用并发容器
    val prefetchJobs = remember(bookId, mode) { ConcurrentHashMap<Int, Job>() }
    val pageTier = ServiceLocator.readerPageTier
    DisposableEffect(bookId, mode) {
        onDispose {
            // 离开阅读页 / 切到单页：预取停（还没开始的随任务取消；已在取的那几页也一起取消，与「取消不是失败」同一口径）
            prefetchJobs.values.forEach { it.cancel() }
            prefetchJobs.clear()
        }
    }
    LaunchedEffect(bookId, handle, mode, decodeWidthPx, pageTier) {
        if (mode != ReadingMode.WEBTOON || decodeWidthPx <= 0) return@LaunchedEffect
        // 视口宽度变了（旋转）：旧窗口按旧宽解出来的图换页后也用不上——没开始的任务直接丢，开始过的跑完
        prefetchLedger.dropPending(keep = emptySet()).forEach { stale ->
            prefetchJobs.remove(stale)?.cancel()
        }
        snapshotFlow { host.currentPage() }.collect { page ->
            val window = PagePrefetch.pages(
                currentPage = page,
                pageCount = handle.pageCount,
                after = pageTier.prefetchAfter,
                before = pageTier.prefetchBefore,
            )
            // 窗口一变：没开始、又不在新窗口里的任务直接丢（已经开始的不抢占，跑完为止）
            prefetchLedger.dropPending(window.toSet()).forEach { stale ->
                prefetchJobs.remove(stale)?.cancel()
            }
            // 这一批任务的令牌：同一页被下一批重新领取时令牌不同，旧任务迟到的收尾不会动新任务的账
            val owner = Any()
            val starts = prefetchLedger.begin(
                owner = owner,
                pages = window,
                // 在屏页由可见页那条路取解，优先级更高：预取不跟它抢同一页
                excluded = host.visiblePages(),
                cached = { index -> images.cachedPage(bookId, index, decodeWidthPx) != null },
            )
            for (index in starts) {
                // 先挂进表再启动：收尾回调按表把自己摘掉，不会留下一个已完成的 Job
                val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
                    try {
                        // 已经被下一次窗口变化丢掉：任务还没开始，直接返回（不白取一页）
                        if (!prefetchLedger.start(index, owner)) return@launch
                        images.decodePage(handle, index, decodeWidthPx, CoverBytePriority.Prefetch) {
                            // 取字节走预取档（与预览格同一让位优先级，诊断行用 source=prefetch 分开）
                            pageBytes.load(handle, index, PageLoadSource.Prefetch)
                        }
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        // 同一批次内不重试：失败结算后，要不要再解由下一次窗口变化决定；
                        // 滚到那一页时阅读页自己会取，并按页给出失败提示与重试
                    }
                }
                prefetchJobs[index] = job
                // 收尾挂在完成回调上（不是协程体的 finally）：被取消在开工之前的任务也会走到这里。
                // **带身份**：只摘「还是这一条」、只结算「还是这一批领的那一页」——
                // 被丢掉的旧任务不能摘掉同页的新任务、也不能把新任务的领取提前放掉。
                job.invokeOnCompletion {
                    if (prefetchJobs.remove(index, job)) prefetchLedger.settle(index, owner)
                }
                job.start()
            }
        }
    }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    // 相邻书查询：只读会话快照（不再列目录/探测子目录），但仍要按 id 取一次节点
    // （SAF = provider IPC、SMB/WebDAV = 一次 stat），因此照旧留在 IO 线程
    suspend fun neighborId(prev: Boolean): String? = withContext(Dispatchers.IO) {
        val neighbors = source.neighbors(bookId)
        if (prev) neighbors.prev else neighbors.next
    }

    // 邻位后台补齐：启动页「上次阅读的位置」与抽屉「阅读器」入口直接进来时，
    // 这一层本会话从未被列过 → 邻位未知。这里在**后台**补一次（见 [warmNeighborsQuietly]）。
    // 与上面的打开态是两个互不等待的协程：本补齐再慢/再失败也不阻塞打开、首帧与翻页；
    // 书 id 一变（换书）本效果重跑，离开本页随组合一起取消（不白列一层）。
    LaunchedEffect(bookId) { warmNeighborsQuietly(source, bookId) }

    // 统一进度写入：APP 级域 fire-and-forget（协程不随组合取消）
    val savePage = remember(source, bookId, handle) {
        { page: Int ->
            ServiceLocator.appScope.launch {
                runCatching { source.writeProgress(bookId, page, handle.pageCount) }
            }
            Unit
        }
    }

    // 阅读中节流保存（spec）：2000ms 时间窗合并快速翻动，停顿后落盘最新页。
    // 窗口取这么长的理由：每写一次都会让**常驻的浏览页**（进阅读器不销毁）重算一次进度映射并重组，
    // Komga 来源还会多一次回传服务器的往返；停 2 秒写一次仍然抗得住「读到一半被杀」。
    LaunchedEffect(host, bookId) {
        snapshotFlow { host.currentPage() }
            .drop(1)                 // 起始页不写：打开那一下不写进度（写点在阅读中与离开阅读页）
            .debounce(2000)
            .collect { page -> savePage(page) }
    }

    // 退出兜底写（节流尾窗内的停留页由此补上）
    DisposableEffect(host, bookId) {
        onDispose { savePage(host.currentPage()) }
    }

    // 菜单开启时系统返回优先关菜单；抽屉开着时这一处也让位（那次返回只关抽屉）。
    // 菜单语义不变：阅读器内抽屉拉不开（`AppDrawer(gesturesEnabled = false)`），从抽屉进来时抽屉已在关闭路上
    // （入口先 `closeDrawer()` 再导航）——这里是「内容层处理器口径一致」的一部分。
    BackHandler(enabled = contentBackEnabled(menuState.menuVisible, LocalDrawerIsClosed.current)) { menuState.menuVisible = false }

    // 到边（书首/书末）已请求过跨书确认的**方向**；null = 下一次到边按键可以再请求。
    // 去重的目的：长按连发停在边上时，不要每一发都重弹提示 / 重查邻居。
    // 复位口径（不复位会把该方向的按键变成永久静默键——条被点掉后再按就没反应了）：
    // ① 真的翻了一页（离开边）② 确认条被点掉 ③ 任何一次触摸/左键点击（走 [onTapIntent]，含呼出菜单）。
    // 无邻书时只弹提示、没有条可点掉，所以靠 ③ + ① 复位：点过屏或翻过页，下一次到边照弹提示。
    var edgeConfirmSent by remember(host, bookId) { mutableStateOf<Boolean?>(null) }

    // 跨书两段式确认请求（音量键与触摸区共用这一份）：
    // 无邻书 → 提示；有邻书 → 弹出确认条（按条内按钮才真换书）
    suspend fun requestCrossBook(forward: Boolean) {
        val target = neighborId(prev = !forward)
        if (target == null) {
            toast(if (forward) "无下一本" else "无上一本")
        } else {
            confirm = CrossBookConfirm(
                targetBookId = target,
                currentLabel = if (forward) "最后一页" else "第一页",
                actionLabel = if (forward) "下一本书" else "上一本书",
                forward = forward,
            )
        }
    }

    // 触摸区域类型 3（spec 故事 26）：两模式、两方向统一——左=上一页、中=菜单、右=下一页
    fun onTapIntent(intent: TapIntent) {
        // 任何一次点击都解除「到边已请求过」的去重：下一次到边的音量键因此必重新请求
        edgeConfirmSent = null
        when (intent) {
            TapIntent.MENU -> menuState.menuVisible = true
            // 书首（或条漫首图内部已到顶）→ 跨书两段式确认
            TapIntent.PREV_PAGE -> scope.launch { if (!host.goPrev()) requestCrossBook(forward = false) }
            TapIntent.NEXT_PAGE -> scope.launch { if (!host.goNext()) requestCrossBook(forward = true) }
        }
    }

    // 触摸与鼠标（左键、右键、中键）都走 Compose 点按通路，落在这里（spec 故事 26/36）
    fun onTapZone(x: Float, width: Float) = onTapIntent(tapIntentAt(x, width))

    // 音量键翻页（spec 故事 39）：单页=翻一页、条漫=跳到下一页/上一页页首；
    // **长按连发每一发都翻一页**（MainActivity 把每一发 DOWN 都送进来，它不自己判发数）。
    // 首/末页没有可翻的页时，触发与触摸区（首页左区 / 末页右区）**同一份** [requestCrossBook]，
    // 并**始终消费**按键——阅读器内不得改系统音量（需求 2；MainActivity 据此不再把按键交回系统）。
    // 连发停在首/末页会反复进来：同一方向只请求一次（见 [edgeConfirmSent] 的复位口径），
    // 一旦真的翻了一页就复位，下次到边重新请求。
    val volumeHandler: (VolumeAction) -> Boolean = remember(host, bookId) {
        { action ->
            val forward = action == VolumeAction.NEXT
            if (host.canMoveOnePage(forward)) {
                edgeConfirmSent = null
                scope.launch { host.moveOnePage(forward) }
            } else if (edgeConfirmSent != forward) {
                edgeConfirmSent = forward
                scope.launch { requestCrossBook(forward) }
            }
            true
        }
    }
    RegisterSlot(ServiceLocator.volumeKeySlot, volumeHandler)

    // 鼠标滚轮接入（spec 故事 22/35）：与音量键同一手法，注册给 MainActivity 的分发入口。
    // 单页模式一格=翻一页（条漫交给列表自身滚动）。
    // 单页模式的滚轮在 MainActivity 就被这里吃掉、正文那层看不到这个事件；
    // 滚轮既不恢复指针也不重置计时（见 `core/input/PointerAutoHide`），书首/书末不翻页的格子同样不唤醒
    val wheelHandler = remember(host, mode) {
        WheelHandler(mode.wheelSurface) { forward ->
            val moved = host.canMoveOnePage(forward)
            if (moved) scope.launch { host.moveOnePage(forward) }
            moved
        }
    }
    RegisterSlot(ServiceLocator.wheelSlot, wheelHandler)

    /** 渲染投影：模块没推过状态的页就是适屏 */
    fun zoomOf(index: Int): ZoomState = zoomByPage[index] ?: ZoomState()

    /** 某页此刻的几何（视口尺寸 + 页显示矩形）：喂帧用。页未测量时页尺寸给 0，模块据此回退视口尺寸 */
    fun geometryOf(index: Int): ZoomGeometry {
        val r = pageBounds[index]
        return if (r != null && r.width > 0f && r.height > 0f) {
            ZoomGeometry(
                viewW = viewportW,
                viewH = viewportH,
                page = index,
                pageLeft = r.left - viewportLeft,
                pageTop = r.top - viewportTop,
                pageW = r.width.toFloat(),
                pageH = r.height.toFloat(),
            )
        } else {
            ZoomGeometry(viewportW, viewportH, index, 0f, 0f, 0f, 0f)
        }
    }

    /**
     * 一帧手势输入：几何按作用页现取，指针字段由调用点从事件翻译而来。
     * [slopPx] = 本段的起手斜率（按输入源分流，见手势段）。
     */
    fun gestureFrame(page: Int, segmentStart: Boolean, count: Int, pos: Offset, spanPx: Float, slopPx: Float) =
        ZoomFrame(
            geometry = geometryOf(page),
            segmentStart = segmentStart,
            pointerCount = count,
            centroidX = pos.x,
            centroidY = pos.y,
            spanPx = spanPx,
            panSlopPx = slopPx,
        )

    fun pageIndexAt(pos: Offset): Int = readerPageIndexAt(
        pos = pos,
        current = host.currentPage(),
        visible = host.visiblePages(),
        bounds = pageBounds,
        viewportOrigin = Offset(viewportLeft, viewportTop),
    )

    // 底边系统手势带：带高 = 系统手势区底部 inset，组合期按当前密度折成 px
    val bottomGestureStripPx = WindowInsets.systemGestures.getBottom(density).toFloat()

    val gestureModifier = Modifier
        .fillMaxSize()
        .onGloballyPositioned { coords ->
            val bounds = coords.boundsInWindow()
            viewportLeft = bounds.left
            viewportTop = bounds.top
        }
        .onSizeChanged {
            viewportW = it.width.toFloat()
            viewportH = it.height.toFloat()
        }
        .pointerInput(host, bookId, viewportW, viewportH, bottomGestureStripPx) {
            // 单击 / 双击：用 [detectReaderTapGestures] 替掉 `detectTapGestures` ——
            // 它把双击等待窗口从平台默认的 300ms 钉到 150ms（见 [ReaderTapGesture]），
            // 单击因此早 150ms 唤出菜单；「单击立即响应 + 双击第二下撤销」会让菜单在双击时闪一下，已否决。
            detectReaderTapGestures(
                // 点击准入：唤醒段、回前台屏蔽、底边系统手势带、双指同落、位移越斜率按固定顺序判完给结论
                admission = ClickAdmission(
                    inWakeSegment = autoHide::inWakeSegment,
                    foregroundAllowsClick = clickGate::allowsClick,
                    bottomStripPx = bottomGestureStripPx,
                ),
                onEffect = { effect ->
                    when (effect) {
                        // 双击放大（spec 故事 31）：以双击位置为中心；再次双击恢复适屏（故事 32）。
                        // 锚点换算与过渡都在模块内，这里只给落点与几何
                        is ReaderTapEffect.DoubleTap -> {
                            val pos = Offset(effect.x, effect.y)
                            zoom.onDoubleTap(geometryOf(pageIndexAt(pos)), pos.x, pos.y, AppSettings.doubleTapScale)
                            // 双击放大是「其他恢复」的一条（spec §指针自动隐藏）：恢复后重新计时
                            feedPointer { onDoubleTapZoom() }
                        }
                        is ReaderTapEffect.SingleTap -> onTapZone(effect.x, size.width.toFloat())
                        else -> Unit
                    }
                },
            )
        }
        // 放大态的平移 + 双指缩放（spec 故事 33/34）：判定与落点都在 `core/reader/ZoomController`，
        // 这里只做事件翻译与喂帧。读 `PointerEventPass.Initial` —— 抢在列表内建滚动（Main 阶段、最内层）之前消费，
        // 拖动因此不会被列表吞掉（`transformable` 在 Main 阶段看到的是已被消费的 change，整段退出）。
        .pointerInput(host, bookId, viewportW, viewportH) {
            awaitEachGesture {
                val down = awaitFreshPointerDown(pass = PointerEventPass.Initial)
                // 这一次按下落在唤醒段里：不喂放大通道（隐藏态按住拖动不平移）
                if (autoHide.inWakeSegment()) return@awaitEachGesture
                // 作用页与双击同一口径：指针位置所在的那一页，**手势期间锁定**（中途拖到邻页也不换手）
                val page = pageIndexAt(down.position)
                // 单指平移的斜率按输入源分流：鼠标用平台的指针设备斜率（跟手即动），触摸用触摸斜率
                val slopPx = if (down.type == PointerType.Mouse) {
                    viewConfiguration.touchSlop * MOUSE_PAN_SLOP_RATIO
                } else {
                    viewConfiguration.touchSlop
                }
                // 按下那一帧先喂进去：状态机以它为平移起点（否则「按下到第一次移动」这段短位移会算进斜率）
                val consumed = zoom.onGestureFrame(
                    gestureFrame(page, segmentStart = true, count = 1, pos = down.position, spanPx = 0f, slopPx = slopPx),
                )
                if (consumed) down.consume()
                // 本段**自己的**指针（判定在 `core/input/PointerLedger.kt`）：触发本段的这一根 + 本段期间
                // 新落下的那些。只认它们——别人（例如系统没认到松手而一直「按着」的鼠标）既不算进双指缩放，
                // 也不拖住本段的结束；不这么收的话，一个卡住的指针会让本段永远结束不了，双指缩放与平移从此全部失效。
                // 同一帧里一起落下的多指也算本段的（否则双指同落会被当成单指，双指缩放失效）
                val ledger = PointerLedger()
                ledger.start(currentEvent.toPointerFrame())
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val ownIds = ledger.advance(event.toPointerFrame())
                    val own = event.changes.filter { it.id.value in ownIds }
                    if (own.isEmpty()) {
                        // 手势结束：状态机复位（放大态平移不做惯性）
                        zoom.onGestureFrame(
                            gestureFrame(page, segmentStart = false, count = 0, pos = Offset.Zero, spanPx = 0f, slopPx = slopPx),
                        )
                        return@awaitEachGesture
                    }
                    val centroid = centroidOf(own)
                    val stepConsumed = zoom.onGestureFrame(
                        gestureFrame(
                            page,
                            segmentStart = false,
                            count = own.size,
                            pos = centroid,
                            spanPx = centroidSizeOf(own, centroid),
                            slopPx = slopPx,
                        ),
                    )
                    if (stepConsumed) own.forEach { it.consume() }
                }
            }
        }

    // 视口变化（旋转/多窗口）后按新页框重新钳制已有放大状态：延到布局完成，否则读到的 pageBounds 还是旧尺寸
    LaunchedEffect(viewportW, viewportH) {
        if (viewportW > 0f && viewportH > 0f) zoom.onViewportChanged { index -> geometryOf(index) }
    }

    // 指针自动隐藏挂在**整屏内容**的根容器上，统一接收正文、菜单与跨书条的鼠标活动。
    // `overrideDescendants = true` 才盖得住子项自带的图标；隐藏＝系统的无图标，只换 icon 值。
    Box(
        Modifier
            .fillMaxSize()
            .pointerHoverIcon(if (pointerHidden) hiddenPointerIcon else PointerIcon.Default, overrideDescendants = true)
            // 这里只做事件翻译，判据在 `core/input/PointerAutoHide`：鼠标位置（含按住拖动）喂判据，
            // 触摸正文立即隐藏；滚轮不喂判据。
            // 读 Initial 阶段：先于菜单根那层点击拦截与列表/分页器消费看到事件。
            .pointerInput(autoHide) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        when (event.type) {
                            PointerEventType.Move -> {
                                val change = event.changes.firstOrNull()
                                // 悬停事件只认鼠标指针：触摸与手写笔不计入移动，也不重置计时
                                if (change != null && change.type == PointerType.Mouse) {
                                    feedPointer { onMove(change.position.x, change.position.y, deadZonePx) }
                                }
                            }
                            PointerEventType.Press -> {
                                val change = event.changes.firstOrNull()
                                if (change != null && change.type != PointerType.Mouse) {
                                    feedPointer { onTouch() }
                                }
                            }
                        }
                    }
                }
            }
            // 点击拦截（spec §指针自动隐藏）：隐藏时的左键按下只唤醒指针，这一段（按下、按住移动、抬起）
            // 在 Initial 阶段整个消费；唤醒段由判据类记着，同段的点按、放大平移与鼠标拖动滚动各问一次。抬起后的下一次点击照常。
            // 逐根指针收段（不套 awaitEachGesture）：段与段之间不等所有指针抬起。
            .pointerInput(autoHide) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitFreshPointerDown(pass = PointerEventPass.Initial)
                        if (down.type != PointerType.Mouse) continue
                        if (!feedPointer { onWakeClick() }) continue
                        try {
                            down.consume()
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null) break
                                // 本段自己的指针：按下、按住移动、抬起都消费
                                change.consume()
                                if (!change.pressed) break
                            }
                        } finally {
                            feedPointer { endWakeSegment() }
                        }
                    }
                }
            },
    ) {
        // 页内容那一层：整屏淡入**只包页内容**，菜单与跨书条都在它之外——页面还没出来时
        // 点中区呼出的菜单因此**立刻看得见**（把菜单与页内容一起门控在 alpha 0 上时，页到位才一起冒出来）。
        // alpha 在 `graphicsLayer` 的 block 里读（不在组合期读）：淡入期间只失效图层，不重组这两屏。
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = contentAlpha.value },
        ) {
            when (mode) {
                // 条漫：黑底、全宽、垂直连续滚动
                // 鼠标左键按住拖动 = 上下滑动：内建 scrollable 拒绝鼠标源拖动，这段由 mouseDragScroll 补上
                // （单页模式不加：单页不做纵向拖动翻页，保持「滚轮/音量键翻页」的语义）
                // 两处输入口各报一次「用户发起了滚动」：鼠标拖动每真的落地一份增量报（带内起手的段不滚也不报），
                // 滚轮不走列表的拖动交互，单独读指针事件类型、只记下当时的位置（到头没动的交给上面的位置比对）。
                // 两者都只读、不消费，列表自身照旧滚。
                ReadingMode.WEBTOON -> if (firstScreenSized) LazyColumn(
                    modifier = gestureModifier
                        .mouseDragScroll(listState, autoHide::inWakeSegment) { jumpPin.release() }
                        .pointerInput(jumpPin, listState) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (event.type == PointerEventType.Scroll) {
                                        jumpPin.onUserInput(listState.scrollPosition())
                                    }
                                }
                            }
                        },
                    state = listState,
                ) {
                    items(count = handle.pageCount, key = { it }) { index ->
                        ReaderPage(
                            handle,
                            bookId,
                            index,
                            fitScreen = false,
                            zoom = zoomOf(index),
                            decodeWidthPx = decodeWidthPx,
                            firstAppearance = firstAppearance,
                            onSettled = onPageSettled,
                            // 首批窗口里这一页还在等 = 本页是**入口页**（= `startIndex`）且还没到位：
                            // 只影响这一格，其余页照旧画圈（判据见 [readerPageWaitsForFirstPaint]）
                            waitingFirstPaint = readerPageWaitsForFirstPaint(index, startIndex, handle.pageCount, entryPageSettled),
                            // 未解码页的占位比例（仅条漫）：三级顺序只在 [pageAspectOf] 一处
                            //（页头 → 本页记住 → 最近画出），三级都没有 = 一屏高。
                            // 每页在首次组合时把它锁住（见 ReaderPage）。这里是普通读取，不建立订阅
                            placeholderAspect = pageAspectOf(
                                pageHeadAspect = pageHeadAspects[index],
                                rememberedAspect = sessionState.pageAspect(index),
                                recentAspect = latestPageAspect.aspect,
                            ),
                            // 一屏高：页高退路里比例给不出时的那一级
                            screenHeightDp = oneScreenHeightDp,
                        ) { rect -> reportPageRect(index, rect) }
                    }
                }

                // 单页：一次一页、横向翻页（RTL 反转布局方向）
                ReadingMode.PAGED -> HorizontalPager(
                    state = pagerState,
                    modifier = gestureModifier,
                    reverseLayout = direction.reverseLayout,
                    key = { it },
                ) { index ->
                    ReaderPage(
                        handle,
                        bookId,
                        index,
                        fitScreen = true,
                        zoom = zoomOf(index),
                        decodeWidthPx = decodeWidthPx,
                        firstAppearance = firstAppearance,
                        onSettled = onPageSettled,
                        waitingFirstPaint = readerPageWaitsForFirstPaint(index, startIndex, handle.pageCount, entryPageSettled),
                        // 单页模式不参与滚动版式：不读页比例，占位高落固定值
                        placeholderAspect = null,
                        screenHeightDp = null,
                    ) { rect -> reportPageRect(index, rect) }
                }
            }
        }

        // 跨书两段式确认条（3.jpg）：中格=当前位置白字（只提示），按钮格（按方向取左/右一格）=橙色跳转按钮；点按钮格才跳
        // 确认**不自己关条**：条随旧屏一起被换屏带走（与菜单换本同一条路径——面板一直挂到换屏那一帧），
        // 因此不会出现「旧页还在、条已经没了」的中间帧。换书没被放行时条留在屏上（与菜单路径
        // 「无上一本只提示、面板不关」一致）；同一目标再点一次由开书请求的守卫挡住，表现为无反应。
        confirm?.let { state ->
            CrossBookBar(
                state = state,
                onConfirm = {
                    // 换书的方向不再分「上一本 / 下一本」（滑动统一为新屏从右进）——入口不再传方向。
                    onOpenBook(state.targetBookId)
                },
                onDismiss = {
                    // 条被点掉 → 一并解除去重：同方向再按音量键要能重新弹条
                    confirm = null
                    edgeConfirmSent = null
                },
            )
        }

        // 菜单显隐过渡：面板从屏幕下缘滑入、沿来路滑回，出现 300ms / 消失 200ms（口径与可钉的部分见 [ReaderMenuTransitions]）。
        // 过渡对象只建一次（`remember`）：`AnimatedVisibility` 每次重组拿到的是同一对实例，动画不被重组重启。
        // 显隐的来源一律未动：点屏幕中区 `menuState.menuVisible = true`、点空白 `onDismiss`、`BackHandler` 关菜单三处照旧。
        val menuTransitions = remember { ReaderMenuTransitions() }
        AnimatedVisibility(
            visible = menuState.menuVisible,
            enter = menuTransitions.enter,
            exit = menuTransitions.exit,
        ) {
            ReaderMenu(
                title = session.entryNames[bookId] ?: displayNameOf(bookId) ?: "阅读",
                currentPage = currentPage,
                pageCount = handle.pageCount,
                handle = handle,
                bookId = bookId,
                // 跳页：目标页的尺寸到手之前**不切换视口**——先取页头（只读开头一段），
                // 按真实页高摆好再落，落地的第一帧就是真实页高
                onSeek = { target ->
                    scope.launch {
                        // 单页模式一屏一页、页高跟视口走，跳页不改任何页高（不改单页模式）
                        if (mode == ReadingMode.WEBTOON) ensureScreenHeads(target)
                        host.goTo(target)
                    }
                },
                onPrevBook = {
                    scope.launch {
                        val prev = neighborId(prev = true)
                        if (prev == null) toast("无上一本") else onOpenBook(prev)
                    }
                },
                onNextBook = {
                    scope.launch {
                        val next = neighborId(prev = false)
                        if (next == null) toast("无下一本") else onOpenBook(next)
                    }
                },
                onDismiss = { menuState.menuVisible = false },
            )
        }
    }
}

/**
 * 跨书确认条（整宽黑七成八条 + 三等分三列；两段式确认不变——首点区域弹条，点动作格才跳转）。
 *
 * 版式口径在 [CrossBookBarLayout]（列与触摸区分区同源）：中格恒为「第一页」/「最后一页」，
 * 动作格按方向取左/右一格；**两块文字两种色**：中格位置标签 = 白 [CROSS_BOOK_LABEL_COLOR]，
 * 两侧按钮格 = 强调橙 [CROSS_BOOK_ACTION_COLOR]，配色判据见 `CrossBookBarStyle`。四处承重细节：
 * - **条面的底色挂在内容之前**（`background` 先于任何内边距）：整宽铺到屏幕左右边与底边，
 *   底部那段就是留给系统栏/手势带的（内容在其中居中，而不是贴它下缘）；
 *   底色 = 黑 [CrossBookBarLayout.BAR_ALPHA]（0.78），无圆角、无胶囊、无边框（没有任何 `clip`）；
 * - **条面高 = 内容带 + 底部避让**（[CrossBookBarLayout.bandHeightDp]），**文案在整块条面里垂直居中**：
 *   内容那一层 `fillMaxSize()` 铺满条面、三格各自居中，因此上下留白一致
 *   ——不是居中在 64dp 的内容带里（那会让文字看上去偏上、下方空一大截）；
 * - **命中层铺满整块条面**：它就是**视觉格**本身，按横坐标复用触摸区的三等分
 *   （[CrossBookBarLayout.confirmsAt]）——按钮就在触发区正下方，且**按钮格整格（含底部避让那一截）**
 *   都能点。原先命中层只铺到 64dp 内容带，按钮格内部因此留出一截死区（沉浸态 24dp），设备上就是
 *   「点击左右选区有时候无效」。中格与反向空白格在整块条面上仍一概不动作，也不关条
 *   （口径「提示格不做点击触发」）；
 * - **关条只由条外那层点击负责**（最外层 `fillMaxSize` 的 Box 仍在，两段式语义不变）。
 */
@Composable
internal fun CrossBookBar(
    state: CrossBookConfirm,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val overlayInsets = readerOverlayInsets()
    val density = LocalDensity.current
    val bottomInsetDp = with(density) { overlayInsets.getBottom(this).toDp() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(CrossBookBarLayout.bandHeightDp(bottomInsetDp.value).dp)
                .background(Color.Black.copy(alpha = CrossBookBarLayout.BAR_ALPHA)),
        ) {
            // 内容层：铺满整个条面 → 三格文案在条面里垂直居中（含底部避让那一截），上下留白一致；
            // 两块文字两种色：中格位置标签白（只提示）、两侧按钮格橙（可点）
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CrossBookCell(
                    text = if (state.forward) null else state.actionLabel,
                    color = CROSS_BOOK_ACTION_COLOR,
                    contentInsets = overlayInsets.only(WindowInsetsSides.Left),
                    modifier = Modifier.weight(1f),
                )
                CrossBookCell(
                    text = state.currentLabel,
                    color = CROSS_BOOK_LABEL_COLOR,
                    // 中格恒为屏幕水平正中：不吃横向 inset（挖孔只可能在屏幕边缘，扰不到正中）
                    contentInsets = WindowInsets(0, 0, 0, 0),
                    modifier = Modifier.weight(1f),
                )
                CrossBookCell(
                    text = if (state.forward) state.actionLabel else null,
                    color = CROSS_BOOK_ACTION_COLOR,
                    contentInsets = overlayInsets.only(WindowInsetsSides.Right),
                    modifier = Modifier.weight(1f),
                )
            }
            // 命中层：铺满**整块条面**（= 视觉格），无内容。
            // 尺寸必须与条面高一致：只铺到 64dp 内容带会在按钮格底部留出一截死区
            //（沉浸态 24dp），设备上就是「点击左右选区有时候无效」。
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(state.forward) {
                        detectTapGestures { pos ->
                            if (CrossBookBarLayout.confirmsAt(pos.x, size.width.toFloat(), state.forward)) onConfirm()
                        }
                    },
            ) {
                // 命中层没有内容：它只负责接住点击（文案与底色都在上面那层）
            }
        }
    }
}

/**
 * 跨书条里的一格：三等分三列之一，文案居中；[text] 为 null 时该格是空的
 * （没轮到这个方向、因此不显示按钮的那一格）。
 *
 * 命中判定不挂在格里（见 [CrossBookBar] 里铺满整块条面的命中层）：命中层按横坐标复用触摸区的三等分，
 * 因此格自己不需要 `clickable` 也能「整格都能点」，且不会与触摸区分区漂移。格的**高**就是条面高
 * （[CrossBookBarLayout.bandHeightDp]），文案在其中垂直居中。
 *
 * [contentInsets] 只用来让文案避开系统栏/挖孔（左右两端的两格各吃自己那一侧；中格传 0）。
 * 它是**格内内边距**，不影响格的宽度（宽度由调用方的 `weight(1f)` 定）——命中区因此仍与触摸区逐像素对齐。
 */
@Composable
private fun CrossBookCell(
    text: String?,
    color: Color,
    contentInsets: WindowInsets,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxHeight().windowInsetsPadding(contentInsets),
        contentAlignment = Alignment.Center,
    ) {
        if (text != null) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                fontSize = CrossBookBarLayout.LABEL_SP.sp,
                color = color,
            )
        }
    }
}

/**
 * 阅读页：条漫 = 全宽 FillWidth；单页 = 适屏 Fit 居中（解码宽度仍取屏宽，共用同一份缓存键）。
 */
@Composable
private fun ReaderPage(
    handle: BookHandle,
    bookId: String,
    index: Int,
    fitScreen: Boolean,
    zoom: ZoomState,
    /**
     * 解码宽度（px）：会话层算过一次，预取与页面共用同一个值（宽度进缓存键）。
     * 0 = 视口宽还没测到（首帧），本页退回容器宽。
     */
    decodeWidthPx: Int,
    /**
     * 本次打开里哪些页已经**真的画出图**过：页图淡入只给第一次画出的页（回看 / 重进直接上屏）。
     * 记录按书重建：换书即新的一次打开，上一本的记录不带过来。
     */
    firstAppearance: ReaderPageFirstAppearance,
    /**
     * 本页到位（可画**或**失败）后回调一次（页号 + 本页是否画出图 + 那张图是不是「自己会淡」的）：
     * **每一页都接**，任一页到位即算就绪。**取消**（翻页 / 离屏 / 换书）既不算失败也不回调。
     */
    onSettled: (index: Int, hasImage: Boolean, hasOwnFade: Boolean) -> Unit,
    /**
     * 首批窗口里这一页还在等（= 本页是入口页且入口页还没到位）：这一格走**空占位**（不画进度圈）；
     * **其余页照旧画进度圈**。
     */
    waitingFirstPaint: Boolean,
    /**
     * 未解码页的占位比例（宽 / 高）：由 [pageAspectOf] 按「页头 → 本页记住 → 最近画出」取好的那一份，
     * 三级都没有 = null；页高再由 [pageDisplayHeightDp] 从本页容器宽推，推不出用 [screenHeightDp]。
     * 每页只在**首次组合**时取一次并锁住，此后不随别的页变化。单页模式不参与滚动版式，调用点恒传 null。
     */
    placeholderAspect: Float?,
    /** 一屏高（dp）：页高退路里比例给不出时的那一级。null = 不参与（单页模式，占位高落固定值） */
    screenHeightDp: Float?,
    onBounds: (Rect) -> Unit,
) {
    // 页底**恒黑**（与根背景同一口径）：等页与翻页期间都不会出现主题色的整块底（那是「闪一下」的来源）。
    val pageBackdrop = Color.Black
    // 取数/解码两个模块沿组合树取（提供点在 MainActivity），本页不自己去取全局
    val images = LocalPageImages.current
    val pageBytes = LocalPageBytes.current
    BoxWithConstraints(
        modifier = if (fitScreen) {
            Modifier.fillMaxSize().background(pageBackdrop)
        } else {
            Modifier.fillMaxWidth().background(pageBackdrop)
        },
        contentAlignment = Alignment.Center,
    ) {
        // 页面解码宽度：与浏览页的前置、条漫预取共用同一个值（宽度写进解码缓存键，差 1px 那张图就白解了）。
        // 会话层已经按视口宽算过一次；传 0（视口宽还没测到的首帧）时退回本页容器宽
        val targetWidthPx = if (decodeWidthPx > 0) {
            decodeWidthPx
        } else {
            pageDecodeWidthPx(with(LocalDensity.current) { maxWidth.toPx() })
        }
        // 未解码页的占位比例只锁一次：取首次组合时的「已知页比例」，此后不随别的页变化
        //（占位高因此不会反复变高矮）。首次组合时这本书还没有已知比例 = 刚进书的第一屏，锁下 null，
        // 之后别的页解出来也不再补改。
        val lockedAspect = remember(bookId, index) { placeholderAspect }
        // 本次打开里这一页是不是第一次**真的画出图**：在位图到手那一步领取（不在组合期领，
        // 免得被 LazyColumn 预组合、或切模式时组合过却没上屏的页提前记成已出现）。
        // 条目回收后重新组合时保持 false ⇒ 淡入时长 0（直接上屏）。
        var firstShow by remember(bookId, index, targetWidthPx) { mutableStateOf(false) }
        // 占位高：条漫按锁下的比例从页容器宽度推（[pageDisplayHeightDp] 一处给）。
        // 单页模式比例与一屏高都传 null，因此落固定占位高。
        val placeholderHeight = pageDisplayHeightDp(maxWidth.value, lockedAspect, screenHeightDp).dp
        // 首帧初值同步查解码缓存：书柜页预解码过的那张就在里面，因此本页**首帧**就是图片，
        // 不是「先黑一帧再出图」（查不到时照旧为 null，仍走下面的异步取解）
        var bitmap by remember(bookId, index, targetWidthPx) {
            mutableStateOf(images.cachedPage(bookId, index, targetWidthPx))
        }
        // 本页**首次组合**时图就已经在手吗（首帧命中解码缓存）？是的话图片那条
        // `animateFloatAsState` 的初值即目标值、**不会自己淡**（整屏那一条就得自己补上）；否的话
        // 位图是后来解码到的：只有**本次打开里第一次真的画出图**的页才给它一条 [CONTENT_FADE_MILLIS] 的淡入，
        // 回看时重新解码的那一页直接上屏（整屏也就不必再让位给它）。
        val imageOnFirstComposition = remember(bookId, index, targetWidthPx) { bitmap != null }
        // 取图失败（SMB 断链/超时）：给出明确提示 + 就地重试，而不是永久转圈
        var failed by remember(bookId, index, targetWidthPx) { mutableStateOf(false) }
        var retryTick by remember(bookId, index, targetWidthPx) { mutableStateOf(0) }
        LaunchedEffect(handle, bookId, index, targetWidthPx, retryTick) {
            failed = false
            val startedNanos = System.nanoTime()
            // 取消安全：翻页 / 离屏 / 换书导致的取消不算「这一页没图」——裸 `runCatching` 会把它吞成 null，
            // 于是一次已没人在等的加载被记成「失败」（`failed=true` 加就绪链收到「本页没图」）。
            val result = withContext(Dispatchers.IO) {
                catchingNonCancellation {
                    // 缓存键含 bookId+宽度：跨书同字节数不碰撞
                    images.decodePage(handle, index, targetWidthPx) {
                        // 重试按钮每点一次 = 一次新尝试（`retryTick` 从 0 起，`attempt=` 因此从 1 起）
                        pageBytes.load(handle, index, PageLoadSource.Visible, retryTick + 1)
                    }
                }
            }
            val loaded = result.getOrNull()
            // 首见只在本页**第一次真的画出图**这一刻领：先落状态、再赋位图，同一次重组就用上新值。
            // 回看 / 重进（条目被回收后重新组合）领到 false ⇒ 淡入 0ms。
            if (loaded != null && !firstShow) firstShow = firstAppearance.claim(index)
            bitmap = loaded
            // 设备打点（诊断协议）：单页从「开始取」到「可以画」的总耗时——尖峰归属看同一次
            // 会话里的 pageBytes（磁盘/来源）与 pageDecode（解码）两条
            PerfTiming.log {
                "pageShown book=" + bookId + " index=" + index + " ok=" + (bitmap != null) +
                    " ms=" + ((System.nanoTime() - startedNanos) / 1_000_000)
            }
            failed = bitmap == null
            // 就绪信号：图到位或确定失败都算——失败不放行的话，本页的失败
            // 文案会一直压在 alpha 0 上；第三个分量告诉整屏「本页的图会不会自己淡」（首帧命中缓存、回看重解都不会）。
            val pageHasImage = bitmap != null
            onSettled(index, pageHasImage, pageHasImage && !imageOnFirstComposition && firstShow)
        }

        val image = bitmap
        // 图片到货的淡入：位图从 null 变 Bitmap 原来是一帧内全亮。图片自己走一条与内容淡入同长的 alpha；
        // 组合期就在解码缓存里命中的那一页不发虚（`animateFloatAsState` 的初值就是目标值），
        // 回看 / 重进（本次打开里已经画出过图）也直接上屏（0ms）——判据见 [readerPageImageFadeMillis]。
        val imageAlpha by animateFloatAsState(
            targetValue = if (image == null) 0f else 1f,
            animationSpec = tween(readerPageImageFadeMillis(firstShow)),
            label = "readerPageImageFade",
        )
        if (image == null) {
            // 未解码完成时不上报 bounds：占位高度不是真实页高，上报会让双击锚点算错
            // 内容锚在**页顶**（距页顶 [PAGE_PLACEHOLDER_TOP_INSET]）：占位盒是整页高，长条漫一页几屏高，
            // 居中会把进度圈与失败文案推出视口（失败页的重试点也就点不到了）。单页模式一屏一页、
            // 占位盒固定高，内容仍居中。
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(placeholderHeight)
                    .padding(top = if (fitScreen) 0.dp else PAGE_PLACEHOLDER_TOP_INSET),
                contentAlignment = if (fitScreen) Alignment.Center else Alignment.TopCenter,
            ) {
                if (failed) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "第 ${index + 1} 页加载失败",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            "点此重试",
                            color = ACCENT_ORANGE,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .clickable { retryTick++ }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                } else if (!waitingFirstPaint) {
                    // 首批窗口里的**入口页**不画进度圈（「不出现加载指示」）：那一格是黑底空占位
                    //（底色由上面的 `pageBackdrop` 给）。**只抑制入口页**——
                    // 入口页可能在解码完成前被取消、永不报到，全局布尔会让整场会话的未解码页都失去指示。
                    // 其余页照旧画圈。
                    CircularProgressIndicator(color = Color.White)
                }
            }
        } else {
            val aspect = if (image.height > 0) image.width.toFloat() / image.height else 1f
            // 缩放层节点 = 图片实际显示区域：单页在视口内按比例最大化、条漫满宽。
            // 节点尺寸等于显示区域后，双击锚点与平移边界公式才成立（Fit 的 letterbox 不能算进页尺寸）
            val displayW = if (fitScreen) minOf(maxWidth, maxHeight * aspect) else maxWidth
            val displayH = if (aspect > 0f) displayW / aspect else maxHeight
            Box(
                modifier = Modifier
                    .size(displayW, displayH)
                    // 放大后的画面必须裁在自己这页的显示矩形里（与平移钳制的参考矩形同一块）：
                    // 条漫一屏多页，不然会盖住相邻页——盖住之后双击还会二次出错（命中判定读的是页矩形，
                    // 点到溢出区会算到邻页头上）；单页一屏一页，裁到页框则放大内容不侵入 Fit 留下的黑边。
                    .clipToBounds()
                    .onGloballyPositioned { onBounds(it.boundsInWindow()) }
                    .graphicsLayer(
                        alpha = imageAlpha,
                        // 以页内比例锚点为不动点缩放（双击位置 / 双指缩放的视口中心）
                        scaleX = zoom.scale,
                        scaleY = zoom.scale,
                        translationX = zoom.offsetX,
                        translationY = zoom.offsetY,
                        transformOrigin = TransformOrigin(zoom.originX, zoom.originY),
                    ),
            ) {
                Image(
                    bitmap = image,
                    contentDescription = "第 ${index + 1} 页",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.FillBounds,
                )
            }
        }
    }
}
