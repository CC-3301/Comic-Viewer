package com.cc3301.comicviewer.core.source

import com.cc3301.comicviewer.core.source.fs.FileBackend
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 容器内容选择：打开一个容器**不再递归拍平**。
 *
 * 现象：A 里有 B、C（各 10/20 页），打开 A 得到 30 页；100+ 本 1000+ 页的库打开就加载上千页。
 * 目标形态：容器只给出**自己这一层**的条目——子目录与压缩包在浏览列表里各是一条独立条目
 * （点一个读一个、各自是一本），本层图片各自也是条目（点一张 = 从该张连读本层其余图片）。
 *
 * 判定口径**只有一处**：[dirContentsOf]（本层图片 / 子目录 / 压缩包三分区 + `isBook`），
 * 浏览列表 [DocumentTreeSource.listEntries] 与页序列装配共用它（因此不会有两套口径）；
 * **打开容器只读本层图片、不并入下级**（`pagesOfBook` 的目录分支——因此本层有图的容器直接打开也能读）。
 * 本文件钉文件源上的端到端页数。
 *
 * 压缩包（CBZ/ZIP）内部**保持全深度收集**（`isArchiveImageEntry` 不看层级）：包内套一层书名目录
 * （`A.cbz/书名/001.jpg`）是常见布局，只取顶层会让真实压缩包变成 0 页。压缩包内部分卷不在收集范围。
 *
 * 不覆盖（不可测部分及原因）：空态的**渲染**本身——阅读器的 `pageCount == 0` 分支（「此书没有可显示的页面」）
 * 与浏览列表的「此目录没有内容」都在 Compose 组合里，本仓库没有 Compose UI 测试基建
 * （先例：`ReaderSwapNavTest`/`ReaderNeighborsWarmupTest` 的同类声明）；这里钉的是它们的**输入条件**
 * （空压缩包 → 0 页句柄；本层无可见条目 → 空列表），渲染那一行由设备验收清单覆盖。
 */
class DocumentTreeContainerContentsTest {

    // ---------- 文件源端到端：打开的页数只与本层有关 ----------

    @Test
    fun `容器只含压缩包：压缩包各自是一本书 不并入父层`() = runTest {
        val root = tempRoot("container-archives")
        writeCbz(File(root, "A/B.cbz"), *imageNames(1..10))
        writeCbz(File(root, "A/C.cbz"), *imageNames(11..30))
        val source = source(root)

        val a = source.listEntries(null, SortMode.NAME).single()
        assertFalse("只含压缩包 ⇒ 容器", a.isBook)

        val entries = source.listEntries(a.id, SortMode.NAME)
        assertEquals(listOf("B.cbz", "C.cbz"), entries.map { it.name })
        assertTrue("压缩包条目仍是书", entries.all { it.isBook })
        assertEquals(10, openedBook(source, entries.first { it.name == "B.cbz" }.id).pageCount)
        assertEquals(20, openedBook(source, entries.first { it.name == "C.cbz" }.id).pageCount)
        assertEquals(
            "维护者现象「打开 A = B+C 30 页」必须不可达：容器不是一本书",
            BookOpenResult.NotABook,
            source.openBook(a.id),
        )
        assertEquals("越界/已删的引用同样不是书（不抛异常）", BookOpenResult.NotABook, source.openBook(a.id + "/nope"))
    }

    @Test
    fun `本层图片加子目录：本层图片各自可读 子目录条目可选`() = runTest {
        val root = tempRoot("container-images-and-dirs")
        writeImages(File(root, "A"), "cover", 2, filePrefix = "cover")
        writeImages(File(root, "A/B"), "b", 10)
        writeImages(File(root, "A/C"), "c", 20)
        val source = source(root)

        val a = source.listEntries(null, SortMode.NAME).single()
        assertFalse("本层有子目录 ⇒ A 是容器（点 A 进浏览列表，不直接进阅读器）", a.isBook)

        val entries = source.listEntries(a.id, SortMode.NAME)
        assertEquals(
            listOf("B", "C", "cover001.jpg", "cover002.jpg"),
            entries.map { it.name },
        )
        val firstImage = entries.first { it.name == "cover001.jpg" }
        val secondImage = entries.first { it.name == "cover002.jpg" }
        assertEquals("本层图片可读：从该张连读到本层末图", 2, openedBook(source, firstImage.id).pageCount)
        assertEquals(1, openedBook(source, secondImage.id).pageCount)
        assertEquals("子目录条目可选，且各自是本层读数", 10, openedBook(source, entries.first { it.name == "B" }.id).pageCount)
        assertEquals(20, openedBook(source, entries.first { it.name == "C" }.id).pageCount)
    }

    @Test
    fun `本层图片加压缩包：目录是容器 压缩包是独立的一本`() = runTest {
        val root = tempRoot("container-images-and-archive")
        File(root, "A").mkdirs()
        File(root, "A/cover.jpg").writeBytes("cover".toByteArray())
        writeCbz(File(root, "A/bonus.cbz"), *imageNames(1..3))
        val source = source(root)

        val a = source.listEntries(null, SortMode.NAME).single()
        assertFalse("本层有压缩包 ⇒ 容器（压缩包不再被并入这一本，也不悄悄丢掉）", a.isBook)

        val entries = source.listEntries(a.id, SortMode.NAME)
        assertEquals(listOf("bonus.cbz", "cover.jpg"), entries.map { it.name })
        assertEquals("压缩包是独立的一本", 3, openedBook(source, entries.first { it.name == "bonus.cbz" }.id).pageCount)
        // 直接打开这个目录（既有的「目录本层图片可读」口径）：只读本层图片，不并入压缩包
        assertEquals(1, openedBook(source, a.id).pageCount)
    }

    @Test
    fun `容器里点一张图片条目：落点走这本书自己的进度行`() = runTest {
        val root = tempRoot("container-image-entry")
        writeImages(File(root, "A"), "cover", 5, filePrefix = "cover")
        writeImages(File(root, "A/B"), "b", 10)
        val source = source(root)
        val a = source.listEntries(null, SortMode.NAME).single()

        val third = source.listEntries(a.id, SortMode.NAME).first { it.name == "cover003.jpg" }
        // 图片条目的 id 就是那张图片节点自己的 id（不是容器 id）：打开时 pagesOfBook 走 isImageFile 分支，
        // 从该图连读到本层末图；落点与进度都记在这张图自己的键下（openBookAtLanding → readProgress(bookId)）
        assertEquals(File(root, "A/cover003.jpg").absolutePath, third.id)
        source.writeProgress(third.id, 1, 3)
        val opening = openedLanding(source, third.id, alwaysFirstPage = false)

        assertEquals("从该图连读到本层末图共 3 页", 3, opening.handle.pageCount)
        assertEquals("落点 = 这张图自己的进度（与本层其他图、与容器 id 都无关）", 1, opening.startIndex)
    }

    @Test
    fun `100+ 个压缩包的目录：只列本层 枚举不开包 点一个读一个`() = runTest {
        // 100 个包 × 10 页 = 1000 页：容器只列本层条目，不为页数逐包开包
        val root = tempRoot("container-many-archives")
        (1..100).forEach { i -> writeCbz(File(root, "A/b%03d.cbz".format(i)), *imageNames(1..10)) }
        val backend = CountingBackend(root)
        val source = DocumentTreeSource(backend, InMemoryProgressStore())

        val a = source.listEntries(null, SortMode.NAME).single()
        assertFalse("只含压缩包 ⇒ 容器", a.isBook)

        backend.resetCounters()
        val entries = source.listEntries(a.id, SortMode.NAME)
        assertEquals("只列出这一层的 100 个条目", 100, entries.size)
        assertTrue(entries.all { it.isBook })
        assertTrue("枚举期不给页数（票 #36）", entries.all { it.pageCount == null })
        assertEquals("列本层 1 次：不为页数逐包开包", mapOf("/A" to 1), backend.childrenCalls)
        assertEquals("枚举期一个字节都不读", emptyList<String>(), backend.readPaths)
        assertEquals(
            "打开 A 不会产出 1000 页（容器不是一本书）",
            BookOpenResult.NotABook,
            source.openBook(a.id),
        )
        assertEquals("点一个只读那一个的 10 页", 10, openedBook(source, entries.first().id).pageCount)
    }

    @Test
    fun `A 里直接放 100+ 个子目录：进入 A 只列出这些条目 不产出上千页`() = runTest {
        // 子目录变体（「100+ 本、1000+ 页」的另一种布局）：100 个书目录 × 10 页 = 1000 页。
        val root = tempRoot("container-many-subdirs")
        (1..100).forEach { i -> writeImages(File(root, "A/B%03d".format(i)), "b$i", 10) }
        val source = source(root)

        val a = source.listEntries(null, SortMode.NAME).single()
        assertFalse("本层只有子目录 ⇒ 容器", a.isBook)

        val entries = source.listEntries(a.id, SortMode.NAME)
        assertEquals("条目数 = 子目录数", 100, entries.size)
        assertTrue(entries.all { it.isBook })
        assertTrue("枚举期不给页数（票 #36）", entries.all { it.pageCount == null })
        assertEquals(
            "进入 A 不会产出 1000 页（容器不是一本书）",
            BookOpenResult.NotABook,
            source.openBook(a.id),
        )
        assertEquals("点一个只读那一个的 10 页", 10, openedBook(source, entries.first().id).pageCount)
    }

    @Test
    fun `100+ 个子目录的容器：每层只列一次 不递归下探`() = runTest {
        // 「打开动作在有限时间内完成」：代价 = 本层一次列目录 + 逐子目录一次探测（并发上限见 SUBDIR_PROBE_LIMIT），
        // 与子目录数量线性、与下层书目数/总页数无关；`childrenCalls` 就是列目录往返计数。
        val kids = (0 until 120).map { i ->
            fakeDir("root/A/B%03d".format(i)).apply { add(fakeFile("root/A/B%03d/001.jpg".format(i))) }
        }
        val a = fakeDir("root/A").apply { add(*kids.toTypedArray()) }
        val source = DocumentTreeSource(FakeTreeBackend(fakeDir("root").add(a)), InMemoryProgressStore())

        val entry = source.listEntries(null, SortMode.NAME).single()
        assertFalse("本层只有子目录 ⇒ 容器", entry.isBook)
        assertEquals(120, source.listEntries(entry.id, SortMode.NAME).size)
        assertEquals("父层探测 1 次 + 列本层 1 次：不再往下递归", 2, a.childrenCalls)
        assertTrue("每个子目录只探测 1 次，不逐级下探", kids.all { it.childrenCalls == 1 })
        source.listEntries(entry.id, SortMode.NAME)
        assertEquals("二次进入仍真列一次本层目录，但子目录一个都不重探", 3, a.childrenCalls)
        assertTrue("子目录仍是各自只探测 1 次", kids.all { it.childrenCalls == 1 })
    }

    @Test
    fun `压缩包内嵌套目录仍全深度收集`() = runTest {
        // 按 2026-09-20 收窄后的口径：
        // **压缩包内部保持全深度收集，属有意保留** —— 真实 CBZ 常在包内套一层书名目录（A.cbz/书名/001.jpg），
        // 包内只取顶层会让真实压缩包变 0 页。这里只禁「压缩包被父目录并入」，包内分卷不在收集范围。
        val root = tempRoot("archive-nested")
        writeCbz(
            File(root, "A.cbz"),
            *imageNames(1..10, "书名"),
            *imageNames(11..30, "书名/vol2"),
        )
        val source = source(root)

        val book = source.listEntries(null, SortMode.NAME).single()

        assertTrue("压缩包文件始终是一本书", book.isBook)
        assertEquals(
            "包内套一层书名目录是常见布局：只取顶层会让真实压缩包变 0 页，因此包内保持全深度收集",
            30,
            openedBook(source, book.id).pageCount,
        )
    }

    @Test
    fun `包内没有图片的压缩包是 0 页的书 交给阅读器显示中文空态`() = runTest {
        val root = tempRoot("archive-no-images")
        writeCbz(File(root, "A.cbz"), "readme.txt")
        val source = source(root)

        val book = source.listEntries(null, SortMode.NAME).single()

        assertTrue("压缩包不看内容就算书（枚举期不读包内条目，票 #36）", book.isBook)
        assertEquals("打开得到 0 页：阅读器的 `pageCount == 0` 分支给出中文空态，不是一直转圈", 0, openedBook(source, book.id).pageCount)
    }

    // ---------- helper ----------

    private fun source(root: File): DocumentTreeSource =
        DocumentTreeSource(FileBackend(root), InMemoryProgressStore())

    private fun tempRoot(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    private fun writeImages(dir: File, chapter: String, count: Int, filePrefix: String = "p") {
        dir.mkdirs()
        (1..count).forEach { i ->
            File(dir, "$filePrefix%03d.jpg".format(i)).writeBytes("$chapter-$i".toByteArray())
        }
    }

    private fun imageNames(range: IntRange, prefix: String = ""): Array<String> =
        range.map { i -> (if (prefix.isEmpty()) "" else "$prefix/") + "p%03d.jpg".format(i) }.toTypedArray()

    private fun writeCbz(file: File, vararg entries: String) {
        file.parentFile?.mkdirs()
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { name ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(("zip-$name").toByteArray())
                zip.closeEntry()
            }
        }
    }
}
