package com.moemoesecretary.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Kiểm thử hành vi tương tác (đa nhấp, nhấn giữ, quà, nhẫn, rảnh, Focus, Hover, chat). Đầu vào / đầu ra là Effect thuần. */
class InteractionEngineTest {
    private val defaultGroup = "Default"
    private val oathGroup = "Starlight Oath (Oath Skin)"

    private fun q(event: String, text: String, skin: String = defaultGroup, audio: String? = "a/$text.ogg") = Quote(event, text, skin, audio)

    private fun standardQuotes(): List<Quote> = listOf(
        q("Login", "login1"), q("Secretary (Touch)", "touch1"), q("Details", "details1"), q("Secretary (Special Touch)", "special1"),
        q("Affinity (Stranger)", "stranger1"), q("Affinity (Friendly)", "friendly1"), q("Affinity (Like)", "like1"), q("Affinity (Love)", "love1"),
        q("Pledge", "pledge1"), q("Present", "present1"), q("Task", "task1"), q("Mail", "mail1"), q("Commission", "commission1"),
        q("Start mission", "start1"), q("Return from mission", "return1"),
        q("Secretary (Touch)", "oath-touch", oathGroup), q("Pledge", "oath-pledge", oathGroup),
    )

    private fun shipOf(quotes: List<Quote> = standardQuotes()) =
        ShipData("Nagato", "Nagato", listOf(Skin("Default", "u0"), Skin("Wedding", "u1")), quotes)

    private fun ctx(skinIndex: Int = 0, quotes: List<Quote> = standardQuotes(), groups: List<String?> = listOf(defaultGroup, oathGroup)) =
        CharacterContext(shipOf(quotes), skinIndex, groups)

    private class Env(val engine: InteractionEngine, val sessions: MutableMap<String, ChatSession>)

    private fun env(settings: Settings = Settings(), skinIndex: Int = 0, quotes: List<Quote> = standardQuotes(), withCharacter: Boolean = true): Env {
        val sessions = HashMap<String, ChatSession>()
        val engine = InteractionEngine(initial = settings, random = Random(1), clock = { 1_700_000_000_000L }, sessionFor = { sessions.getOrPut(it) { ChatSession(it) } })
        if (withCharacter) engine.setCharacter(ctx(skinIndex, quotes), if (skinIndex == 1) "Wedding" else "Default", 0)
        return Env(engine, sessions)
    }

    private fun List<Effect>.says() = filterIsInstance<Effect.Say>()
    private fun List<Effect>.sayTexts() = says().mapNotNull { it.quote?.text }
    private inline fun <reified T : Effect> List<Effect>.has() = any { it is T }

    private fun countsOf(points: Int) = Settings(interactionCounts = mapOf("Nagato" to points))

    // ------------------------------------------------------------------------------------------ đa nhấp
    @Test
    fun singleTapResolvesOnlyAfterTheDebounceWindow() {
        val e = env().engine
        assertTrue(e.onTap(1000).isEmpty())
        assertEquals(1350L, e.nextWakeupMs())
        assertTrue(e.onTick(1349).isEmpty())
        val fx = e.onTick(1350)
        val quote = fx.says().single().quote!!
        assertTrue(quote.event in setOf("Secretary (Touch)", "Details"), quote.event)
        assertEquals(1, e.settings.interactionCounts["Nagato"])
        assertTrue(fx.has<Effect.PlayAudio>())
        assertNull(e.nextWakeupMs()?.takeIf { it < 300_000L }, "không còn hạn chờ nhấp")
    }

    @Test
    fun everyTapExtendsTheWindow() {
        val e = env().engine
        e.onTap(0)
        e.onTap(300)
        assertEquals(650L, e.nextWakeupMs())
        assertTrue(e.onTick(400).isEmpty())
        assertEquals(listOf("details1"), e.onTick(650).sayTexts())
    }

    @Test
    fun twoThreeFourTapsPickDetailsTouchAndSpecialTouch() {
        val expected = mapOf(2 to "details1", 3 to "touch1", 4 to "special1")
        for ((count, text) in expected) {
            val e = env().engine
            repeat(count) { e.onTap(it * 100L) }
            assertEquals(listOf(text), e.onTick((count - 1) * 100L + 350).sayTexts(), "$count lần nhấp")
        }
    }

    @Test
    fun fifthTapResolvesImmediatelyWithAffinityTierVoice() {
        val e = env().engine
        var last = emptyList<Effect>()
        repeat(5) { last = e.onTap(it * 100L) }
        assertEquals(listOf("stranger1"), last.sayTexts())
        assertEquals(1, e.settings.interactionCounts["Nagato"]) // +1 cho CẢ cú nhấp, không phải +5
        assertTrue(e.onTick(5000).isEmpty())
    }

    @Test
    fun tierVoiceFollowsPointsAndOathSkinAlwaysUsesLove() {
        // 99 + 1 = 100 -> bậc Like, và vừa chạm mốc 100 nên có thông báo thăng cấp
        val like = env(countsOf(99)).engine
        var last = emptyList<Effect>()
        repeat(5) { last = like.onTap(it * 100L) }
        assertEquals(listOf("like1"), last.sayTexts())
        assertEquals(100, like.settings.interactionCounts["Nagato"])
        assertTrue(last.says().single().notices.contains(Notice.AffinityUp("Nagato", "Like (100)")))

        // Oath Skin: luôn là thoại Love dù mới 1 điểm
        val oath = env(Settings(), skinIndex = 1).engine
        var oathLast = emptyList<Effect>()
        repeat(5) { oathLast = oath.onTap(it * 100L) }
        assertEquals(listOf("love1"), oathLast.sayTexts())
    }

    @Test
    fun tapWithoutACharacterDoesNothing() {
        val e = env(withCharacter = false).engine
        assertTrue(e.onTap(0).isEmpty())
        assertTrue(e.onTick(1000).isEmpty())
    }

    // ------------------------------------------------------------------------------------------ chọn câu thoại
    @Test
    fun ownSkinQuotesWinOverTheDefaultOnes() {
        val e = env(Settings(), skinIndex = 1).engine
        e.onTap(0)
        assertEquals(listOf("oath-touch"), e.onTick(350).sayTexts())
    }

    @Test
    fun skinWithoutOwnQuotesFallsBackToDefaultQuotes() {
        val sessions = HashMap<String, ChatSession>()
        val e = InteractionEngine(Settings(), Random(1), { 0L }) { sessions.getOrPut(it) { ChatSession(it) } }
        e.setCharacter(ctx(1, groups = listOf(defaultGroup, null)), "Wedding", 0)
        e.onTap(0)
        val text = e.onTick(350).sayTexts().single()
        assertTrue(text == "touch1" || text == "details1", text)
    }

    @Test
    fun voiceWithAudioIsPreferredWhileNotMuted() {
        val quotes = listOf(q("Details", "no-audio", audio = null), q("Details", "with-audio"))
        repeat(5) { // cố ý lặp: kết quả không được phụ thuộc vào bộ sinh số
            val e = env(Settings(), quotes = quotes).engine
            e.onTap(0); e.onTap(100)
            val fx = e.onTick(450)
            assertEquals(listOf("with-audio"), fx.sayTexts())
            assertTrue(fx.has<Effect.PlayAudio>())
        }
    }

    @Test
    fun mutedPlaysNoAudio() {
        val e = env(Settings(audioVolume = 0)).engine
        e.onTap(0); e.onTap(100)
        val fx = e.onTick(450)
        assertEquals(listOf("details1"), fx.sayTexts())
        assertFalse(fx.has<Effect.PlayAudio>())
    }

    @Test
    fun postOathLinesStayLockedUntilTheCharacterIsOathed() {
        val quotes = listOf(q("Secretary (Touch)", "touch1"), q("Secretary (Touch) (Oath)", "married-touch"))
        repeat(8) {
            val e = InteractionEngine(Settings(), Random(it), { 0L }) { ChatSession(it) }
            e.setCharacter(ctx(0, quotes), "Default", 0)
            e.onTap(0)
            assertEquals(listOf("touch1"), e.onTick(350).sayTexts())
        }
        val oathed = InteractionEngine(Settings(oathedCharacters = listOf("Nagato")), Random(3), { 0L }) { ChatSession(it) }
        oathed.setCharacter(ctx(0, quotes), "Default", 0)
        val seen = HashSet<String>()
        for (i in 0 until 40) { oathed.onTap(i * 1000L); seen += oathed.onTick(i * 1000L + 350).sayTexts() }
        assertTrue("married-touch" in seen, "đã kết hôn thì được phát thoại sau kết hôn: $seen")
    }

    // ------------------------------------------------------------------------------------------ điểm, quà, nhẫn
    @Test
    fun reachingThousandPointsCreatesOnePendingGiftAndTheIcon() {
        val e = env(countsOf(999)).engine
        e.onTap(0)
        val fx = e.onTick(350)
        assertEquals(1000, e.settings.interactionCounts["Nagato"])
        assertEquals(mapOf("Nagato" to listOf(1000)), e.settings.pendingGifts)
        assertTrue(fx.says().single().notices.contains(Notice.GiftNew("Nagato")))
        assertTrue(fx.any { it is Effect.SetIcons && it.gift })
        assertTrue(fx.any { it is Effect.Save && !it.immediate })
    }

    @Test
    fun anAlreadyClaimedGiftIsNeverOfferedAgain() {
        val e = env(Settings(interactionCounts = mapOf("Nagato" to 999), claimedGifts = mapOf("Nagato" to listOf(1000)))).engine
        e.onTap(0)
        e.onTick(350)
        assertTrue(e.settings.pendingGifts.isEmpty())
    }

    @Test
    fun openingGiftsGoesFromSmallestMilestoneAndKeepsTheIconWhileSomeRemain() {
        val e = env(Settings(pendingGifts = mapOf("Nagato" to listOf(1000, 2000)))).engine
        val first = e.onGiftClicked(0)
        assertEquals(listOf("present1"), first.sayTexts())
        assertTrue(first.says().single().notices.contains(Notice.GiftOpened("Nagato", 1000)))
        assertEquals(mapOf("Nagato" to listOf(2000)), e.settings.pendingGifts)
        assertEquals(mapOf("Nagato" to listOf(1000)), e.settings.claimedGifts)
        assertTrue(first.any { it is Effect.SetIcons && it.gift })

        val second = e.onGiftClicked(10)
        assertTrue(e.settings.pendingGifts.isEmpty())
        assertEquals(mapOf("Nagato" to listOf(1000, 2000)), e.settings.claimedGifts)
        assertTrue(second.any { it is Effect.SetIcons && !it.gift })

        val third = e.onGiftClicked(20) // không còn hộp nào
        assertTrue(third.says().isEmpty())
    }

    @Test
    fun giftWithoutPresentLineFallsBackToLoveLine() {
        val quotes = standardQuotes().filter { it.event != "Present" }
        val e = env(Settings(pendingGifts = mapOf("Nagato" to listOf(1000))), quotes = quotes).engine
        assertEquals(listOf("love1"), e.onGiftClicked(0).sayTexts())
    }

    @Test
    fun ringShowsOnlyAtLoveNotMarriedAndNotInOathSkin() {
        assertTrue(env(countsOf(150)).engine.shouldShowOathRing())
        assertFalse(env(countsOf(149)).engine.shouldShowOathRing())
        assertFalse(env(Settings(interactionCounts = mapOf("Nagato" to 150), oathedCharacters = listOf("nagato"))).engine.shouldShowOathRing())
        assertFalse(env(countsOf(150), skinIndex = 1).engine.shouldShowOathRing())
        assertFalse(env(countsOf(500), withCharacter = false).engine.shouldShowOathRing())
    }

    @Test
    fun reachingLoveAnnouncesTheRing() {
        val e = env(countsOf(149)).engine
        e.onTap(0)
        val fx = e.onTick(350)
        assertEquals(
            listOf(Notice.AffinityUp("Nagato", "Love (150)"), Notice.RingAvailable("Nagato")),
            fx.says().single().notices,
        )
        assertTrue(fx.any { it is Effect.SetIcons && it.ring })
    }

    @Test
    fun droppingTheRingStartsTheCeremonyOnceSavesAtOnceAndAddsNoPoints() {
        val e = env(countsOf(150)).engine
        val fx = e.onRingDropped(0)
        assertEquals(listOf("Nagato"), e.settings.oathedCharacters)
        assertEquals(150, e.settings.interactionCounts["Nagato"])
        assertTrue(fx.any { it is Effect.Save && it.immediate && it.settings.oathedCharacters == listOf("Nagato") })
        assertTrue(fx.has<Effect.StartCeremony>())
        assertTrue(fx.any { it is Effect.SetIcons && !it.ring })
        val say = fx.says().single()
        assertEquals("pledge1", say.quote!!.text)
        assertEquals(listOf<Notice>(Notice.OathDone("Nagato")), say.notices)
        assertTrue(say.persist, "giữ bong bóng tới khi giọng Pledge hết")
        assertTrue(fx.contains(Effect.HoldCeremony(true)))
        assertTrue(fx.has<Effect.PlayAudio>())
        assertTrue(e.onRingDropped(100).isEmpty(), "chặn trao nhẫn lần hai")
        assertFalse(e.shouldShowOathRing())
    }

    @Test
    fun ringDropIsRejectedWhenConditionsNoLongerHold() {
        val e = env(countsOf(149)).engine
        assertTrue(e.onRingDropped(0).isEmpty())
        assertTrue(e.settings.oathedCharacters.isEmpty())
    }

    @Test
    fun ceremonyWithoutAudioOnlyShowsTheCongratulation() {
        val quotes = standardQuotes().map { if (it.event == "Pledge") it.copy(audioUrl = null) else it }
        val fx = env(countsOf(150), quotes = quotes).engine.onRingDropped(0)
        val say = fx.says().single()
        assertFalse(say.persist)
        assertFalse(fx.contains(Effect.HoldCeremony(true)))
        assertFalse(fx.has<Effect.PlayAudio>())
    }

    @Test
    fun longPressPlaysDefaultSkinPledgeAndCountsOnePoint() {
        val e = env(Settings(), skinIndex = 1).engine
        e.onTap(0) // nhấn giữ ngắt chuỗi nhấp đang chờ
        val fx = e.onLongPress(100)
        assertEquals(listOf("pledge1"), fx.sayTexts(), "luôn lấy từ trang phục mặc định")
        assertEquals(1, e.settings.interactionCounts["Nagato"])
        assertTrue(e.onTick(1000).isEmpty())
    }

    @Test
    fun resettingProgressClearsPointsGiftsAndRing() {
        val e = env(Settings(interactionCounts = mapOf("Nagato" to 300, "Other" to 5), pendingGifts = mapOf("Nagato" to listOf(1000)), oathedCharacters = listOf("Nagato"))).engine
        val fx = e.resetCharacterProgress()
        assertEquals(mapOf("Other" to 5), e.settings.interactionCounts)
        assertTrue(e.settings.pendingGifts.isEmpty() && e.settings.claimedGifts.isEmpty() && e.settings.oathedCharacters.isEmpty())
        assertTrue(fx.any { it is Effect.SetIcons && !it.ring && !it.gift }, "điểm về 0 nên nhẫn ẩn; sẽ hiện lại khi đủ 150")
    }

    // ------------------------------------------------------------------------------------------ giữ giọng nói
    @Test
    fun voiceHoldFollowsTheRealVoiceLength() {
        val e = env(countsOf(150)).engine
        val fx = e.onRingDropped(0)
        val token = fx.says().single().token
        assertEquals(30_000L, e.nextWakeupMs()) // chốt chặn VOICE_HOLD_MAX_S
        assertTrue(e.onVoiceStarted(token, 2.0, 100).isEmpty())
        assertEquals(2_400L, e.nextWakeupMs()) // 100 + (2,0 + 0,3 s đệm)
        val end = e.onTick(2_400)
        assertTrue(end.contains(Effect.HoldCeremony(false)))
        assertTrue(end.contains(Effect.HideBubbleAfter(InteractionConstants.HOLD_TAIL_MS, token)))
        assertTrue(e.onTick(3_000).isEmpty())
    }

    @Test
    fun failedVoiceStopsHoldingWithALongerTail() {
        val e = env(countsOf(150)).engine
        val token = e.onRingDropped(0).says().single().token
        val fx = e.onVoiceStarted(token, null, 50)
        assertTrue(fx.contains(Effect.HoldCeremony(false)))
        assertTrue(fx.contains(Effect.HideBubbleAfter(InteractionConstants.HOLD_FAIL_TAIL_MS, token)))
    }

    @Test
    fun aNewerLineReleasesTheHold() {
        val e = env(countsOf(150)).engine
        e.onRingDropped(0)
        e.onTap(10); e.onTap(20)
        val fx = e.onTick(400)
        assertTrue(fx.contains(Effect.HoldCeremony(false)))
        assertTrue(fx.contains(Effect.StopAudio))
    }

    @Test
    fun aStaleVoiceCallbackIsIgnored() {
        val e = env(countsOf(150)).engine
        val token = e.onRingDropped(0).says().single().token
        assertTrue(e.onVoiceStarted(token + 99, 1.0, 0).isEmpty())
    }

    // ------------------------------------------------------------------------------------------ rảnh
    @Test
    fun idleVoicesRotateTaskMailCommission() {
        val e = env(Settings(idleVoiceInterval = 10)).engine // setCharacter(now = 0) đã hẹn 10 s
        assertEquals(10_000L, e.nextWakeupMs())
        assertTrue(e.onTick(9_999).isEmpty())
        val seen = (1..4).map { e.onTick(it * 10_000L).sayTexts().single() }
        assertEquals(listOf("task1", "mail1", "commission1", "task1"), seen)
    }

    @Test
    fun idleIsSkippedWhileDraggingOrWithADialogOpen() {
        val e = env(Settings(idleVoiceInterval = 10)).engine
        e.pressed = true
        assertTrue(e.onTick(10_000).isEmpty())
        e.pressed = false; e.dialogOpen = true
        assertTrue(e.onTick(20_000).isEmpty())
        e.dialogOpen = false
        assertEquals(listOf("task1"), e.onTick(30_000).sayTexts())
    }

    @Test
    fun idleCanBeTurnedOff() {
        val e = env(Settings(idleVoiceInterval = 0)).engine
        assertNull(e.nextWakeupMs())
        e.setIdleInterval(30, "sec", notify = false, now = 0)
        assertEquals(30_000L, e.nextWakeupMs())
        assertEquals("sec", e.settings.idleVoiceUnit)
        e.setIdleInterval(5, null, notify = false, now = 0) // kẹp tối thiểu 10 s
        assertEquals(10, e.settings.idleVoiceInterval)
        e.setIdleInterval(0, null, notify = true, now = 0)
        assertNull(e.nextWakeupMs())
    }

    // ------------------------------------------------------------------------------------------ Hover, Focus
    @Test
    fun hoverTogglesAndHidesTheChatIcon() {
        val e = env(Settings(chatbotEnabled = true)).engine
        val on = e.setHover(true, notify = true, now = 0)
        assertTrue(on.contains(Effect.SetHover(true)))
        assertTrue(on.any { it is Effect.SetIcons && !it.chat })
        val say = on.says().single()
        assertEquals("start1", say.quote!!.text)
        assertEquals(listOf<Notice>(Notice.HoverOn), say.notices)
        val off = e.setHover(false, notify = true, now = 10)
        assertTrue(off.any { it is Effect.SetIcons && it.chat })
        assertEquals("return1", off.says().single().quote!!.text)
    }

    @Test
    fun focusRunsDownThenCompletesAndUnlocksHover() {
        val e = env().engine
        val start = e.startFocus(60, 0)
        assertEquals(60, e.settings.focusLastSeconds)
        assertTrue(e.focusActive)
        assertTrue(start.contains(Effect.SetHover(true)))
        assertTrue(start.contains(Effect.SetCountdown("00:01:00")))
        assertEquals(listOf<Notice>(Notice.FocusStarted("00:01:00")), start.says().single().notices)
        assertEquals("start1", start.says().single().quote!!.text)

        assertTrue(e.onTick(250).contains(Effect.SetCountdown("00:01:00")))
        assertTrue(e.onTick(1_100).contains(Effect.SetCountdown("00:00:59")))
        assertEquals(59, e.focusRemainingSeconds)
        assertTrue(e.startFocus(30, 1_200).isEmpty(), "đang Focus thì bỏ qua yêu cầu mới")

        val locked = e.setHover(false, notify = true, now = 1_300)
        assertTrue(locked.contains(Effect.FlashCountdown) && !locked.has<Effect.SetHover>(), "Hover bị khoá suốt phiên")

        val done = e.onTick(60_000)
        assertFalse(e.focusActive)
        assertTrue(done.contains(Effect.SetCountdown(null)))
        assertTrue(done.contains(Effect.SetHover(false)))
        val say = done.says().single()
        assertEquals("return1", say.quote!!.text)
        assertEquals(listOf<Notice>(Notice.FocusDone("00:01:00")), say.notices)
    }

    @Test
    fun focusSilencesIdleAndCancelRestoresIt() {
        val e = env(Settings(idleVoiceInterval = 10)).engine
        e.startFocus(100, 0)
        assertTrue(e.onTick(10_000).says().isEmpty(), "Focus: im lặng hoàn toàn")
        val cancel = e.cancelFocus(11_000)
        assertFalse(e.focusActive)
        assertEquals(listOf<Notice>(Notice.FocusCancelled), cancel.says().single().notices)
        assertEquals(21_000L, e.nextWakeupMs(), "thoại rảnh được hẹn lại sau khi huỷ")
        assertTrue(e.cancelFocus(12_000).isEmpty())
    }

    @Test
    fun focusSecondsAreClampedToTheValidRange() {
        val e = env().engine
        e.startFocus(10_000_000, 0)
        assertEquals(TimeUtil.FOCUS_MAX, e.settings.focusLastSeconds)
        assertEquals(TimeUtil.FOCUS_MAX, e.focusRemainingSeconds)
    }

    // ------------------------------------------------------------------------------------------ trang phục
    @Test
    fun onlyTheLastSkinChangeSpeaks() {
        val e = env().engine
        val first = e.onSkinApplied(1, "Wedding", 0)
        assertEquals("Wedding", e.settings.skinName)
        assertTrue(first.says().single().notices.contains(Notice.SkinChanged("Wedding")))
        e.onSkinApplied(0, "Default", 100)
        assertTrue(e.onTick(1_100).says().isEmpty(), "hạn của lần đổi trước đã bị dời")
        assertEquals(listOf("login1"), e.onTick(1_200).sayTexts())
    }

    @Test
    fun skinVoiceCanBeDisabled() {
        val e = env(Settings(skinVoice = false)).engine
        e.onSkinApplied(1, "Wedding", 0)
        assertTrue(e.onTick(5_000).says().isEmpty())
    }

    @Test
    fun wearingTheOathSkinHidesTheRing() {
        val e = env(countsOf(150)).engine
        assertTrue(e.onSkinApplied(1, "Wedding", 0).any { it is Effect.SetIcons && !it.ring })
        assertTrue(e.onSkinApplied(0, "Default", 10).any { it is Effect.SetIcons && it.ring })
    }

    // ------------------------------------------------------------------------------------------ Chatbot
    private fun chatSettings(key: String = "sk-1") = Settings(chatbotEnabled = true, chatApiKey = key)

    private fun callOf(fx: List<Effect>): ChatCall = fx.filterIsInstance<Effect.CallChat>().single().call

    @Test
    fun submitBuildsTheCallAndIgnoresDoubleSend() {
        val env = env(chatSettings())
        val fx = env.engine.onChatSubmit("  hi  ", 0)
        val call = callOf(fx)
        assertEquals("Nagato", call.shipName)
        assertEquals(listOf(ROLE_USER to "hi"), call.turns)
        assertEquals("sk-1", call.settings.apiKey)
        assertTrue(call.systemPrompt.contains("NHẬP VAI Nagato"))
        assertTrue(call.systemPrompt.contains("Trang phục hiện tại: Default"))
        assertTrue(fx.contains(Effect.ChatBusy(true)))
        assertTrue(fx.contains(Effect.SaveChat("Nagato")))
        assertEquals(Effect.Say(null, listOf(Notice.ChatThinking), true), fx.says().single())
        assertEquals(1, env.sessions.getValue("Nagato").messages.size)
        assertTrue(env.engine.onChatSubmit("again", 10).isEmpty(), "đang chờ trả lời thì không gửi chồng")
    }

    @Test
    fun replyIsStoredNormalisedAndShown() {
        val env = env(chatSettings())
        val call = callOf(env.engine.onChatSubmit("hi", 0))
        val fx = env.engine.onChatReply(call.requestId, "  **Chào** Chỉ huy!  ", 100)
        assertTrue(fx.contains(Effect.ShowReply("Chào Chỉ huy!", 6.0)))
        assertTrue(fx.contains(Effect.ChatBusy(false)))
        assertEquals(listOf("hi", "Chào Chỉ huy!"), env.sessions.getValue("Nagato").messages.map { it.content })
        assertEquals(listOf(ROLE_USER, ROLE_ASSISTANT), env.sessions.getValue("Nagato").messages.map { it.role })
        assertTrue(env.engine.onChatSubmit("next", 200).isNotEmpty(), "gửi tiếp được sau khi có trả lời")
    }

    @Test
    fun theSecondCallCarriesTheTrimmedHistory() {
        val env = env(Settings(chatbotEnabled = true, chatApiKey = "k", chatHistoryLimit = 2))
        val c1 = callOf(env.engine.onChatSubmit("q1", 0))
        env.engine.onChatReply(c1.requestId, "a1", 1)
        val c2 = callOf(env.engine.onChatSubmit("q2", 2))
        // giới hạn 2 tin: [a1, q2] -> lượt đầu là của trợ lý nên bị bỏ -> chỉ còn q2
        assertEquals(listOf(ROLE_USER to "q2"), c2.turns)
    }

    @Test
    fun errorRollsBackTheMessageAndRestoresTheInput() {
        val env = env(chatSettings())
        val call = callOf(env.engine.onChatSubmit("hi", 0))
        val fx = env.engine.onChatError(call.requestId, ChatApiError("quota", status = 429), 50)
        assertTrue(env.sessions.getValue("Nagato").isEmpty())
        assertTrue(fx.contains(Effect.RestoreChatInput("hi")))
        assertTrue(fx.contains(Effect.ChatBusy(false)))
        assertEquals(listOf<Notice>(Notice.ChatError("quota", 429, Settings().chatModel)), fx.says().single().notices)
    }

    @Test
    fun emptyReplyCountsAsAnError() {
        val env = env(chatSettings())
        val call = callOf(env.engine.onChatSubmit("hi", 0))
        val fx = env.engine.onChatReply(call.requestId, "  **  ", 10)
        assertTrue(fx.contains(Effect.RestoreChatInput("hi")))
        assertEquals("empty", (fx.says().single().notices.single() as Notice.ChatError).kind)
        assertTrue(env.sessions.getValue("Nagato").isEmpty())
    }

    @Test
    fun missingKeyOrCharacterIsReportedWithoutACall() {
        val noKey = env(chatSettings(key = "")).engine.onChatSubmit("hi", 0)
        assertFalse(noKey.has<Effect.CallChat>())
        assertEquals(listOf<Notice>(Notice.ChatError("no_key")), noKey.says().single().notices)
        val noShip = env(chatSettings(), withCharacter = false).engine.onChatSubmit("hi", 0)
        assertEquals(listOf<Notice>(Notice.ChatNeedShip), noShip.says().single().notices)
        assertTrue(env(chatSettings()).engine.onChatSubmit("   ", 0).isEmpty())
    }

    @Test
    fun aReplyArrivingAfterTheHistoryWasClearedIsDropped() {
        val env = env(chatSettings())
        val call = callOf(env.engine.onChatSubmit("hi", 0))
        env.sessions.getValue("Nagato").clear() // người dùng xoá lịch sử trong lúc chờ
        val fx = env.engine.onChatReply(call.requestId, "muộn", 10)
        assertFalse(fx.has<Effect.ShowReply>())
        assertTrue(fx.contains(Effect.ChatBusy(false)))
        assertTrue(env.sessions.getValue("Nagato").isEmpty())
    }

    @Test
    fun switchingCharacterKeepsTheLateReplyButDoesNotShowIt() {
        val env = env(chatSettings())
        val call = callOf(env.engine.onChatSubmit("hi", 0))
        env.engine.setCharacter(CharacterContext(ShipData("Belfast", "Belfast", listOf(Skin("Default", "u")), emptyList()), 0, listOf(defaultGroup)), "Default", 5)
        val fx = env.engine.onChatReply(call.requestId, "xin chào", 10)
        assertFalse(fx.has<Effect.ShowReply>())
        assertEquals(listOf("hi", "xin chào"), env.sessions.getValue("Nagato").messages.map { it.content })
        assertTrue(env.engine.onChatSubmit("tin cho Belfast", 20).isNotEmpty(), "không bị kẹt trạng thái bận")
    }

    @Test
    fun turningTheChatbotOffCancelsTheWaitAndHidesTheIcon() {
        val env = env(chatSettings())
        val call = callOf(env.engine.onChatSubmit("hi", 0))
        val fx = env.engine.setChatbotEnabled(false, notify = true, now = 5)
        assertTrue(fx.contains(Effect.ChatBusy(false)))
        assertTrue(fx.any { it is Effect.SetIcons && !it.chat })
        assertEquals(listOf<Notice>(Notice.ChatToggled(false)), fx.says().single().notices)
        assertFalse(env.engine.onChatReply(call.requestId, "x", 10).has<Effect.ShowReply>())
        val on = env.engine.setChatbotEnabled(true, notify = true, now = 20)
        assertTrue(on.any { it is Effect.SetIcons && it.chat })
    }

    @Test
    fun enablingWithoutAKeyPointsTheUserToTheKey() {
        val fx = env(Settings(chatApiKey = "")).engine.setChatbotEnabled(true, notify = true, now = 0)
        assertEquals(listOf<Notice>(Notice.ChatError("no_key")), fx.says().single().notices)
    }

    @Test
    fun movingTheCharacterSavesTheFootPositionOnceAndDeferred() {
        val e = env().engine
        val pos = OverlayPosition(0.4, 0.8)
        val fx = e.setOverlayPosition(pos, 0)
        assertEquals(pos, e.settings.overlayPosition)
        assertTrue(fx.any { it is Effect.Save && !it.immediate && it.settings.overlayPosition == pos })
        assertTrue(e.setOverlayPosition(pos, 10).isEmpty(), "cùng vị trí thì không ghi lại")
    }

    // ------------------------------------------------------------------------------------------ thoát
    @Test
    fun shutdownFlushesSettingsAndStopsAllTimers() {
        val e = env(countsOf(3)).engine
        e.onTap(0)
        val fx = e.shutdown()
        assertTrue(fx.any { it is Effect.Save && it.immediate && it.settings.interactionCounts["Nagato"] == 3 })
        assertTrue(fx.contains(Effect.StopAudio))
        assertNull(e.nextWakeupMs())
        assertTrue(e.onTick(100_000).isEmpty())
        assertTrue(e.shutdown().isEmpty())
        assertNotNull(e.settings)
    }

    // ------------------------------------------------------------------------------------------ chào khi nạp xong
    @Test
    fun greetingPlaysTheLoginQuoteWithItsVoiceAndCostsNoPoint() {
        val e = env().engine
        val fx = e.greet(0)
        val say = fx.says().single()
        assertEquals("login1", say.quote?.text)
        assertTrue(say.notices.isEmpty())
        assertTrue(fx.has<Effect.PlayAudio>())
        assertTrue(e.settings.interactionCounts.isEmpty(), "chào không tính điểm tương tác")
    }

    @Test
    fun greetingPrefersLoginThenSelfIntroductionThenAcquisition() {
        fun greeted(vararg events: String): String? =
            env(quotes = events.map { q(it, "t-$it") }).engine.greet(0).sayTexts().singleOrNull()
        assertEquals("t-Login", greeted("Acquisition", "Self Introduction", "Login"))
        assertEquals("t-Self Introduction", greeted("Acquisition", "Self Introduction", "Secretary (Touch)"))
        assertEquals("t-Acquisition", greeted("Secretary (Touch)", "Acquisition"))
    }

    @Test
    fun greetingFallsBackToTheReadyNoticeWhenThereIsNothingToSay() {
        val fx = env(quotes = emptyList()).engine.greet(0)
        val say = fx.says().single()
        assertNull(say.quote)
        assertEquals(listOf<Notice>(Notice.ShipReady("Nagato")), say.notices)
        assertFalse(fx.has<Effect.PlayAudio>())
    }

    @Test
    fun greetingWithTheVolumeOffShowsTheTextOnly() {
        val fx = env(Settings(audioVolume = 0)).engine.greet(0)
        assertEquals(listOf("login1"), fx.sayTexts())
        assertFalse(fx.has<Effect.PlayAudio>())
    }

    @Test
    fun greetingNeedsACharacterAndIsSilentAfterShutdown() {
        assertTrue(env(withCharacter = false).engine.greet(0).isEmpty())
        val e = env().engine
        e.shutdown()
        assertTrue(e.greet(0).isEmpty())
    }

    @Test
    fun aDefaultSkinWithoutAMatchedGroupGreetsWithTheNoticeInsteadOfCrashing() {
        // trường hợp đang điều tra ở Nagato: nhóm thoại mặc định chưa ghép được với trang phục nào
        val engine = InteractionEngine(Settings(), Random(1), { 0L }) { ChatSession(it) }
        engine.setCharacter(CharacterContext(shipOf(), 0, listOf(null, null)), "Default", 0)
        val say = engine.greet(0).says().single()
        assertNull(say.quote)
        assertEquals(listOf<Notice>(Notice.ShipReady("Nagato")), say.notices)
    }
}
