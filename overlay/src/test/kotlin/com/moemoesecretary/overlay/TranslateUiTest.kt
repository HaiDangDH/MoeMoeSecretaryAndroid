package com.moemoesecretary.overlay

import com.moemoesecretary.core.PronounPair
import com.moemoesecretary.core.TranslateMode
import com.moemoesecretary.core.TranslateScope
import com.moemoesecretary.core.TranslateState
import com.moemoesecretary.core.TranslationStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Bước C ở :overlay: lệnh dịch từ :app, chữ mô tả trạng thái, thời gian đọc theo chữ đang hiển thị. */
class TranslateUiTest {
    // ------------------------------------------------------------------------------------------ TranslateRequest
    @Test
    fun parsingKnownValuesAndSafeDefaults() {
        val full = TranslateRequest.parse("WHOLE_SHIP", "REDO_ALL", "tớ", "cậu")
        assertEquals(TranslateRequest(TranslateScope.WHOLE_SHIP, TranslateMode.REDO_ALL, "tớ", "cậu"), full)
        val empty = TranslateRequest.parse(null, null, null, null)
        assertNull(empty.scope, "không có phạm vi: dùng phạm vi của lượt gần nhất")
        assertEquals(TranslateMode.NORMAL, empty.mode)
        assertEquals("" to "", empty.selfPronoun to empty.userPronoun)
        val junk = TranslateRequest.parse("whole_ship", "REDO", "x", null)
        assertNull(junk.scope, "tên phân biệt hoa thường: giá trị lạ -> null")
        assertEquals(TranslateMode.NORMAL, junk.mode)
        for (scope in TranslateScope.entries) assertEquals(scope, TranslateRequest.parse(scope.name, null, null, null).scope)
        for (mode in TranslateMode.entries) assertEquals(mode, TranslateRequest.parse(null, mode.name, null, null).mode)
    }

    @Test
    fun theRequestPairFillsOnlyTheMissingFieldsFromTheServiceSettings() {
        val base = PronounPair("em", "Chỉ huy")
        assertEquals(base, TranslateRequest.parse(null, null, null, null).pairOr(base))
        assertEquals(PronounPair("tớ", "cậu"), TranslateRequest.parse(null, null, "tớ", "cậu").pairOr(base))
        assertEquals(PronounPair("tớ", "Chỉ huy"), TranslateRequest.parse(null, null, " tớ ", "  ").pairOr(base))
        assertEquals(PronounPair("em", "ngươi"), TranslateRequest.parse(null, null, null, "ngươi").pairOr(base))
        assertEquals(PronounPair("a b", "Chỉ huy"), TranslateRequest.parse(null, null, "a\n b", null).pairOr(base), "làm sạch giống cài đặt")
    }

    // ------------------------------------------------------------------------------------------ chữ trạng thái
    private fun st(state: TranslateState, done: Int = 0, total: Int = 0, skipped: Int = 0, kind: String = "", status: Int = 0, model: String = "", old: String = "", new: String = "") =
        TranslationStatus(state, "Nagato", done, total, skipped, kind, status, model, old, new)

    @Test
    fun everyStateHasTextInBothLanguagesExceptIdle() {
        assertEquals("", OverlayStrings.translation(TranslationStatus(), "vi"))
        for (language in listOf("vi", "en")) {
            for (state in TranslateState.entries) {
                if (state == TranslateState.IDLE) continue
                val text = OverlayStrings.translation(st(state, 3, 10, 1, "bad_key", 401, "m", "em|anh", "tớ|cậu"), language)
                assertTrue(text.isNotBlank(), "$language $state")
            }
        }
    }

    @Test
    fun runningAndDoneShowTheCountsAndSkippedLines() {
        assertEquals("Đang dịch… 12/40 dòng", OverlayStrings.translation(st(TranslateState.RUNNING, 12, 40), "vi"))
        assertEquals("Translating… 12/40 lines", OverlayStrings.translation(st(TranslateState.RUNNING, 12, 40), "en"))
        val done = OverlayStrings.translation(st(TranslateState.DONE, 38, 40, skipped = 2), "vi")
        assertTrue("38/40 dòng" in done && "2 dòng không dịch được" in done, done)
        val clean = OverlayStrings.translation(st(TranslateState.DONE, 40, 40), "vi")
        assertFalse("không dịch được" in clean, clean)
        assertTrue("12/40" in OverlayStrings.translation(st(TranslateState.CANCELLED, 12, 40), "en"))
    }

    @Test
    fun failureUsesTheChatErrorTextAndKeepsTheProgress() {
        val bad = OverlayStrings.translation(st(TranslateState.FAILED, 5, 20, kind = "bad_key"), "vi")
        assertTrue("API Key không hợp lệ" in bad && "5/20" in bad, bad)
        val noKey = OverlayStrings.translation(st(TranslateState.FAILED, kind = "no_key"), "en")
        assertTrue("No API key" in noKey && "/" !in noKey.substringAfter("No API key"), noKey)
        val model = OverlayStrings.translation(st(TranslateState.FAILED, kind = "model", model = "gemini-x"), "vi")
        assertTrue("gemini-x" in model, model)
        val noShip = OverlayStrings.translation(st(TranslateState.FAILED, kind = "no_ship"), "vi")
        assertTrue("bật nhân vật" in noShip, noShip)
        val unknown = OverlayStrings.translation(st(TranslateState.FAILED, kind = "weird", status = 418), "en")
        assertTrue("418" in unknown, unknown)
    }

    @Test
    fun theStalePromptShowsBothPairs() {
        val vi = OverlayStrings.translation(st(TranslateState.STALE, old = "em|anh", new = "tớ|cậu"), "vi")
        assertTrue("em / anh" in vi && "tớ / cậu" in vi && "Dịch lại" in vi, vi)
        assertEquals("em / anh", OverlayStrings.pairLabel("em|anh"))
        assertEquals("a / b|c", OverlayStrings.pairLabel("a|b|c"), "tách ở dấu | đầu tiên")
        assertEquals("em", OverlayStrings.pairLabel("em"))
        assertEquals("", OverlayStrings.pairLabel(""))
    }

    // ------------------------------------------------------------------------------------------ thời gian đọc
    @Test
    fun wideCharactersCountDoubleForReadingTime() {
        assertEquals(5, BubbleMath.readLength("Hello"))
        assertEquals(0, BubbleMath.readLength(""))
        assertEquals(8, BubbleMath.readLength("おかえり"))
        assertEquals(4 * 2 + 2, BubbleMath.readLength("おかえり。"))
        assertEquals(2 * 2 + 1, BubbleMath.readLength("指揮a"))
        assertEquals(2 + 2 + 1, BubbleMath.readLength("ｱ！a"), "katakana nửa / chữ toàn chiều rộng tính gấp đôi")
        assertEquals(8, BubbleMath.readLength("Xin chào"), "chữ Việt có dấu vẫn là chữ Latin: 1 ký tự = 1")
        assertEquals(2 * 2, BubbleMath.readLength("\uD842\uDFB7\uD842\uDFB7"), "ký tự ngoài BMP đếm theo code point, không theo UTF-16")
    }

    @Test
    fun japaneseTextStaysLongerOnScreenThanItsRawLengthSuggests() {
        val ja = "司令官、お疲れ様です。"
        assertEquals(ja.length * 2, BubbleMath.readLength(ja))
        val shown = BubbleMath.displayMillis(BubbleMath.readLength(ja), 0, null, persist = false)!!
        val raw = BubbleMath.displayMillis(ja.length, 0, null, persist = false)!!
        assertTrue(shown >= raw)
        assertEquals(12_000L, BubbleMath.displayMillis(BubbleMath.readLength("あ".repeat(200)), 0, null, persist = false), "vẫn có trần 12 giây")
        assertNull(BubbleMath.displayMillis(BubbleMath.readLength(ja), 0, null, persist = true))
    }
}
