package com.moemoesecretary.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Chế độ decor của engine ([InteractionEngine.decor]): chạm / nhấn giữ vẫn nói và phát giọng, nhưng điểm, quà, nhẫn và thông báo mốc
 * đứng yên; tắt cờ thì mọi thứ chạy lại như cũ. Kèm vòng voice rảnh Task -> Mail -> Commission -> Task Complete.
 */
class DecorModeTest {
    private val group = "Default"

    private fun q(event: String, text: String) = Quote(event, text, group, "a/$text.ogg")

    private fun allQuotes(): List<Quote> = listOf(
        q("Login", "login1"), q("Secretary (Touch)", "touch1"), q("Details", "details1"), q("Secretary (Special Touch)", "special1"),
        q("Affinity (Stranger)", "stranger1"), q("Affinity (Friendly)", "friendly1"), q("Affinity (Like)", "like1"), q("Affinity (Love)", "love1"),
        q("Pledge", "pledge1"), q("Present", "present1"),
        q("Task", "task1"), q("Mail", "mail1"), q("Commission", "commission1"), q("Task Complete", "taskc1"),
    )

    private fun engine(settings: Settings = Settings(), quotes: List<Quote> = allQuotes(), decor: Boolean = false): InteractionEngine {
        val sessions = HashMap<String, ChatSession>()
        val e = InteractionEngine(initial = settings, random = Random(1), clock = { 1_700_000_000_000L }, sessionFor = { sessions.getOrPut(it) { ChatSession(it) } })
        e.setCharacter(CharacterContext(ShipData("Nagato", "Nagato", listOf(Skin("Default", "u0")), quotes), 0, listOf(group)), "Default", 0)
        e.decor = decor
        return e
    }

    private fun List<Effect>.says() = filterIsInstance<Effect.Say>()
    private fun List<Effect>.sayTexts() = says().mapNotNull { it.quote?.text }

    /** Một cú nhấp gồm [count] lần chạm cách nhau 100 ms, rồi chờ hết khoảng gộp nhấp; trả về mọi Effect sinh ra. Thời gian chạy tiếp từ [startMs]. */
    private fun InteractionEngine.clicks(count: Int, startMs: Long): List<Effect> {
        val out = ArrayList<Effect>()
        var t = startMs
        repeat(count) { out += onTap(t); t += 100 }
        out += onTick(t + 400)
        return out
    }

    private fun Settings.progress() = listOf(interactionCounts, pendingGifts, claimedGifts, oathedCharacters)

    // ------------------------------------------------------------------------------------------ điểm, quà, nhẫn đứng yên
    @Test
    fun decorTapsAndLongPressKeepProgressButStillSpeakAndPlayAudio() {
        val start = Settings(interactionCounts = mapOf("Nagato" to 20), pendingGifts = mapOf("Nagato" to listOf(1000)))
        val e = engine(start, decor = true)
        val all = ArrayList<Effect>()
        var t = 0L
        for (taps in 1..5) {
            all += e.clicks(taps, t)
            t += 5_000
        }
        all += e.onLongPress(t)

        assertEquals(start.progress(), e.settings.progress())
        assertEquals(6, all.says().size, "5 loại nhấp + 1 lần nhấn giữ, mỗi lần một câu")
        assertTrue(all.says().all { it.quote != null && it.notices.isEmpty() }, "có lời thoại, không có thông báo mốc")
        assertTrue(all.any { it is Effect.PlayAudio }, "vẫn phát giọng")
        assertTrue(all.none { it is Effect.Save }, "không ghi cài đặt")
        assertTrue(all.none { it is Effect.SetIcons || it is Effect.RefreshUi }, "không đụng biểu tượng quà / nhẫn")
    }

    @Test
    fun decorLongPressStillPlaysPledge() {
        val fx = engine(decor = true).onLongPress(0)
        assertEquals(listOf("pledge1"), fx.sayTexts())
        assertTrue(fx.any { it is Effect.PlayAudio })
    }

    @Test
    fun justBelowAGiftMilestoneNeverJumpsInDecorAndCountsAgainOnceDecorIsOff() {
        val e = engine(Settings(interactionCounts = mapOf("Nagato" to 999)), decor = true)
        val fx = e.clicks(1, 0) + e.clicks(1, 5_000) + e.clicks(3, 10_000)
        assertEquals(999, e.settings.interactionCounts["Nagato"])
        assertTrue(e.settings.pendingGifts.isEmpty())
        assertTrue(fx.says().none { s -> s.notices.any { it is Notice.GiftNew } })

        e.decor = false
        val after = e.clicks(1, 20_000)
        assertEquals(1000, e.settings.interactionCounts["Nagato"]) // tắt cờ: cộng điểm như cũ
        assertEquals(listOf(1000), e.settings.pendingGifts["Nagato"])
        assertTrue(after.says().any { s -> s.notices.any { it is Notice.GiftNew } })
    }

    @Test
    fun justBelowLoveNeverRaisesTheRingInDecor() {
        val e = engine(Settings(interactionCounts = mapOf("Nagato" to 149)), decor = true)
        val fx = e.clicks(1, 0)
        assertEquals(149, e.settings.interactionCounts["Nagato"])
        assertFalse(e.shouldShowOathRing())
        assertTrue(fx.says().none { s -> s.notices.any { it is Notice.RingAvailable || it is Notice.AffinityUp } })

        e.decor = false
        val after = e.clicks(1, 5_000)
        assertEquals(150, e.settings.interactionCounts["Nagato"])
        assertTrue(e.shouldShowOathRing())
        assertTrue(after.says().any { s -> s.notices.any { it is Notice.RingAvailable } })
    }

    @Test
    fun aRingThatWasAlreadyEarnedWaitsForTheMainScreen() {
        val e = engine(Settings(interactionCounts = mapOf("Nagato" to 150)), decor = true)
        assertTrue(e.onRingDropped(0).isEmpty(), "decor từ chối: host đưa nhẫn về")
        assertTrue(e.settings.oathedCharacters.isEmpty())
        assertTrue(e.shouldShowOathRing(), "nhẫn vẫn còn đó")

        e.decor = false
        assertTrue(e.onRingDropped(10).any { it is Effect.StartCeremony })
        assertTrue(e.settings.oathedCharacters.any { norm(it) == norm("Nagato") })
    }

    @Test
    fun aGiftThatWasAlreadyEarnedWaitsForTheMainScreen() {
        val e = engine(Settings(interactionCounts = mapOf("Nagato" to 1000), pendingGifts = mapOf("Nagato" to listOf(1000))), decor = true)
        assertTrue(e.onGiftClicked(0).isEmpty())
        assertEquals(listOf(1000), e.settings.pendingGifts["Nagato"])
        assertTrue(e.settings.claimedGifts.isEmpty())

        e.decor = false
        assertTrue(e.onGiftClicked(10).says().isNotEmpty())
        assertTrue(e.settings.pendingGifts.isEmpty())
        assertEquals(listOf(1000), e.settings.claimedGifts["Nagato"])
    }

    @Test
    fun affinityTierVoiceUsesTheStoredPointsInDecor() {
        // 49 điểm đang lưu: decor đọc đúng 49 (Stranger); bình thường cú nhấp này thành 50 điểm (Friendly)
        val stored = Settings(interactionCounts = mapOf("Nagato" to 49))
        assertEquals(listOf("stranger1"), engine(stored, decor = true).clicks(5, 0).sayTexts())
        assertEquals(listOf("friendly1"), engine(stored, decor = false).clicks(5, 0).sayTexts())
    }

    // ------------------------------------------------------------------------------------------ voice khi rảnh
    @Test
    fun idleVoicesRotateTaskMailCommissionTaskComplete() {
        val e = engine(Settings(idleVoiceInterval = 10))
        val seen = (1..5).map { e.onTick(it * 10_000L).sayTexts().single() }
        assertEquals(listOf("task1", "mail1", "commission1", "taskc1", "task1"), seen)
    }

    @Test
    fun idleVoicesAlsoRunInDecorWithoutTouchingSettings() {
        val e = engine(Settings(idleVoiceInterval = 10), decor = true)
        val fx = (1..4).flatMap { e.onTick(it * 10_000L) }
        assertEquals(listOf("task1", "mail1", "commission1", "taskc1"), fx.sayTexts())
        assertTrue(fx.none { it is Effect.Save })
    }

    @Test
    fun idleCycleSkipsEntriesTheShipDoesNotHave() {
        val noMail = allQuotes().filter { it.event != "Mail" }
        val e = engine(Settings(idleVoiceInterval = 10), noMail)
        assertEquals(listOf("task1", "commission1", "taskc1", "task1"), (1..4).map { e.onTick(it * 10_000L).sayTexts().single() })

        val onlyComplete = allQuotes().filter { it.event == "Task Complete" }
        val f = engine(Settings(idleVoiceInterval = 10), onlyComplete)
        assertEquals(listOf("taskc1", "taskc1", "taskc1"), (1..3).map { f.onTick(it * 10_000L).sayTexts().single() })

        val none = engine(Settings(idleVoiceInterval = 10), allQuotes().filter { it.event == "Login" })
        assertTrue(none.onTick(10_000).sayTexts().isEmpty())
        assertEquals(20_000L, none.nextWakeupMs(), "không có mục nào: im lặng nhưng vẫn hẹn lại lần sau")
    }

    // ------------------------------------------------------------------------------------------ tên mục thoại
    @Test
    fun taskCompleteIsItsOwnEntryAndDoesNotCollideWithThePythonSets() {
        assertTrue(VoiceRules.voiceMatches("Task Complete", VoiceNames.TASK_COMPLETE))
        assertFalse(VoiceRules.voiceMatches("Task Complete", VoiceNames.TASK))
        assertFalse(VoiceRules.voiceMatches("Task", VoiceNames.TASK_COMPLETE))
        assertFalse(VoiceRules.voiceMatches("Mail", VoiceNames.TASK_COMPLETE))
        assertTrue(VoiceNames.byPythonName.none { VoiceRules.voiceMatches("Task Complete", it.value) }, "luật phân loại (đối chiếu Python) không nhận mục này")
        assertFalse(VoiceNames.TASK_COMPLETE in VoiceNames.byPythonName.values, "bảng đối chiếu Python giữ nguyên")
    }
}
