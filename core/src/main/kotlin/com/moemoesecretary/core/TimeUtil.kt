package com.moemoesecretary.core

import kotlin.math.ceil

/** Tiện ích thời gian thuần tính toán cho Focus Mode. Thời điểm lấy từ đồng hồ đơn điệu (elapsedRealtime). */
public object TimeUtil {
    public const val FOCUS_MIN: Int = 1
    public const val FOCUS_MAX: Int = 24 * 3600 - 1 // 23:59:59

    public fun splitHms(total: Long): Triple<Int, Int, Int> {
        val t = total.coerceIn(0L, FOCUS_MAX.toLong()).toInt()
        return Triple(t / 3600, t % 3600 / 60, t % 60)
    }

    public fun joinHms(hours: Int, minutes: Int, seconds: Int): Int = hours * 3600 + minutes * 60 + seconds

    /** 3725 -> "01:02:05". */
    public fun formatHms(total: Long): String {
        val (h, m, s) = splitHms(total)
        return String.format(java.util.Locale.ROOT, "%02d:%02d:%02d", h, m, s)
    }

    /** Số giây còn lại, LÀM TRÒN LÊN, tối thiểu 0 (tính từ thời điểm kết thúc, không trừ dần mỗi tick). */
    public fun remainingSeconds(deadline: Double, now: Double): Int {
        val v = ceil(deadline - now)
        return if (v <= 0.0) 0 else if (v >= Int.MAX_VALUE) Int.MAX_VALUE else v.toInt()
    }

    /** Như [remainingSeconds] nhưng theo mili giây (SystemClock.elapsedRealtime). */
    public fun remainingSecondsMs(deadlineMs: Long, nowMs: Long): Int {
        val diff = deadlineMs - nowMs
        if (diff <= 0L) return 0
        val secs = (diff + 999L) / 1000L
        return if (secs >= Int.MAX_VALUE) Int.MAX_VALUE else secs.toInt()
    }
}
