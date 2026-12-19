package com.moemoesecretary.overlay

import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Cầu nối giữa màn hình decor (`:app`) và [OverlayController] (đang giữ engine trong [OverlayService]). Màn decor KHÔNG có engine riêng:
 * nó chỉ vẽ trạng thái đọc từ [ui] và gửi thao tác (chạm, nhấn giữ, đổi trang phục) qua cầu; controller vẫn là nơi duy nhất thực thi mọi
 * Effect (một engine, một bộ phát giọng, một đường ghi cài đặt).
 *
 * Mọi hàm gọi trên LUỒNG CHÍNH (Activity và dịch vụ cùng tiến trình, cùng luồng chính).
 *
 * Thứ tự khởi động không quan trọng: màn decor gọi [request] (true) ngay, kể cả khi dịch vụ chưa chạy; controller đăng ký ([attach]) xong
 * thì cầu mới chuyển lời yêu cầu đó sang nó. Dịch vụ tắt ([detach]) thì trạng thái giao diện về rỗng; [request] vẫn được nhớ để màn decor
 * tự quyết định (thoát, hoặc chờ dịch vụ bật lại).
 */
object DecorBridge {
    /**
     * Một dòng phụ đề đang hiện. [seq] tăng theo từng lần hiện (UI nhận ra câu mới kể cả khi chữ trùng); [hasVoice] = câu này có giọng
     * và âm lượng > 0 (hiện biểu tượng âm thanh); [notice] = dòng thông báo (đổi trang phục, lỗi mạng...), có thể rỗng.
     */
    data class Subtitle(val text: String, val notice: String, val hasVoice: Boolean, val seq: Long)

    /** Trạng thái để vẽ. [active] = controller đã ở chế độ decor; [sprite] null = nhân vật chưa nạp xong. */
    data class Ui(
        val active: Boolean = false,
        val ship: String = "",
        val skinIndex: Int = 0,
        val skinLabels: List<String> = emptyList(),
        val sprite: Bitmap? = null,
        val subtitle: Subtitle? = null,
    )

    /** Phía controller. */
    internal interface Host {
        fun decorSet(on: Boolean)
        fun decorTap()
        fun decorLongPress()
        fun decorNextSkin()
        fun decorSelectSkin(index: Int)
    }

    private val mutable = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> get() = mutable

    private var host: Host? = null
    private var requested = false

    /** Màn decor đang muốn bật (true) hay tắt (false) chế độ decor. */
    val isRequested: Boolean get() = requested

    /** Yêu cầu vào / ra chế độ decor. Controller chưa sẵn sàng thì nhớ lại, vào ngay khi nó đăng ký. */
    fun request(on: Boolean) {
        requested = on
        host?.decorSet(on)
    }

    /** Chạm nhân vật (một lần chạm; engine tự gộp nhiều lần chạm thành một cú nhấp). */
    fun tap() {
        host?.decorTap()
    }

    /** Nhấn giữ nhân vật đủ [com.moemoesecretary.core.InteractionConstants.HOLD_MS] (Pledge). */
    fun longPress() {
        host?.decorLongPress()
    }

    /** Sang trang phục kế tiếp (vòng lại). */
    fun nextSkin() {
        host?.decorNextSkin()
    }

    /** Chọn trang phục theo chỉ số trong [Ui.skinLabels]. */
    fun selectSkin(index: Int) {
        host?.decorSelectSkin(index)
    }

    // ---- phía controller ---------------------------------------------------------------------
    internal fun attach(h: Host) {
        host = h
        if (requested) h.decorSet(true)
    }

    internal fun detach(h: Host) {
        if (host !== h) return
        host = null
        mutable.value = Ui()
    }

    internal fun publish(change: (Ui) -> Ui) {
        mutable.value = change(mutable.value)
    }

    /** Chỉ dùng trong kiểm thử: đưa cầu về trạng thái ban đầu. */
    internal fun resetForTest() {
        host = null
        requested = false
        mutable.value = Ui()
    }
}
