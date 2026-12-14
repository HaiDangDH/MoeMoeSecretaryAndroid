package com.moemoesecretary.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProgressEditorTest {
    private fun base() = Settings(
        interactionCounts = mapOf("Nagato" to 2500, "Enterprise" to 40),
        pendingGifts = mapOf("Nagato" to listOf(2000)),
        claimedGifts = mapOf("Nagato" to listOf(1000)),
        oathedCharacters = listOf("Nagato"),
    )

    @Test
    fun raisingPointsMakesEveryUnclaimedPassedMilestonePending() {
        val s = ProgressEditor.withPoints(base(), "Enterprise", 3200)
        assertEquals(3200, s.interactionCounts["Enterprise"])
        assertEquals(listOf(1000, 2000, 3000), s.pendingGifts["Enterprise"])
        assertEquals(null, s.claimedGifts["Enterprise"])
    }

    @Test
    fun claimedMilestonesStayClaimedAndAreNotPendingAgain() {
        val s = ProgressEditor.withPoints(base(), "Nagato", 3000)
        assertEquals(listOf(1000), s.claimedGifts["Nagato"])
        assertEquals(listOf(2000, 3000), s.pendingGifts["Nagato"])
    }

    @Test
    fun loweringPointsDropsPendingAndClaimedMarksAboveThePoints() {
        val s = ProgressEditor.withPoints(base(), "Nagato", 1500)
        assertEquals(1500, s.interactionCounts["Nagato"])
        assertEquals(listOf(1000), s.claimedGifts["Nagato"], "mốc 1000 vẫn đã nhận")
        assertEquals(null, s.pendingGifts["Nagato"], "quà 2000 đang chờ bị xoá")
        val lower = ProgressEditor.withPoints(base(), "Nagato", 500)
        assertEquals(null, lower.claimedGifts["Nagato"], "mốc 1000 vượt điểm mới: bỏ dấu đã nhận")
        assertEquals(null, lower.pendingGifts["Nagato"])
    }

    @Test
    fun zeroRemovesTheEntriesAndOtherCharactersAndTheOathAreUntouched() {
        val s = ProgressEditor.withPoints(base(), "Nagato", 0)
        assertFalse("Nagato" in s.interactionCounts)
        assertFalse("Nagato" in s.pendingGifts)
        assertFalse("Nagato" in s.claimedGifts)
        assertEquals(40, s.interactionCounts["Enterprise"])
        assertEquals(listOf("Nagato"), s.oathedCharacters, "tuyên thệ không đổi theo điểm")
    }

    @Test
    fun pointsAreClampedAndABlankShipChangesNothing() {
        assertEquals(ProgressEditor.MAX_POINTS, ProgressEditor.withPoints(base(), "Enterprise", Int.MAX_VALUE).interactionCounts["Enterprise"])
        assertEquals(false, "Enterprise" in ProgressEditor.withPoints(base(), "Enterprise", -5).interactionCounts)
        assertEquals(base(), ProgressEditor.withPoints(base(), "  ", 100))
    }

    @Test
    fun theResultSurvivesSanitizeAndIsIdempotent() {
        val once = ProgressEditor.withPoints(base(), "Enterprise", 2100)
        assertEquals(once, ProgressEditor.withPoints(once, "Enterprise", 2100))
        assertEquals(once, Settings.decodeLenient(Settings.encode(once)))
    }

    // ------------------------------------------------------------------------------------------ nhập file
    @Test
    fun importWithOnlyPointsEditedReconcilesTheGifts() {
        val current = base()
        val imported = current.copy(interactionCounts = current.interactionCounts + ("Nagato" to 4100)) // sửa điểm, quà giữ nguyên trong file
        val result = ProgressEditor.reconcileImport(current, imported)
        assertEquals(4100, result.interactionCounts["Nagato"])
        assertEquals(listOf(2000, 3000, 4000), result.pendingGifts["Nagato"])
        assertEquals(listOf(1000), result.claimedGifts["Nagato"])
        assertEquals(40, result.interactionCounts["Enterprise"])
    }

    @Test
    fun importThatEditedTheGiftsToo_keepsTheFileVerbatim() {
        val current = base()
        val imported = current.copy(
            interactionCounts = current.interactionCounts + ("Nagato" to 4100),
            pendingGifts = mapOf("Nagato" to listOf(4000)),
        )
        assertEquals(imported, ProgressEditor.reconcileImport(current, imported))
    }

    @Test
    fun importWithUnchangedPointsChangesNothingEvenIfGiftsAreInconsistent() {
        val current = base().copy(pendingGifts = emptyMap()) // thiếu quà 2000 so với điểm 2500: không tự "sửa" khi điểm không đổi
        assertEquals(current, ProgressEditor.reconcileImport(current, current))
    }

    @Test
    fun importThatDropsACharacterClearsItsGifts() {
        val current = base()
        val imported = current.copy(interactionCounts = current.interactionCounts - "Nagato")
        val result = ProgressEditor.reconcileImport(current, imported)
        assertFalse("Nagato" in result.interactionCounts)
        assertFalse("Nagato" in result.pendingGifts)
        assertFalse("Nagato" in result.claimedGifts)
    }

    // ------------------------------------------------------------------------------------------ engine
    private fun engineWith(settings: Settings): InteractionEngine {
        val engine = InteractionEngine(settings, Random(1), { 1_700_000_000_000L }) { ChatSession(it) }
        engine.setCharacter(CharacterContext(ShipData("Nagato", "Nagato", listOf(Skin("Default", "u0")), emptyList()), 0, listOf(null)), "Default", 0)
        return engine
    }

    private fun List<Effect>.notices() = filterIsInstance<Effect.Say>().flatMap { it.notices }

    @Test
    fun engineSetPointsSavesImmediatelyAndAnnouncesNewGiftAndRing() {
        val engine = engineWith(Settings(interactionCounts = mapOf("Nagato" to 40)))
        val fx = engine.setPoints(2300)
        val save = fx.filterIsInstance<Effect.Save>().single()
        assertTrue(save.immediate)
        assertEquals(2300, save.settings.interactionCounts["Nagato"])
        assertEquals(listOf(1000, 2000), engine.settings.pendingGifts["Nagato"])
        assertTrue(fx.contains(Effect.SetIcons(gift = true, ring = true, chat = engine.settings.chatbotEnabled)))
        assertEquals(listOf<Notice>(Notice.GiftNew("Nagato"), Notice.RingAvailable("Nagato")), fx.notices())
        assertTrue(fx.contains(Effect.RefreshUi))
    }

    @Test
    fun engineSetPointsBelowLoveHidesTheRingAndStaysQuietWhenNothingNewAppears() {
        val engine = engineWith(Settings(interactionCounts = mapOf("Nagato" to 400)))
        val fx = engine.setPoints(20)
        assertTrue(fx.contains(Effect.SetIcons(gift = false, ring = false, chat = engine.settings.chatbotEnabled)))
        assertTrue(fx.notices().isEmpty())
        assertEquals(20, engine.settings.interactionCounts["Nagato"])
    }

    @Test
    fun engineSetPointsWithoutACharacterDoesNothing() {
        val engine = InteractionEngine(Settings(), Random(1), { 0L }) { ChatSession(it) }
        assertTrue(engine.setPoints(100).isEmpty())
    }

    @Test
    fun importReplacesEverythingIncludingProgressAndSavesNow() {
        val engine = engineWith(Settings(interactionCounts = mapOf("Nagato" to 5), oathedCharacters = emptyList()))
        val imported = Settings(interactionCounts = mapOf("Nagato" to 180), oathedCharacters = listOf("Nagato"), pendingGifts = mapOf("Nagato" to listOf(1000)))
        val fx = engine.importSettings(imported, 0)
        assertEquals(imported, engine.settings)
        assertTrue(fx.filterIsInstance<Effect.Save>().last().immediate)
        assertTrue(fx.contains(Effect.SetIcons(gift = true, ring = false, chat = imported.chatbotEnabled)), "đã kết hôn nên không hiện nhẫn, nhưng có quà chờ")
    }
}
