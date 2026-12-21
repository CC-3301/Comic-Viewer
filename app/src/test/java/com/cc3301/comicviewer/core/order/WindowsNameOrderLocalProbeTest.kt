package com.cc3301.comicviewer.core.order

import java.nio.charset.Charset
import java.nio.charset.CharsetEncoder
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GB2312 表外字判定工具 [isOutOfTableHan] 的口径自检。
 * 名称排序不依赖这个判定，它只用于本测试。
 */
class WindowsNameOrderLocalProbeTest {

    @Test
    fun `GB2312 表外字判定与编码口径一致`() {
        // 题面点名的表外字（許 U+8A31 / 嬢 U+5B22 / 獣 U+7363）＋位移条目里的 師 U+5E2B
        assertTrue("許 应判为 GB2312 表外汉字", isOutOfTableHan('許'.code))
        assertTrue("嬢 应判为 GB2312 表外汉字", isOutOfTableHan('嬢'.code))
        assertTrue("獣 应判为 GB2312 表外汉字", isOutOfTableHan('獣'.code))
        assertTrue("師 应判为 GB2312 表外汉字", isOutOfTableHan('師'.code))
        // 表内字不得被误分类
        assertTrue("阿 是 GB2312 表内字", !isOutOfTableHan('阿'.code))
        assertTrue("叩 是 GB2312 表内字", !isOutOfTableHan('叩'.code))
        assertTrue("猫 是 GB2312 表内字", !isOutOfTableHan('猫'.code))
        // 非汉字（长音符 ー、字母、符号）不落在汉字段分类里
        assertTrue("ー 不是汉字", !isOutOfTableHan('ー'.code))
        assertTrue("A 不是汉字", !isOutOfTableHan('A'.code))
        assertTrue("- 不是汉字", !isOutOfTableHan('-'.code))
    }
}

/**
 * GB2312 编不出的汉字（[Character.isIdeographic] 排掉假名与长音符等非汉字字母）。
 * 只用于 [WindowsNameOrderLocalProbeTest] 的口径自检，名称排序不调用它。
 */
internal fun isOutOfTableHan(codePoint: Int): Boolean =
    Character.isIdeographic(codePoint) && !gb2312Encoder.canEncode(String(Character.toChars(codePoint)))

/** 单测单线程，编码器复用即可 */
private val gb2312Encoder: CharsetEncoder = Charset.forName("GB2312").newEncoder()
