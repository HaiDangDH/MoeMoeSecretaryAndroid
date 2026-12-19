package com.moemoesecretary.overlay

import com.moemoesecretary.core.InteractionConstants
import kotlin.math.roundToLong
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Câu thoại CÓ giọng: chữ ở lại tới khi giọng phát hết (toàn ứng dụng, trừ hồi đáp Chatbot). Đây là phần tính thời gian; phần nối với
 * bong bóng / phụ đề decor nằm ở OverlayController nên kiểm tay. Kỳ vọng tính từ hằng số của engine.
 */
class VoiceBubbleHoldTest {
    /** Từ lúc giọng bắt đầu phát tới khi tắt chữ nếu chỉ tính theo giọng: độ dài giọng + đệm cuối + đuôi (như lễ trao nhẫn). */
    private fun untilVoiceEnds(seconds: Double): Long = ((seconds + InteractionConstants.TAIL_S) * 1000).roundToLong() + InteractionConstants.HOLD_TAIL_MS

    @Test
    fun aLongVoiceKeepsTheTextUntilTheVoiceEnds() {
        // chữ chỉ cần đọc 4 giây nhưng giọng dài 10 giây: không được tắt lúc giây thứ 4
        assertEquals(untilVoiceEnds(10.0), BubbleMath.voiceBubbleRemainingMs(10.0, readMs = 4_000, elapsedMs = 500))
    }

    @Test
    fun aShortVoiceNeverShortensTheUsualReadingTime() {
        // giọng 1 giây nhưng chữ dài (đọc 7 giây): giữ đủ thời gian đọc như trước đây, tính từ lúc chữ hiện
        assertEquals(6_500L, BubbleMath.voiceBubbleRemainingMs(1.0, readMs = 7_000, elapsedMs = 500))
    }

    @Test
    fun theTimeSpentLoadingTheVoiceCountsAsReadingTime() {
        // giọng phải tải 3 giây mới bắt đầu phát: chữ đã hiện 3 giây, thời gian đọc còn lại chỉ 1 giây; giọng 0,5 giây chưa quá
        assertEquals(maxOf(1_000L, untilVoiceEnds(0.5)), BubbleMath.voiceBubbleRemainingMs(0.5, readMs = 4_000, elapsedMs = 3_000))
    }

    @Test
    fun aVoiceThatCouldNotPlayFallsBackToTheUsualTime() {
        assertEquals(4_000L, BubbleMath.voiceBubbleRemainingMs(null, readMs = 5_000, elapsedMs = 1_000))
        assertEquals(0L, BubbleMath.voiceBubbleRemainingMs(null, readMs = 5_000, elapsedMs = 9_000), "đã quá thời gian đọc: tắt ngay, không âm")
    }

    @Test
    fun aBrokenDurationIsTreatedAsZeroLength() {
        assertEquals(untilVoiceEnds(0.0), BubbleMath.voiceBubbleRemainingMs(-1.0, readMs = 0, elapsedMs = 0))
    }

    @Test
    fun theGuardMatchesTheLongestVoiceHold() {
        assertEquals((InteractionConstants.VOICE_HOLD_MAX_S * 1000).toLong(), BubbleMath.VOICE_GUARD_MS)
    }
}
