package com.cc3301.comicviewer.ui.nav

import androidx.navigation.NavHostController
import androidx.test.core.app.ApplicationProvider
import com.cc3301.comicviewer.core.nav.BrowseLocation
import com.cc3301.comicviewer.core.nav.LastBrowsing
import com.cc3301.comicviewer.core.nav.LastTopLevel
import com.cc3301.comicviewer.ui.Routes
import com.cc3301.comicviewer.ui.ServiceLocator
import com.cc3301.comicviewer.ui.StartupStore
import com.cc3301.comicviewer.ui.navHostWith
import com.cc3301.comicviewer.ui.testSessionState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 旧落盘路径的升级兼容（ADR 0002 决策 7）：升级前的 `containerId = null` 表示「连接起点层那一屏」，
 * 现在 null 恒指根层。恢复旧记录时把**首层**换成连接的起点层，落点因此与升级前一致、标题仍是连接名。
 *
 * 判别力：把 [BrowseLocation.withRestoredStartLayer] 改成原样返回，落到浏览层与落到顶层入口的两条恢复用例即红。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LegacyBrowseRestoreTest {

    private lateinit var nav: NavHostController

    /** 本类自己那份会话状态（生产那份由组合根持有） */
    private val session = testSessionState()

    private val history get() = session.browseHistory

    /** Komga 连接的起点层（起始路径非默认）：容器 id 与标题都按进连接时那份落位 */
    private val startLayer = BrowseLocation(
        connId = 7,
        containerId = "komga-scheme://<host>/cat/series",
        containerName = "<连接显示名>",
    )

    /** 旧记录里起点层之下的一层 */
    private val childLayer = BrowseLocation(connId = 7, containerId = "komga-scheme://<host>/series/<seriesId>")

    @Before
    fun setUp() {
        ServiceLocator.init(ApplicationProvider.getApplicationContext())
        history.clear()
        nav = navHostWith(listOf(Routes.HOME, Routes.STARTUP, Routes.BROWSER, Routes.SETTINGS))
        nav.navigate(Routes.STARTUP)
    }

    @After
    fun tearDown() {
        history.clear()
        StartupStore.clearBrowsing()
        StartupStore.clearTopLevel()
        StartupStore.recordTopLevelBrowseChain(emptyList())
    }

    /** 回退栈里的浏览层（栈底 → 栈顶） */
    private fun stackLayers(): List<BrowseLocation> =
        nav.currentBackStack.value.mapNotNull { browseLocationOf(it) }

    /**
     * 旧记录：落盘首层 `containerId = null`、落点在下一层 → 恢复后栈底那一层是起点层（容器 id 与标题都是），
     * 整条链照旧逐层压上，返回因此回到起点层而不是根层。
     */
    @Test
    fun `旧记录首层 null 恢复为起点层 标题沿用连接名`() {
        StartupStore.recordBrowsingPath(listOf(BrowseLocation(7, null), childLayer))

        BrowseNavigation(nav, history).landStartupBrowser(childLayer, startLayer)

        val layers = stackLayers()
        assertEquals("首层换成起点层：容器 id 是 startLayer() 的返回值", startLayer.containerId, layers[0].containerId)
        assertEquals("起点层那一屏的标题沿用连接名", startLayer.containerName, layers[0].containerName)
        assertEquals("起点层之下的层照旧恢复", listOf(childLayer), layers.drop(1))
        assertEquals("浏览历史是这条链的镜像（返回逐级回起点层）", childLayer, history.current)
    }

    /** 旧记录停在起点层本身（单层路径）：落点也要换成起点层那一屏，标题仍是连接名 */
    @Test
    fun `旧记录落点是起点层自身时 落点换成起点层`() {
        val restored = BrowseLocation(7, null).withRestoredStartLayer(startLayer)

        assertEquals(startLayer.containerId, restored.containerId)
        assertEquals(startLayer.containerName, restored.containerName)
    }

    /** 起点层就是根层（`Source.startLayer` 为 null）：首层仍是 null，落根层 */
    @Test
    fun `起点层就是根层时 首层保持 null`() {
        StartupStore.recordBrowsingPath(listOf(BrowseLocation(7, null), childLayer))

        BrowseNavigation(nav, history).landStartupBrowser(childLayer, startLayer = null)

        val layers = stackLayers()
        assertEquals("首层仍是根层", null, layers[0].containerId)
        assertEquals(listOf(childLayer), layers.drop(1))
    }

    /** 文件源的旧记录（`startLayer` 恒为 null）：null 首层本来就是根层，一律不动 */
    @Test
    fun `文件源旧记录 首层 null 行为不变`() {
        val path = listOf(BrowseLocation(9, null), BrowseLocation(9, "content://<provider>/tree/<dir>"))

        assertEquals(path, path.withRestoredStartLayer(startLayer = null))
    }

    /** 阅读器落点之下那段链：首层同样按起点层重写（重启直进阅读器后返回落在起点层） */
    @Test
    fun `阅读器之下的旧记录链 首层也换成起点层`() {
        StartupStore.recordBrowsingPath(listOf(BrowseLocation(7, null), childLayer))
        StartupStore.recordBrowsing(LastBrowsing(connId = 7, containerId = childLayer.containerId))

        BrowseNavigation(nav, history).landStartupReaderPath(connId = 7, startLayer = startLayer)

        val layers = stackLayers()
        assertEquals(startLayer.containerId, layers[0].containerId)
        assertEquals(startLayer.containerName, layers[0].containerName)
    }

    /** 转换幂等：重写后的首层容器非 null，再走一次判据不变（不记版本号） */
    @Test
    fun `首层重写幂等`() {
        val once = BrowseLocation(7, null).withRestoredStartLayer(startLayer)

        assertEquals(once, once.withRestoredStartLayer(startLayer))
        assertEquals(startLayer.containerName, once.withRestoredStartLayer(startLayer).containerName)
    }

    /**
     * 旧记录：停在上次那条顶层路由（设置），它下面压着 Komga 的 null 首层 → 恢复后从这条顶层路由返回
     * 逐级走完链，落在起点层那一屏（容器 id 与标题都是），不是根层。
     */
    @Test
    fun `顶层落点之下的旧链 首层换成起点层 返回落在起点层`() {
        // 旧落盘记录（升级前）：顶层落点 + 它之下的 [null 首层, 一层子目录]
        StartupStore.recordTopLevelBrowseChain(listOf(BrowseLocation(7, null), childLayer))
        StartupStore.recordTopLevel(LastTopLevel.SETTINGS)
        val browser = BrowseNavigation(nav, history)

        // 与生产落地同序：先压栈底那个根首页，再把链压在它之上、最后压顶层路由
        browser.pushStartupRootHome()
        browser.landStartupTopLevel(
            route = Routes.SETTINGS,
            chain = browseChainBelowTopLevel(
                Routes.SETTINGS,
                StartupStore.lastTopLevel(),
                StartupStore.topLevelBrowseChain(),
            ),
            startLayer = startLayer,
        )

        assertEquals("仍落在上次那条顶层路由", Routes.SETTINGS, nav.currentDestination?.route)
        assertEquals("链底那一层是起点层（容器 id 与标题都是）", startLayer, stackLayers().first())
        assertEquals("起点层之上的层照旧恢复", listOf(childLayer), stackLayers().drop(1))
        assertEquals("浏览历史是这条链的镜像", listOf(startLayer, childLayer), history.path())

        nav.popBackStack() // 从设置返回：链顶那一层
        assertEquals(childLayer, stackLayers().last())
        nav.popBackStack() // 再返回：链底那一层
        assertEquals("落在起点层那一屏，比升级前不多一次返回", startLayer, stackLayers().last())
    }

    /** 起点层就是根层（`startLayer` 为 null）：链首仍是 null ⇒ 从顶层返回落根层，升级前后行为一致 */
    @Test
    fun `顶层落点之下的旧链 起点层为 null 时返回落根层`() {
        val chain = listOf(BrowseLocation(7, null), childLayer)
        val browser = BrowseNavigation(nav, history)

        browser.pushStartupRootHome()
        browser.landStartupTopLevel(Routes.SETTINGS, chain, startLayer = null)

        assertEquals(Routes.SETTINGS, nav.currentDestination?.route)
        assertEquals("链首仍是根层", null, stackLayers().first().containerId)
        nav.popBackStack()
        assertEquals(childLayer, stackLayers().last())
        nav.popBackStack()
        assertEquals("返回落在根层（行为不变）", null, stackLayers().last().containerId)
    }
}
