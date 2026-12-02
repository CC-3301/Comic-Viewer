package com.cc3301.comicviewer.core.source.komga

import com.cc3301.comicviewer.core.source.BookOpenResult
import com.cc3301.comicviewer.core.source.InMemoryProgressStore
import com.cc3301.comicviewer.core.source.SortMode
import com.cc3301.comicviewer.core.source.SourceType
import com.cc3301.comicviewer.core.source.isCompleted
import com.cc3301.comicviewer.core.source.openedBook
import com.cc3301.comicviewer.ui.BROWSE_PAGE_SIZE
import com.cc3301.comicviewer.ui.BrowsePageLoader
import com.cc3301.comicviewer.ui.RestoredScrollIndex
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

/**
 * Komga 来源行为：系列 → 书 两级浏览、服务器端排序参数、分页循环、
 * 相邻书（名称序）、按页取图与封面、进度读写、失败冒泡。
 */
class KomgaSourceTest {

    private val config = KomgaConnectionConfig(baseUrl = "http://komga:25600", apiKey = "k")
    private val prefix = KomgaIds.prefix(config.baseUrl)

    /** 「系列」入口的容器 id：根层不再是全系列平铺，取系列列表得从这个入口进 */
    private val seriesCategory = KomgaIds.categoryId(prefix, KomgaCategory.SERIES.kind)
    private val booksCategory = KomgaIds.categoryId(prefix, KomgaCategory.BOOKS.kind)
    private val readCategory = KomgaIds.categoryId(prefix, KomgaCategory.READ.kind)
    private val collectionsCategory = KomgaIds.categoryId(prefix, KomgaCategory.COLLECTIONS.kind)

    /** 收藏行的容器 id（收藏行封面回落用） */
    private val collectionC1 = KomgaIds.collectionId(prefix, "c1")

    private val seriesA = KomgaSeries(id = "s1", title = "Series A", booksCount = 3)
    private val seriesB = KomgaSeries(id = "s2", title = "Series B", booksCount = 2)

    private fun book(
        id: String,
        title: String,
        number: String = "",
        pages: Int = 2,
        seriesId: String = "s1",
        releaseDate: String = "2020-01-01",
    ) = KomgaBook(id = id, seriesId = seriesId, title = title, number = number, pageCount = pages, releaseDate = releaseDate)

    private fun api(
        pageSize: Int = 0,
        /** 服务器上取不到第 1 页的书（封面取不到 → 无封面）：从页列表里去掉，与真实现的 404 同一效果 */
        booksWithoutFirstPage: Set<String> = emptySet(),
    ) = FakeKomgaApi(
        series = listOf(seriesA, seriesB),
        books = mapOf(
            // 故意给出与 Windows 名称序不同的服务器顺序（服务器按 titleSort，本地再排一次）
            "s1" to listOf(book("b10", "Vol 10"), book("b2", "Vol 2"), book("b1", "Vol 1")),
            "s2" to listOf(
                book("b9", "Only", seriesId = "s2"),
                // 登记在册但页列表为空的书（空书口径）——区别于「未登记 id」：设备上那是 404（HttpKomgaApi）
                book("b-empty", "Vol Empty", pages = 0, seriesId = "s2"),
            ),
        ),
        pages = mapOf(
            "b1" to listOf(
                KomgaPage(1, "image/jpeg"),
                KomgaPage(2, "image/png"),
            ),
            // 服务器确实给了这本书的页列表，只是它是空的
            "b-empty" to emptyList(),
            // 封面 = 第 1 页原图，因此封面兜底链要走到这几本，得让它们有第 1 页
            "b10" to listOf(KomgaPage(1, "image/jpeg")),
            "b2" to listOf(KomgaPage(1, "image/jpeg")),
            "b9" to listOf(KomgaPage(1, "image/jpeg")),
        ).filterKeys { it !in booksWithoutFirstPage },
        pageSize = pageSize,
        // 收藏与收藏内容（收藏组织系列）
        collections = listOf(KomgaCollection(id = "c1", name = "Collection One")),
        collectionContents = mapOf(
            "c1" to listOf(KomgaCollectionItem.Series(seriesA), KomgaCollectionItem.Series(seriesB)),
        ),
    )

    private fun source(api: KomgaApi = api(), store: InMemoryProgressStore = InMemoryProgressStore()) =
        KomgaSource(api = api, config = config, progressStore = store)

    /**
     * 候选页大小护栏：封面挑书的候选必须是**一页**（`COVER_CANDIDATE_SIZE = KOMGA_PAGE_SIZE`）。
     * 夹具不记 `size` 时，候选从一页改回 1 条也不会红——这个断言就是那条护栏（改回 1 必须红）。
     */
    private fun assertCandidatePageSizes(sizes: List<Int>) {
        assertTrue("候选至少要问一次列表", sizes.isNotEmpty())
        assertEquals("候选必须取满一页（= COVER_CANDIDATE_SIZE）", List(sizes.size) { KOMGA_PAGE_SIZE }, sizes)
    }

    /** 按页取数会用**本用例自己一份**条目名缓存（`BrowsePageLoader` 的 `entryNames` 参数），不再需要收尾清理 */

    @Test
    fun `根列表给出四个入口 不再是全系列平铺`() = runBlocking<Unit> {
        val entries = source().listEntries(null, SortMode.NAME)

        assertEquals(listOf("收藏", "系列", "书籍", "阅读过"), entries.map { it.name })
        assertEquals(
            listOf(
                KomgaIds.categoryId(prefix, KomgaCategory.COLLECTIONS.kind),
                KomgaIds.categoryId(prefix, KomgaCategory.SERIES.kind),
                KomgaIds.categoryId(prefix, KomgaCategory.BOOKS.kind),
                KomgaIds.categoryId(prefix, KomgaCategory.READ.kind),
            ),
            entries.map { it.id },
        )
        assertTrue("入口都是容器", entries.none { it.isBook })
        assertTrue("容器不带页数", entries.all { it.pageCount == null })
    }

    @Test
    fun `系列入口给出系列列表 名称序用 Windows 序`() = runBlocking<Unit> {
        val entries = source().listEntries(seriesCategory, SortMode.NAME)

        assertEquals(listOf("Series A", "Series B"), entries.map { it.name })
        assertEquals(listOf(prefix + "/series/s1", prefix + "/series/s2"), entries.map { it.id })
        assertTrue("系列不是可读单元", entries.none { it.isBook })
        // 容器约定：pageCount 只对书有意义（书 = 页数；容器 = null）
        assertTrue("系列是容器，不该带页数", entries.all { it.pageCount == null })
    }

    @Test
    fun `发布时间排序向服务器请求 releaseDate 相关排序字段`() = runBlocking<Unit> {
        val fake = api()
        source(fake).listEntries(seriesCategory, SortMode.RELEASE_TIME)
        source(fake).listEntries(seriesCategory, SortMode.MODIFIED_TIME)
        // 系列没有发布时间 → 回退最后修改时间（与文件源缺少 ComicInfo 时回退 mtime 一致）
        assertEquals(listOf("lastModifiedDate,desc", "lastModifiedDate,desc"), fake.seriesSortRequests)
    }

    @Test
    fun `发布时间排序不在本地按 releaseDate 重排 服务器顺序原样返回`() = runBlocking<Unit> {
        // APP 不解析也不换算 releaseDate（只把服务器给的字符串原样传递），
        // 所以上游 issue 的时区偏差若存在只会体现在 Komga 自己返回的顺序里，APP 不会二次排序放大。
        // 故意给出「既非日期升序也非降序」的服务器顺序：本地任何按日期的重排都会与它不同。
        val fake = FakeKomgaApi(
            series = listOf(seriesA),
            books = mapOf(
                "s1" to listOf(
                    book("b1", "Mid", releaseDate = "2019-06-01"),
                    book("b2", "Newest", releaseDate = "2021-03-01"),
                    book("b3", "Oldest", releaseDate = "2020-01-01"),
                ),
            ),
        )

        val entries = KomgaSource(api = fake, config = config, progressStore = InMemoryProgressStore())
            .listEntries(prefix + "/series/s1", SortMode.RELEASE_TIME)

        assertEquals(listOf(KomgaBookQuery.Series("s1") to "metadata.releaseDate,desc"), fake.bookListQueries)
        assertEquals(listOf("Mid", "Newest", "Oldest"), entries.map { it.name })
    }

    @Test
    fun `书列表名称序用 Windows 序 编号数字序正确`() = runBlocking<Unit> {
        val entries = source().listEntries(prefix + "/series/s1", SortMode.NAME)
        // Vol 1 < Vol 2 < Vol 10（数值比较，不是字典序）
        assertEquals(listOf("Vol 1", "Vol 2", "Vol 10"), entries.map { it.name })
        assertTrue(entries.all { it.isBook })
        // 文件源枚举期不再统计页数，Komga 的页数来自服务器 payload（零额外成本，进度同步要用）——
        // 列表照常带上，只是 UI 不再显示
        assertEquals(listOf(2, 2, 2), entries.map { it.pageCount })
    }

    @Test
    fun `服务器分页时循环取完所有条目`() = runBlocking<Unit> {
        val entries = source(api(pageSize = 1)).listEntries(prefix + "/series/s1", SortMode.NAME)
        assertEquals(listOf("Vol 1", "Vol 2", "Vol 10"), entries.map { it.name })
    }

    @Test
    fun `取满分页上限仍取不完时给出只显示了前 N 条的提示`() = runBlocking<Unit> {
        // 服务器永远说「还有下一页」：取满 KOMGA_MAX_PAGES 页后仍有条目没取完。
        // 撞上限时不静默截断（后面的条目不显示、不报错），必须给一条可见提示。
        val many = (1..KOMGA_MAX_PAGES * 2).map { KomgaSeries(id = "s$it", title = "Series $it", booksCount = 1) }
        val src = source(FakeKomgaApi(series = many, pageSize = 2, alwaysHasNext = true))

        val entries = src.listEntries(seriesCategory, SortMode.NAME)

        assertEquals(KOMGA_MAX_PAGES * 2, entries.size)
        assertEquals(
            "只显示了前 " + KOMGA_MAX_PAGES * 2 + " 条（已达到 " + KOMGA_MAX_PAGES + " 页取数上限，之后的条目未显示）",
            src.listTruncationNotice(seriesCategory, SortMode.NAME),
        )
    }

    @Test
    fun `没撞上限时不给截断提示`() = runBlocking<Unit> {
        val src = source(api(pageSize = 1))
        src.listEntries(seriesCategory, SortMode.NAME)
        assertNull(src.listTruncationNotice(seriesCategory, SortMode.NAME))
    }

    @Test
    fun `按页列出全部书时只向服务器要这一页`() = runBlocking<Unit> {
        // 按页直取服务器的取数接缝：不走 komgaLoadAll 的整层循环（界面增量加载另一轮接）
        val fake = api(pageSize = 2)
        val src = source(fake)

        val first = src.listEntriesPage(booksCategory, SortMode.RELEASE_TIME, page = 0, size = 2)

        assertEquals("只发一次请求（不是整层循环）", 1, fake.bookListQueries.size)
        assertEquals("服务器端排序口径照旧", "metadata.releaseDate,desc", fake.bookListQueries.single().second)
        assertEquals(2, first.entries.size)
        assertTrue(first.hasNext)
    }

    @Test
    fun `名称档整层枚举后按页切片 不逐页问服务器`() = runBlocking<Unit> {
        // 两种入口：分类「书籍」的容器 id 与「起始路径是书籍」的连接（起点层就是那个容器 id），口径必须一致
        val cases: List<(FakeKomgaApi) -> KomgaSource> = listOf(
            { fake -> KomgaSource(api = fake, config = config, progressStore = InMemoryProgressStore()) },
            { fake ->
                KomgaSource(
                    api = fake,
                    config = config.copy(browsePath = "/books"),
                    progressStore = InMemoryProgressStore(),
                )
            },
        )
        cases.forEachIndexed { index, build ->
            val fake = api(pageSize = 2)
            val src = build(fake)
            val container = if (index == 0) booksCategory else src.startLayer()
            assertEquals("起点层就是「书籍」那一类", booksCategory, container)

            val all = src.listEntries(container, SortMode.NAME)
            assertTrue(
                "名称档要按 Windows 序本地重排：一次列出走整层枚举（每页直取只会发 1 次请求）",
                fake.bookListQueries.size > 1,
            )

            // 名称档的按页取数不逐页问服务器，而是复用整层枚举的会话内列表 ⇒ 分页期间新增 0 次请求
            val requestsBeforePaging = fake.bookListQueries.size
            val paged = (0..(all.size / 2)).flatMap {
                src.listEntriesPage(container, SortMode.NAME, it, 2).entries
            }

            assertEquals(
                "名称档按页取数不逐页问服务器（复用整层枚举结果）",
                0,
                fake.bookListQueries.size - requestsBeforePaging,
            )
            assertEquals("分页拼起来与一次性列出逐字一致", all.map { it.id }, paged.map { it.id })
            assertEquals("每页 2 条：第 0 页", 2, src.listEntriesPage(container, SortMode.NAME, 0, 2).entries.size)
            assertEquals("每页 2 条：第 1 页", 2, src.listEntriesPage(container, SortMode.NAME, 1, 2).entries.size)
        }
    }

    @Test
    fun `起始路径是阅读过时 首屏按页直取 只请求一次`() = runBlocking<Unit> {
        // 起点层（`/read` 映射成「阅读过」分类）固定最近阅读倒序、本地不重排，
        // 首屏可以直接问服务器要一页。拿掉起点层映射 ⇒ 退回整层枚举（pageSize=1 时请求数 > 1）。
        val fake = api(pageSize = 1)
        fake.setServerProgress("b1", page = 1)
        fake.setServerProgress("b2", page = 1)
        val src = KomgaSource(
            api = fake,
            config = config.copy(browsePath = "/read"),
            progressStore = InMemoryProgressStore(),
        )

        assertEquals(readCategory, src.startLayer())
        val first = src.listEntriesPage(src.startLayer()!!, SortMode.NAME, page = 0, size = 1)

        assertEquals("只发一次请求（不是整层循环）", 1, fake.bookListQueries.size)
        assertEquals(KomgaSort.FOR_READ_BOOKS, fake.bookListQueries.single().second)
        assertEquals(1, first.entries.size)
        assertTrue(first.hasNext)
    }

    @Test
    fun `起始路径是书籍或某系列时 非名称档首屏按页直取`() = runBlocking<Unit> {
        val fake = api(pageSize = 2)
        val booksStart = KomgaSource(
            api = fake,
            config = config.copy(browsePath = "/books"),
            progressStore = InMemoryProgressStore(),
        )
        val seriesStart = KomgaSource(
            api = fake,
            config = config.copy(browsePath = "/series/s1"),
            progressStore = InMemoryProgressStore(),
        )

        booksStart.listEntriesPage(booksStart.startLayer()!!, SortMode.MODIFIED_TIME, page = 0, size = 2)
        assertEquals(
            "起始路径是「书籍」时按修改时间直取全部书（不是整层枚举）",
            listOf(KomgaBookQuery.All to "lastModifiedDate,desc"),
            fake.bookListQueries,
        )

        fake.bookListQueries.clear()
        seriesStart.listEntriesPage(seriesStart.startLayer()!!, SortMode.RELEASE_TIME, page = 0, size = 2)
        assertEquals(
            "起始路径是某系列时按发布时间直取该系列的书",
            listOf(KomgaBookQuery.Series("s1") to "metadata.releaseDate,desc"),
            fake.bookListQueries,
        )
    }

    @Test
    fun `起始路径正好是某一类时 起点层就是那一类`() = runBlocking<Unit> {
        // 否则菜单里那一项与起点层是同一屏内容 ⇒ 会压出内容相同的一层
        val src = KomgaSource(
            api = api(),
            config = config.copy(browsePath = "/series"),
            progressStore = InMemoryProgressStore(),
        )
        assertEquals("起点层 = 起始路径那一类", seriesCategory, src.startLayer())
        // 根层仍是四入口：它与起点层是两件事（这里由 startLayer 认出来，不靠根层条目标记）
        assertEquals(
            "根层与起始路径无关",
            listOf(collectionsCategory, seriesCategory, booksCategory, readCategory),
            src.rootListing(SortMode.NAME).map { it.id },
        )
    }

    @Test
    fun `根层恒为四入口 与起始路径无关`() = runBlocking<Unit> {
        val byDefault = source(api())
        val series = KomgaSource(
            api = api(),
            config = config.copy(browsePath = "/series"),
            progressStore = InMemoryProgressStore(),
        )
        val four = listOf("收藏", "系列", "书籍", "阅读过")

        assertEquals("默认 `/`：根层 = 四入口", four, byDefault.listEntries(null, SortMode.NAME).map { it.name })
        assertEquals("起始路径不默认时根层仍是四入口", four, series.listEntries(null, SortMode.NAME).map { it.name })
        assertEquals("同步访问器给出的也是四入口", four, series.cachedRootListing()?.map { it.name })
        // 旧会话落盘的返回路径里可能带着分类根地址（`.../cat`，本 app 造的地址）：
        // 升级后启动恢复照旧列得出四入口
        assertEquals(
            listOf("收藏", "系列", "书籍", "阅读过"),
            series.listEntries(KomgaIds.categoryRootId(prefix), SortMode.NAME).map { it.name },
        )
    }

    @Test
    fun `起始路径是根层四入口时 不按页直取书列表`() = runBlocking<Unit> {
        // `/` 是本地常量（四个入口）：分派改了也不能把根层送到书列表分页上
        val fake = api(pageSize = 1)
        val src = source(fake)

        val page = src.listEntriesPage(null, SortMode.MODIFIED_TIME, page = 0, size = 10)

        assertEquals(listOf("收藏", "系列", "书籍", "阅读过"), page.entries.map { it.name })
        assertTrue("根层四入口不发任何请求", fake.bookListQueries.isEmpty())
    }

    @Test
    fun `名称档整层枚举后写会话内列表 同步访问器命中且不发请求`() = runBlocking<Unit> {
        // 名称档仍整层取的那一支：会话内列表（内存一份）服务回退档的分页切片与同步访问器，
        // 读它不发任何请求。
        val fake = api(pageSize = 2)
        val src = source(fake)
        assertNull("还没枚举过这一层时没有会话内列表", src.cachedEntries(booksCategory, SortMode.NAME))

        val all = src.listEntries(booksCategory, SortMode.NAME)
        val requests = fake.bookListQueries.size

        assertEquals(all.map { it.id }, src.cachedEntries(booksCategory, SortMode.NAME)?.map { it.id })
        assertEquals("读同步访问器不发任何请求", requests, fake.bookListQueries.size)
    }

    @Test
    fun `阅读过按页列出保持固定最近阅读倒序`() = runBlocking<Unit> {
        val fake = api(pageSize = 2)
        fake.setServerProgress("b1", page = 1)
        fake.setServerProgress("b2", page = 1)
        fake.setServerProgress("b9", page = 1)
        val src = source(fake)

        val first = src.listEntriesPage(readCategory, SortMode.MODIFIED_TIME, page = 0, size = 2)

        assertEquals(1, fake.bookListQueries.size)
        assertEquals(
            "固定最近阅读倒序，不跟随排序菜单的类别档",
            KomgaSort.FOR_READ_BOOKS,
            fake.bookListQueries.single().second,
        )
        assertEquals(2, first.entries.size)
        assertTrue(first.hasNext)
    }

    @Test
    fun `反向档整层枚举过后 正向直取档首屏仍只取第 0 页`() = runBlocking<Unit> {
        // 会话内列表按（容器 id + 排序）存，**方向不进键**。反向档走整层枚举（[listEntries]），
        // 而直取档首屏按快照长度取够页 ⇒ 整层结果若也落进同一键，切回正向就要发
        // ⌈整层 / 每页⌉ 次请求（8600 本 ≈ 43 次）而不是 1 次。
        val fake = api(pageSize = 1)
        val src = source(fake)

        // 反向档：整层取完（s1 三本 + s2 两本 = 5 条，每页 1 条 ⇒ 5 次请求）
        assertEquals(5, src.listEntries(booksCategory, SortMode.MODIFIED_TIME).size)
        assertEquals(5, fake.bookListQueries.size)
        assertNull(
            "直取档的会话内列表只含第 0 页：整层枚举的结果不写这个键",
            src.cachedEntries(booksCategory, SortMode.MODIFIED_TIME),
        )

        // 切回正向：首屏取数下限来自快照长度，快照为空 ⇒ 只取第 0 页
        val pager = BrowsePageLoader(src, booksCategory, SortMode.MODIFIED_TIME, entryNames = mutableMapOf(), pageSize = 1)
        fake.bookListQueries.clear()
        pager.loadFirstScreen(restoredIndex = RestoredScrollIndex())

        assertEquals("首屏只向服务器要一页", 1, fake.bookListQueries.size)
        assertEquals(1, pager.entries.size)
    }

    @Test
    fun `切回正向直取时不显示反向档留下的截断提示`() = runBlocking<Unit> {
        // 截断提示与会话内列表同一个键（都不含方向）⇒ 反向档记下的提示会留给正向档，
        // 而正向直取不受 1 万条上限截断（SPEC「只显示了前 N 条」那条只描述整层枚举）。
        val many = (1..KOMGA_MAX_PAGES * 2).map { book("b$it", "Book $it") }
        val fake = FakeKomgaApi(
            series = listOf(seriesA),
            books = mapOf("s1" to many),
            pageSize = 2,
            alwaysHasNext = true,
        )
        val src = source(fake)

        src.listEntries(booksCategory, SortMode.MODIFIED_TIME)
        assertNotNull(
            "整层枚举（反向档）撞上限时必须给提示",
            src.listTruncationNotice(booksCategory, SortMode.MODIFIED_TIME),
        )

        src.listEntriesPage(booksCategory, SortMode.MODIFIED_TIME, page = 0, size = 2)

        assertNull(
            "直取档不受 1 万条上限截断：切回正向不该显示上一步留下的过期提示",
            src.listTruncationNotice(booksCategory, SortMode.MODIFIED_TIME),
        )
    }

    @Test
    fun `会话内列表快照可同步读 失效路径清掉各排序方式`() = runBlocking<Unit> {
        // 实例复用带来跨页面同步命中（与文件源 cachedEntries 同一口径）；
        // listEntries 本身不因缓存而跳过刷新（服务器是权威源），缓存只服务同步访问器。
        val fake = api()
        val src = source(fake)

        val first = src.listEntries(prefix + "/series/s1", SortMode.NAME)
        src.listEntries(prefix + "/series/s1", SortMode.RELEASE_TIME)
        assertEquals(
            "同步访问器命中刚列出的那一份（不等解析与服务器往返）",
            first,
            src.cachedEntries(prefix + "/series/s1", SortMode.NAME),
        )
        assertNull(
            "发布时间档能按页直取，因此它的会话内列表只由直取的第 0 页写（整层枚举不写，票 #124）",
            src.cachedEntries(prefix + "/series/s1", SortMode.RELEASE_TIME),
        )
        // 把该键写出来（直取第 0 页）：不先写，「其它排序方式一起失效」那条断言就咬不住前缀清键
        src.listEntriesPage(prefix + "/series/s1", SortMode.RELEASE_TIME, page = 0, size = 2)
        assertNotNull(
            "直取的第 0 页会写该键（下一条断言才有判别力）",
            src.cachedEntries(prefix + "/series/s1", SortMode.RELEASE_TIME),
        )

        src.invalidateForRefresh(prefix + "/series/s1")

        assertNull("下拉更新后不再命中（缓存确实被清了）", src.cachedEntries(prefix + "/series/s1", SortMode.NAME))
        assertNull(
            "同一容器的其它排序方式也一起失效（键前缀共用一处）",
            src.cachedEntries(prefix + "/series/s1", SortMode.RELEASE_TIME),
        )
        assertEquals(
            "重新列出的结果回到同步访问器",
            src.listEntries(prefix + "/series/s1", SortMode.NAME),
            src.cachedEntries(prefix + "/series/s1", SortMode.NAME),
        )
        assertEquals("四次取数（两种排序的 listEntries + 直取第 0 页 + 失效后重列）各问了一次服务器", 4, fake.bookListQueries.size)
    }

    @Test
    fun `根层的列表快照同样可失效`() = runBlocking<Unit> {
        val fake = api()
        val src = source(fake)

        val series = src.listEntries(null, SortMode.NAME)
        assertEquals("同步访问器命中根层快照", series, src.cachedEntries(null, SortMode.NAME))

        src.invalidateForRefresh(null)

        assertNull("根层（containerId = null）也要清掉", src.cachedEntries(null, SortMode.NAME))
    }

    @Test
    fun `收藏入口给出收藏列表 收藏是容器`() = runBlocking<Unit> {
        val fake = api()
        val entries = source(fake).listEntries(collectionsCategory, SortMode.NAME)

        assertEquals(listOf("Collection One"), entries.map { it.name })
        assertEquals(listOf(prefix + "/collection/c1"), entries.map { it.id })
        assertTrue(entries.none { it.isBook })
        assertEquals("收藏列表按名称", listOf("name,asc"), fake.collectionSortRequests)
    }

    @Test
    fun `收藏容器给出它的系列 系列仍能继续下钻到书`() = runBlocking<Unit> {
        val fake = api()
        val src = source(fake)

        val collection = src.listEntries(collectionsCategory, SortMode.NAME).single()
        val series = src.listEntries(collection.id, SortMode.NAME)

        assertEquals(listOf("Series A", "Series B"), series.map { it.name })
        assertEquals(
            listOf(prefix + "/series/s1", prefix + "/series/s2"),
            series.map { it.id },
        )
        assertTrue("收藏内容是系列（Komga 原生结构），不是书行", series.none { it.isBook })
        assertEquals(listOf("c1" to "metadata.titleSort,asc"), fake.collectionContentRequests)

        // 从收藏进系列后仍是同一套书条目（书 id 形状不变）
        val books = src.listEntries(series.first().id, SortMode.NAME)
        assertEquals(listOf("Vol 1", "Vol 2", "Vol 10"), books.map { it.name })
        assertTrue(books.all { it.isBook })
    }

    @Test
    fun `书籍入口给出全部书平铺 书 id 仍是系列与书的两段结构`() = runBlocking<Unit> {
        val fake = api()
        val entries = source(fake).listEntries(booksCategory, SortMode.NAME)

        assertEquals(
            setOf("Vol 1", "Vol 2", "Vol 10", "Only", "Vol Empty"),
            entries.map { it.name }.toSet(),
        )
        assertTrue("全部书都是书法条目", entries.all { it.isBook })
        // 存量进度键不得变：书 id 仍是 `.../series/<seriesId>/book/<bookId>`
        val vol1 = entries.first { it.name == "Vol 1" }
        assertEquals(prefix + "/series/s1/book/b1", vol1.id)
        assertEquals("s1", KomgaIds.seriesOfBook(prefix, vol1.id))
        assertEquals("b1", KomgaIds.rawBookId(prefix, vol1.id))
        assertEquals(listOf(KomgaBookQuery.All to "metadata.titleSort,asc"), fake.bookListQueries)
    }

    @Test
    fun `阅读过入口只给有阅读记录的书 默认按最近阅读倒序`() = runBlocking<Unit> {
        val fake = api()
        // 只有 b2 与 b9 在服务器上有阅读记录
        fake.setServerProgress("b2", page = 1)
        fake.setServerProgress("b9", page = 1)

        val entries = source(fake).listEntries(readCategory, SortMode.NAME)

        assertEquals(setOf("Vol 2", "Only"), entries.map { it.name }.toSet())
        assertTrue(entries.all { it.isBook })
        assertEquals(prefix + "/series/s1/book/b2", entries.first { it.name == "Vol 2" }.id)
        // 默认（名称档 = 全局默认）按最近阅读倒序
        assertEquals(listOf(KomgaBookQuery.Read to "readProgress.lastModified,desc"), fake.bookListQueries)
    }

    @Test
    fun `阅读过固定最近阅读倒序 不跟随排序菜单的类别档`() = runBlocking<Unit> {
        // 口径：该入口是「排序是全局一份设置」（故事 14）的
        // **有意例外**，因此三个类别档都发同一个服务端排序串
        val fake = api()

        source(fake).listEntries(readCategory, SortMode.NAME)
        source(fake).listEntries(readCategory, SortMode.RELEASE_TIME)
        source(fake).listEntries(readCategory, SortMode.MODIFIED_TIME)

        assertEquals(
            listOf(
                KomgaBookQuery.Read to KomgaSort.FOR_READ_BOOKS,
                KomgaBookQuery.Read to KomgaSort.FOR_READ_BOOKS,
                KomgaBookQuery.Read to KomgaSort.FOR_READ_BOOKS,
            ),
            fake.bookListQueries,
        )
        assertEquals("readProgress.lastModified,desc", KomgaSort.FOR_READ_BOOKS)
    }

    @Test
    fun `收藏内容里返回书时渲染为书行`() = runBlocking<Unit> {
        // 「若返回书则渲染为书行」——按服务端返回的形状分派
        val fake = FakeKomgaApi(
            collections = listOf(KomgaCollection(id = "c1", name = "Collection One")),
            collectionContents = mapOf(
                "c1" to listOf(
                    KomgaCollectionItem.Series(seriesA),
                    KomgaCollectionItem.Book(book("b1", "Vol 1", seriesId = "s1")),
                ),
            ),
        )

        val entries = source(fake).listEntries(prefix + "/collection/c1", SortMode.NAME)

        assertEquals(listOf("Series A", "Vol 1"), entries.map { it.name })
        assertEquals(listOf(false, true), entries.map { it.isBook })
        assertEquals(prefix + "/series/s1", entries[0].id)
        assertEquals(prefix + "/series/s1/book/b1", entries[1].id)
    }

    @Test
    fun `起始路径决定起点层 系列与收藏容器都能当起点`() = runBlocking<Unit> {
        val fake = api()
        val seriesStart = KomgaSource(
            api = fake,
            config = config.copy(browsePath = "/series/s1"),
            progressStore = InMemoryProgressStore(),
        )
        val collectionStart = KomgaSource(
            api = fake,
            config = config.copy(browsePath = "/collections/c1"),
            progressStore = InMemoryProgressStore(),
        )

        // `/series/s1` → 起点层直接是该系列的书（书 id 仍带系列）
        assertEquals(KomgaIds.seriesId(prefix, "s1"), seriesStart.startLayer())
        val books = seriesStart.listEntries(seriesStart.startLayer()!!, SortMode.NAME)
        assertEquals(listOf("Vol 1", "Vol 2", "Vol 10"), books.map { it.name })
        assertEquals(prefix + "/series/s1/book/b1", books.first().id)
        // `/collections/c1` → 起点层直接是该收藏的系列
        assertEquals(collectionC1, collectionStart.startLayer())
        val series = collectionStart.listEntries(collectionStart.startLayer()!!, SortMode.NAME)
        assertEquals(listOf("Series A", "Series B"), series.map { it.name })
    }

    @Test
    fun `r1 的中文段起始路径仍认 起点不丢`() = runBlocking<Unit> {
        // 段名是稳定 token，但早期落过库的中文段必须照旧认（存量连接不丢起点）
        val src = KomgaSource(
            api = api(),
            config = config.copy(browsePath = "/收藏/c1"),
            progressStore = InMemoryProgressStore(),
        )

        assertEquals("中文段照旧认得出起点层", collectionC1, src.startLayer())
        assertEquals(
            listOf("Series A", "Series B"),
            src.listEntries(src.startLayer()!!, SortMode.NAME).map { it.name },
        )
    }

    @Test
    fun `起始路径是书籍或阅读过时 起点层直接是对应列表`() = runBlocking<Unit> {
        val fake = api()
        fake.setServerProgress("b1", page = 1)

        val booksStart = KomgaSource(api = fake, config = config.copy(browsePath = "/books"), progressStore = InMemoryProgressStore())
        val readStart = KomgaSource(api = fake, config = config.copy(browsePath = "/read"), progressStore = InMemoryProgressStore())
        val collectionsStart = KomgaSource(
            api = fake,
            config = config.copy(browsePath = "/collections"),
            progressStore = InMemoryProgressStore(),
        )

        assertEquals(booksCategory, booksStart.startLayer())
        assertEquals(readCategory, readStart.startLayer())
        assertEquals(collectionsCategory, collectionsStart.startLayer())
        assertEquals(5, booksStart.listEntries(booksStart.startLayer()!!, SortMode.NAME).size)
        assertEquals(listOf("Vol 1"), readStart.listEntries(readStart.startLayer()!!, SortMode.NAME).map { it.name })
        assertEquals(
            listOf("Collection One"),
            collectionsStart.listEntries(collectionsStart.startLayer()!!, SortMode.NAME).map { it.name },
        )
    }

    @Test
    fun `非法起始路径回落四入口`() = runBlocking<Unit> {
        val src = KomgaSource(
            api = api(),
            config = config.copy(browsePath = "/不认识的类别"),
            progressStore = InMemoryProgressStore(),
        )

        assertNull("非法路径没有起点层（就是根层）", src.startLayer())
        assertEquals(listOf("收藏", "系列", "书籍", "阅读过"), src.listEntries(null, SortMode.NAME).map { it.name })
    }

    /**
     * `maxPageSize` 的前置条件（SPEC「按页取一组的条件」）：上限不得小于调用方一页的长度
     *（`BrowsePageLoader` 的 `BROWSE_PAGE_SIZE`，调用方的夹法兜底会把 `size` 顶到一页）。
     * 文件源由共享契约用例钉，Komga 在这里钉。
     */
    @Test
    fun `一次取数上限不小于调用方一页长度`() {
        assertTrue("服务器页上限必须容得下一整页", KOMGA_PAGE_SIZE >= BROWSE_PAGE_SIZE)
        assertTrue("来源给出的上限就是服务器页上限", source().maxPageSize >= BROWSE_PAGE_SIZE)
    }

    @Test
    fun `缺 seriesId 的书也列出来 用独立命名空间且能打开与记进度`() = runBlocking<Unit> {
        // 「要列出来」——不再静默丢掉无系列的书
        val fake = FakeKomgaApi(
            books = mapOf("" to listOf(book("orphan", "Orphan", seriesId = ""))),
            pages = mapOf("orphan" to listOf(KomgaPage(1, "image/jpeg"))),
        )
        val store = InMemoryProgressStore()
        val src = KomgaSource(api = fake, config = config, progressStore = store)

        val entry = src.listEntries(booksCategory, SortMode.NAME).single()
        assertEquals("Orphan", entry.name)
        assertTrue(entry.isBook)
        // 独立命名空间（不带系列段）
        assertEquals(prefix + "/book/orphan", entry.id)
        assertNull("无系列书没有系列可解析", KomgaIds.seriesOfBook(prefix, entry.id))
        assertNull("既有 4 段解析不认它（存量进度键不回归）", KomgaIds.rawBookId(prefix, entry.id))
        assertEquals("orphan", KomgaIds.rawAnyBookId(prefix, entry.id))

        // 能进入（按 bookId 直取页列表，不依赖 seriesId）
        assertEquals(1, openedBook(src, entry.id).pageCount)
        // 能记录进度：本地键 = 条目 id，回传按 1 起
        src.writeProgress(entry.id, 0, 1)
        assertEquals(0, src.readProgress(entry.id)!!.pageIndex)
        assertEquals(0, store.read(entry.id)!!.pageIndex)
        assertEquals("orphan", fake.progressWrites.last().first)
        assertEquals(1, fake.progressWrites.last().second.page)
    }

    @Test
    fun `阅读过入口也列缺 seriesId 的书`() = runBlocking<Unit> {
        val fake = FakeKomgaApi(books = mapOf("" to listOf(book("orphan", "Orphan", seriesId = ""))))
        fake.setServerProgress("orphan", page = 1)

        val entries = source(fake).listEntries(readCategory, SortMode.NAME)

        assertEquals(listOf(prefix + "/book/orphan"), entries.map { it.id })
    }

    @Test
    fun `打开书按页取图 页码越界报错 MIME 来自页信息`() = runBlocking<Unit> {
        val handle = openedBook(source(), prefix + "/series/s1/book/b1")

        assertEquals(2, handle.pageCount)
        assertEquals(prefix + "/series/s1/book/b1", handle.id)
        assertEquals("image/jpeg", handle.loadPage(0).mimeType)
        assertEquals("page-b1-1", String(handle.loadPage(0).bytes))
        assertEquals("image/png", handle.loadPage(1).mimeType)
        assertThrows(IndexOutOfBoundsException::class.java) { runBlocking { handle.loadPage(2) } }
    }

    @Test
    fun `登记在册但页列表为空的书给 0 页句柄 不是抛错`() = runBlocking<Unit> {
        // 空书口径统一到四来源（契约见 [com.cc3301.comicviewer.core.source.Source.openBook]）：
        // 书在册、服务器也回了页列表，但列表是空的 → 0 页句柄，界面据此显示中文空态；
        // 不用「未登记的 id」验这条：设备上那是 404 → 传输层异常（HttpKomgaApi.bookPages），只有 fake 才表现为空列表。
        assertEquals(0, openedBook(source(), prefix + "/series/s2/book/b-empty").pageCount)
    }

    @Test
    fun `相邻书按名称自然序 与当前列表排序无关`() = runBlocking<Unit> {
        val src = source()
        val prev = src.neighbors(prefix + "/series/s1/book/b2")
        assertEquals(prefix + "/series/s1/book/b1", prev.prev)
        assertEquals(prefix + "/series/s1/book/b10", prev.next)

        assertNull("第一本没有上一本", src.neighbors(prefix + "/series/s1/book/b1").prev)
        assertNull("最后一本没有下一本", src.neighbors(prefix + "/series/s1/book/b10").next)
        // 相邻书只查同系列：别的系列的书不在其中
        assertNull(src.neighbors(prefix + "/series/s2/book/b9").prev)
    }

    @Test
    fun `相邻书只查本系列一次 不查全库`() = runBlocking<Unit> {
        // 筛选条件必须在请求里（HTTP 层见 HttpKomgaApiTest 的请求体断言）
        val fake = api()

        source(fake).neighbors(prefix + "/series/s1/book/b2")

        assertEquals(listOf(KomgaBookQuery.Series("s1") to "metadata.titleSort,asc"), fake.bookListQueries)
    }

    @Test
    fun `封面按需取字节 系列取首本书的第一页 书取自己的第一页`() = runBlocking<Unit> {
        // 书 = 该书第 1 页原图；系列 = 该系列**本地名称序**第一本书的第 1 页。
        // fixture 故意让服务端序（b10「Vol 10」在前）与本地 Windows 名称序（b1「Vol 1」在前）不一致
        val src = source()
        assertEquals("cover-page-b1-1", String(src.coverBytes(prefix + "/series/s1")!!))
        assertEquals("书取自己的第 1 页（b2 不是封面挑中的那本，也要各取各的）", "cover-page-b2-1", String(src.coverBytes(prefix + "/series/s1/book/b2")!!))
        assertNull("不属于本连接的 id 不给封面", src.coverBytes("http://other/series/s1"))
    }

    @Test
    fun `没有页列表的书取不到封面`() = runBlocking<Unit> {
        // 封面 = 第 1 页原图 ⇒ 这本书没有第 1 页（真实现 404/204）就是无封面，不报错
        val src = source()
        assertNull(src.coverBytes(prefix + "/series/s2/book/b-empty"))
    }

    @Test
    fun `同一 id 的封面字节只拉一次`() = runBlocking<Unit> {
        // 浏览页预取封面字节后再滚到那一行，可见行会再调一次 coverBytes；
        // 没有会话缓存时服务器被问两次（预取白做），有了缓存就只问一次——预取才有意义。
        val fake = api()
        val src = source(fake)
        val id = prefix + "/series/s1"

        assertFalse("取之前缓存里没有", src.hasCachedCoverBytes(id))
        assertEquals("cover-page-b1-1", String(src.coverBytes(id)!!))
        assertTrue("取到后缓存里有（票 #108 r4 的预取判据）", src.hasCachedCoverBytes(id))
        assertEquals("第二次走会话缓存", "cover-page-b1-1", String(src.coverBytes(id)!!))
        assertEquals("同一 id 只问服务器一次", listOf("page1/b1"), fake.coverRequests)

        src.invalidateForRefresh(null)
        assertFalse("下拉更新后缓存清空", src.hasCachedCoverBytes(id))
        assertEquals("下拉更新要真刷封面：清缓存后重新拉", "cover-page-b1-1", String(src.coverBytes(id)!!))
        assertEquals(listOf("page1/b1", "page1/b1"), fake.coverRequests)
    }

    @Test
    fun `取不到封面时不进缓存 下次仍会重试`() = runBlocking<Unit> {
        // 失败/无封面不缓存：容器行兜底链取不到是「服务器没这张图」的常见情形，缓存空结果会让
        // 第 1 页后来补齐了也永远看不着（与既有「不重试、不报错」的展示口径不冲突：只是不缓存 null）
        val fake = api(booksWithoutFirstPage = setOf("b1"))
        val src = source(fake)
        val id = prefix + "/series/s1"

        assertNull("本地名称序首本书（b1）没有第 1 页 ⇒ 系列也没有封面", src.coverBytes(id))
        assertNull(src.coverBytes(id))
        assertTrue("无封面不缓存：两次都真的问了服务器", fake.coverRequests.size >= 2)
    }

    @Test
    fun `封面取不到时返回 null 而不是抛异常`() = runBlocking<Unit> {
        // 缩略图在浏览列表里并行加载：这里抛异常会直接把浏览页打崩
        val fake = api()
        val src = source(fake)
        fake.alwaysFailWith(SocketTimeoutException("timed out"))

        assertNull(src.coverBytes(prefix + "/series/s1"))
        assertNull(src.coverBytes(prefix + "/series/s1/book/b1"))
        // 容器行的兜底同样不许抛：取不到就静默无封面
        assertNull(src.coverBytes(collectionsCategory))
        assertNull(src.coverBytes(collectionC1))
    }

    // ---------- 容器行封面兜底 ----------

    @Test
    fun `收藏入口行的封面取第一个收藏的第一个子项`() = runBlocking<Unit> {
        val fake = api()

        assertEquals("cover-page-b1-1", String(source(fake).coverBytes(collectionsCategory)!!))
        assertEquals("收藏列表与收藏内容各只问一次", 1, fake.collectionSortRequests.size)
        assertEquals(listOf("c1"), fake.collectionContentRequests.map { it.first })
    }

    @Test
    fun `书籍入口行的封面取本地名称序第一本书`() = runBlocking<Unit> {
        // fixture 全部书的服务端序是 [Vol 10, Vol 2, Vol 1, Only, Vol Empty]，本地名称序首本是「Only」（b9）
        assertEquals("cover-page-b9-1", String(source().coverBytes(booksCategory)!!))
    }

    @Test
    fun `阅读过入口行的封面取最近阅读倒序的第一本 不按名称序`() = runBlocking<Unit> {
        val fake = api()
        fake.setServerProgress("b2", page = 1)

        assertEquals("cover-page-b2-1", String(source(fake).coverBytes(readCategory)!!))
        assertEquals(
            "阅读过的第一本要按最近阅读倒序取（与入口列表同一排序）",
            "readProgress.lastModified,desc",
            fake.bookListQueries.last().second,
        )
    }

    @Test
    fun `收藏内容为书时收藏行取的也是该书封面`() = runBlocking<Unit> {
        val fake = FakeKomgaApi(
            collections = listOf(KomgaCollection(id = "c1", name = "Collection One")),
            collectionContents = mapOf("c1" to listOf(KomgaCollectionItem.Book(book("b1", "Vol 1")))),
            pages = mapOf("b1" to listOf(KomgaPage(1, "image/jpeg"))),
        )

        assertEquals("cover-page-b1-1", String(source(fake).coverBytes(collectionC1)!!))
    }

    @Test
    fun `容器为空或收藏内容为空时保持无封面`() = runBlocking<Unit> {
        val empty = source(FakeKomgaApi())
        assertNull(empty.coverBytes(collectionsCategory))
        assertNull(empty.coverBytes(seriesCategory))
        assertNull(empty.coverBytes(booksCategory))
        assertNull(empty.coverBytes(readCategory))

        // 收藏在册但内容为空：同样只有「无封面」一种表现
        val listedButEmpty = source(FakeKomgaApi(collections = listOf(KomgaCollection(id = "c1", name = "Collection One"))))
        assertNull(listedButEmpty.coverBytes(collectionC1))
    }

    @Test
    fun `子项自己也没有封面时保持无封面 且每个候选只问一次`() = runBlocking<Unit> {
        // 两个候选（收藏入口行 → 收藏 c1，收藏行 → 收藏 c1）各自兜底到系列 s1 → 书 b1；b1 没有页列表 ⇒ 无封面
        val fake = FakeKomgaApi(
            series = listOf(seriesA),
            books = mapOf("s1" to listOf(book("b1", "Vol 1"))),
            collections = listOf(KomgaCollection(id = "c1", name = "Collection One")),
            collectionContents = mapOf("c1" to listOf(KomgaCollectionItem.Series(seriesA))),
        )
        val src = source(fake)

        assertNull(src.coverBytes(collectionsCategory))
        assertNull(src.coverBytes(collectionC1))
        assertEquals(
            "每个候选各问一次（无重试风暴）",
            listOf("page1/b1", "page1/b1"),
            fake.coverRequests,
        )
    }

    @Test
    fun `系列封面取该系列名称序第一本书的第 1 页 不问服务端缩略图`() = runBlocking<Unit> {
        // 系列封面不再走 `/series/{id}/thumbnail`，而是先按名称序取该系列第一本书，再取它的第 1 页。
        // 这个「名称序」是**本地 Windows 名称序**（与列表同一套），不是服务端 titleSort 字符串序
        val fake = api()

        assertEquals("cover-page-b1-1", String(source(fake).coverBytes(prefix + "/series/s1")!!))
        assertEquals(
            "候选只问一次系列内书列表（筛选条件与排序只此一处）",
            listOf(KomgaBookQuery.Series("s1") to "metadata.titleSort,asc"),
            fake.bookListQueries,
        )
        assertCandidatePageSizes(fake.bookListSizes)
        assertEquals(listOf("page1/b1"), fake.coverRequests)
    }

    @Test
    fun `系列封面挑的是列表第一本 服务端 titleSort 序不是判据`() = runBlocking<Unit> {
        // 列表行显示的那一本与封面行挑的那一本必须是同一本。
        // 服务端 titleSort 是字符串序（"第10巻" < "第2巻"），本地 Windows 名称序是自然序（第2巻 < 第10巻）
        // ⇒ 只看服务端返回的第一条会挑到「另一本」，封面就成了别的书的图。
        val fake = FakeKomgaApi(
            series = listOf(KomgaSeries(id = "s1", title = "Series A", booksCount = 2)),
            // 服务端序：第10巻 在前
            books = mapOf(
                "s1" to listOf(book("b10", "第10巻", number = "10"), book("b2", "第2巻", number = "2")),
            ),
            pages = mapOf(
                "b10" to listOf(KomgaPage(1, "image/jpeg")),
                "b2" to listOf(KomgaPage(1, "image/jpeg")),
            ),
        )
        val src = source(fake)

        assertEquals(
            "列表里第一本是第2巻（本地名称序：第2巻 < 第10巻）",
            listOf("第2巻", "第10巻"),
            src.listEntries(prefix + "/series/s1", SortMode.NAME).map { it.name },
        )
        assertEquals("封面 = 列表第一本（第2巻）的第 1 页", "cover-page-b2-1", String(src.coverBytes(prefix + "/series/s1")!!))
        assertEquals("服务端序第一本（第10巻）一次都不该取", listOf("page1/b2"), fake.coverRequests)
        assertCandidatePageSizes(fake.bookListSizes)
    }

    @Test
    fun `嵌套父层封面逐级都按本地名称序 入口到书一条链`() = runBlocking<Unit> {
        // A（入口行）→ B（收藏 / 系列）→ C（书）每一层都要本地名称序。
        // 链里任何一层用服务端序，整条链就跟着错（A 的封面来自「穿过 B 再挑一次」）。
        val seriesVol10 = KomgaSeries(id = "s10", title = "第10巻 系列", booksCount = 1)
        val seriesVol2 = KomgaSeries(id = "s2", title = "第2巻 系列", booksCount = 1)
        val fake = FakeKomgaApi(
            // 服务端序：Collection 10 在前；本地名称序：Collection 2 在前
            series = listOf(seriesVol10, seriesVol2),
            collections = listOf(
                KomgaCollection(id = "c10", name = "Collection 10"),
                KomgaCollection(id = "c2", name = "Collection 2"),
            ),
            collectionContents = mapOf(
                // 服务端序：第10巻 系列在前；本地名称序：第2巻 系列在前
                "c2" to listOf(KomgaCollectionItem.Series(seriesVol10), KomgaCollectionItem.Series(seriesVol2)),
            ),
            books = mapOf(
                "s10" to listOf(book("b10", "第10巻", number = "10", seriesId = "s10")),
                "s2" to listOf(book("b2", "第2巻", number = "2", seriesId = "s2")),
            ),
            pages = mapOf(
                "b10" to listOf(KomgaPage(1, "image/jpeg")),
                "b2" to listOf(KomgaPage(1, "image/jpeg")),
            ),
        )
        val src = source(fake)

        assertEquals(
            "A：收藏入口行 → 本地名称序第一个收藏（Collection 2）→ 第一个系列（第2巻）→ 第一本（第2巻）",
            "cover-page-b2-1",
            String(src.coverBytes(collectionsCategory)!!),
        )
        assertEquals(
            "B：收藏行 → 本地名称序第一个子项（第2巻 系列）→ 第一本（第2巻）",
            "cover-page-b2-1",
            String(src.coverBytes(KomgaIds.collectionId(prefix, "c2"))!!),
        )
        assertEquals(
            "A：系列入口行 → 本地名称序第一个系列（第2巻 系列）→ 第一本（第2巻）",
            "cover-page-b2-1",
            String(src.coverBytes(seriesCategory)!!),
        )
        assertTrue(
            "服务端序第一项（Collection 10 / 第10巻）一次都不该走到",
            fake.coverRequests.none { it == "page1/b10" },
        )
        assertCandidatePageSizes(fake.collectionListSizes)
        assertCandidatePageSizes(fake.collectionContentSizes)
        assertCandidatePageSizes(fake.seriesListSizes)
        assertCandidatePageSizes(fake.bookListSizes)
    }

    @Test
    fun `混排收藏行 列表第一行就是封面挑的那一本`() = runBlocking<Unit> {
        // 收藏内容不是纯系列时，渲染侧原先按服务端序——
        // 封面已改按本地名称序挑子项，两者指向不同子项 ⇒ 封面不是列表第一行的图。
        // 规格 browsing.md:198-200 明写容器行「按名称序取第一个子项」⇒ 渲染侧也走同一套本地 Windows 名称序。
        val seriesVol10 = KomgaSeries(id = "s10", title = "第10巻 系列", booksCount = 1)
        val fake = FakeKomgaApi(
            collections = listOf(KomgaCollection(id = "c1", name = "Collection One")),
            collectionContents = mapOf(
                // 服务端序：系列行在前；本地名称序：书行（第2巻）在前
                "c1" to listOf(
                    KomgaCollectionItem.Series(seriesVol10),
                    KomgaCollectionItem.Book(book("b2", "第2巻", number = "2", seriesId = "s10")),
                ),
            ),
            books = mapOf("s10" to listOf(book("b10", "第10巻", number = "10", seriesId = "s10"))),
            pages = mapOf(
                "b10" to listOf(KomgaPage(1, "image/jpeg")),
                "b2" to listOf(KomgaPage(1, "image/jpeg")),
            ),
        )
        val src = source(fake)

        assertEquals(
            "混排也按本地 Windows 名称序重排（第2巻 的书行在前，不是服务端序的系列行）",
            listOf("第2巻", "第10巻 系列"),
            src.listEntries(collectionC1, SortMode.NAME).map { it.name },
        )
        assertEquals("封面 = 列表第一行（第2巻）的第 1 页", "cover-page-b2-1", String(src.coverBytes(collectionC1)!!))
        assertTrue("服务端序第一项（第10巻 系列）一次都不该走到", fake.coverRequests.none { it == "page1/b10" })
        assertCandidatePageSizes(fake.collectionContentSizes)
    }

    @Test
    fun `封面候选只看服务端第一页 超出这一页按服务端序退化`() = runBlocking<Unit> {
        // 本地名称序第一本若不在服务端第一页里，就取「这一页里名称序第一本」——
        // 仍取得到封面，但可能不是整层名称序的第一本（已知代价）。
        // pageSize=2 模拟服务器一页只回 2 条：第1巻（真正的名称序第一本）落在第二页。
        val fake = FakeKomgaApi(
            series = listOf(KomgaSeries(id = "s1", title = "Series A", booksCount = 3)),
            books = mapOf(
                "s1" to listOf(
                    book("b10", "第10巻", number = "10"),
                    book("b2", "第2巻", number = "2"),
                    book("b1", "第1巻", number = "1"),
                ),
            ),
            pages = mapOf(
                "b10" to listOf(KomgaPage(1, "image/jpeg")),
                "b2" to listOf(KomgaPage(1, "image/jpeg")),
                "b1" to listOf(KomgaPage(1, "image/jpeg")),
            ),
            pageSize = 2,
        )
        val src = source(fake)

        assertEquals(
            "退化：第一页 [第10巻, 第2巻] 里取名称序第一本",
            "cover-page-b2-1",
            String(src.coverBytes(prefix + "/series/s1")!!),
        )
        assertEquals("只问一次列表（一页即止，不为一张封面把整层取完）", 1, fake.bookListQueries.size)
        assertCandidatePageSizes(fake.bookListSizes)
    }

    @Test
    fun `进度读写走本地存储 且类型为 KOMGA`() = runBlocking<Unit> {
        val src = source()
        assertEquals(SourceType.KOMGA, src.type)
        assertNull(src.readProgress(prefix + "/series/s1/book/b1"))
        src.writeProgress(prefix + "/series/s1/book/b1", 1, 2)
        assertEquals(1, src.readProgress(prefix + "/series/s1/book/b1")!!.pageIndex)
        assertEquals(2, src.readProgress(prefix + "/series/s1/book/b1")!!.totalPages)
    }

    @Test
    fun `打开书时以服务器进度定位 并写回本地`() = runBlocking<Unit> {
        val fake = api()
        val store = InMemoryProgressStore()
        val src = KomgaSource(api = fake, config = config, progressStore = store)
        val bookId = prefix + "/series/s1/book/b1"
        // 打开书先记录页数（2 页），服务器说读到第 2 页且未读完
        openedBook(src, bookId)
        fake.setServerProgress("b1", page = 2)

        val progress = src.readProgress(bookId)!!

        assertEquals("Komga 的 page 从 1 起，本地从 0 起", 1, progress.pageIndex)
        assertEquals(2, progress.totalPages)
        assertEquals("要写回本地，列表进度条与离线阅读才有值", 1, store.read(bookId)!!.pageIndex)
    }

    @Test
    fun `服务器标记读完时落在最后一页`() = runBlocking<Unit> {
        val fake = api()
        val src = source(fake)
        val bookId = prefix + "/series/s1/book/b1"
        openedBook(src, bookId)   // 2 页
        fake.setServerProgress("b1", page = 2, completed = true)

        val progress = src.readProgress(bookId)!!

        assertTrue("读完后进度条要满格红", progress.isCompleted)
        assertEquals(1, progress.pageIndex)
    }

    @Test
    fun `服务器没有记录时用本地进度`() = runBlocking<Unit> {
        val store = InMemoryProgressStore()
        val src = KomgaSource(api = api(), config = config, progressStore = store)
        val bookId = prefix + "/series/s1/book/b1"
        store.write(bookId, pageIndex = 1, totalPages = 2)

        assertEquals("服务器没记录不能把本地进度清掉", 1, src.readProgress(bookId)!!.pageIndex)
    }

    @Test
    fun `服务器进度比本地旧时不回退阅读位置`() = runBlocking<Unit> {
        val fake = api()
        val store = InMemoryProgressStore()
        val src = KomgaSource(api = fake, config = config, progressStore = store)
        val bookId = prefix + "/series/s1/book/b1"
        store.write(bookId, pageIndex = 5, totalPages = 10)
        fake.setServerProgress("b1", page = 2)   // 服务器上还是旧值（例如上次回传失败过）

        assertEquals("要取更靠后的那个", 5, src.readProgress(bookId)!!.pageIndex)
    }

    @Test
    fun `有未回传的进度时以它定位并补传 不被服务器旧值覆盖`() = runBlocking<Unit> {
        val fake = api()
        val store = InMemoryProgressStore()
        val src = KomgaSource(api = fake, config = config, progressStore = store)
        val bookId = prefix + "/series/s1/book/b1"
        openedBook(src, bookId)   // 10 页（fixture 里 b1 两页，这里用 b10 更明确）
        val tenPageBook = prefix + "/series/s1/book/b10"
        fake.setServerProgress("b10", page = 2)
        store.write(tenPageBook, pageIndex = 8, totalPages = 10)

        // 先制造一次回传失败（待补传 = 第 9 页）
        fake.failWrites = true
        src.writeProgress(tenPageBook, pageIndex = 8, totalPages = 10)
        // 网络恢复后打开这本书：应以「待补传的第 9 页」定位，并把服务器补齐
        fake.failWrites = false
        fake.setServerProgress("b10", page = 2)

        val progress = src.readProgress(tenPageBook)!!

        assertEquals("以本地待补传值为准，不被服务器旧值拉回", 8, progress.pageIndex)
        assertEquals("补传后服务器应看到第 9 页", 9, fake.serverProgressOf("b10")!!.page)
    }

    @Test
    fun `书列表里带服务器进度时并入本地 列表即可见跨端进度`() = runBlocking<Unit> {
        val fake = api()
        val store = InMemoryProgressStore()
        val src = KomgaSource(api = fake, config = config, progressStore = store)
        fake.setServerProgress("b2", page = 2, completed = true)   // b2 共 2 页 → 读完

        src.listEntries(prefix + "/series/s1", SortMode.NAME)

        val stored = store.read(prefix + "/series/s1/book/b2")!!
        assertEquals(2, stored.totalPages)
        assertTrue("服务器读完要显示成本地读完", stored.isCompleted)
    }

    @Test
    fun `阅读中回传页码 服务器按 1 起`() = runBlocking<Unit> {
        val fake = api()
        val src = source(fake)
        val bookId = prefix + "/series/s1/book/b1"

        src.writeProgress(bookId, pageIndex = 0, totalPages = 2)
        assertEquals("b1", fake.progressWrites.last().first)
        assertEquals("回传要按 1 起", 1, fake.progressWrites.last().second.page)
        assertTrue(!fake.progressWrites.last().second.completed)

        src.writeProgress(bookId, pageIndex = 1, totalPages = 2)
        assertEquals(2, fake.progressWrites.last().second.page)
        assertTrue("最后一页要标记读完", fake.progressWrites.last().second.completed)
    }

    @Test
    fun `回传失败不阻塞阅读 本地照常保存 下次保存补传`() = runBlocking<Unit> {
        val fake = api()
        val store = InMemoryProgressStore()
        val src = KomgaSource(api = fake, config = config, progressStore = store)
        val bookId = prefix + "/series/s1/book/b1"
        fake.failWrites = true

        // 回传失败：不抛异常（阅读不能被打断），本地已有进度
        src.writeProgress(bookId, pageIndex = 1, totalPages = 2)
        assertEquals(1, store.read(bookId)!!.pageIndex)
        assertTrue("失败过所以要补传", fake.progressWrites.isEmpty())

        // 网络恢复：下一次保存先补传旧值，并把当前进度推上去（页码序列能区分两种实现）
        fake.failWrites = false
        src.writeProgress(bookId, pageIndex = 0, totalPages = 2)

        assertEquals("先补传旧值（2）再推当前值（1）", listOf(2, 1), fake.progressWrites.map { it.second.page })
        assertEquals("服务器最终是当前值", 1, fake.serverProgressOf("b1")!!.page)
        assertTrue(!fake.serverProgressOf("b1")!!.completed)
    }

    @Test
    fun `读取服务器进度失败时退回本地进度`() = runBlocking<Unit> {
        val fake = api()
        val src = source(fake)
        val bookId = prefix + "/series/s1/book/b1"
        src.writeProgress(bookId, pageIndex = 1, totalPages = 2)

        fake.alwaysFailWith(SocketTimeoutException("timed out"))
        val progress = src.readProgress(bookId)!!

        assertEquals("断网也要能继续阅读（用本地）", 1, progress.pageIndex)
    }

    @Test
    fun `无效容器或书 id 明确报错 不静默`() = runBlocking<Unit> {
        val src = source()
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { src.listEntries("http://other/series/s1", SortMode.NAME) }
        }
        assertEquals(
            "id 形状不对 ⇒ NotABook（不是异常）",
            BookOpenResult.NotABook,
            src.openBook("http://other/series/s1/book/b1"),
        )
    }

    @Test
    fun `传输失败冒泡为带原因的异常 不返回空列表`() = runBlocking<Unit> {
        val fake = api()
        val src = source(fake)
        fake.alwaysFailWith(SocketTimeoutException("timed out"))

        assertThrows(SocketTimeoutException::class.java) {
            runBlocking { src.listEntries(seriesCategory, SortMode.NAME) }
        }
    }
}
