package com.cc3301.comicviewer.core.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「进入即隐藏」在加载层的判据（spec §指针自动隐藏「进入即隐藏」）。
 *
 * 加载层是进入阅读页到书落地之间的黑底，也是除正文根容器外唯一允许挂指针图标的地方。
 * 本文件钉两件事：本页处在哪一种情形（[readerEntryPhase]）、加载层是否挂无图标
 * （[readerLoadingLayerHidesPointer]）；隐藏本身的手法由 [PointerAutoHide.onEnterReader] 承担。
 */
class PointerEntryHideTest {

    @Test
    fun `书还没落地也没有打开失败时是加载层`() {
        assertEquals(ReaderEntryPhase.LOADING, readerEntryPhase(opened = false, failed = false, pageCount = 0))
    }

    @Test
    fun `首进还在加载时 加载层隐藏指针`() {
        assertTrue(
            readerLoadingLayerHidesPointer(
                hidePointerOnEntry = true,
                phase = ReaderEntryPhase.LOADING,
                entryHideDone = false,
            ),
        )
    }

    @Test
    fun `这次进入已执行过隐藏后 加载层不再挂无图标`() {
        assertFalse(
            readerLoadingLayerHidesPointer(
                hidePointerOnEntry = true,
                phase = ReaderEntryPhase.LOADING,
                entryHideDone = true,
            ),
        )
    }

    @Test
    fun `开关关闭时加载层不隐藏指针`() {
        assertFalse(
            readerLoadingLayerHidesPointer(
                hidePointerOnEntry = false,
                phase = ReaderEntryPhase.LOADING,
                entryHideDone = false,
            ),
        )
    }

    @Test
    fun `打开失败不算进入阅读页 指针保持可见`() {
        assertEquals(ReaderEntryPhase.FAILED, readerEntryPhase(opened = false, failed = true, pageCount = 0))
        assertFalse(
            readerLoadingLayerHidesPointer(
                hidePointerOnEntry = true,
                phase = ReaderEntryPhase.FAILED,
                entryHideDone = false,
            ),
        )
    }

    @Test
    fun `空书不算进入阅读页 指针保持可见`() {
        assertEquals(ReaderEntryPhase.EMPTY_BOOK, readerEntryPhase(opened = true, failed = false, pageCount = 0))
        assertFalse(
            readerLoadingLayerHidesPointer(
                hidePointerOnEntry = true,
                phase = ReaderEntryPhase.EMPTY_BOOK,
                entryHideDone = false,
            ),
        )
    }

    @Test
    fun `已有正文时隐藏由根容器接续`() {
        assertEquals(ReaderEntryPhase.READING, readerEntryPhase(opened = true, failed = false, pageCount = 12))
        assertFalse(
            readerLoadingLayerHidesPointer(
                hidePointerOnEntry = true,
                phase = ReaderEntryPhase.READING,
                entryHideDone = false,
            ),
        )
    }
}
