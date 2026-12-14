package com.cc3301.comicviewer.core.source.smb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 路径留空的 SMB 来源：根 = 服务器根，先列共享，再按共享进入文件树。
 * 传输层用文件系统伪装（[FakeSmbTransport]），共享枚举用假实现。
 */
class SmbServerBackendTest {

    private fun tempRoot(): File = Files.createTempDirectory("smb-server").toFile().apply {
        File(this, "comics/manga").mkdirs()
        File(this, "music").mkdirs()
    }

    private fun serverBackend(
        root: File,
        config: SmbConnectionConfig = SmbConnectionConfig(host = "nas", share = ""),
        shares: List<String> = listOf("music", "IPC$", "comics"),
        opened: MutableList<FakeSmbTransport> = mutableListOf(),
    ): SmbServerBackend = SmbServerBackend(
        config = config,
        listShares = { shares },
        openShare = { share ->
            FakeSmbTransport(File(root, share), config.host, share).also { opened += it }
        },
    )

    @Test
    fun `服务器根列共享 过滤管理共享并按名称排序`() {
        val backend = serverBackend(tempRoot())

        assertEquals("smb://nas", backend.root.id)
        assertEquals("nas", backend.root.name)
        assertTrue(backend.root.isDirectory)
        assertNull(backend.root.parent())

        val children = backend.root.children()
        assertEquals(listOf("comics", "music"), children.map { it.name })
        assertEquals(listOf("smb://nas/comics", "smb://nas/music"), children.map { it.id })
    }

    @Test
    fun `共享内节点可解析 节点 id 前缀带共享`() {
        val backend = serverBackend(tempRoot())

        val shareRoot = backend.resolve("smb://nas/comics")!!
        assertEquals("smb://nas/comics", shareRoot.id)
        assertEquals("comics", shareRoot.name)

        val manga = backend.resolve("smb://nas/comics/manga")!!
        assertEquals("smb://nas/comics/manga", manga.id)
        assertEquals("manga", manga.name)
        assertTrue(manga.isDirectory)

        // 服务器根自身与越界 id
        assertEquals("smb://nas", backend.resolve("smb://nas")!!.id)
        assertNull(backend.resolve("smb://nas2/comics"))
        assertNull(backend.resolve("smb://other/comics"))
    }

    @Test
    fun `按已知元数据取共享根与深层节点都不发 stat`() {
        val backend = serverBackend(tempRoot())

        assertEquals("smb://nas/comics", backend.nodeFor("smb://nas/comics", true, null)!!.id)
        val manga = backend.nodeFor("smb://nas/comics/manga", true, 123L)!!
        assertEquals("smb://nas/comics/manga", manga.id)
        assertEquals(123L, manga.lastModifiedMs)
    }

    @Test
    fun `非默认端口进服务器根与共享节点 id`() {
        val root = tempRoot()
        val config = SmbConnectionConfig(host = "192.0.2.10", share = "", port = 1445)
        val backend = serverBackend(root, config)

        assertEquals("smb://192.0.2.10:1445", backend.root.id)
        assertEquals(
            listOf("smb://192.0.2.10:1445/comics", "smb://192.0.2.10:1445/music"),
            backend.root.children().map { it.id },
        )
        assertEquals(
            "smb://192.0.2.10:1445/comics/manga",
            backend.resolve("smb://192.0.2.10:1445/comics/manga")!!.id,
        )
    }

    @Test
    fun `关闭来源会关掉已建立的共享传输`() {
        val opened = mutableListOf<FakeSmbTransport>()
        val backend = serverBackend(tempRoot(), opened = opened)
        backend.root.children()
        backend.resolve("smb://nas/comics/manga")

        backend.close()

        assertTrue(opened.isNotEmpty())
        assertTrue(opened.all { it.closed })
    }
}
