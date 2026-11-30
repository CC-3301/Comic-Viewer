package com.cc3301.comicviewer.ui

/**
 * 假句柄共用的页头实现：页头 = 这一页字节的开头 [maxBytes] 字节（与真实来源的取头语义一致）。
 *
 * 「读不出宽高」的失败形态不在这里模拟——需要它的用例自行给空段或抛出。
 */
internal fun pageHeadOfPage(bytes: ByteArray, maxBytes: Int): ByteArray =
    bytes.copyOf(minOf(maxBytes, bytes.size))
