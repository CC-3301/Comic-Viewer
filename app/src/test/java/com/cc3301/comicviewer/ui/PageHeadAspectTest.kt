package com.cc3301.comicviewer.ui

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 页头宽高：只拿文件开头一段字节、用系统解码器只读图头（`inJustDecodeBounds`），不解整图。
 *
 * 用 `GraphicsMode.NATIVE` 走 AOSP 原生解码器（影子实现不按真实尺寸解图），因此这里量到的是真实图头。
 * 覆盖 JPEG / PNG / 读不出三种形态；「只给开头一段」的两种截断都验（图头就够，不必等整页字节）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PageHeadAspectTest {

    @Test
    fun `PNG 页头给出真实宽高比`() {
        assertEquals(200f / 300f, pageHeadAspect(SyntheticPng.of(200, 300))!!, 0.0001f)
        assertEquals(1200f / 900f, pageHeadAspect(SyntheticPng.of(1200, 900))!!, 0.0001f)
    }

    @Test
    fun `JPEG 页头给出真实宽高比`() {
        assertEquals(400f / 600f, pageHeadAspect(jpeg(400, 600))!!, 0.0001f)
        assertEquals(1920f / 1080f, pageHeadAspect(jpeg(1920, 1080))!!, 0.0001f)
    }

    @Test
    fun `只给开头一段字节也能读出宽高`() {
        // 取图只给前 PAGE_HEAD_BYTES 字节：图头在这段里就一定读得出来
        val png = SyntheticPng.of(200, 300)
        assertEquals(200f / 300f, pageHeadAspect(png.copyOf(64))!!, 0.0001f)
        val jpg = jpeg(400, 600)
        assertEquals(400f / 600f, pageHeadAspect(jpg.copyOf(PAGE_HEAD_BYTES))!!, 0.0001f)
    }

    @Test
    fun `读不出宽高时回 null 不抛`() {
        assertNull(pageHeadAspect(ByteArray(0)))
        assertNull(pageHeadAspect("not an image".toByteArray()))
        assertNull(pageHeadAspect(SyntheticPng.of(200, 300).copyOf(8)))
        // 来源只给了比图头更短的一段（截在 IHDR 中间）
        assertNull(pageHeadAspect(SyntheticPng.of(200, 300).copyOf(20)))
    }

    private fun jpeg(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            out.toByteArray()
        }
    }
}
