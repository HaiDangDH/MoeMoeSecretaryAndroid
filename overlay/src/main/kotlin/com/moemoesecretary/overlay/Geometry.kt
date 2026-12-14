package com.moemoesecretary.overlay

import com.moemoesecretary.core.Layout
import com.moemoesecretary.core.LayoutMath
import com.moemoesecretary.core.OverlayPosition

/** Hình chữ nhật (px màn hình hoặc cục bộ). Thuần Kotlin để máy trạng thái cảm ứng kiểm thử được trên JVM. */
data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2
    val centerY: Float get() = (top + bottom) / 2

    fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom
    fun offset(dx: Float, dy: Float): Bounds = Bounds(left + dx, top + dy, right + dx, bottom + dy)
    fun inflate(d: Float): Bounds = Bounds(left - d, top - d, right + d, bottom + d)

    companion object {
        fun ofSize(x: Float, y: Float, w: Float, h: Float): Bounds = Bounds(x, y, x + w, y + h)
    }
}

/** Vị trí cửa sổ nhân vật. Điểm "chân" (giữa-đáy ảnh) là mốc cố định: lưu theo TỈ LỆ màn hình để xoay / gập máy vẫn đúng chỗ. */
object PositionMath {
    /** Lần đầu: giữa màn hình theo chiều ngang, gần đáy theo chiều dọc. */
    val DEFAULT_FRACTION = OverlayPosition(0.5, 0.88)

    fun footFor(position: OverlayPosition?, area: Bounds): Pair<Float, Float> {
        val p = position ?: DEFAULT_FRACTION
        return (area.left + p.x.toFloat() * area.width) to (area.top + p.y.toFloat() * area.height)
    }

    fun fractionOf(footX: Float, footY: Float, area: Bounds): OverlayPosition {
        if (area.width <= 0f || area.height <= 0f) return DEFAULT_FRACTION
        return OverlayPosition(
            ((footX - area.left) / area.width).toDouble().coerceIn(0.0, 1.0),
            ((footY - area.top) / area.height).toDouble().coerceIn(0.0, 1.0),
        )
    }

    /** Kẹp góc trên-trái của cửa sổ [w] x [h] để nó nằm trọn trong [area] (cửa sổ lớn hơn vùng thì dính mép trái / trên). */
    fun clampOrigin(x: Float, y: Float, w: Float, h: Float, area: Bounds): Pair<Float, Float> =
        maxOf(area.left, minOf(x, area.right - w)) to maxOf(area.top, minOf(y, area.bottom - h))

    /** Kích thước cửa sổ (px) của một bố cục (dp): làm tròn LÊN để không thiếu 1 px. */
    fun windowSizePx(layout: Layout, density: Float): Pair<Int, Int> =
        LayoutMath.toPx(layout.width, density.toDouble()) to LayoutMath.toPx(layout.height, density.toDouble())

    /** Góc trên-trái của cửa sổ sao cho điểm chân trùng ([footX], [footY]), đã kẹp vào [area]. */
    fun originForFoot(layout: Layout, density: Float, footX: Float, footY: Float, area: Bounds): Pair<Float, Float> {
        val (w, h) = windowSizePx(layout, density)
        return clampOrigin(footX - (layout.footX * density).toFloat(), footY - (layout.footY * density).toFloat(), w.toFloat(), h.toFloat(), area)
    }

    /** Điểm chân (px màn hình) của cửa sổ đang ở góc ([originX], [originY]). */
    fun footOfOrigin(layout: Layout, density: Float, originX: Float, originY: Float): Pair<Float, Float> =
        (originX + (layout.footX * density).toFloat()) to (originY + (layout.footY * density).toFloat())
}
