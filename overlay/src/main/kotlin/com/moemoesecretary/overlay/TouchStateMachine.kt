package com.moemoesecretary.overlay

import com.moemoesecretary.core.InteractionConstants
import kotlin.math.abs

/** Các vùng bấm hiện tại, TOẠ ĐỘ MÀN HÌNH (đã tính cả độ lơ lửng). Hỏi lại ở mỗi sự kiện vì các vùng này chuyển động. */
interface TouchTargets {
    fun ring(): Bounds?
    fun gift(): Bounds?
    fun chat(): Bounds?
    fun dots(): Bounds?

    /** Khung nhân vật: thả nhẫn vào đây thì nghi thức bắt đầu. */
    fun sprite(): Bounds?
}

enum class Button { CHAT, DOTS }

/** Việc máy trạng thái yêu cầu host thực hiện. */
sealed interface TouchOutput {
    /** Có chạm: đặt lại bộ đếm rảnh, hiện nút ⋯, giữ cho cửa sổ nhận chạm. */
    data object Interacted : TouchOutput
    data object Tap : TouchOutput
    data object LongPress : TouchOutput

    /** Kéo cửa sổ: góc trên-trái mới (px màn hình). */
    data class DragMove(val windowX: Float, val windowY: Float) : TouchOutput

    /** Nhả sau khi kéo: lưu vị trí. */
    data object DragEnd : TouchOutput
    data object GiftClick : TouchOutput
    data class ButtonClick(val button: Button) : TouchOutput
    data class RingGrab(val x: Float, val y: Float) : TouchOutput
    data class RingMove(val x: Float, val y: Float, val trail: Boolean) : TouchOutput

    /** Thả nhẫn trúng khung nhân vật. Host hỏi engine; bị từ chối thì gọi [TouchStateMachine.beginRingReturn]. */
    data class RingDrop(val x: Float, val y: Float) : TouchOutput

    /** Thả nhẫn ra ngoài / bị huỷ: nhẫn bay về ô neo. Xong thì host gọi [TouchStateMachine.ringReturnFinished]. */
    data class RingReturn(val fromX: Float, val fromY: Float) : TouchOutput

    /** Thao tác bị huỷ (Hover bật, đa chạm, hệ thống huỷ): không được tính là chạm. */
    data object Cancelled : TouchOutput
}

/**
 * Máy trạng thái cảm ứng THUẦN (không MotionEvent, không đồng hồ): port của mousePress/Move/Release trong overlay.py.
 *
 * Hộp quà / nút chat / nút ⋯ / nhẫn có ưu tiên hơn thân nhân vật; nhấn trúng chúng KHÔNG kéo cửa sổ, KHÔNG đếm nhấn giữ
 * và KHÔNG cộng vào chuỗi nhấp 1-5. Nhấn giữ [holdMs] tại chỗ -> [TouchOutput.LongPress] đúng một lần (nhả ra sau đó không phải nhấp).
 */
class TouchStateMachine(
    private val targets: TouchTargets,
    private val slopPx: Float,
    private val holdMs: Long = InteractionConstants.HOLD_MS,
    private val trailEveryMs: Long = 25,
) {
    enum class State { Idle, PressSprite, Dragging, HoldFired, PressGift, PressChat, RingDrag, RingReturning }

    var state: State = State.Idle
        private set
    var hover: Boolean = false
        private set

    /** Giới hạn của màn hình: nhẫn được kéo không đi ra ngoài (null = không kẹp). */
    var screen: Bounds? = null

    private var pressX = 0f
    private var pressY = 0f
    private var windowStartX = 0f
    private var windowStartY = 0f
    private var downTime = 0L
    private var button = Button.CHAT
    private var ringX = 0f
    private var ringY = 0f
    private var lastTrail = Long.MIN_VALUE / 2

    private fun clampX(x: Float): Float = screen?.let { minOf(maxOf(x, it.left), it.right) } ?: x
    private fun clampY(y: Float): Float = screen?.let { minOf(maxOf(y, it.top), it.bottom) } ?: y

    /** Hạn chờ nhấn giữ (ms đơn điệu) nếu đang đợi; null nếu không có gì chờ. */
    fun nextDeadlineMs(): Long? = if (state == State.PressSprite) downTime + holdMs else null

    /** Ngón chạm đầu tiên chạm xuống ([x], [y]) ở toạ độ màn hình; ([windowX], [windowY]) là góc cửa sổ lúc này. */
    fun onDown(x: Float, y: Float, now: Long, windowX: Float, windowY: Float): List<TouchOutput> {
        if (hover) return emptyList()
        val out = ArrayList<TouchOutput>()
        // Còn dư thao tác cũ (mất sự kiện nhả): kết thúc nó trước khi bắt đầu thao tác mới
        if (state != State.Idle && state != State.RingReturning) cancelInto(out, report = false)

        targets.ring()?.takeIf { it.contains(x, y) }?.let {
            // Cầm nhẫn: không kéo cửa sổ, không bộ đếm nhấn giữ, không cộng vào chuỗi nhấp
            state = State.RingDrag
            ringX = clampX(x)
            ringY = clampY(y)
            lastTrail = now
            out.add(TouchOutput.Interacted)
            out.add(TouchOutput.RingGrab(ringX, ringY))
            return out
        }
        targets.gift()?.takeIf { it.contains(x, y) }?.let {
            state = State.PressGift
            out.add(TouchOutput.Interacted)
            return out
        }
        for ((target, which) in listOf(targets.chat() to Button.CHAT, targets.dots() to Button.DOTS)) {
            if (target != null && target.contains(x, y)) {
                state = State.PressChat
                button = which
                out.add(TouchOutput.Interacted)
                return out
            }
        }
        state = State.PressSprite
        pressX = x
        pressY = y
        windowStartX = windowX
        windowStartY = windowY
        downTime = now
        out.add(TouchOutput.Interacted)
        return out
    }

    fun onMove(x: Float, y: Float, now: Long): List<TouchOutput> {
        if (hover) return emptyList()
        when (state) {
            State.RingDrag -> {
                ringX = clampX(x)
                ringY = clampY(y)
                val trail = now - lastTrail >= trailEveryMs
                if (trail) lastTrail = now
                return listOf(TouchOutput.RingMove(ringX, ringY, trail))
            }
            State.PressSprite, State.HoldFired -> {
                if (abs(x - pressX) + abs(y - pressY) >= slopPx) state = State.Dragging // đang kéo: tuyệt đối không được nhấn giữ
                else return emptyList()
                return listOf(TouchOutput.DragMove(windowStartX + (x - pressX), windowStartY + (y - pressY)))
            }
            State.Dragging -> return listOf(TouchOutput.DragMove(windowStartX + (x - pressX), windowStartY + (y - pressY)))
            else -> return emptyList()
        }
    }

    fun onUp(x: Float, y: Float, now: Long): List<TouchOutput> {
        if (hover) return emptyList()
        val out = ArrayList<TouchOutput>()
        when (state) {
            State.Idle, State.RingReturning -> return emptyList() // nhả mà không có nhấn trước
            State.PressSprite -> {
                state = State.Idle
                out.add(TouchOutput.Interacted)
                out.add(TouchOutput.Tap)
            }
            State.HoldFired -> {
                state = State.Idle
                out.add(TouchOutput.Interacted) // đã nhấn giữ rồi: lần nhả này không được cộng vào chuỗi nhấp
            }
            State.Dragging -> {
                state = State.Idle
                out.add(TouchOutput.Interacted)
                out.add(TouchOutput.DragEnd)
            }
            State.PressGift -> {
                state = State.Idle
                out.add(TouchOutput.Interacted)
                if (targets.gift()?.contains(x, y) == true) out.add(TouchOutput.GiftClick) // nhấn và nhả đều trên hộp quà = mở quà
            }
            State.PressChat -> {
                state = State.Idle
                out.add(TouchOutput.Interacted)
                val target = if (button == Button.CHAT) targets.chat() else targets.dots()
                if (target?.contains(x, y) == true) out.add(TouchOutput.ButtonClick(button))
            }
            State.RingDrag -> {
                out.add(TouchOutput.Interacted)
                val px = clampX(x)
                val py = clampY(y)
                if (targets.sprite()?.contains(px, py) == true) {
                    state = State.Idle
                    out.add(TouchOutput.RingDrop(px, py))
                } else {
                    state = State.RingReturning
                    out.add(TouchOutput.RingReturn(ringX, ringY))
                }
            }
        }
        return out
    }

    /** Gọi định kỳ / đúng hạn [nextDeadlineMs]: hết [holdMs] mà vẫn giữ tại chỗ -> nhấn giữ (một lần). */
    fun onTick(now: Long): List<TouchOutput> {
        if (hover || state != State.PressSprite || now - downTime < holdMs) return emptyList()
        state = State.HoldFired
        return listOf(TouchOutput.LongPress)
    }

    /** Ngón thứ hai chạm xuống: thao tác đang dở bị huỷ. */
    fun onSecondPointer(): List<TouchOutput> = cancel()

    /** Hệ thống huỷ chuỗi sự kiện (ACTION_CANCEL). */
    fun onCancel(): List<TouchOutput> = cancel()

    private fun cancel(): List<TouchOutput> {
        val out = ArrayList<TouchOutput>()
        cancelInto(out, report = true)
        return out
    }

    private fun cancelInto(out: MutableList<TouchOutput>, report: Boolean) {
        when (state) {
            State.Idle, State.RingReturning -> return
            State.RingDrag -> {
                state = State.RingReturning // đang cầm nhẫn mà bị gián đoạn: nhẫn bay về chỗ cũ, không làm nghi thức
                out.add(TouchOutput.RingReturn(ringX, ringY))
            }
            else -> state = State.Idle
        }
        if (report) out.add(TouchOutput.Cancelled)
    }

    /** Bật / tắt Hover Mode: bật thì huỷ thao tác đang dở và bỏ qua mọi sự kiện cho tới khi tắt. */
    fun setHover(on: Boolean): List<TouchOutput> {
        if (hover == on) return emptyList()
        val out = ArrayList<TouchOutput>()
        if (on) cancelInto(out, report = true)
        hover = on
        return out
    }

    /** Thả nhẫn bị engine từ chối (ví dụ đã trao rồi): cho nhẫn bay về ô neo. */
    fun beginRingReturn(fromX: Float, fromY: Float): List<TouchOutput> {
        state = State.RingReturning
        return listOf(TouchOutput.RingReturn(fromX, fromY))
    }

    /** Nhẫn đã bay về tới ô neo. */
    fun ringReturnFinished() {
        if (state == State.RingReturning) state = State.Idle
    }

    /** Nhẫn bị ẩn (đã trao / đổi Oath Skin): bỏ mọi thao tác kéo dở. */
    fun ringHidden() {
        if (state == State.RingDrag || state == State.RingReturning) state = State.Idle
    }
}
