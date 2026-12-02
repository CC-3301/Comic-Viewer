package com.cc3301.comicviewer.ui.nav

import com.cc3301.comicviewer.core.nav.BrowseLocation
import com.cc3301.comicviewer.core.source.BrowseEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 浏览层路径菜单的判定（spec 故事 55 / `docs/spec/shell.md`「顶栏标题路径菜单」）。
 *
 * 判据是**菜单项本身**（文案 + 目标层 + 链底 + 两个标记），不看渲染：菜单 = `/`（根层那一屏）
 * ＋根层**全部**一级目录（含当前所在那一条、不按条数截断），停在起点层与链不可信两种情形不给入口。
 *
 * 判别力：去掉 `chain.size < 2` 那条「停在起点层」变红；去掉 `filter { !it.isBook }`「只列目录」变红；
 * 给 `.take(...)` 加回条数上限「全部列出」变红；把目录项的 `anchor` 写成 null「链底是起点层」变红；
 * 把条目名从目标层上拿掉「目标层的名字随菜单项带走」变红；把 `isCurrentLayer` 写死 false 对应用例变红；
 * 把「起点层的那一项」不按 id 认出来「起点层那一项」变红。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BrowseJumpTargetsTest {

    private val root = BrowseLocation(7L, null)

    private fun layer(containerId: String?, name: String? = null): BrowseLocation =
        BrowseLocation(7L, containerId, name)

    private fun entry(id: String, name: String = id, isBook: Boolean = false): BrowseEntry =
        BrowseEntry(id = id, name = name, isBook = isBook, coverUri = null)

    private fun dir(id: String, name: String = id): BrowseEntry = entry(id, name)

    private fun book(id: String, name: String = id): BrowseEntry = entry(id, name, isBook = true)

    @Test
    fun `空链不给入口`() {
        assertTrue(browseJumpTargets(emptyList(), listOf(dir("dir-a")), startLayerId = null, connectionName = null).isEmpty())
    }

    @Test
    fun `链首不是连接起点层时不弹菜单`() {
        // 链不可信（链底不是起点层）：宁可不给入口，也不跳到一层不是起点层的地方
        assertTrue(
            browseJumpTargets(
                listOf(layer("dir-a"), layer("dir-a/b")),
                listOf(dir("dir-a")),
                startLayerId = "start-x",
                connectionName = null,
            ).isEmpty(),
        )
    }

    @Test
    fun `停在起点层不弹菜单`() {
        // 菜单里列的都是身后那张列表已经列着的一级目录 ⇒ 直接不给入口
        assertTrue(
            browseJumpTargets(listOf(layer(null)), listOf(dir("dir-a")), startLayerId = null, connectionName = null).isEmpty(),
        )
        // 起点层不是根层时同理
        assertTrue(
            browseJumpTargets(
                listOf(layer("cat/series")),
                listOf(dir("cat/series")),
                startLayerId = "cat/series",
                connectionName = "连接名",
            ).isEmpty(),
        )
    }

    @Test
    fun `深层时列出起点层与全部一级目录`() {
        val chain = listOf(layer(null), layer("dir-a", "A"), layer("dir-a/b", "B"), layer("dir-a/b/c", "C"))
        val top = listOf(dir("dir-a", "A"), dir("dir-x", "X"), dir("dir-y", "Y"))
        val targets = browseJumpTargets(chain, top, startLayerId = null, connectionName = "连接名")
        // 全部一级目录（含当前所在的 A 与兄弟 X、Y），不是只有当前路径上那一条
        assertEquals(listOf("/", "A", "X", "Y"), targets.map { it.label })
        // 「/」就是起点层自己（已在链底），不需要钉链底、名字也不随路由带走
        assertEquals(root, targets[0].location)
        assertNull(targets[0].location.containerName)
        assertNull(targets[0].anchor)
        // 一级目录：目标是它自己那一层，链底是起点层
        assertEquals(listOf(root, root, root), targets.drop(1).map { it.anchor })
        assertEquals(listOf("dir-a", "dir-x", "dir-y"), targets.drop(1).map { it.location.containerId })
    }

    @Test
    fun `只列目录 不列书`() {
        val targets = browseJumpTargets(
            listOf(layer(null), layer("dir-a")),
            listOf(book("book-1", "第1话"), dir("dir-x", "X")),
            startLayerId = null,
            connectionName = null,
        )
        assertEquals(listOf("/", "X"), targets.map { it.label })
    }

    @Test
    fun `一级目录全部列出 不按条数截断`() {
        val targets = browseJumpTargets(
            listOf(layer(null), layer("dir-a")),
            (1..12).map { dir("dir-$it", "D$it") },
            startLayerId = null,
            connectionName = null,
        )
        assertEquals(13, targets.size) // 「/」+ 12 条
        assertEquals("D12", targets.last().label)
    }

    @Test
    fun `目标层的名字随菜单项带走`() {
        // 名字写进目标层：跳过去之后那一层的标题不必再退到 id 末段
        val targets = browseJumpTargets(
            listOf(layer(null), layer("dir-a")),
            listOf(dir("dir-x", "封面目录")),
            startLayerId = null,
            connectionName = null,
        )
        assertEquals("封面目录", targets[1].location.containerName)
    }

    @Test
    fun `目标就是当前层时标出来 界面据此刷新而不导航`() {
        val chain = listOf(layer(null), layer("dir-a", "A"), layer("dir-a/b", "B"))
        val targets = browseJumpTargets(
            chain,
            listOf(dir("dir-a", "A"), dir("dir-a/b", "B"), dir("dir-x", "X")),
            startLayerId = null,
            connectionName = null,
        )
        // 「/」不会是当前层（停在起点层压根不弹菜单）
        assertEquals(listOf(false, false, true, false), targets.map { it.isCurrentLayer })
    }

    @Test
    fun `起点层那一项的目标就是起点层 不压出内容相同的一层`() {
        // 起始路径正好落在某一类（Komga 把路径设成 `/series` 这类）：那一项与起点层是同一屏内容
        // ⇒ 目标就是链底那一层（不再另压一层），名字沿用连接名（那一屏的标题口径）
        val chain = listOf(layer("cat/series"), layer("cat/series/s1"))
        val targets = browseJumpTargets(
            chain,
            listOf(dir("cat/series", "系列"), dir("cat/books", "书籍")),
            startLayerId = "cat/series",
            connectionName = "连接名",
        )
        assertEquals(listOf("/", "系列", "书籍"), targets.map { it.label })
        assertEquals("起点层那一项指回起点层", "cat/series", targets[1].location.containerId)
        assertEquals("起点层那一屏的标题沿用连接名", "连接名", targets[1].location.containerName)
        assertNull("目标就是链底，不必再钉链底", targets[1].anchor)
        // 起点层不在链上（这里链首是起点层，「/」= 根层不在链上）⇒ 「/」钉在链底（起点层）
        assertEquals("cat/series", targets[0].anchor?.containerId)
        assertEquals("连接名", targets[0].anchor?.containerName)
        assertEquals("cat/books", targets[2].location.containerId)
        assertEquals("cat/series", targets[2].anchor?.containerId)
    }

    @Test
    fun `起点层是根层时 斜杠不钉链底`() {
        val chain = listOf(layer(null), layer("dir-a", "A"))
        val targets = browseJumpTargets(chain, listOf(dir("dir-a", "A")), startLayerId = null, connectionName = "连接名")
        assertEquals(root, targets[0].location)
        assertNull(targets[0].anchor)
        assertEquals(root, targets[1].anchor)
    }
}
