package com.cc3301.comicviewer.core.source.komga

import com.cc3301.comicviewer.core.source.remote.endpointParts

/**
 * Komga 节点 id 规则：id 同时是书 id、进度键与导航参数，必须
 * 1) 跨服务器/跨路径不碰撞；2) 自带系列信息，让「相邻书」不必再查一次接口。
 *
 * 形式：
 * - 系列：`komga-scheme://主机[:端口]/路径/../series/<seriesId>`
 * - 书　：`.../series/<seriesId>/book/<bookId>`
 * - 无系列的书：`.../book/<bookId>`
 * - 分类：`.../cat/<kind>`（kind ∈ collections/series/books/read）
 * - 分类根：`.../cat`（四入口那一屏，**本 app 造的地址**：只出现在存量会话落盘的返回路径里）
 * - 收藏：`.../collection/<collectionId>`
 *
 * **书 id 的形状（`.../series/<seriesId>/book/<bookId>`）不变**——它是存量阅读进度的键，
 * 改了就让用户读到一半的位置全丢；无系列的书、分类/收藏容器各自用新命名空间，
 * 不与既有两个命名空间碰撞（段数与首段都不同，既有解析因此不误认）。
 */
object KomgaIds {

    /** 连接级前缀（含 scheme，避免同主机 http/https 两条连接互串进度） */
    fun prefix(baseUrl: String): String = endpointParts(baseUrl).idPrefix("komga")

    fun seriesId(prefix: String, seriesId: String): String = prefix + SERIES + "/" + seriesId

    fun bookId(prefix: String, seriesId: String, bookId: String): String =
        prefix + SERIES + "/" + seriesId + BOOK + "/" + bookId

    /** 该 id 是否属于本连接（不同服务器的 id 互不认账） */
    fun belongsTo(prefix: String, id: String): Boolean = id.startsWith(prefix + "/")

    /** 从书 id 取出所属系列 id；格式不对返回 null */
    fun seriesOfBook(prefix: String, bookId: String): String? = segments(prefix, bookId)
        ?.takeIf { it.size == 4 && it[2] == BOOK_SEGMENT }
        ?.get(1)

    /** 从书 id 取出 Komga 的 bookId；格式不对返回 null */
    fun rawBookId(prefix: String, bookId: String): String? = segments(prefix, bookId)
        ?.takeIf { it.size == 4 && it[2] == BOOK_SEGMENT }
        ?.get(3)

    /**
     * 不属于任何系列的书：`.../book/<bookId>`。
     * 「书籍 / 阅读过」里服务器没回 `seriesId` 的书走这个命名空间（它本来就没有系列段）；
     * 两段且首段不是 series/cat/collection，因此既有的 [rawBookId] / [rawSeriesId] / [seriesOfBook]
     * 都不会误认它，存量进度键（4 段形式）一字不变。
     */
    fun standaloneBookId(prefix: String, bookId: String): String = prefix + BOOK + "/" + bookId

    /** 从「无系列书」id 取出 bookId；格式不对返回 null */
    fun rawStandaloneBookId(prefix: String, id: String): String? = segments(prefix, id)
        ?.takeIf { it.size == 2 && it[0] == BOOK_SEGMENT }
        ?.get(1)

    /**
     * 从**任一**书 id 取出 Komga 的 bookId：带系列的 4 段形式与无系列的
     * `.../book/<bookId>` 形式都认。打开书 / 读写服务器进度 / 取封面都走它，
     * 因此「没有系列的书」也能进入、能记录进度（不必先知道 seriesId）。
     */
    fun rawAnyBookId(prefix: String, id: String): String? =
        rawBookId(prefix, id) ?: rawStandaloneBookId(prefix, id)

    /** 从系列 id 取出 Komga 的 seriesId；格式不对返回 null */
    fun rawSeriesId(prefix: String, seriesId: String): String? = segments(prefix, seriesId)
        ?.takeIf { it.size == 2 && it[0] == SERIES_SEGMENT }
        ?.get(1)

    /** 分类容器：`.../cat/<kind>`，[kind] 取 [KomgaCategory.kind] */
    fun categoryId(prefix: String, kind: String): String = prefix + CATEGORY + "/" + kind

    /** 从分类容器 id 取出 kind；格式不对返回 null */
    fun rawCategory(prefix: String, containerId: String): String? = segments(prefix, containerId)
        ?.takeIf { it.size == 2 && it[0] == CATEGORY_SEGMENT }
        ?.get(1)

    /**
     * 分类根（四入口那一屏）：`.../cat`——**不是 Komga 的对象，是本 app 给那一屏的地址**。
     * 四入口那一屏现在由根容器（`containerId = null`）表达；这个地址只剩存量会话落盘的返回路径里带着，
     * 更新后启动恢复照旧打得开（spec 故事 55）。
     */
    fun categoryRootId(prefix: String): String = prefix + CATEGORY

    /** 是分类根吗（`.../cat` 本身，**不是** `.../cat/<kind>`） */
    fun isCategoryRoot(prefix: String, containerId: String): Boolean = containerId == categoryRootId(prefix)

    /** 收藏容器：`.../collection/<collectionId>` */
    fun collectionId(prefix: String, collectionId: String): String = prefix + COLLECTION + "/" + collectionId

    /** 从收藏容器 id 取出 collectionId；格式不对返回 null */
    fun rawCollectionId(prefix: String, containerId: String): String? = segments(prefix, containerId)
        ?.takeIf { it.size == 2 && it[0] == COLLECTION_SEGMENT }
        ?.get(1)

    /** 去掉前缀后的段列表；不属于本连接返回 null */
    private fun segments(prefix: String, id: String): List<String>? {
        if (!belongsTo(prefix, id)) return null
        return id.removePrefix(prefix + "/").split('/')
    }

    private const val SERIES = "/series"
    private const val BOOK = "/book"
    private const val SERIES_SEGMENT = "series"
    private const val BOOK_SEGMENT = "book"
    private const val CATEGORY = "/cat"
    private const val CATEGORY_SEGMENT = "cat"
    private const val COLLECTION = "/collection"
    private const val COLLECTION_SEGMENT = "collection"
}
