package com.moemoesecretary.overlay

import kotlin.math.PI
import kotlin.math.sin

/** Toán của bong bóng thoại (kích thước chữ, vị trí, thời gian hiện): port của bubble.py, đơn vị dp trừ khi ghi px. */
object BubbleMath {
    const val MAX_TEXT_WIDTH_DP = 300
    const val WIDE_TEXT_WIDTH_DP = 360 // lời thoại dài (câu trả lời của Chatbot) được nới ngang để đỡ cao
    const val WIDE_TEXT_CHARS = 140
    const val PAD_DP = 12
    const val RADIUS_DP = 12
    const val TAIL_H_DP = 12
    const val TAIL_HALF_W_DP = 9
    const val BORDER_DP = 2
    const val NOTICE_GAP_DP = 6
    const val EDGE_MARGIN_DP = 4
    const val OVERLAP_DP = 8 // đuôi bong bóng chồng lên đỉnh nhân vật chừng này
    const val MIN_SHOW_MS = 1000L

    fun maxTextWidthDp(textLength: Int): Int = if (textLength > WIDE_TEXT_CHARS) WIDE_TEXT_WIDTH_DP else MAX_TEXT_WIDTH_DP

    // ---- vừa màn hình điện thoại (bản Windows có màn hình rộng nên không cần): bong bóng KHÔNG được tràn mép
    const val MIN_TEXT_SCALE = 0.75f // chữ co tối đa tới 75% rồi mới cắt bớt dòng
    const val TEXT_SCALE_STEP = 0.92f
    const val MIN_HEIGHT_FRACTION = 0.35f // dù nhân vật cao sát đỉnh màn hình, bong bóng vẫn được ít nhất 35% chiều cao màn hình
    const val HEIGHT_QUANTUM_DP = 8 // làm tròn xuống để kéo nhân vật không làm chữ co / giãn liên tục

    /**
     * Bề rộng tối đa của CHỮ (px): mức ưa thích theo độ dài lời thoại ([maxTextWidthDp]) nhưng không vượt màn hình — cả bong bóng
     * (chữ + hai lề trong + hai lề cửa sổ) phải nằm gọn theo chiều ngang.
     */
    fun fitTextWidthPx(textLength: Int, areaWidthPx: Float, density: Float): Int {
        val preferred = maxTextWidthDp(textLength) * density
        val cap = areaWidthPx - 2 * (EDGE_MARGIN_DP + PAD_DP) * density
        return maxOf(1f, minOf(preferred, cap)).toInt()
    }

    /**
     * Chiều cao tối đa của CẢ bong bóng (px): dùng hết chỗ trống phía trên nhân vật (nhân vật càng to / càng cao thì chỗ càng ít), nhưng không
     * dưới [MIN_HEIGHT_FRACTION] màn hình (khi đó bong bóng đè lên đầu nhân vật) và không quá màn hình trừ lề. [anchor] null = chưa có nhân vật.
     */
    fun maxBubbleHeightPx(anchor: Bounds?, area: Bounds, density: Float): Int {
        val margin = EDGE_MARGIN_DP * density
        val total = area.height - 2 * margin
        val above = if (anchor == null) total else anchor.top - area.top - margin + OVERLAP_DP * density
        val raw = maxOf(1f, minOf(total, maxOf(above, MIN_HEIGHT_FRACTION * area.height)))
        val quantum = HEIGHT_QUANTUM_DP * density
        return maxOf(1f, if (raw > quantum) (raw / quantum + 0.001f).toInt() * quantum else raw).toInt() // +0,001: tránh rơi xuống bậc dưới vì sai số float
    }

    /** Hệ số co chữ lớn nhất trong [[MIN_TEXT_SCALE], 1] để chiều cao chữ ([heightAt]) vừa [budget]; co hết cỡ vẫn thừa thì trả [MIN_TEXT_SCALE]. */
    fun fitScale(budget: Int, heightAt: (Float) -> Int): Float {
        var scale = 1f
        while (heightAt(scale) > budget && scale > MIN_TEXT_SCALE) scale = maxOf(MIN_TEXT_SCALE, scale * TEXT_SCALE_STEP)
        return scale
    }

    /** Số dòng lời thoại còn vừa [budget] khi phần cố định (dòng thông báo + khoảng cách) cao [fixed]; tối thiểu 1. */
    fun maxLinesFor(budget: Int, fixed: Int, lineHeight: Int): Int = maxOf(1, (budget - fixed) / maxOf(1, lineHeight))

    /** Thời gian hiện (ms) trước khi tắt; null = ở lại tới khi bị thay thế ([persist]). */
    fun displayMillis(textLength: Int, noticeLength: Int, seconds: Double?, persist: Boolean): Long? {
        if (persist) return null
        if (seconds != null) return maxOf(MIN_SHOW_MS, (seconds * 1000).toLong())
        return minOf(12_000L, maxOf(3_500L, 70L * (textLength + noticeLength)))
    }

    data class Placement(val x: Int, val y: Int, val tailX: Int)

    /**
     * Đặt bong bóng [w] x [h] px phía TRÊN [anchor] (khung nhân vật, px màn hình), kẹp trong [area]; [tailX] = vị trí mũi nhọn
     * trong bong bóng, luôn hướng về giữa [anchor] nhưng không sát mép bo góc.
     */
    fun place(anchor: Bounds, w: Int, h: Int, area: Bounds, density: Float): Placement {
        val margin = EDGE_MARGIN_DP * density
        var x = anchor.centerX - w / 2
        var y = anchor.top - h + OVERLAP_DP * density
        x = maxOf(area.left + margin, minOf(x, area.right - w - margin))
        y = maxOf(area.top + margin, minOf(y, area.bottom - h - margin))
        val tailMargin = (RADIUS_DP + TAIL_HALF_W_DP + BORDER_DP) * density
        val tail = maxOf(tailMargin, minOf(anchor.centerX - x, w - tailMargin))
        return Placement(x.toInt(), y.toInt(), tail.toInt())
    }
}

/** Công thức chuyển động / nhấp nháy của các hiệu ứng (port của overlay.py và overlay_fx.py). */
object FxMath {
    const val GIFT_PERIOD_S = 1.7 // chu kỳ nhấp nhô của hộp quà
    const val RING_PERIOD_S = 1.9 // chu kỳ nhấp nhô của nhẫn
    const val FLOAT_PERIOD_S = 3.6

    /** Độ lơ lửng dọc của nhân vật (cùng đơn vị với [amp]) tại [elapsedS] giây kể từ lúc bắt đầu. */
    fun floatOffset(elapsedS: Double, amp: Double): Double = amp * sin(2.0 * PI * elapsedS / FLOAT_PERIOD_S)

    /** Độ nhấp nhô của biểu tượng: luôn trong [-bob, 0] (nhích LÊN). */
    fun bobOffset(t: Double, bob: Double, period: Double = GIFT_PERIOD_S): Double = -bob * (0.5 + 0.5 * sin(2.0 * PI * t / period))

    /** Tia sáng góc hộp quà: alpha 120..255. */
    fun giftSparkAlpha(t: Double): Int = (120 + 135 * (0.5 + 0.5 * sin(2.0 * PI * t / 1.1))).toInt()

    /** Hai tia lệch pha trên nhẫn: alpha 90..255. */
    fun ringSparkAlpha(t: Double, period: Double, phase: Double): Int =
        (90 + 165 * (0.5 + 0.5 * sin(2.0 * PI * (t / period + phase)))).toInt()

    /** Nhấp nháy của hạt sáng: hệ số 0.4..1.0. */
    fun twinkle(age: Double, phase: Double): Double = 0.7 + 0.3 * sin(age * 9.0 + phase)
}
