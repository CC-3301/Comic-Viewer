package com.cc3301.comicviewer.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 阅读页外壳的指针判据（spec §指针自动隐藏）：开关打开、且本页正在加载（书还没落地、也没有打开失败）时
 * 外壳挂无图标；打开失败界面要留光标（错误提示与重试要能点），正文落地后的隐藏由正文那一层自己接管。
 */
class ReaderEntryPointerTest {

    @Test
    fun `开关打开且正在加载时 外壳隐藏指针`() {
        assertTrue(readerShellHidesPointer(enterHidesPointer = true, opened = false, failed = false))
    }

    @Test
    fun `开关关闭时 外壳不隐藏指针`() {
        assertFalse(readerShellHidesPointer(enterHidesPointer = false, opened = false, failed = false))
    }

    @Test
    fun `打开失败时 外壳不隐藏指针`() {
        assertFalse(readerShellHidesPointer(enterHidesPointer = true, opened = false, failed = true))
    }

    @Test
    fun `书已落地时 外壳不隐藏指针`() {
        assertFalse(readerShellHidesPointer(enterHidesPointer = true, opened = true, failed = false))
    }
}
