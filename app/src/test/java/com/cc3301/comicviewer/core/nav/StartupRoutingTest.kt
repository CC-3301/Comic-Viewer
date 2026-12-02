package com.cc3301.comicviewer.core.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 启动落地判定（spec 故事 46/47/48）：五选项 + 默认项退化分支逐条锁定，
 * 并锁定「连接已不存在」兜底（旧指针指向被删连接时回落首页）。
 * 纯函数，不依赖 Android。
 */
class StartupRoutingTest {

    private val book = LastRead(connId = 1, bookId = "book-a")
    private val browsing = LastBrowsing(connId = 1, containerId = "dir-b")

    @Test
    fun `默认项 退出时正在看书 直接打开该书`() {
        val target = resolveStartupTarget(
            StartupPage.LAST_READ,
            StartupState(lastRead = book, lastBrowsing = browsing, wasReading = true),
        )
        assertEquals(StartupTarget.OpenReader(book), target)
    }

    @Test
    fun `默认项 无读书记录但有浏览记录 退化为上次停留的位置`() {
        val target = resolveStartupTarget(
            StartupPage.LAST_READ,
            StartupState(lastRead = null, lastBrowsing = browsing, wasReading = true),
        )
        assertEquals(StartupTarget.OpenBrowser(browsing), target)
    }

    @Test
    fun `无任何上次记录 一律落到首页`() {
        val empty = StartupState()
        assertEquals(StartupTarget.OpenHome, resolveStartupTarget(StartupPage.LAST_READ, empty))
        assertEquals(StartupTarget.OpenHome, resolveStartupTarget(StartupPage.LAST_BROWSING, empty))
        assertEquals(StartupTarget.OpenHome, resolveStartupTarget(StartupPage.READER, empty))
    }

    @Test
    fun `阅读器选项 不看在看书标志 直接打开最近一本`() {
        val state = StartupState(lastRead = book, lastBrowsing = browsing, wasReading = false)
        assertEquals(StartupTarget.OpenReader(book), resolveStartupTarget(StartupPage.READER, state))
    }

    @Test
    fun `书柜与首页是固定目的地`() {
        val state = StartupState(lastRead = book, lastBrowsing = browsing, wasReading = true)
        assertEquals(StartupTarget.OpenBookshelf, resolveStartupTarget(StartupPage.BOOKSHELF, state))
        assertEquals(StartupTarget.OpenHome, resolveStartupTarget(StartupPage.HOME, state))
    }

    @Test
    fun `持久化键解析 未知或缺失回退默认项`() {
        assertEquals(StartupPage.LAST_READ, StartupPage.fromKey(null))
        assertEquals(StartupPage.LAST_READ, StartupPage.fromKey("bogus"))
        assertEquals(StartupPage.LAST_BROWSING, StartupPage.fromKey("last_browsing"))
    }

    // ---------- 顶层落点 ----------

    @Test
    fun `顶层落点是首页或书柜时 落到该顶层路由 默认项同样优先`() {
        // 现象：在首页退出、重开却落到很久以前那个目录列表——全仓没有记录「用户已离开浏览层、停在顶层」
        val atHome = StartupState(
            lastRead = book,
            lastBrowsing = browsing,
            wasReading = false,
            lastTopLevel = LastTopLevel.HOME,
        )
        assertEquals(StartupTarget.OpenHome, resolveStartupTarget(StartupPage.LAST_BROWSING, atHome))
        assertEquals(
            StartupTarget.OpenBookshelf,
            resolveStartupTarget(StartupPage.LAST_BROWSING, atHome.copy(lastTopLevel = LastTopLevel.BOOKSHELF)),
        )
        // 默认项（退出时不在阅读器）走同一条退化链，顶层落点同样优先
        assertEquals(
            StartupTarget.OpenBookshelf,
            resolveStartupTarget(StartupPage.LAST_READ, atHome.copy(lastTopLevel = LastTopLevel.BOOKSHELF)),
        )
    }

    @Test
    fun `上次停留的位置 顶层落点是设置页时 落到设置页`() {
        // 设置页只在顶层落点记录里可达：它不是启动页面选项（见 StartupPage 五选项），
        // 但记录必须始终可解析——否则「路由变到设置时改写它」就没有意义
        val state = StartupState(lastBrowsing = browsing, lastTopLevel = LastTopLevel.SETTINGS)
        assertEquals(StartupTarget.OpenSettings, resolveStartupTarget(StartupPage.LAST_BROWSING, state))
    }

    @Test
    fun `默认项 退出时在阅读器 顶层落点不参与判定`() {
        // 故事 47 那条链一字不动：正在看书就打开那本书，哪怕更早曾停在某个顶层路由
        val state = StartupState(
            lastRead = book,
            lastBrowsing = browsing,
            wasReading = true,
            lastTopLevel = LastTopLevel.HOME,
        )
        assertEquals(StartupTarget.OpenReader(book), resolveStartupTarget(StartupPage.LAST_READ, state))
    }

    @Test
    fun `没有顶层落点记录时 仍退化为上次停留的位置`() {
        // 升级安装/旧数据：只有「上次停留的位置」一条记录时行为不变
        val state = StartupState(lastRead = book, lastBrowsing = browsing, wasReading = false)
        assertEquals(StartupTarget.OpenBrowser(browsing), resolveStartupTarget(StartupPage.LAST_READ, state))
        assertEquals(StartupTarget.OpenBrowser(browsing), resolveStartupTarget(StartupPage.LAST_BROWSING, state))
    }

    @Test
    fun `顶层落点键解析 未知或缺失为 null`() {
        assertNull(LastTopLevel.fromKey(null))
        assertNull(LastTopLevel.fromKey("bogus"))
        assertEquals(LastTopLevel.HOME, LastTopLevel.fromKey("home"))
    }

    // ---------- 连接已不存在的兜底 ----------

    @Test
    fun `启动目标指向的连接已不存在时 浏览回落首页`() {
        // OPDS-only 用户在 v2→v3 迁移后被清库，或用户手工删了连接：
        // 浏览页没有可加载的内容，只会停在「加载中」
        assertEquals(StartupTarget.OpenHome, fallbackWhenConnectionMissing(StartupTarget.OpenBrowser(browsing)))
    }

    @Test
    fun `不依赖连接的启动目标不受连接缺失影响`() {
        assertEquals(StartupTarget.OpenHome, fallbackWhenConnectionMissing(StartupTarget.OpenHome))
        assertEquals(StartupTarget.OpenBookshelf, fallbackWhenConnectionMissing(StartupTarget.OpenBookshelf))
        // 顶层落点记录解析出的设置页同样不依赖连接，不许被这条兜底退化掉
        assertEquals(StartupTarget.OpenSettings, fallbackWhenConnectionMissing(StartupTarget.OpenSettings))
    }
}
