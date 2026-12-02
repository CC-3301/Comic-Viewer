package com.cc3301.comicviewer.core.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 进度展示与打开定位纯函数（含条目进度条门控） */
class ProgressMathTest {

    private fun progress(pageIndex: Int, totalPages: Int) =
        ReadingProgress(pageIndex, totalPages, updatedAtMs = 0L)

    // ---------- displayFraction / isCompleted ----------

    @Test
    fun `进度填充与读完判定`() {
        // 表驱动：每行 = 页码 / 总页数 / 期望填充 / 期望读完；null 表示该行原先不判填充
        val rows = listOf(
            listOf(0, 10, 0.1f, false),
            listOf(5, 10, 0.6f, false),
            listOf(9, 10, 1.0f, true),
            listOf(0, 1, 1.0f, true),
            listOf(15, 10, 1.0f, true),
        )
        rows.forEach { row ->
            val page = row[0] as Int
            val total = row[1] as Int
            val p = progress(page, total)
            assertEquals("第 $page 页 / 共 $total 页：填充比例", row[2] as Float, p.displayFraction, 0.0001f)
            assertEquals("第 $page 页 / 共 $total 页：读完判定", row[3] as Boolean, p.isCompleted)
        }
        // 总页数为 0：只判读完，不判填充（原始口径）
        assertTrue(progress(0, 0).isCompleted)
    }

    // ---------- progressForEntry（列表/柜内进度条门控，spec 故事 16/45） ----------

    private fun book(id: String = "b") = BrowseEntry(id, id, isBook = true, coverUri = null)

    private fun container(id: String = "d") = BrowseEntry(id, id, isBook = false, coverUri = null)

    @Test
    fun `书条目已读显示进度条`() {
        assertEquals(progress(2, 5), progressForEntry(book(), progress(2, 5)))
    }

    @Test
    fun `容器有进度行也不显示进度条`() {
        assertNull("文件夹与系列不存在「读到第几页」", progressForEntry(container(), progress(2, 5)))
    }

    @Test
    fun `书条目未读不显示进度条`() {
        assertNull(progressForEntry(book(), null))
        assertNull(progressForEntry(container(), null))
    }

    // ---------- openStartIndex（始终从第一页打开） ----------

    @Test
    fun `开关开启无视已有进度固定第1页`() {
        assertEquals(0, openStartIndex(progress(7, 10), alwaysFirstPage = true, pageCount = 10))
        assertEquals(0, openStartIndex(null, alwaysFirstPage = true, pageCount = 10))
    }

    @Test
    fun `开关关闭未读返回0`() {
        assertEquals(0, openStartIndex(null, alwaysFirstPage = false, pageCount = 10))
    }

    @Test
    fun `开关关闭时定位到上次页码`() {
        assertEquals(5, openStartIndex(progress(5, 10), alwaysFirstPage = false, pageCount = 10))
    }

    @Test
    fun `开关关闭越界进度钳制到末页`() {
        assertEquals(9, openStartIndex(progress(12, 10), alwaysFirstPage = false, pageCount = 10))
    }
}
