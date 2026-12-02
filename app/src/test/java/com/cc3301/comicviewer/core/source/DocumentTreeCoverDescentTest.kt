package com.cc3301.comicviewer.core.source

import com.cc3301.comicviewer.core.source.fs.FileBackend
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 容器封面**逐级下取**的口径。
 *
 * 现象：`C/` 里只有 `A/`、`A/` 里只有 `B.cbz` —— 这种布局下 C 也要有封面。目标：**每一层**都按与单层目录同一套优先级取封面：
 * ① 本层图片 → ② 本层**首个**压缩包的首帧 → ③ 才下探子目录（名称序、深度优先、每层目录只列一次）。
 *
 * 可测性：规则本身在 `FsNode` 接缝上可测（见 `CoverDescentTest`：假后端 + 注入的「包内首页」取值器）；
 * 本用例走界面用的同一条通路 [Source.coverBytes]（四种布局各一条用例），
 * 并用共用的计数型后端 [CountingBackend]（与 ListEntriesPageCountTest 同一份，不再各写一份）钉住
 * 「每层目录只列一次」与「每层只开一个包」——只看封面字节相等证明不了没有多开包。
 *
 * 未覆盖（不可测部分及原因）：设备上的实际观感与 SMB/WebDAV 的耗时量级——本机没有真实 NAS/网盘；
 * 网络来源的每层往返次数由 DocumentTreeEnumerationPerformanceTest
 * 与 WebDavShelfTest 的传输层计数守护（不新增往返：下取只列目录，只是每层多一步「首个包首帧」）。
 */
class DocumentTreeCoverDescentTest {

    // ---------- 布局 ④：有图路径行为不变 ----------

    @Test
    fun `本层有图就用本层首图 本层的包不参与`() = runTest {
        val root = tempRoot("layer-image-wins")
        // 包名比图名靠前：优先级是「先图后包」，不是名称序
        writeCbz(File(root, "C/a1.cbz"), listOf("p1.jpg" to "cbz-frame"))
        writeBytes(File(root, "C/z.png"), "png-layer")

        val id = entryId(listingSource(root), listOf("C"))

        assertEquals("png-layer", String(coverSource(root).coverBytes(id)!!))
    }

    @Test
    fun `本层无图无包时逐级下取第一张图 第一个子目录命中即停`() = runTest {
        val root = tempRoot("descent-image")
        File(root, "C/空壳").mkdirs()
        File(root, "C/D/再下一层").mkdirs()
        writeBytes(File(root, "C/D/再下一层/only.jpg"), "deep-image")

        val id = entryId(listingSource(root), listOf("C"))

        assertEquals(
            // 名称自然序下拉丁字母段先于汉字段：先下探 D 就命中，空壳（排在其后）本用例走不到
            "名称序第一个子目录命中有图路径即停",
            "deep-image",
            String(coverSource(root).coverBytes(id)!!),
        )

        // 本层只有压缩包的容器：封面是该包首帧（同一层选择规则的另一分支）
        writeCbz(File(root, "P/B.cbz"), listOf("page1.jpg" to "b-p1", "page2.jpg" to "b-p2"))
        val packId = entryId(listingSource(root), listOf("P"))
        assertEquals("本层只有压缩包 ⇒ 封面取该包首帧", "b-p1", String(coverSource(root).coverBytes(packId)!!))
    }

    // ---------- 成本：每层目录只列一次、每层最多开一个包 ----------

    @Test
    fun `同层多个压缩包只开第一个`() = runTest {
        val backend = CountingBackend(tempRoot("opening-count-layer"))
        writeCbz(File(backend.rootDir, "C/a1.cbz"), listOf("p1.jpg" to "a1-p1"))
        writeCbz(File(backend.rootDir, "C/a2.cbz"), listOf("p1.jpg" to "a2-p1"))
        writeCbz(File(backend.rootDir, "C/a3.cbz"), listOf("p1.jpg" to "a3-p1"))
        val id = entryId(DocumentTreeSource(backend, InMemoryProgressStore()), listOf("C"))
        backend.resetCounters()

        val bytes = DocumentTreeSource(backend, InMemoryProgressStore()).coverBytes(id)

        assertEquals("a1-p1", String(bytes!!))
        assertEquals("只开名称序第一个包，同层其余包一个都不开", listOf("/C/a1.cbz"), backend.openedPaths.distinct())
        assertEquals("本层目录只列一次", mapOf("/C" to 1), backend.childrenCalls)
    }

    // ---------- 空目录 / 纯空壳 ----------

    @Test
    fun `空目录与纯空壳返回 null 不抛错`() = runTest {
        val root = tempRoot("empty")
        File(root, "空").mkdirs()
        File(root, "壳/内部").mkdirs()

        val listing = listingSource(root)
        val cover = coverSource(root)

        assertNull(cover.coverBytes(entryId(listing, listOf("空"))))
        assertNull(cover.coverBytes(entryId(listing, listOf("壳"))))
    }

    // ---------- fixture ----------

    private fun tempRoot(tag: String): File = Files.createTempDirectory("cover-descent-$tag").toFile()

    /** 列目录取真实 id 的实例（列表缓存是会话级的，用一个实例走完路径最省事） */
    private fun listingSource(root: File): DocumentTreeSource = newSource(root)

    /**
     * 取封面的实例：必须是**另一个**新实例——探测「这个子目录是不是书」时会把有图目录的首图记进缓存，
     * 从列过目录的实例取封面可能命中那条缓存而绕过逐级下取，证明不了这套规则。
     */
    private fun coverSource(root: File): DocumentTreeSource = newSource(root)

    private fun newSource(root: File): DocumentTreeSource =
        DocumentTreeSource(FileBackend(root), InMemoryProgressStore())

    /** 沿路径逐层列出取真实 id（id 由来源给出，用例不假设 id 的形状） */
    private suspend fun entryId(listing: Source, path: List<String>): String {
        var parent: String? = null
        var id: String? = null
        for (name in path) {
            id = listing.listEntries(parent, SortMode.NAME).first { it.name == name }.id
            parent = id
        }
        return id!!
    }

    private fun writeBytes(file: File, text: String) {
        file.parentFile?.mkdirs()
        file.writeBytes(text.toByteArray())
    }

    private fun writeCbz(file: File, entries: List<Pair<String, String>>) {
        file.parentFile?.mkdirs()
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }
}
