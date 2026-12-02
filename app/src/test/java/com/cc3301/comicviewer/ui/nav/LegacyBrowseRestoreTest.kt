package com.cc3301.comicviewer.ui.nav

import androidx.navigation.NavHostController
import androidx.test.core.app.ApplicationProvider
import com.cc3301.comicviewer.core.nav.BrowseLocation
import com.cc3301.comicviewer.core.nav.LastBrowsing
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
 * 判别力：把 [BrowseLocation.withRestoredStartLayer] 改成原样返回，前两条用例即红。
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
        nav = navHostWith(listOf(Routes.HOME, Routes.STARTUP, Routes.BROWSER))
        nav.navigate(Routes.STARTUP)
    }

    @After
    fun tearDown() {
        history.clear()
        StartupStore.clearBrowsing()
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
}
