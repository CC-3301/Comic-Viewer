package com.cc3301.comicviewer.ui.session

import androidx.navigation.NavController
import com.cc3301.comicviewer.core.concurrent.catchingNonCancellation
import com.cc3301.comicviewer.core.data.ConnectionEntity
import com.cc3301.comicviewer.core.source.BrowseEntry
import com.cc3301.comicviewer.core.source.PerfTiming
import com.cc3301.comicviewer.core.source.SortMode
import com.cc3301.comicviewer.core.source.Source
import com.cc3301.comicviewer.ui.BrowseOpenRequest
import com.cc3301.comicviewer.ui.BrowsePageLoader
import com.cc3301.comicviewer.ui.BrowseScrollLanding
import com.cc3301.comicviewer.ui.BrowseScrollLayer
import com.cc3301.comicviewer.ui.BrowseScrollPosition
import com.cc3301.comicviewer.ui.BrowseScrollResetKey
import com.cc3301.comicviewer.ui.applyPullToRefresh
import com.cc3301.comicviewer.ui.browseOpenRequest
import com.cc3301.comicviewer.ui.browseRestoreLeaveLine
import com.cc3301.comicviewer.ui.browseRestoreStopLine
import com.cc3301.comicviewer.ui.connectionVanished
import com.cc3301.comicviewer.ui.sourceFailureMessage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 浏览页的行为模块：来源解析、路径菜单取数、下拉刷新、开书请求登记与滚动位置编排都在这里。
 * 界面只负责把连接表 / 滚动读数喂进来、把点击与刷新事件转进来，再读这里的状态去渲染。
 *
 * 不依赖 Compose：状态是普通字段，每次变化经 [onChanged] 通知界面重新读一份。
 * 组合期只读状态与调用 [beginLayer]（它只登记位置模块，不改本模块状态，因此不会触发通知）。
 *
 * 协程由 [start] 交进来的作用域承载；[close] 后本页不再算数（开书守卫随之失效、在飞工作取消）。
 */
internal class BrowseSession(
    private val session: SessionState,
    val connId: Long,
    val containerId: String?,
    private val position: BrowseScrollPosition,
    private val observeConnections: () -> Flow<List<ConnectionEntity>>,
    private val onConnectionVanished: () -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onChanged: () -> Unit = {},
) {
    private val layer = BrowseScrollLayer(connId, containerId)
    private var scope: CoroutineScope? = null
    private var connectionsJob: Job? = null
    private var resolveJob: Job? = null
    private var rootJob: Job? = null
    private var pending: BrowseOpenRequest? = null
    private var alive = true

    /** 本页连接；连接还没查到或已被删除时为 null。 */
    var connection: ConnectionEntity? = null
        private set

    /** 本页会话来源；解析完成前为 null（界面可先用 [sessionSource] 渲染标题与菜单）。 */
    var source: Source? = null
        private set

    /** 来源解析失败的提示；null = 未失败（或还在解析）。 */
    var sourceError: String? = null
        private set

    /** 重新取数 / 重试的代次：下拉刷新与重试都只动它，界面用它重建取数器与封面重取键。 */
    var reloadTick: Int = 0
        private set

    /** 下拉指示器：本次枚举结束（成功或失败）即复位。 */
    var refreshing: Boolean = false
        private set

    /** 路径菜单要列的一级目录；还没取到（或已换代重取）时为 null。 */
    var rootEntries: List<BrowseEntry>? = null
        private set

    /** 起点层的容器 id（只给身份，零取数）：路径菜单据此认出起点层。 */
    var startLayerId: String? = null
        private set

    /** 本页一次点击的登记（effect 的键就是它）；null = 当前没有待开的书。 */
    val pendingOpen: BrowseOpenRequest? get() = pending

    /** 会话槽位里**已解析**的浏览来源：同步可用，不必跟异步解析一起等。 */
    val sessionSource: Source? get() = session.browsingSourceIfResolved(connId)

    /** 开始收集连接表并解析来源。重复调用只认第一次。 */
    fun start(scope: CoroutineScope) {
        if (this.scope != null) return
        this.scope = scope
        // 会话槽位可能已有来源：菜单先用它渲染（与旧接线「menuSource 一有值就取」同口径）
        refreshRootEntries()
        connectionsJob = scope.launch { observeConnections().collect { onConnections(it) } }
    }

    private fun onConnections(connections: List<ConnectionEntity>) {
        val vanished = connectionVanished(connections.map { it.id }, connId)
        val found = connections.firstOrNull { it.id == connId }
        val changed = found?.id != connection?.id || found?.configJson != connection?.configJson
        connection = found
        if (vanished) onConnectionVanished()
        if (found != null && changed) resolveSource(found)
        notifyChanged()
    }

    private fun resolveSource(conn: ConnectionEntity) {
        resolveJob?.cancel()
        val scope = scope ?: return
        resolveJob = scope.launch {
            val previous = source
            catchingNonCancellation {
                withContext(ioDispatcher) { session.browsingSourceFor(conn) }
            }.onSuccess { resolved ->
                sourceError = null
                source = resolved
                // 菜单来源跟着换：来源实例变了才重取（与旧接线「menuSource 变才重跑」同口径）
                if (resolved !== previous) refreshRootEntries()
            }.onFailure { sourceError = sourceFailureMessage(it) }
            notifyChanged()
        }
    }

    private fun refreshRootEntries() {
        val src = source ?: sessionSource
        startLayerId = src?.startLayer()
        rootJob?.cancel()
        val scope = scope ?: return
        if (src == null) {
            rootEntries = null
            notifyChanged()
            return
        }
        rootJob = scope.launch {
            rootEntries = src.cachedRootListing()
                // 取数走 IO：文件源这一步最终是列目录（阻塞的 children()）
                ?: catchingNonCancellation {
                    withContext(ioDispatcher) { src.rootListing(SortMode.NAME) }
                }.getOrNull()
            notifyChanged()
        }
    }

    /** 重试：换一代重新解析来源并重取路径菜单。 */
    fun retry() {
        advanceReload()
        notifyChanged()
    }

    /** 下拉更新：先失效来源的旧缓存、再换代（顺序由 [applyPullToRefresh] 钉住）。 */
    fun refresh() {
        applyPullToRefresh(source ?: sessionSource, containerId) { reloadTick++ }
        refreshing = true
        advanceReload()
        notifyChanged()
    }

    private fun advanceReload() {
        // 旧接线里菜单项随换代回到 null（标题暂不可点），直到新一级目录到手
        rootEntries = null
        refreshRootEntries()
        val conn = connection
        if (conn != null) resolveSource(conn)
    }

    /** 登记一次点书请求：判据与书 id 绑定，导航由界面在 [pendingOpen] 变化后执行。 */
    fun beginBookOpen(entry: BrowseEntry, nav: NavController, openRequests: OpenBookRequests) {
        pending = browseOpenRequest(openRequests, nav, { alive }, entry.id)
        notifyChanged()
    }

    /** 导航已发生：清掉这一条待开请求。 */
    fun clearPendingOpen() {
        if (pending != null) {
            pending = null
            notifyChanged()
        }
    }

    /** 本页离开组合：开书守卫随之失效，在飞工作取消。 */
    fun close() {
        alive = false
        connectionsJob?.cancel()
        resolveJob?.cancel()
        rootJob?.cancel()
    }

    /** 入口 ①（组合期）：本次进屏该落到的项索引与落位偏移。 */
    fun beginLayer(resetKey: BrowseScrollResetKey, firstFrameItemCount: Int): BrowseScrollLanding =
        position.enter(layer, resetKey, firstFrameItemCount)

    /**
     * 入口 ①′（首屏取数链）：问进屏基准与恢复下限 → 走取数模块的首屏链 → 按交回的判据放回位置、
     * 结束下拉状态。来源还没解析出来时取数模块交回 null，这里直接返回（与旧接线一致：不清提示、不复位下拉指示器）。
     *
     * [currentIndex] 与 [isGridNow] 都由界面现读：取代数时两组滚动状态可能已换实例或换档位。
     */
    suspend fun loadFirstScreen(
        pager: BrowsePageLoader,
        resetKey: BrowseScrollResetKey,
        currentIndex: () -> Int,
        isGridNow: () -> Boolean,
        density: Float,
        place: (targetIndex: Int, offsetPx: Int, isGrid: Boolean) -> Unit,
    ) {
        val landingNow = position.enterFirstScreen(
            layer = layer,
            resetKey = resetKey,
            firstFrameItemCount = pager.entries.size,
            readNow = currentIndex(),
            reloadTick = reloadTick,
        )
        val result = pager.loadFirstScreen(
            generation = reloadTick,
            restoredIndex = landingNow.restoredIndexHolder,
            restoredIndexNow = landingNow.restoredIndexNow,
            currentItemIndex = currentIndex(),
        ) ?: return
        result.scrollTarget?.let { target ->
            val isGrid = isGridNow()
            place(target, landingNow.placementOffsetPx(target, isGrid, density), isGrid)
        }
        if (result.markPlaced) position.placed(layer, resetKey)
        refreshing = false
        notifyChanged()
    }

    /** 入口 ②（离屏）：记一次并结束该层进屏会话；索引按离场那一刻的档位算。 */
    fun onLayerLeft(resetKey: BrowseScrollResetKey, indexOnLeave: Int, isGrid: Boolean) {
        position.leave(layer, resetKey, indexOnLeave)
        position.endEntrySession(layer)
        PerfTiming.log { browseRestoreLeaveLine(containerId, indexOnLeave, isGrid) }
    }

    /** 入口 ②′（切后台 / 被阅读页盖住）：只记一次、不结束进屏会话。 */
    fun onStop(resetKey: BrowseScrollResetKey, index: Int, isGrid: Boolean) {
        position.leave(layer, resetKey, index)
        PerfTiming.log { browseRestoreStopLine(containerId, index, isGrid) }
    }

    private fun notifyChanged() {
        onChanged()
    }
}