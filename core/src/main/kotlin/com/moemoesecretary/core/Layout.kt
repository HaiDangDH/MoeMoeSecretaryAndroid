package com.moemoesecretary.core

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Hình chữ nhật (đơn vị dp, y hướng xuống). */
public data class Box(val x: Double, val y: Double, val w: Double, val h: Double) {
    val right: Double get() = x + w
    val bottom: Double get() = y + h
    val cx: Double get() = x + w / 2
    val cy: Double get() = y + h / 2

    public fun contains(px: Double, py: Double): Boolean = x <= px && px < x + w && y <= py && py < y + h
    public fun intersects(o: Box): Boolean = x < o.right && o.x < right && y < o.bottom && o.y < bottom
    public fun shifted(dx: Double = 0.0, dy: Double = 0.0): Box = Box(x + dx, y + dy, w, h)
}

/** Các biểu tượng nổi trên đầu nhân vật, thứ tự TRÁI -> PHẢI. */
public enum class IconKind { RING, GIFT, CHAT }

/**
 * Bố cục của cửa sổ nhân vật BÁM SÁT NỘI DUNG (Android chặn chạm trên toàn bộ khung cửa sổ, kể cả vùng trong suốt,
 * nên không được chừa khoảng trống như bản desktop). Xếp dọc TỪ DƯỚI LÊN:
 *
 *     [ khung đếm ngược + mũi nhọn ]   (nếu bật Focus Mode)
 *     [ hàng biểu tượng: nhẫn, quà, chat ]   (nếu có)
 *     [ đệm lơ lửng trên ]
 *     [ ảnh nhân vật ]  <- dao động +-amp quanh đường cơ sở
 *     [ đệm lơ lửng dưới ]  == biên độ + 2dp
 *
 * Bất biến (có test): không chồng lấn, không cắt mép, ảnh luôn căn giữa ngang, khoảng từ chân ảnh đến đáy cửa sổ
 * luôn bằng [floatPad] => khi biểu tượng / đếm ngược hiện ra hay biến mất, cửa sổ chỉ giãn LÊN TRÊN và điểm "chân"
 * (giữa-đáy ảnh) đứng yên nếu neo cửa sổ theo [windowOriginFor].
 */
public data class Layout(
    val width: Double,
    val height: Double,
    val sprite: Box,
    val floatPad: Double,
    val icons: Map<IconKind, Box>,
    val countdown: Box?,
    val tailTip: Pair<Double, Double>?,
    /** Cạnh trên của phần cao nhất đang dùng (đã tính nhấp nhô / viền nháy). */
    val usedTop: Double,
) {
    /** Điểm chân (giữa-đáy ảnh) trong toạ độ cục bộ của cửa sổ. */
    val footX: Double get() = sprite.cx
    val footY: Double get() = sprite.bottom

    /** Góc trên-trái của cửa sổ trên màn hình sao cho điểm chân trùng với ([footScreenX], [footScreenY]). */
    public fun windowOriginFor(footScreenX: Double, footScreenY: Double): Pair<Double, Double> =
        (footScreenX - footX) to (footScreenY - footY)
}

public object LayoutConstants {
    public const val ICON: Double = 38.0
    public const val ICON_GAP: Double = 10.0
    public const val ICON_BOB: Double = 3.0
    public const val COUNTDOWN_W: Double = 136.0
    public const val COUNTDOWN_H: Double = 30.0
    public const val TAIL_H: Double = 9.0
    public const val ROW_GAP: Double = 4.0
    public const val COUNTDOWN_TOP_MARGIN: Double = 2.0 // chỗ cho viền nháy của khung đếm ngược
    public const val FLOAT_MARGIN: Double = 2.0 // đệm an toàn cho viền lọc song tuyến tính
    public const val FLOAT_MAX_AMP: Double = 14.0
    public const val FLOAT_PERIOD_S: Double = 3.6
    public const val RING_RETURN_S: Double = 0.28
}

public object LayoutMath {
    /** Biên độ lơ lửng: `max(3dp, 1% chiều cao)`, tối đa [LayoutConstants.FLOAT_MAX_AMP]. */
    public fun floatAmplitude(spriteH: Double): Double = min(LayoutConstants.FLOAT_MAX_AMP, max(3.0, spriteH * 0.01))

    public fun floatPad(amp: Double): Double = amp + LayoutConstants.FLOAT_MARGIN

    public fun computeLayout(
        spriteW: Double,
        spriteH: Double,
        amp: Double,
        icons: Collection<IconKind> = emptyList(),
        countdown: Boolean = false,
    ): Layout {
        val c = LayoutConstants
        val pad = floatPad(amp)
        val shown = IconKind.entries.filter { it in icons } // thứ tự chuẩn: nhẫn, quà, chat
        val n = shown.size
        val rowW = if (n > 0) n * c.ICON + (n - 1) * c.ICON_GAP else 0.0
        val width = max(max(spriteW, rowW), if (countdown) c.COUNTDOWN_W else 0.0)
        val cx = width / 2

        var cursor = 0.0
        var body: Box? = null
        var tip: Pair<Double, Double>? = null
        if (countdown) {
            cursor += c.COUNTDOWN_TOP_MARGIN
            body = Box(cx - c.COUNTDOWN_W / 2, cursor, c.COUNTDOWN_W, c.COUNTDOWN_H)
            cursor += c.COUNTDOWN_H + c.TAIL_H
            tip = cx to cursor
            cursor += c.ROW_GAP
        }
        val iconBoxes = LinkedHashMap<IconKind, Box>()
        if (n > 0) {
            val iconY = cursor + c.ICON_BOB
            val left = cx - rowW / 2
            for ((i, kind) in shown.withIndex()) iconBoxes[kind] = Box(left + i * (c.ICON + c.ICON_GAP), iconY, c.ICON, c.ICON)
            cursor += c.ICON + 2 * c.ICON_BOB + c.ROW_GAP
        }
        val spriteY = cursor + pad
        val sprite = Box((width - spriteW) / 2, spriteY, spriteW, spriteH)
        val height = sprite.bottom + pad

        val tops = ArrayList<Double>()
        tops.add(sprite.y - amp)
        iconBoxes.values.forEach { tops.add(it.y - c.ICON_BOB) }
        body?.let { tops.add(it.y - c.COUNTDOWN_TOP_MARGIN) }
        return Layout(width, height, sprite, pad, iconBoxes, body, tip, tops.min())
    }

    // ---------------------------------------------------------------------- nội suy (nhẫn bay về chỗ cũ)
    public fun easeOutCubic(t: Double): Double = 1.0 - (1.0 - min(1.0, max(0.0, t))).pow(3)

    public fun lerpPoint(start: Pair<Double, Double>, end: Pair<Double, Double>, t: Double): Pair<Double, Double> {
        val k = easeOutCubic(t)
        return (start.first + (end.first - start.first) * k) to (start.second + (end.second - start.second) * k)
    }

    /** Giữ điểm trong khung [width] x [height] (nhẫn đang kéo không bị cắt ra ngoài cửa sổ). */
    public fun clampPoint(point: Pair<Double, Double>, width: Double, height: Double, margin: Double = 0.0): Pair<Double, Double> =
        min(max(point.first, margin), width - margin) to min(max(point.second, margin), height - margin)

    /** Làm tròn lên số điểm ảnh nguyên (dp * mật độ) để cửa sổ không thiếu 1px. */
    public fun toPx(dp: Double, density: Double): Int = ceil(dp * density).toInt()
}
