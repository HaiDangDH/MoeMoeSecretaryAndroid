package com.moemoesecretary.app

import com.moemoesecretary.core.DEFAULT_SELF_PRONOUN
import com.moemoesecretary.core.ProgressEditor
import com.moemoesecretary.core.Pronouns
import com.moemoesecretary.core.Settings
import com.moemoesecretary.core.ShipPronouns
import com.moemoesecretary.core.TimeUtil
import com.moemoesecretary.core.TranslateState
import com.moemoesecretary.core.TranslationStatus

/** Logic thuần của giao diện (đọc ô nhập, đổi đơn vị, che khoá): tách khỏi Compose để kiểm thử trên JVM. */
object UiLogic {
    private fun nonNegative(text: String): Long? = text.trim().toLongOrNull()?.takeIf { it >= 0 }

    /** Ô giờ / phút / giây -> tổng giây trong [1, 23:59:59]; 0 nếu nhập sai hoặc bằng 0 (không bắt đầu được). */
    fun focusSeconds(hours: String, minutes: String, seconds: String): Int {
        val h = nonNegative(hours) ?: if (hours.isBlank()) 0L else return 0
        val m = nonNegative(minutes) ?: if (minutes.isBlank()) 0L else return 0
        val s = nonNegative(seconds) ?: if (seconds.isBlank()) 0L else return 0
        val total = h * 3600 + m * 60 + s
        if (total <= 0L) return 0
        return total.coerceAtMost(TimeUtil.FOCUS_MAX.toLong()).toInt()
    }

    fun hmsFields(totalSeconds: Int): Triple<String, String, String> {
        val (h, m, s) = TimeUtil.splitHms(totalSeconds.toLong())
        return Triple(h.toString(), m.toString(), s.toString())
    }

    /** Ô "thoại khi rảnh" + đơn vị ("min" / "sec") -> giây; null nếu không phải số. 0 = tắt; còn lại kẹp [10 giây, 24 giờ]. */
    fun idleSeconds(value: String, unit: String): Int? {
        val n = nonNegative(value) ?: return null
        val secs = if (unit == "min") n * 60 else n
        if (secs <= 0L) return 0
        return secs.coerceIn(Settings.IDLE_VOICE_MIN.toLong(), Settings.IDLE_VOICE_MAX.toLong()).toInt()
    }

    /** Số hiển thị trong ô theo đơn vị đang chọn (đơn vị "min" mà không chia hết thì chuyển về giây). */
    fun idleDisplay(seconds: Int, unit: String): Pair<String, String> = when {
        seconds <= 0 -> "0" to unit
        unit == "min" && seconds % 60 == 0 -> (seconds / 60).toString() to "min"
        unit == "min" -> seconds.toString() to "sec"
        else -> seconds.toString() to "sec"
    }

    /** Che API Key khi hiển thị: giữ vài ký tự đầu / cuối để nhận ra. */
    fun maskedKey(key: String): String = when {
        key.isEmpty() -> ""
        key.length <= 8 -> "•".repeat(key.length)
        else -> key.take(3) + "•••" + key.takeLast(3)
    }

    /** Ô điểm Affinity -> số trong [0, MAX_POINTS] (số quá lớn bị kẹp); null nếu trống hoặc không phải số nguyên không âm. */
    fun parsePoints(text: String): Int? {
        val t = text.trim()
        if (t.isEmpty() || !t.all { it in '0'..'9' }) return null
        return (t.toLongOrNull() ?: return ProgressEditor.MAX_POINTS).coerceAtMost(ProgressEditor.MAX_POINTS.toLong()).toInt()
    }

    /**
     * Khoá điểm của nhân vật "hiện tại" (đúng khoá engine dùng = tên tàu trên Wiki): khi dịch vụ chạy là tàu đang nạp (rỗng = đang nạp, chưa chỉnh được);
     * khi tắt là tên trong cache theo ô "tên nhân vật". null = chưa biết (chưa tải lần nào).
     */
    fun affinityKey(running: Boolean, runningShip: String, cachedName: String?): String? =
        if (running) runningShip.ifBlank { null } else cachedName?.ifBlank { null }

    /** Giao diện tối? [mode] = system | light | dark (khoá `theme_mode`); null / giá trị lạ = theo hệ thống. */
    fun isDark(mode: String?, systemDark: Boolean): Boolean = when (mode) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }

    // ---- dịch lời thoại (bước C)
    /** Điều kiện để bấm "Dịch": engine nằm trong dịch vụ nổi nên phải bật nhân vật; và cần API key của chatbot. */
    enum class TranslateAvailability { OK, NEED_SERVICE, NEED_KEY }

    fun translateAvailability(running: Boolean, apiKey: String): TranslateAvailability = when {
        !running -> TranslateAvailability.NEED_SERVICE
        apiKey.isBlank() -> TranslateAvailability.NEED_KEY
        else -> TranslateAvailability.OK
    }

    /** Nút Dịch dùng được khi đủ điều kiện và chưa có lượt nào đang chạy (một lượt tại một thời điểm). */
    fun canStartTranslation(availability: TranslateAvailability, status: TranslationStatus): Boolean =
        availability == TranslateAvailability.OK && status.state != TranslateState.RUNNING

    /** Thanh tiến độ 0..1: dòng đã dịch + dòng bỏ cuộc đều tính là "đã xử lý" (để thanh chạm 100% khi lượt xong). */
    fun progressFraction(status: TranslationStatus): Float =
        if (status.total <= 0) 0f else ((status.done + status.skipped).toFloat() / status.total).coerceIn(0f, 1f)

    /** Hỏi "Dịch lại?" chỉ khi trạng thái là STALE và người dùng chưa chọn "Giữ bản dịch cũ" cho đúng trạng thái đó. */
    fun showStalePrompt(status: TranslationStatus, dismissed: TranslationStatus?): Boolean =
        status.state == TranslateState.STALE && status != dismissed

    /** Hai ô xưng hô CHUNG -> giá trị lưu: ô "tự xưng" rỗng = mặc định "em"; ô "gọi người dùng" rỗng = dùng chat_user_name. */
    fun generalPronouns(self: String, user: String): Pair<String, String> = Pronouns.clean(self).ifEmpty { DEFAULT_SELF_PRONOUN } to Pronouns.clean(user)

    /** Hai ô xưng hô RIÊNG của một tàu -> mục ghi đè; null (cả hai rỗng) = không ghi đè. */
    fun shipOverride(self: String, user: String): ShipPronouns? =
        ShipPronouns(Pronouns.clean(self), Pronouns.clean(user)).takeIf { it.self.isNotEmpty() || it.user.isNotEmpty() }

    /** Tên file khi xuất cài đặt. */
    const val BACKUP_FILE_NAME = "moemoe-settings.json"
}
