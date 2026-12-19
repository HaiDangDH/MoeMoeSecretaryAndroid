package com.moemoesecretary.app

import java.time.ZoneId
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DecorLogicTest {
    @Test
    fun clockWakesUpAtTheStartOfEachMinute() {
        assertEquals(60_000L, DecorLogic.msToNextMinute(0L), "đúng đầu phút: chờ trọn một phút")
        assertEquals(60_000L, DecorLogic.msToNextMinute(120_000L))
        assertEquals(1L, DecorLogic.msToNextMinute(59_999L))
        assertEquals(45_000L, DecorLogic.msToNextMinute(15_000L))
        assertEquals(25_000L, DecorLogic.msToNextMinute(1_700_000_015_000L), "1_700_000_015_000 ms = :35 của một phút")
        assertTrue(DecorLogic.msToNextMinute(-1L) in 1L..60_000L, "mốc âm (đồng hồ lệch) vẫn trong khoảng hợp lệ")
    }

    @Test
    fun batteryPercentFollowsLevelOverScale() {
        assertEquals(85, DecorLogic.batteryPercent(85, 100))
        assertEquals(50, DecorLogic.batteryPercent(127, 254))
        assertEquals(100, DecorLogic.batteryPercent(150, 100), "kẹp trong [0, 100]")
        assertNull(DecorLogic.batteryPercent(-1, 100))
        assertNull(DecorLogic.batteryPercent(50, 0))
    }

    @Test
    fun nextOutfitWrapsAround() {
        assertEquals(1, DecorLogic.nextIndex(0, 3))
        assertEquals(0, DecorLogic.nextIndex(2, 3))
        assertEquals(0, DecorLogic.nextIndex(0, 1))
        assertEquals(0, DecorLogic.nextIndex(5, 0))
    }

    // Hai ca dưới đây tính kỳ vọng từ chính các hằng số (không ghi cứng 1.0 / 0.9), để chỉnh cỡ nhân vật trong DecorLogic.kt không làm hỏng test.
    @Test
    fun characterFitsTheScreenHeight() {
        val k = DecorLogic.CHARACTER_HEIGHT_FRACTION
        // khung 2000 x 1000, ảnh 500 x 1000 (tỉ lệ 1:2): cao = k × khung, rộng bằng một nửa chiều cao
        val (w, h) = DecorLogic.fitCharacter(2000f, 1000f, 500, 1000)
        assertEquals(1000f * k, h, 0.01f)
        assertEquals(500f * k, w, 0.01f)
        // ảnh vuông: vẫn vừa chiều cao
        val (sw, sh) = DecorLogic.fitCharacter(2000f, 1000f, 800, 800)
        assertEquals(1000f * k, sh, 0.01f)
        assertEquals(1000f * k, sw, 0.01f)
    }

    @Test
    fun aVeryWideCharacterIsCappedByWidth() {
        val frac = DecorLogic.CHARACTER_MAX_WIDTH_FRACTION
        // khung hẹp 400 x 1000, ảnh 500 x 1000: bề rộng bị chặn ở frac × 400, chiều cao giữ tỉ lệ 1:2
        val (w, h) = DecorLogic.fitCharacter(400f, 1000f, 500, 1000)
        assertEquals(400f * frac, w, 0.01f)
        assertEquals(400f * frac * 2f, h, 0.01f)
    }

    @Test
    fun degenerateInputGivesAnEmptyBox() {
        assertEquals(0f to 0f, DecorLogic.fitCharacter(0f, 1000f, 500, 1000))
        assertEquals(0f to 0f, DecorLogic.fitCharacter(1000f, 1000f, 0, 1000))
        assertEquals(0f to 0f, DecorLogic.fitCharacter(1000f, 1000f, 500, 0))
    }

    @Test
    fun subtitleTextIsAThirdOfTheOldSizeButStaysReadable() {
        // khung cao 900 dp: cỡ cũ 0,052 × 900 = 46,8 sp -> một phần ba = 15,6 sp
        assertEquals(15.6f, DecorLogic.subtitleTextSp(900f), 0.01f)
        assertEquals(DecorLogic.SUBTITLE_MIN_SP, DecorLogic.subtitleTextSp(300f), "khung thấp: không nhỏ hơn mức tối thiểu")
        assertTrue(DecorLogic.subtitleTextSp(0f) >= DecorLogic.SUBTITLE_MIN_SP, "khung chưa đo (0): vẫn có cỡ hợp lệ")
    }

    @Test
    fun timeIsFormattedIn24OrTwelveHourStyle() {
        val utc = ZoneId.of("UTC")
        val evening = 1_700_000_000_000L // 2023-11-14 22:13:20 UTC
        assertEquals("22:13", DecorLogic.formatTime(evening, utc, Locale.ENGLISH, is24Hour = true))
        val twelve = DecorLogic.formatTime(evening, utc, Locale.ENGLISH, is24Hour = false)
        assertTrue(twelve.startsWith("10:13"), twelve)
        assertEquals("00:00", DecorLogic.formatTime(0L, utc, Locale.ENGLISH, is24Hour = true))
    }

    @Test
    fun dateIsLocalizedAndFollowsTheZone() {
        val utc = ZoneId.of("UTC")
        val text = DecorLogic.formatDate(1_700_000_000_000L, utc, Locale.ENGLISH)
        assertTrue("2023" in text && "14" in text, text)
        // 22:13 UTC đã là ngày kế tiếp ở UTC+7
        val vn = DecorLogic.formatDate(1_700_000_000_000L, ZoneId.of("Asia/Ho_Chi_Minh"), Locale.ENGLISH)
        assertTrue("15" in vn, vn)
    }
}
