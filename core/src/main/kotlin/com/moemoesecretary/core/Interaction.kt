package com.moemoesecretary.core

/** Hằng số tương tác (khớp controller.py / audio.py). */
public object InteractionConstants {
    public const val CLICK_DEBOUNCE_MS: Long = 350
    public const val MAX_CLICKS: Int = 5
    public const val HOLD_MS: Long = 1500 // nhấn giữ -> Pledge (đo ở máy trạng thái cảm ứng của :overlay)
    public const val SAVE_DEBOUNCE_MS: Long = 1500
    public const val VOICE_HOLD_MAX_S: Double = 30.0
    public const val HOLD_TAIL_MS: Long = 1000
    public const val HOLD_FAIL_TAIL_MS: Long = 2500
    public const val SKIN_VOICE_DELAY_MS: Long = 1100
    public const val TAIL_S: Double = 0.3 // đệm sau khi giọng hết (audio.py)
    public const val FOCUS_TICK_MS: Long = 250
    public const val BASE_HEIGHT_DP: Double = 240.0 // chiều cao nhân vật ở scale = 1.0
}

/** Thông báo hệ thống (dòng riêng phía trên bong bóng). Chuỗi chữ do :app ánh xạ sang `strings.xml`. */
public sealed interface Notice {
    public data class AffinityUp(val ship: String, val level: String) : Notice
    public data class GiftNew(val ship: String) : Notice
    public data class RingAvailable(val ship: String) : Notice
    public data class OathDone(val ship: String) : Notice
    public data class GiftOpened(val ship: String, val milestone: Int) : Notice
    public data class ResetDone(val ship: String) : Notice
    public data class FocusStarted(val hms: String) : Notice
    public data class FocusDone(val hms: String) : Notice
    public data object FocusCancelled : Notice
    public data object HoverOn : Notice
    public data object HoverOff : Notice
    public data object NoQuotes : Notice

    // ---- nạp nhân vật (do host phát, engine không tự sinh)
    public data class LoadingShip(val name: String) : Notice
    public data class ShipReady(val name: String) : Notice
    public data object ShipNotFound : Notice
    public data object NetworkProblem : Notice
    public data object AccessDenied : Notice // Wiki từ chối (403 / Anubis)
    public data class NoImage(val name: String) : Notice
    public data object SingleSkin : Notice
    public data class SkinChanged(val label: String) : Notice
    public data class ChatToggled(val on: Boolean) : Notice
    public data class IdleChanged(val seconds: Int) : Notice // 0 = đã tắt thoại khi rảnh
    public data object ChatNeedShip : Notice
    public data object ChatThinking : Notice
    /** Lỗi chat đã phân loại ([kind] xem [ChatErrorKinds]); `no_key` dùng cho cả "chưa nhập API Key". */
    public data class ChatError(val kind: String, val status: Int = 0, val model: String = "") : Notice
}

/** Yêu cầu gọi API chat do engine dựng sẵn; host chạy ở luồng nền rồi trả kết quả bằng onChatReply / onChatError. */
public data class ChatCall(
    val requestId: Int,
    val shipName: String,
    val settings: ApiSettings,
    val systemPrompt: String,
    val turns: List<Pair<String, String>>,
)

/**
 * Yêu cầu tóm tắt nền (bộ nhớ dài hạn): host gọi API ở luồng nền với [ChatLimits.SUMMARY_TOKENS] token và nhiệt độ [ChatLimits.SUMMARY_TEMPERATURE],
 * rồi trả kết quả bằng onSummaryReply / onSummaryError. [turns] luôn là một lượt người dùng duy nhất.
 */
public data class SummaryCall(
    val requestId: Int,
    val shipName: String,
    val settings: ApiSettings,
    val systemPrompt: String,
    val turns: List<Pair<String, String>>,
)

/**
 * Một lô dịch lời thoại do engine dựng sẵn: host chờ [delayMs] (lùi nhịp khi 429 / lỗi mạng; huỷ được), gọi API với [maxTokens] và [temperature],
 * rồi trả kết quả bằng onTranslateReply / onTranslateError. [turns] luôn là một lượt người dùng duy nhất.
 */
public data class TranslateCall(
    val requestId: Int,
    val shipName: String,
    val settings: ApiSettings,
    val systemPrompt: String,
    val turns: List<Pair<String, String>>,
    val maxTokens: Int,
    val temperature: Double,
    val delayMs: Long,
)

/** Lệnh engine yêu cầu host thực thi (cập nhật giao diện, phát âm thanh, ghi dữ liệu...). */
public sealed interface Effect {
    /** Bong bóng: [quote] (null nếu chỉ có thông báo), [notices] ở dòng trên; [persist] = ở lại tới khi bị thay thế. */
    public data class Say(val quote: Quote?, val notices: List<Notice> = emptyList(), val persist: Boolean = false, val token: Long = 0) : Effect

    /** Câu trả lời của AI lên chính bong bóng (thời gian hiện [seconds] theo độ dài). */
    public data class ShowReply(val text: String, val seconds: Double) : Effect

    public data class PlayAudio(val quote: Quote, val token: Long, val volume: Int) : Effect
    public data object StopAudio : Effect
    public data object HideBubble : Effect
    public data class SetIcons(val gift: Boolean, val ring: Boolean, val chat: Boolean) : Effect
    public data object StartCeremony : Effect
    public data class HoldCeremony(val on: Boolean) : Effect
    public data class SetCountdown(val text: String?) : Effect
    public data object FlashCountdown : Effect
    public data class SetHover(val on: Boolean) : Effect

    /** Hẹn tắt bong bóng sau [delayMs] nếu bong bóng vẫn là của câu [token]. */
    public data class HideBubbleAfter(val delayMs: Long, val token: Long) : Effect

    /** Ghi cài đặt: [immediate] = ghi ngay (sự kiện một lần như trao nhẫn); ngược lại gộp theo SAVE_DEBOUNCE_MS. */
    public data class Save(val settings: Settings, val immediate: Boolean) : Effect
    public data class SaveChat(val shipName: String) : Effect
    public data class CallChat(val call: ChatCall) : Effect
    public data class CallSummary(val call: SummaryCall) : Effect

    /** Dịch lời thoại: gọi API một lô (xem [TranslateCall]). */
    public data class CallTranslate(val call: TranslateCall) : Effect

    /** Bỏ mọi lệnh gọi dịch đang chờ (huỷ lượt dịch / đổi tàu / thoát): phản hồi muộn sẽ bị engine bỏ qua. */
    public data object CancelTranslate : Effect

    /** Ghi `translations_vi.json` của [shipName] (host chụp [TranslationCache.toJson] ngay lúc xử lý Effect này). */
    public data class SaveTranslations(val shipName: String) : Effect

    /** Tiến độ / kết quả của lượt dịch (cũng có ở [InteractionEngine.translationStatus]). */
    public data class TranslateProgress(val status: TranslationStatus) : Effect
    public data class ChatBusy(val busy: Boolean) : Effect
    public data class RestoreChatInput(val text: String) : Effect
    public data object RefreshUi : Effect
}
