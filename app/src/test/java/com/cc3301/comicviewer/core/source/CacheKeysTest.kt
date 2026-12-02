package com.cc3301.comicviewer.core.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 键与落盘文件名的当前格式：封面缓存文件、列表快照文件，以及「不同键不能撞」的判据。
 */
class CacheKeysTest {

    @Test
    fun `条目自身 mtime 变了就换键（封面失效判据）`() {
        assertNotEquals(CacheKeys.coverBytes("book-1", 1L), CacheKeys.coverBytes("book-1", 2L))
        assertNotEquals(CacheKeys.archiveEntries("book-1", 1L), CacheKeys.archiveEntries("book-1", null))
    }

    @Test
    fun `落盘文件名与格式一致`() {
        assertEquals("cbz_cover_c8d8d674_1700000000000.img", CacheKeys.coverCacheFileName("root/a", 1_700_000_000_000L))
        assertEquals("cbz_cover_c8d8d674_0.img", CacheKeys.coverCacheFileName("root/a", null))
        assertEquals("cbz_cover_c8d8d674_", CacheKeys.coverCacheFilePrefix("root/a"))
        assertEquals("conn7_4813494d137e1631bba301d5acab6e7b.txt", CacheKeys.listingSnapshotFileName(7L, "root"))
        assertEquals("conn7_", CacheKeys.listingSnapshotConnectionPrefix(7L))
        assertTrue(CacheKeys.isListingSnapshotFile("conn7_4813494d137e1631bba301d5acab6e7b.txt"))
        assertFalse(CacheKeys.isListingSnapshotFile("listing1234567.tmp"))
    }

    @Test
    fun `封面文件判据只认当前命名、排除写入中途的临时文件`() {
        assertTrue(CacheKeys.isCoverCacheFileOf("cbz_cover_c8d8d674_1700000000000.img", "root/a"))
        assertFalse(CacheKeys.isCoverCacheFileOf("cbz_cover_c8d8d674_1700000000000987654321.tmp", "root/a"))
        assertFalse(CacheKeys.isCoverCacheFileOf("cbz_cover_c8d8d674_1700000000000.img", "root/b"))
    }


    @Test
    fun `列表快照按连接与容器分键（快照失效判据）`() {
        assertEquals(
            CacheKeys.listingSnapshotFileName(7L, "root"),
            CacheKeys.listingSnapshotFileName(7L, "root"),
        )
        assertNotEquals(
            CacheKeys.listingSnapshotFileName(7L, "root"),
            CacheKeys.listingSnapshotFileName(7L, "root/a"),
        )
        assertNotEquals(
            CacheKeys.listingSnapshotFileName(7L, "root"),
            CacheKeys.listingSnapshotFileName(8L, "root"),
        )
    }

    @Test
    fun `Komga 会话内列表键是容器加排序`() {
        assertEquals("|NAME", CacheKeys.komgaListing(null, SortMode.NAME))
        assertEquals("c|RELEASE_TIME", CacheKeys.komgaListing("c", SortMode.RELEASE_TIME))
        assertEquals("c|", CacheKeys.komgaListingPrefix("c"))
        assertNotEquals(
            CacheKeys.komgaListing("c", SortMode.NAME),
            CacheKeys.komgaListing("c", SortMode.MODIFIED_TIME),
        )
    }

    @Test
    fun `页面内存键分得清全宽页与预览缩略图`() {
        assertTrue(
            "按宽度键（@数字）：占页数名额的全宽页",
            CacheKeys.isFullPageMemoryKey(CacheKeys.pageMemory("book-1", 3, 448)),
        )
        assertTrue(
            "书 id 自己带 @ 和 h 也不影响：判据只认键尾",
            CacheKeys.isFullPageMemoryKey(CacheKeys.pageMemory("a@h9", 3, 448)),
        )
        assertFalse(
            "按高度键（@h数字）：预览缩略图，不占页数名额",
            CacheKeys.isFullPageMemoryKey(CacheKeys.pageMemoryByHeight("book-1", 3, 512)),
        )
        assertFalse("没有键尾数字的不算", CacheKeys.isFullPageMemoryKey("book-1#3@h"))
    }

}
