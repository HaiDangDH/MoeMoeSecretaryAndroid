package com.moemoesecretary.overlay

import com.moemoesecretary.core.Notice
import com.moemoesecretary.core.TranslateState
import com.moemoesecretary.core.TranslationStatus

/**
 * Chuỗi chữ vi / en của lớp nổi (thông báo hệ thống trên bong bóng, ô chat, thông báo nền). Là Kotlin thuần để kiểm thử
 * đủ bộ trên JVM; chữ trong giao diện Cài đặt của :app dùng `strings.xml` riêng.
 */
object OverlayStrings {
    private fun vi(language: String) = language != "en"

    private fun fill(template: String, vararg args: Pair<String, Any>): String {
        var out = template
        for ((k, v) in args) out = out.replace("{$k}", v.toString())
        return out
    }

    /** `300` -> "5 phút" / "5 min"; `90` -> "90 giây" / "90 sec". */
    fun duration(seconds: Int, language: String): String {
        val minutes = seconds % 60 == 0
        val n = if (minutes) seconds / 60 else seconds
        return if (vi(language)) "$n ${if (minutes) "phút" else "giây"}" else "$n ${if (minutes) "min" else "sec"}"
    }

    fun text(notice: Notice, language: String): String {
        val v = vi(language)
        return when (notice) {
            is Notice.AffinityUp -> fill(if (v) "Mức độ thân mật với {name} đã đạt {level}!" else "Affinity with {name} reached {level}!", "name" to notice.ship, "level" to notice.level)
            is Notice.GiftNew -> fill(if (v) "Có quà tặng cho {name}. Chạm hộp quà để mở!" else "There is a gift for {name}. Tap the box to open it!", "name" to notice.ship)
            is Notice.GiftOpened -> fill(if (v) "Đã mở hộp quà mốc {milestone} điểm của {name}!" else "Opened {name}'s {milestone}-point gift!", "name" to notice.ship, "milestone" to notice.milestone)
            is Notice.RingAvailable -> fill(if (v) "Nhẫn Tuyên Thệ đã xuất hiện! Kéo nó thả vào {name}." else "The Promise Ring has appeared! Drag it onto {name}.", "name" to notice.ship)
            is Notice.OathDone -> fill(if (v) "Đã trao Nhẫn Tuyên Thệ cho {name}!" else "Promise Ring given to {name}!", "name" to notice.ship)
            is Notice.ResetDone -> fill(if (v) "Đã đặt lại điểm tương tác của {name}." else "{name}'s interaction points were reset.", "name" to notice.ship)
            is Notice.FocusStarted -> fill(if (v) "Bắt đầu Focus Mode: {time}. Chúc bạn tập trung!" else "Focus Mode started: {time}. Stay focused!", "time" to notice.hms)
            is Notice.FocusDone -> fill(if (v) "Hoàn thành Focus Mode ({time})! Làm tốt lắm, Chỉ huy." else "Focus Mode complete ({time})! Well done, Commander.", "time" to notice.hms)
            Notice.FocusCancelled -> if (v) "Đã hủy Focus Mode." else "Focus Mode cancelled."
            Notice.HoverOn ->
                if (v) "Hover Mode: BẬT - chạm xuyên qua nhân vật. Tắt bằng thông báo hoặc ô cài đặt nhanh."
                else "Hover mode: ON - touches pass through the character. Turn it off from the notification or Quick Settings."
            Notice.HoverOff -> if (v) "Hover Mode: TẮT - nhân vật nhận chạm trở lại." else "Hover mode: OFF - the character reacts to touch again."
            Notice.NoQuotes -> if (v) "Nhân vật này chưa có câu thoại trên Wiki." else "No quotes for this character on the Wiki yet."
            is Notice.SkinChanged -> fill(if (v) "Đã đổi sang trang phục: {name}" else "Switched to skin: {name}", "name" to notice.label)
            is Notice.ChatToggled ->
                if (notice.on) {
                    if (v) "Đã bật Chế độ Chatbot: chạm biểu tượng chat bên trên nhân vật để nhắn tin." else "Chatbot mode on: tap the chat icon above the character to type."
                } else {
                    if (v) "Đã tắt Chế độ Chatbot." else "Chatbot mode off."
                }
            is Notice.IdleChanged ->
                if (notice.seconds <= 0) (if (v) "Đã tắt thoại khi rảnh." else "Idle voice turned off.")
                else fill(if (v) "Thoại khi rảnh: mỗi {time} không tương tác." else "Idle voice: after {time} without interaction.", "time" to duration(notice.seconds, language))
            is Notice.LoadingShip -> fill(if (v) "Đang tải dữ liệu của {name}..." else "Loading data for {name}...", "name" to notice.name)
            is Notice.ShipReady -> fill(if (v) "{name} đã sẵn sàng!" else "{name} is ready!", "name" to notice.name)
            Notice.ShipNotFound -> if (v) "Không tìm thấy nhân vật trên Wiki, vui lòng kiểm tra lại tên." else "Character not found on the Wiki, please check the name."
            Notice.NetworkProblem -> if (v) "Không kết nối được tới Wiki. Vui lòng kiểm tra mạng rồi thử lại." else "Could not reach the Wiki. Please check your connection and try again."
            Notice.AccessDenied ->
                if (v) "Wiki từ chối truy cập (lỗi 403). Có thể Wiki đang chặn ứng dụng tự động; hãy thử lại sau."
                else "The Wiki refused access (error 403). It may be blocking automated clients; please try again later."
            is Notice.NoImage -> fill(if (v) "Không tìm thấy hình ảnh của {name} trên Wiki." else "No image of {name} was found on the Wiki.", "name" to notice.name)
            Notice.SingleSkin -> if (v) "Nhân vật này chỉ có một trang phục." else "This character only has one skin."
            Notice.ChatNeedShip -> if (v) "Chờ nhân vật tải xong rồi hãy trò chuyện nhé." else "Wait for the character to finish loading before chatting."
            Notice.ChatThinking -> if (v) "Đang suy nghĩ..." else "Thinking..."
            is Notice.ChatError -> chatError(notice, language)
        }
    }

    /** Thông báo lỗi chat đã phân loại ([com.moemoesecretary.core.ChatErrorKinds]); kind lạ -> thông báo chung. */
    fun chatError(error: Notice.ChatError, language: String): String {
        val v = vi(language)
        val code = if (error.status > 0) error.status.toString() else "?"
        return when (error.kind) {
            "no_key" -> if (v) "Chưa có API Key. Mở ứng dụng → Cài đặt → Chatbot, dán API Key rồi lưu." else "No API key yet. Open the app → Settings → Chatbot, paste your API key and save."
            "bad_key" -> if (v) "API Key không hợp lệ hoặc đã bị thu hồi. Hãy kiểm tra lại trong Cài đặt → Chatbot." else "The API key is invalid or has been revoked. Check it in Settings → Chatbot."
            "quota" -> if (v) "Bạn nhắn nhanh quá nên chạm hạn mức theo phút (lỗi 429). Đợi vài chục giây rồi nhắn lại nhé." else "Too many messages per minute (HTTP 429). Wait a few seconds and try again."
            "quota_day" -> if (v) "Đã hết hạn mức của hôm nay (lỗi 429). Hãy thử lại vào ngày mai hoặc kiểm tra gói của nhà cung cấp." else "Today's quota is used up (HTTP 429). Try again tomorrow or check your provider plan."
            "network" -> if (v) "Không kết nối được tới máy chủ AI. Kiểm tra mạng rồi thử lại nhé." else "Cannot reach the AI server. Check your connection and try again."
            "timeout" -> if (v) "Máy chủ AI phản hồi quá chậm. Thử lại sau nhé." else "The AI server took too long to respond. Try again later."
            "model" -> fill(if (v) "Không tìm thấy model AI \"{model}\". Hãy đổi Model trong Cài đặt → Chatbot." else "AI model \"{model}\" was not found. Change the model in Settings → Chatbot.", "model" to error.model)
            "server" -> fill(if (v) "Máy chủ AI đang quá tải (lỗi {code}). Thử lại sau ít phút." else "The AI server is overloaded (error {code}). Try again in a few minutes.", "code" to code)
            "blocked" -> if (v) "Câu trả lời bị bộ lọc an toàn của AI chặn. Hãy thử nói theo cách khác." else "The reply was blocked by the AI safety filter. Try saying it differently."
            "empty" -> if (v) "AI không trả lời gì cả. Thử nhắn lại nhé." else "The AI returned nothing. Try sending it again."
            "region" -> if (v) "Dịch vụ AI không khả dụng ở khu vực / mạng hiện tại của bạn." else "The AI service is not available in your current region / network."
            "endpoint" -> if (v) "Địa chỉ API (Base URL) chưa hợp lệ. Hãy dùng địa chỉ bắt đầu bằng https trong Cài đặt → Chatbot." else "The API address (Base URL) is not valid. Use an https address in Settings → Chatbot."
            else -> fill(if (v) "Có lỗi khi gọi AI (mã {code})." else "Something went wrong calling the AI (code {code}).", "code" to code)
        }
    }

    // ---- dịch lời thoại (hiện ở tab "Giọng & lời thoại" của :app)
    /** Cặp xưng hô dạng "tự xưng|gọi người dùng" (khoá lưu trong cache bản dịch) -> "em / anh". Tách ở dấu `|` ĐẦU TIÊN. */
    fun pairLabel(pairId: String): String {
        val i = pairId.indexOf('|')
        return if (i < 0) pairId else pairId.substring(0, i) + " / " + pairId.substring(i + 1)
    }

    /** Một dòng mô tả trạng thái lượt dịch ([TranslationStatus]); IDLE -> chuỗi rỗng. Lỗi dùng chung bộ thông báo lỗi chat. */
    fun translation(status: TranslationStatus, language: String): String {
        val v = vi(language)
        val progress = fill(if (v) "{done}/{total} dòng" else "{done}/{total} lines", "done" to status.done, "total" to status.total)
        return when (status.state) {
            TranslateState.IDLE -> ""
            TranslateState.RUNNING -> (if (v) "Đang dịch… " else "Translating… ") + progress
            TranslateState.DONE -> buildString {
                append(if (v) "Đã dịch xong " else "Finished: ").append(progress).append(if (v) "." else " translated.")
                if (status.skipped > 0) {
                    append(' ')
                    append(fill(if (v) "{n} dòng không dịch được (bị chặn / thiếu trong phản hồi), giữ tiếng Anh." else "{n} lines could not be translated (blocked / missing from the reply), kept in English.", "n" to status.skipped))
                }
            }
            TranslateState.CANCELLED ->
                fill(if (v) "Đã huỷ ở {p}. Phần đã dịch vẫn được giữ." else "Cancelled at {p}. What was already translated is kept.", "p" to progress)
            TranslateState.FAILED -> buildString {
                append(if (v) "Dịch không được: " else "Translation failed: ")
                if (status.errorKind == "no_ship") {
                    append(if (v) "chưa có nhân vật nào đang chạy. Hãy bật nhân vật trước." else "no character is running. Start the character first.")
                } else {
                    append(chatError(Notice.ChatError(status.errorKind, status.errorStatus, status.errorModel), language))
                }
                if (status.total > 0 && status.done > 0) {
                    append(' ')
                    append(fill(if (v) "(Đã dịch {p}, phần này vẫn được giữ.)" else "({p} were translated and are kept.)", "p" to progress))
                }
            }
            TranslateState.STALE -> fill(
                if (v) "Cách xưng hô đã đổi ({old} → {new}), nhưng một số dòng đã dịch theo cách cũ. Dịch lại những dòng đó? (tốn hạn mức API)"
                else "The pronouns changed ({old} → {new}) but some lines were translated with the old ones. Retranslate those lines? (uses API quota)",
                "old" to pairLabel(status.oldPair), "new" to pairLabel(status.newPair),
            )
            TranslateState.NOTHING ->
                if (v) "Không có dòng nào cần dịch: lời thoại của phạm vi này đã được dịch (hoặc không có chữ Nhật)."
                else "Nothing to translate: the lines in this scope are already translated (or have no Japanese text)."
        }
    }

    // ---- ô chat
    fun chatPlaceholder(name: String, language: String): String =
        fill(if (vi(language)) "Nhắn gì đó cho {name}..." else "Say something to {name}...", "name" to name)

    fun chatSend(language: String): String = if (vi(language)) "Gửi" else "Send"
    fun chatHistory(language: String): String = if (vi(language)) "Lịch sử" else "History"

    /** Nút Chat ở thông báo không mở được ô nhập: nói rõ lý do thay vì im lặng. */
    fun chatNeedsChatbot(language: String): String =
        if (vi(language)) "Chatbot đang tắt. Bật \"Chế độ Chatbot\" trong Cài đặt để chat." else "Chatbot is off. Turn on \"Chatbot mode\" in Settings to chat."
    fun chatBlockedByHover(language: String): String =
        if (vi(language)) "Đang ở Hover Mode: tắt Hover để chat." else "Hover Mode is on: turn Hover off to chat."

    // ---- thông báo nền
    fun notificationTitle(ship: String, language: String): String = fill("Moe Moe Secretary - {name}", "name" to ship.ifEmpty { "..." })
    fun notificationFocus(ship: String, time: String, language: String): String =
        fill(if (vi(language)) "{name} - Focus còn {time}" else "{name} - Focus {time} left", "name" to ship, "time" to time)

    fun focusRunning(language: String): String = if (vi(language)) "Focus Mode đang chạy" else "Focus Mode in progress"

    fun notificationText(hover: Boolean, language: String): String = when {
        hover && vi(language) -> "Hover Mode đang bật: chạm xuyên qua nhân vật"
        hover -> "Hover mode on: touches pass through the character"
        vi(language) -> "Đang chạy: chạm nhân vật để trò chuyện"
        else -> "Running: tap the character to interact"
    }

    fun actionChat(language: String) = if (vi(language)) "Chat" else "Chat"
    fun actionHover(on: Boolean, language: String) = if (vi(language)) (if (on) "Tắt Hover" else "Bật Hover") else (if (on) "Hover off" else "Hover on")
    fun actionQuit(language: String) = if (vi(language)) "Thoát" else "Quit"

    fun permissionTitle(language: String) = if (vi(language)) "Cần quyền hiển thị trên ứng dụng khác" else "Display over other apps permission needed"
    fun permissionText(language: String) =
        if (vi(language)) "Chạm để mở Cài đặt và cấp quyền, rồi bật lại nhân vật." else "Tap to open Settings, grant the permission, then start the character again."
}
