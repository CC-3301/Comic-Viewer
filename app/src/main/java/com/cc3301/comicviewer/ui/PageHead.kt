package com.cc3301.comicviewer.ui

import android.graphics.BitmapFactory

/**
 * 读页头一次取多少字节：JPEG 的 SOF、PNG 的 IHDR、WebP 的 VP8 头都落在这段里。
 * 取图侧按它截断（只读开头，不等整页字节）。
 */
internal const val PAGE_HEAD_BYTES: Int = 64 * 1024

/**
 * 从页文件开头一段字节读宽高比（宽 ÷ 高，由 [PageHeadAspectTest] 锁定）。
 *
 * 只让系统解码器读图头（inJustDecodeBounds），不解整图；读不出宽高（字节不是图片、或截断在图头之前）
 * 返回 null，调用方按 pageDisplayHeightDp 的退路顺序摆页高。
 */
internal fun pageHeadAspect(bytes: ByteArray): Float? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    return bounds.outWidth.toFloat() / bounds.outHeight
}
