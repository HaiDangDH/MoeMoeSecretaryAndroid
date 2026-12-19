package com.moemoesecretary.overlay

import com.moemoesecretary.core.ApiSettings
import com.moemoesecretary.core.ChatCall
import com.moemoesecretary.core.ChatErrorKinds
import com.moemoesecretary.core.Effect
import com.moemoesecretary.core.LayoutMath
import com.moemoesecretary.core.Notice
import com.moemoesecretary.core.OverlayPosition
import com.moemoesecretary.core.Quote
import com.moemoesecretary.core.Settings
import com.moemoesecretary.core.SummaryCall
import com.moemoesecretary.core.TranslateCall
import com.moemoesecretary.core.TranslateState
import com.moemoesecretary.core.TranslationStatus
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class OverlayLogicTest {
    private val area = Bounds(0f, 0f, 1000f, 2000f)

    // ------------------------------------------------------------------------------------------ vị trí
    @Test
    fun positionIsStoredAsAFractionOfTheUsableArea() {
        assertEquals(500f to 1760f, PositionMath.footFor(null, area))
        assertEquals(260f to 1020f, PositionMath.footFor(OverlayPosition(0.25, 0.5), Bounds(10f, 20f, 1010f, 2020f)))
        assertEquals(OverlayPosition(0.25, 0.5), PositionMath.fractionOf(260f, 1020f, Bounds(10f, 20f, 1010f, 2020f)))
        assertEquals(OverlayPosition(1.0, 0.0), PositionMath.fractionOf(5000f, -5f, area))
        assertEquals(PositionMath.DEFAULT_FRACTION, PositionMath.fractionOf(1f, 1f, Bounds(0f, 0f, 0f, 0f)))
    }

    @Test
    fun clampingKeepsTheWholeWindowOnScreen() {
        assertEquals(100f to 200f, PositionMath.clampOrigin(100f, 200f, 300f, 400f, area))
        assertEquals(700f to 1600f, PositionMath.clampOrigin(900f, 1900f, 300f, 400f, area))
        assertEquals(0f to 0f, PositionMath.clampOrigin(-50f, -9f, 300f, 400f, area))
        assertEquals(0f to 0f, PositionMath.clampOrigin(10f, 10f, 5000f, 5000f, area), "cửa sổ lớn hơn vùng thì dính mép trái / trên")
    }

    @Test
    fun theFootPointSurvivesAWindowThatGrowsUpwards() {
        val density = 2.0f
        val amp = LayoutMath.floatAmplitude(240.0)
        val plain = LayoutMath.computeLayout(120.0, 240.0, amp)
        val withCountdown = LayoutMath.computeLayout(120.0, 240.0, amp, emptyList(), countdown = true)
        val (fx, fy) = 500f to 1500f
        for (layout in listOf(plain, withCountdown)) {
            val (ox, oy) = PositionMath.originForFoot(layout, density, fx, fy, Bounds(0f, 0f, 1080f, 2400f))
            val (rx, ry) = PositionMath.footOfOrigin(layout, density, ox, oy)
            assertTrue(abs(rx - fx) < 0.01f && abs(ry - fy) < 0.01f, "chân phải đứng yên: ($rx, $ry)")
        }
        assertTrue(PositionMath.windowSizePx(withCountdown, density).second > PositionMath.windowSizePx(plain, density).second)
    }

    @Test
    fun aFootNearTheEdgeIsPulledInsideAndWindowSizeRoundsUp() {
        val layout = LayoutMath.computeLayout(100.0, 200.0, 3.0)
        val (w, h) = PositionMath.windowSizePx(layout, 2.5f)
        assertEquals(Math.ceil(layout.width * 2.5).toInt() to Math.ceil(layout.height * 2.5).toInt(), w to h)
        val (ox, oy) = PositionMath.originForFoot(layout, 2.5f, 1075f, 2395f, Bounds(0f, 0f, 1080f, 2400f))
        assertTrue(ox + w <= 1080f + 0.001f && oy + h <= 2400f + 0.001f)
    }

    // ------------------------------------------------------------------------------------------ bong bóng
    @Test
    fun bubbleSizeAndLifetimeFollowTheText() {
        assertEquals(300, BubbleMath.maxTextWidthDp(140))
        assertEquals(360, BubbleMath.maxTextWidthDp(141))
        assertEquals(null, BubbleMath.displayMillis(10, 0, null, persist = true))
        assertEquals(6000L, BubbleMath.displayMillis(10, 0, 6.0, persist = false))
        assertEquals(1000L, BubbleMath.displayMillis(10, 0, 0.2, persist = false))
        assertEquals(3500L, BubbleMath.displayMillis(10, 0, null, persist = false))
        assertEquals(7000L, BubbleMath.displayMillis(90, 10, null, persist = false))
        assertEquals(12_000L, BubbleMath.displayMillis(500, 0, null, persist = false))
    }

    @Test
    fun bubbleSitsAboveTheCharacterAndStaysOnScreen() {
        val anchor = Bounds(400f, 800f, 600f, 1400f)
        assertEquals(BubbleMath.Placement(250, 608, 250), BubbleMath.place(anchor, 500, 200, area, 1f))
        // sát mép trái: dịch vào trong, mũi nhọn vẫn chỉ về giữa nhân vật
        val left = BubbleMath.place(Bounds(0f, 800f, 100f, 1400f), 500, 200, area, 1f)
        assertEquals(4, left.x)
        assertEquals(46, left.tailX)
        // sát đỉnh: không tràn lên trên
        assertEquals(4, BubbleMath.place(Bounds(400f, 100f, 600f, 700f), 500, 200, area, 1f).y)
        // mũi nhọn không sát mép bo góc: (12 + 9 + 2) dp
        assertEquals(23, BubbleMath.place(Bounds(0f, 800f, 8f, 1400f), 500, 200, area, 1f).tailX)
        assertEquals(46, BubbleMath.place(Bounds(0f, 800f, 8f, 1400f), 500, 200, area, 2f).tailX)
    }

    @Test
    fun bubbleTextWidthNeverExceedsThePhoneScreen() {
        // 360dp x 3 = 1080px: lời ngắn 300dp vẫn vừa; lời dài 360dp phải co lại còn 360 - 2*(4+12) = 328dp
        assertEquals(900, BubbleMath.fitTextWidthPx(10, 1080f, 3f))
        assertEquals(984, BubbleMath.fitTextWidthPx(500, 1080f, 3f))
        // màn hình hẹp 320dp: cả lời ngắn cũng phải co (320 - 32 = 288dp)
        assertEquals(864, BubbleMath.fitTextWidthPx(10, 960f, 3f))
        // máy tính bảng / ngang: giữ mức ưa thích như bản Windows
        assertEquals(1080, BubbleMath.fitTextWidthPx(500, 2400f, 3f))
        // với MỌI độ dài và màn hình từ 280dp trở lên: chữ + lề trong + lề cửa sổ luôn nằm trong màn hình
        for (dp in listOf(280, 320, 360, 393, 412, 600)) for (len in listOf(1, 140, 141, 900)) {
            val textPx = BubbleMath.fitTextWidthPx(len, dp * 2f, 2f)
            assertTrue(textPx + 2 * (BubbleMath.PAD_DP + BubbleMath.EDGE_MARGIN_DP) * 2 <= dp * 2, "dp=$dp len=$len")
        }
    }

    @Test
    fun bubbleHeightUsesTheSpaceAboveTheCharacterWithAFloor() {
        val area = Bounds(0f, 0f, 1080f, 2400f)
        val d = 3f // lề 12px, lượng đè lên đầu nhân vật 24px, bước làm tròn 24px
        assertEquals(1512, BubbleMath.maxBubbleHeightPx(Bounds(300f, 1500f, 700f, 2300f), area, d)) // nhân vật thấp: còn nhiều chỗ phía trên
        assertEquals(840, BubbleMath.maxBubbleHeightPx(Bounds(300f, 100f, 700f, 900f), area, d), "nhân vật sát đỉnh: sàn 35% màn hình")
        assertEquals(2376, BubbleMath.maxBubbleHeightPx(null, area, d), "chưa có nhân vật: cả màn hình trừ lề")
        // nhân vật càng to (đỉnh càng cao) thì chỗ càng ít, nhưng không bao giờ vượt màn hình
        val small = BubbleMath.maxBubbleHeightPx(Bounds(300f, 1800f, 500f, 2300f), area, d)
        val big = BubbleMath.maxBubbleHeightPx(Bounds(300f, 900f, 700f, 2300f), area, d)
        assertTrue(big < small && small <= 2376)
    }

    @Test
    fun bubbleTextShrinksThenTruncatesInsteadOfOverflowing() {
        // vừa ngay: không co
        assertEquals(1f, BubbleMath.fitScale(500) { (it * 400).toInt() })
        // 400 -> 368 -> 338: dừng ở 0.8464
        assertEquals(0.8464f, BubbleMath.fitScale(350) { (it * 400).toInt() }, 0.0001f)
        // co hết cỡ vẫn thừa: dừng ở sàn, phần còn lại do cắt dòng xử lý
        assertEquals(BubbleMath.MIN_TEXT_SCALE, BubbleMath.fitScale(100) { (it * 400).toInt() })
        assertEquals(4, BubbleMath.maxLinesFor(100, 20, 18))
        assertEquals(1, BubbleMath.maxLinesFor(10, 50, 18), "luôn giữ ít nhất 1 dòng")
    }

    @Test
    fun animationFormulasStayInTheirRanges() {
        for (i in 0..40) {
            val t = i * 0.1
            assertTrue(FxMath.bobOffset(t, 3.0) in -3.0..0.0)
            assertTrue(FxMath.giftSparkAlpha(t) in 120..255)
            assertTrue(FxMath.ringSparkAlpha(t, FxMath.RING_PERIOD_S, 0.5) in 90..255)
            assertTrue(FxMath.twinkle(t, 1.0) in 0.39..1.01)
        }
        assertEquals(0.0, FxMath.floatOffset(0.0, 10.0), 1e-9)
        assertEquals(10.0, FxMath.floatOffset(0.9, 10.0), 1e-9)
        assertEquals(-10.0, FxMath.floatOffset(2.7, 10.0), 1e-9)
    }

    // ------------------------------------------------------------------------------------------ chữ
    private fun everyNotice(): List<Notice> = listOf(
        Notice.AffinityUp("Nagato", "Like (100)"), Notice.GiftNew("Nagato"), Notice.GiftOpened("Nagato", 1000), Notice.RingAvailable("Nagato"),
        Notice.OathDone("Nagato"), Notice.ResetDone("Nagato"), Notice.FocusStarted("00:25:00"), Notice.FocusDone("00:25:00"), Notice.FocusCancelled,
        Notice.HoverOn, Notice.HoverOff, Notice.NoQuotes, Notice.SkinChanged("Wedding"), Notice.ChatToggled(true), Notice.ChatToggled(false),
        Notice.IdleChanged(0), Notice.IdleChanged(300), Notice.IdleChanged(90), Notice.LoadingShip("Nagato"), Notice.ShipReady("Nagato"),
        Notice.ShipNotFound, Notice.NetworkProblem, Notice.AccessDenied, Notice.NoImage("Nagato"), Notice.SingleSkin, Notice.ChatNeedShip,
        Notice.ChatThinking, Notice.ChatError("quota", 429, "gpt-x"),
    )

    @Test
    fun everyNoticeReadsWellInBothLanguages() {
        for (notice in everyNotice()) {
            val vi = OverlayStrings.text(notice, "vi")
            val en = OverlayStrings.text(notice, "en")
            assertTrue(vi.isNotBlank() && en.isNotBlank(), notice.toString())
            assertFalse("{" in vi || "}" in vi || "{" in en || "}" in en, "còn chỗ trống chưa điền: $notice")
            assertNotEquals(vi, en, "thiếu bản dịch: $notice")
        }
        assertTrue("Nagato" in OverlayStrings.text(Notice.RingAvailable("Nagato"), "vi"))
        assertTrue("00:25:00" in OverlayStrings.text(Notice.FocusStarted("00:25:00"), "en"))
    }

    @Test
    fun everyChatErrorKindHasAMessageInBothLanguages() {
        val seen = HashSet<String>()
        for (kind in ChatErrorKinds.ALL + "something_new") {
            for (lang in listOf("vi", "en")) {
                val text = OverlayStrings.chatError(Notice.ChatError(kind, 503, "gpt-x"), lang)
                assertTrue(text.isNotBlank() && "{" !in text, "$lang/$kind")
                if (lang == "vi") seen.add(text)
            }
        }
        assertTrue(seen.size >= ChatErrorKinds.ALL.size, "mỗi loại lỗi một thông báo riêng")
        assertTrue("gpt-x" in OverlayStrings.chatError(Notice.ChatError("model", 404, "gpt-x"), "en"))
        assertTrue("503" in OverlayStrings.chatError(Notice.ChatError("server", 503, ""), "vi"))
        assertTrue("?" in OverlayStrings.chatError(Notice.ChatError("server", 0, ""), "en"), "không có mã HTTP thì hiện dấu ?")
    }

    @Test
    fun durationsAndSmallLabels() {
        assertEquals("5 phút", OverlayStrings.duration(300, "vi"))
        assertEquals("90 giây", OverlayStrings.duration(90, "vi"))
        assertEquals("5 min", OverlayStrings.duration(300, "en"))
        assertEquals("90 sec", OverlayStrings.duration(90, "en"))
        assertTrue("Nagato" in OverlayStrings.chatPlaceholder("Nagato", "vi"))
        assertNotEquals(OverlayStrings.actionHover(true, "vi"), OverlayStrings.actionHover(false, "vi"))
        assertTrue(OverlayStrings.notificationFocus("Nagato", "00:10:00", "en").contains("00:10:00"))
    }

    // ------------------------------------------------------------------------------------------ điều phối effect
    private class Recorder : OverlayHost {
        val log = ArrayList<String>()
        override fun say(quote: Quote?, notices: List<Notice>, persist: Boolean, token: Long) { log += "say(${quote?.text},${notices.size},$persist,$token)" }
        override fun showReply(text: String, seconds: Double) { log += "showReply($text,$seconds)" }
        override fun playAudio(quote: Quote, token: Long, volume: Int) { log += "playAudio(${quote.text},$token,$volume)" }
        override fun stopAudio() { log += "stopAudio" }
        override fun hideBubble() { log += "hideBubble" }
        override fun hideBubbleAfter(delayMs: Long, token: Long) { log += "hideBubbleAfter($delayMs,$token)" }
        override fun setIcons(gift: Boolean, ring: Boolean, chat: Boolean) { log += "setIcons($gift,$ring,$chat)" }
        override fun startCeremony() { log += "startCeremony" }
        override fun holdCeremony(on: Boolean) { log += "holdCeremony($on)" }
        override fun setCountdown(text: String?) { log += "setCountdown($text)" }
        override fun flashCountdown() { log += "flashCountdown" }
        override fun setHover(on: Boolean) { log += "setHover($on)" }
        override fun save(settings: Settings, immediate: Boolean) { log += "save(${settings.shipName},$immediate)" }
        override fun saveChat(shipName: String) { log += "saveChat($shipName)" }
        override fun callChat(call: ChatCall) { log += "callChat(${call.requestId})" }
        override fun callSummary(call: SummaryCall) { log += "callSummary(${call.requestId})" }
        override fun callTranslate(call: TranslateCall) { log += "callTranslate(${call.requestId},${call.delayMs})" }
        override fun cancelTranslate() { log += "cancelTranslate" }
        override fun saveTranslations(shipName: String) { log += "saveTranslations($shipName)" }
        override fun translateProgress(status: TranslationStatus) { log += "translateProgress(${status.state},${status.done}/${status.total})" }
        override fun setChatBusy(busy: Boolean) { log += "chatBusy($busy)" }
        override fun restoreChatInput(text: String) { log += "restoreChatInput($text)" }
        override fun refreshUi() { log += "refreshUi" }
    }

    @Test
    fun everyEffectReachesTheHostInOrder() {
        val host = Recorder()
        val quote = Quote("Touch", "hi", "Default", "a.ogg")
        EffectDispatcher(host).dispatch(
            listOf(
                Effect.Say(quote, listOf(Notice.HoverOn), persist = true, token = 7), Effect.ShowReply("xin chào", 6.0), Effect.PlayAudio(quote, 7, 50),
                Effect.StopAudio, Effect.HideBubble, Effect.HideBubbleAfter(1000, 7), Effect.SetIcons(gift = true, ring = false, chat = true),
                Effect.StartCeremony, Effect.HoldCeremony(true), Effect.SetCountdown("00:01:00"), Effect.FlashCountdown, Effect.SetHover(true),
                Effect.Save(Settings(shipName = "Belfast"), immediate = true), Effect.SaveChat("Belfast"),
                Effect.CallChat(ChatCall(3, "Belfast", ApiSettings(), "P", emptyList())), Effect.CallSummary(SummaryCall(4, "Belfast", ApiSettings(), "S", emptyList())),
                Effect.CallTranslate(TranslateCall(5, "Belfast", ApiSettings(), "T", emptyList(), 4096, 0.3, 8000)), Effect.CancelTranslate,
                Effect.SaveTranslations("Belfast"), Effect.TranslateProgress(TranslationStatus(TranslateState.RUNNING, "Belfast", 3, 30)),
                Effect.ChatBusy(true), Effect.RestoreChatInput("hi"), Effect.RefreshUi,
            ),
        )
        assertEquals(
            listOf(
                "say(hi,1,true,7)", "showReply(xin chào,6.0)", "playAudio(hi,7,50)", "stopAudio", "hideBubble", "hideBubbleAfter(1000,7)",
                "setIcons(true,false,true)", "startCeremony", "holdCeremony(true)", "setCountdown(00:01:00)", "flashCountdown", "setHover(true)",
                "save(Belfast,true)", "saveChat(Belfast)", "callChat(3)", "callSummary(4)",
                "callTranslate(5,8000)", "cancelTranslate", "saveTranslations(Belfast)", "translateProgress(RUNNING,3/30)", "chatBusy(true)", "restoreChatInput(hi)", "refreshUi",
            ),
            host.log,
        )
    }
}
