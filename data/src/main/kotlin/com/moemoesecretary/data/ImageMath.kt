package com.moemoesecretary.data

import com.moemoesecretary.core.InteractionConstants
import com.moemoesecretary.core.Settings
import kotlin.math.ceil

/** Hình chữ nhật điểm ảnh [left, right) x [top, bottom). */
data class PixelBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/** Phần tính toán thuần của bước xử lý ảnh trang phục (không đụng android.graphics nên kiểm thử được trên JVM). */
object ImageMath {
    /** Điểm ảnh có alpha dưới ngưỡng này coi như trong suốt hẳn (để chạm xuyên qua được). */
    const val ALPHA_CUTOFF = 10

    /** Alpha < [cutoff] -> 0; thay đổi trực tiếp mảng ARGB. Trả về số điểm ảnh bị xoá. */
    fun applyAlphaCutoff(argb: IntArray, cutoff: Int = ALPHA_CUTOFF): Int {
        var cleared = 0
        for (i in argb.indices) {
            val alpha = argb[i] ushr 24
            if (alpha != 0 && alpha < cutoff) {
                argb[i] = argb[i] and 0x00FFFFFF
                cleared++
            }
        }
        return cleared
    }

    /** Khung nhỏ nhất chứa mọi điểm ảnh có alpha > 0; null nếu ảnh trong suốt hoàn toàn. */
    fun opaqueBounds(argb: IntArray, width: Int, height: Int): PixelBounds? {
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                if ((argb[row + x] ushr 24) != 0) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        return if (maxX < 0) null else PixelBounds(minX, minY, maxX + 1, maxY + 1)
    }

    /** Thu nhỏ để cao tối đa [maxHeight] (giữ tỉ lệ; làm tròn half-even như `round` của Python); không bao giờ phóng to. */
    fun targetSize(width: Int, height: Int, maxHeight: Int): Pair<Int, Int> {
        if (height <= maxHeight || height <= 0) return width to height
        val w = Math.rint(width.toDouble() * maxHeight / height).toInt().coerceAtLeast(1)
        return w to maxHeight
    }

    /** Chiều cao tối đa trong cache (px): nhân vật cao nhất khi scale = 3.0 ở mật độ [density] (px / dp). */
    fun maxCachedHeightPx(density: Float): Int =
        ceil(InteractionConstants.BASE_HEIGHT_DP * Settings.SCALE_MAX * density).toInt().coerceAtLeast(1)
}
