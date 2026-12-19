package com.moemoesecretary.app

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Logic thuần của màn hình decor (đồng hồ, pin, bố cục nhân vật): tách khỏi Compose để kiểm thử trên JVM. */
object DecorLogic {
    /** Nút "Thoát" tự ẩn sau chừng này ms kể từ lần chạm vùng trống gần nhất. */
    const val EXIT_BUTTON_MS = 4_000L

    /** Nhân vật cao bằng chừng này chiều cao khung (vừa theo chiều cao màn hình) và rộng tối đa chừng này chiều rộng khung. */
    const val CHARACTER_HEIGHT_FRACTION = 0.8f
    const val CHARACTER_MAX_WIDTH_FRACTION = 0.7f

    /**
     * Cỡ chữ phụ đề = 1/3 cỡ cũ (cũ: 0,052 × chiều cao khung). Có mức tối thiểu để khung thấp (điện thoại nằm ngang) vẫn đọc được.
     * Cỡ chữ số % pin theo chiều cao khung.
     */
    const val SUBTITLE_TEXT_FRACTION = 0.052f / 3f
    const val SUBTITLE_MIN_SP = 12f
    const val BATTERY_TEXT_FRACTION = 0.035f

    /** Cỡ chữ phụ đề (sp) trong khung cao [frameHeightDp] dp. */
    fun subtitleTextSp(frameHeightDp: Float): Float = maxOf(frameHeightDp * SUBTITLE_TEXT_FRACTION, SUBTITLE_MIN_SP)

    /** Số ms tới đầu phút kế tiếp (đồng hồ chỉ cần cập nhật mỗi phút). Luôn trong (0, 60000]. */
    fun msToNextMinute(nowMs: Long): Long = 60_000L - Math.floorMod(nowMs, 60_000L)

    /** % pin từ mức / thang của hệ thống; null nếu hệ thống không báo (mức âm hoặc thang <= 0). */
    fun batteryPercent(level: Int, scale: Int): Int? =
        if (level < 0 || scale <= 0) null else (level.toLong() * 100 / scale).toInt().coerceIn(0, 100)

    /** Chỉ số trang phục kế tiếp (vòng lại); 0 nếu chưa có danh sách. */
    fun nextIndex(current: Int, size: Int): Int = if (size <= 0) 0 else (current + 1) % size

    /** Kích thước (px) nhân vật trong khung [boxW] x [boxH]: vừa chiều cao, giữ tỉ lệ ảnh, không quá [CHARACTER_MAX_WIDTH_FRACTION] bề rộng. */
    fun fitCharacter(boxW: Float, boxH: Float, bmpW: Int, bmpH: Int): Pair<Float, Float> {
        if (boxW <= 0f || boxH <= 0f || bmpW <= 0 || bmpH <= 0) return 0f to 0f
        var h = boxH * CHARACTER_HEIGHT_FRACTION
        var w = h * bmpW / bmpH
        val maxW = boxW * CHARACTER_MAX_WIDTH_FRACTION
        if (w > maxW) {
            w = maxW
            h = w * bmpH / bmpW
        }
        return w to h
    }

    /** Giờ: "HH:mm" (24 giờ) hoặc "h:mm a" (12 giờ). */
    fun formatTime(nowMs: Long, zone: ZoneId, locale: Locale, is24Hour: Boolean): String =
        DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", locale).format(Instant.ofEpochMilli(nowMs).atZone(zone))

    /** Ngày đầy đủ theo ngôn ngữ (ví dụ "Thứ Sáu, 18 tháng 12, 2026"). */
    fun formatDate(nowMs: Long, zone: ZoneId, locale: Locale): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).format(Instant.ofEpochMilli(nowMs).atZone(zone))
}
