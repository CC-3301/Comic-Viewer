package com.cc3301.comicviewer.ui

import com.cc3301.comicviewer.core.source.SourceReadTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 阅读器打开失败的界面文案（接缝 = [readerOpenErrorMessage] 与 [NOT_READABLE_HINT]）。
 *
 * 「不是一本书」不再是异常：来源按结果类型交回（`BookLanding.NotABook`），阅读页显示固定提示
 * [NOT_READABLE_HINT]——异常原文与本机绝对路径因此不会进界面。
 * 本文件钉住这条提示的内容规则，以及「其余失败沿用异常自带的中文 message」。
 */
class ReaderOpenErrorTest {

    @Test
    fun `不是一本书的固定提示不出现异常原文与本机绝对路径`() {
        assertFalse("绝对路径绝不能出现在界面上：$NOT_READABLE_HINT", NOT_READABLE_HINT.contains("C:\\"))
        assertFalse("异常原文也不出现：$NOT_READABLE_HINT", NOT_READABLE_HINT.contains("不是一本书"))
        assertTrue("给中文提示 + 下一步：$NOT_READABLE_HINT", NOT_READABLE_HINT.contains("返回上一页"))
    }

    @Test
    fun `越界或已删除的引用同样不出现在固定提示里`() {
        assertFalse(
            "引用原文不出现：$NOT_READABLE_HINT",
            NOT_READABLE_HINT.contains("content://"),
        )
    }

    @Test
    fun `IllegalArgumentException 不再被当成不是一本书：沿用异常自身的 message`() {
        // 判据从异常类型搬进打开结果：装配失败等仍继承 IAE，界面照旧显示它们自己的中文文案
        val assembly = IllegalArgumentException("连接配置不可用：端口非法")

        assertEquals(assembly.message, readerOpenErrorMessage(assembly))
    }

    @Test
    fun `超时失败沿用 #91 的中文提示（可直接展示）`() {
        val timeout = SourceReadTimeoutException("打开超时（60 秒）：root/A；请检查网络/服务器后重试")

        assertEquals(timeout.message, readerOpenErrorMessage(timeout))
    }

    @Test
    fun `没有 message 的失败退回打开失败`() {
        assertEquals("打开失败", readerOpenErrorMessage(RuntimeException()))
    }
}
