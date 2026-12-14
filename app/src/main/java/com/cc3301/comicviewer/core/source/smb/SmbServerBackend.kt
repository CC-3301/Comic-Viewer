package com.cc3301.comicviewer.core.source.smb

import com.cc3301.comicviewer.core.source.fs.FsBackend
import com.cc3301.comicviewer.core.source.fs.FsNode
import com.cc3301.comicviewer.core.source.zip.RandomAccessBytes

/**
 * 路径留空的 SMB 连接：根 = 服务器根，进入后先列共享（隐藏共享 `$` 不列），
 * 点共享再进入该共享的文件树（按需为每个共享建一条传输）。
 *
 * 共享内仍复用 [SmbBackend]：节点 id 与路径口径不变（`smb://主机[:端口]/共享名/…`），
 * 浏览/排序/封面/进度/压缩包能力与单共享连接完全一致。
 */
class SmbServerBackend(
    private val config: SmbConnectionConfig,
    private val listShares: () -> List<String>,
    private val openShare: (String) -> SmbTransport,
) : FsBackend, AutoCloseable {

    /** 服务器根节点的来源内 id：`smb://主机[:端口]`（不带共享） */
    private val rootId: String = "smb://" + SmbConnectionConfig.hostWithPort(config.host, config.port)

    /** 每个共享一条 [SmbBackend]（各自的传输/会话）；首次进入该共享时创建，关闭来源时一起关 */
    private val shareBackends = mutableMapOf<String, SmbBackend>()

    override val root: FsNode = SmbServerRootNode(
        backend = this,
        id = rootId,
        name = SmbConnectionConfig.formatAddress(config.host, config.port, config.portExplicit),
    )

    /** 服务器根的子项：共享名（过滤 `$` 管理共享，按名称排序）；此时不建任何共享会话 */
    internal fun shareChildren(): List<FsNode> =
        listShares()
            .filterNot { it.endsWith("$") }
            .sorted()
            .map { SmbShareRefNode(this, it) }

    override fun resolve(id: String): FsNode? {
        if (id == rootId) return root
        val route = routeOf(id) ?: return null
        return if (route.path == SmbPaths.ROOT) {
            SmbShareRefNode(this, route.share)
        } else {
            shareBackend(route.share).resolve(id)
        }
    }

    override fun nodeFor(id: String, isDirectory: Boolean, lastModifiedMs: Long?): FsNode? {
        if (id == rootId) return root
        val route = routeOf(id) ?: return null
        return if (route.path == SmbPaths.ROOT) {
            SmbShareRefNode(this, route.share)
        } else {
            shareBackend(route.share).nodeFor(id, isDirectory, lastModifiedMs)
        }
    }

    /** 某共享的文件树根：首次取用时建连（列共享本身不建会话） */
    internal fun shareRoot(share: String): FsNode = shareBackend(share).root

    override fun close() {
        synchronized(shareBackends) {
            shareBackends.values.forEach { it.close() }
            shareBackends.clear()
        }
    }

    /** 取（或首次建立）某共享的文件树；建连失败由 [SmbBackend] 关掉半截传输后上抛 */
    private fun shareBackend(share: String): SmbBackend = synchronized(shareBackends) {
        shareBackends.getOrPut(share) {
            val shareConfig = config.copy(share = share, rootPath = "")
            SmbBackend(openShare(share), shareConfig)
        }
    }

    /** `smb://主机[:端口]/共享名[/共享内路径]` → 共享名 + 共享内规范路径；不在本来源下返回 null */
    private fun routeOf(id: String): Route? {
        if (!id.startsWith(rootId + "/")) return null
        val rest = id.removePrefix(rootId + "/")
        val share = rest.substringBefore('/')
        if (share.isEmpty()) return null
        return Route(share, SmbPaths.normalize("/" + rest.substringAfter('/', "")))
    }

    private data class Route(val share: String, val path: String)
}

/** 服务器根节点：只负责列出共享；父级为空（返回时为连接列表） */
private class SmbServerRootNode(
    private val backend: SmbServerBackend,
    override val id: String,
    override val name: String,
) : FsNode {
    override val isDirectory: Boolean = true
    override val lastModifiedMs: Long? = null
    override val imageUri: String get() = id

    override fun children(): List<FsNode> = backend.shareChildren()

    override fun parent(): FsNode? = null

    override fun readBytes(): ByteArray = throw UnsupportedOperationException("SMB 服务器根不是文件")

    override fun openRandomAccess(): RandomAccessBytes =
        throw UnsupportedOperationException("SMB 服务器根不是文件")
}

/** 服务器根下的一项共享：列根时只是名字，真正进入（取子项/读文件）时才为该共享建连 */
private class SmbShareRefNode(
    private val backend: SmbServerBackend,
    private val share: String,
) : FsNode {
    override val id: String = backend.root.id + "/" + share
    override val name: String get() = share
    override val isDirectory: Boolean = true
    override val lastModifiedMs: Long? = null
    override val imageUri: String get() = id

    override fun children(): List<FsNode> = backend.shareRoot(share).children()

    override fun parent(): FsNode? = backend.root

    override fun readBytes(): ByteArray = backend.shareRoot(share).readBytes()

    override fun openRandomAccess(): RandomAccessBytes = backend.shareRoot(share).openRandomAccess()
}
