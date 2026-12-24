package com.cc3301.comicviewer.ui.session

import com.cc3301.comicviewer.core.data.ConnectionEntity
import com.cc3301.comicviewer.core.sort.SortDirection
import com.cc3301.comicviewer.core.source.BookOpenResult
import com.cc3301.comicviewer.core.source.BrowseEntry
import com.cc3301.comicviewer.core.source.Neighbors
import com.cc3301.comicviewer.core.source.ReadingProgress
import com.cc3301.comicviewer.core.source.SortMode
import com.cc3301.comicviewer.core.source.Source
import com.cc3301.comicviewer.core.source.SourceType
import com.cc3301.comicviewer.ui.BrowsePageLoader
import com.cc3301.comicviewer.ui.BrowseScrollLayer
import com.cc3301.comicviewer.ui.BrowseScrollPosition
import com.cc3301.comicviewer.ui.BrowseScrollPositionRecord
import com.cc3301.comicviewer.ui.BrowseScrollResetKey
import com.cc3301.comicviewer.ui.BrowseScrollStorage
import com.cc3301.comicviewer.ui.ForwardEntryScrollResets
import com.cc3301.comicviewer.ui.Routes
import com.cc3301.comicviewer.ui.navHostWith
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 浏览会话模块的接口契约：来源解析、路径菜单取数、下拉更新、首屏链收尾与滚动位置编排。
 * 全部经模块自己的入口驱动，外部依赖只用假连接表、假来源与内存位置存储。
 */
class BrowseSessionTest {
    private val conn = ConnectionEntity(id = 7L, sourceType = "SMB", displayName = "库", configJson = "{}")
    private val resetKey = BrowseScrollResetKey(SortMode.NAME, SortDirection.FORWARD, 0, null)

    private fun entry(id: String, isBook: Boolean = true) =
        BrowseEntry(id = id, name = id, isBook = isBook, coverUri = null)

    private fun position(storage: BrowseScrollStorage = MemoryStorage()) = BrowseScrollPosition(
        store = storage,
        browseChain = { listOf(BrowseScrollLayer(7L, "root")) },
        forwardEntryResets = ForwardEntryScrollResets(),
    )

    private fun session(source: Source, scope: CoroutineScope) =
        SessionState(scope = scope, sourceFactory = { source }, recordBrowsingPath = {})

    private fun module(
        session: SessionState,
        connections: MutableStateFlow<List<ConnectionEntity>> = MutableStateFlow(listOf(conn)),
        position: BrowseScrollPosition = position(),
        onVanished: () -> Unit = {},
        onChanged: () -> Unit = {},
    ) = BrowseSession(
        session = session,
        connId = 7L,
        containerId = "root",
        position = position,
        observeConnections = { connections },
        onConnectionVanished = onVanished,
        ioDispatcher = Dispatchers.Unconfined,
        onChanged = onChanged,
    )

    @Test
    fun `连接表到达后解析来源并取到路径菜单`() {
        val source = FakeSource(entries = listOf(entry("root/book")), roots = listOf(entry("root/dir", isBook = false)), start = "series-9")
        val scope = CoroutineScope(Dispatchers.Unconfined)
        var changes = 0
        val browse = module(session(source, scope), onChanged = { changes++ })

        browse.start(scope)

        assertEquals(conn, browse.connection)
        assertEquals(source, browse.source)
        assertNull(browse.sourceError)
        assertEquals(listOf(entry("root/dir", isBook = false)), browse.rootEntries)
        assertEquals("series-9", browse.startLayerId)
        assertTrue("状态变化通知界面重组", changes > 0)
    }

    @Test
    fun `连接被删除时通知退栈`() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val connections = MutableStateFlow(listOf(conn))
        var vanished = 0
        val browse = module(session(FakeSource(), scope), connections = connections, onVanished = { vanished++ })
        browse.start(scope)

        connections.value = emptyList()

        assertEquals(1, vanished)
    }

    @Test
    fun `下拉更新先失效来源缓存 再换代并重取菜单`() {
        val source = FakeSource(entries = listOf(entry("root/book")), roots = listOf(entry("root/dir", isBook = false)))
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val browse = module(session(source, scope))
        browse.start(scope)
        val callsBefore = source.rootListingCalls

        browse.refresh()

        assertEquals(listOf<String?>("root"), source.invalidated)
        assertEquals(1, browse.reloadTick)
        assertTrue("下拉指示器亮起", browse.refreshing)
        assertEquals("换代后菜单重取一次", callsBefore + 1, source.rootListingCalls)
        assertEquals(source, browse.source)
    }

    @Test
    fun `首屏链结束后复位下拉指示器`() {
        val source = FakeSource(entries = listOf(entry("root/book")), roots = listOf(entry("root/dir", isBook = false)))
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val state = session(source, scope)
        val browse = module(state)
        browse.start(scope)
        browse.refresh()
        assertTrue(browse.refreshing)
        val pager = BrowsePageLoader(
            source = browse.source,
            containerId = "root",
            sort = SortMode.NAME,
            entryNames = state.entryNames,
        )

        runBlocking {
            browse.loadFirstScreen(
                pager = pager,
                resetKey = resetKey,
                currentIndex = { 0 },
                isGridNow = { false },
                density = 1f,
                place = { _, _, _ -> },
            )
        }

        assertFalse("首屏链跑完即复位下拉指示器", browse.refreshing)
        assertEquals(1, pager.entries.size)
    }

    @Test
    fun `离屏写点记一次后重新进屏回到记录位置`() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val browse = module(session(FakeSource(), scope), connections = MutableStateFlow(emptyList()))

        assertEquals(0, browse.beginLayer(resetKey, 100).index)
        browse.onLayerLeft(resetKey, indexOnLeave = 5, isGrid = false)

        assertEquals(5, browse.beginLayer(resetKey, 100).index)
    }

    @Test
    fun `切后台写点同样记一次`() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val browse = module(session(FakeSource(), scope), connections = MutableStateFlow(emptyList()))

        browse.beginLayer(resetKey, 100)
        browse.onStop(resetKey, index = 7, isGrid = true)

        assertEquals(7, browse.beginLayer(resetKey, 100).index)
    }
}

/**
 * 开书请求登记走会话模块的入口：判据仍由 [OpenBookRequests] 给，模块只负责记住「这一屏最后一次点击」
 * 与「离开组合即失效」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BrowseSessionOpenRequestTest {
    @Test
    fun `点书登记为当前请求 离开组合后不再算数`() {
        val nav = navHostWith(listOf(Routes.HOME))
        val requests = OpenBookRequests()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val session = SessionState(scope = scope, sourceFactory = { FakeSource() }, recordBrowsingPath = {})
        val position = BrowseScrollPosition(
            store = MemoryStorage(),
            browseChain = { listOf(BrowseScrollLayer(7L, "root")) },
            forwardEntryResets = ForwardEntryScrollResets(),
        )
        val browse = BrowseSession(
            session = session,
            connId = 7L,
            containerId = "root",
            position = position,
            observeConnections = { emptyFlow() },
            onConnectionVanished = {},
            ioDispatcher = Dispatchers.Unconfined,
        )

        browse.beginBookOpen(BrowseEntry(id = "book-a", name = "a", isBook = true, coverUri = null), nav, requests)
        assertTrue(browse.pendingOpen!!.guard.isCurrent())
        browse.clearPendingOpen()
        assertNull(browse.pendingOpen)

        browse.beginBookOpen(BrowseEntry(id = "book-b", name = "b", isBook = true, coverUri = null), nav, requests)
        assertTrue(browse.pendingOpen!!.guard.isCurrent())
        browse.close()
        assertFalse("离开这一屏后请求不再算数", browse.pendingOpen!!.guard.isCurrent())
    }
}

private class MemoryStorage : BrowseScrollStorage {
    private var record: BrowseScrollPositionRecord? = null
    override fun read(): BrowseScrollPositionRecord? = record
    override fun write(layer: BrowseScrollLayer, index: Int) {
        record = BrowseScrollPositionRecord(layer, index)
    }
    override fun clear() { record = null }
}

private class FakeSource(
    private val entries: List<BrowseEntry> = emptyList(),
    private val roots: List<BrowseEntry> = emptyList(),
    private val start: String? = null,
) : Source {
    override val type: SourceType = SourceType.SMB
    var rootListingCalls: Int = 0
    val invalidated = mutableListOf<String?>()

    override suspend fun listEntries(containerId: String?, sort: SortMode): List<BrowseEntry> = entries

    override suspend fun rootListing(sort: SortMode): List<BrowseEntry> {
        rootListingCalls++
        return roots
    }

    override fun cachedRootListing(): List<BrowseEntry>? = null
    override fun startLayer(): String? = start
    override fun invalidateForRefresh(containerId: String?) { invalidated += containerId }

    override suspend fun openBook(bookId: String): BookOpenResult = BookOpenResult.NotABook
    override suspend fun readProgress(bookId: String): ReadingProgress? = null
    override suspend fun writeProgress(bookId: String, pageIndex: Int, totalPages: Int) {}
    override suspend fun neighbors(bookId: String): Neighbors = Neighbors(prev = null, next = null)
}