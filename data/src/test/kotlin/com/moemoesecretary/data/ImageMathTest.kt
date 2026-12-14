package com.moemoesecretary.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ImageMathTest {
    private fun argb(a: Int, rgb: Int = 0x112233) = (a shl 24) or rgb

    @Test
    fun alphaBelowTheCutoffBecomesFullyTransparent() {
        val px = intArrayOf(argb(5), argb(9), argb(10), argb(255), argb(0, 0xABCDEF))
        assertEquals(2, ImageMath.applyAlphaCutoff(px))
        assertEquals(listOf(0, 0, 10, 255, 0), px.map { it ushr 24 })
        assertEquals(0x112233, px[0] and 0xFFFFFF, "màu giữ nguyên, chỉ alpha về 0")
    }

    @Test
    fun opaqueBoundsCoverEveryVisiblePixel() {
        // 5 x 4, hai điểm sáng ở (1,1) và (3,2)
        val w = 5
        val h = 4
        val px = IntArray(w * h)
        px[1 * w + 1] = argb(255)
        px[2 * w + 3] = argb(40)
        assertEquals(PixelBounds(1, 1, 4, 3), ImageMath.opaqueBounds(px, w, h))
        assertEquals(3, ImageMath.opaqueBounds(px, w, h)!!.width)
        assertEquals(2, ImageMath.opaqueBounds(px, w, h)!!.height)
        assertNull(ImageMath.opaqueBounds(IntArray(w * h), w, h))
        assertEquals(PixelBounds(0, 0, 1, 1), ImageMath.opaqueBounds(intArrayOf(argb(1)), 1, 1))
    }

    @Test
    fun shrinkingKeepsTheAspectRatioAndNeverEnlarges() {
        assertEquals(250 to 500, ImageMath.targetSize(1000, 2000, 500))
        assertEquals(250 to 500, ImageMath.targetSize(1001, 2000, 500)) // 250,25 -> 250
        assertEquals(1 to 10, ImageMath.targetSize(3, 1000, 10)) // không bao giờ về 0 px
        assertEquals(100 to 200, ImageMath.targetSize(100, 200, 500))
        assertEquals(100 to 500, ImageMath.targetSize(100, 500, 500))
        assertEquals(2 to 100, ImageMath.targetSize(5, 200, 100)) // 2,5 -> 2 (làm tròn half-even như Python)
        assertEquals(4 to 100, ImageMath.targetSize(7, 200, 100)) // 3,5 -> 4
    }

    @Test
    fun maxCachedHeightFollowsDensity() {
        assertEquals(720, ImageMath.maxCachedHeightPx(1.0f)) // 240 dp x scale tối đa 3,0
        assertEquals(1890, ImageMath.maxCachedHeightPx(2.625f))
        assertEquals(1980, ImageMath.maxCachedHeightPx(2.75f))
        assertEquals(1, ImageMath.maxCachedHeightPx(0.0f))
    }
}
