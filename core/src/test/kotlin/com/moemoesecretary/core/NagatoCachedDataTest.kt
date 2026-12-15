package com.moemoesecretary.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/**
 * Hồi quy cho lỗi "Nagato không có voice": ship.json THẬT lấy từ máy người dùng (nagato_ship_cached_doubled.json) có tên nhóm thoại
 * bị lặp đôi ("Default Skin Default Skin"), nên trang phục Default không ghép được nhóm nào -> defaultQuotes() rỗng.
 */
class NagatoCachedDataTest {
    private val json = Json { ignoreUnknownKeys = true }

    private val raw: ShipData by lazy {
        val text = NagatoCachedDataTest::class.java.getResourceAsStream("/nagato_ship_cached_doubled.json")!!.bufferedReader(Charsets.UTF_8).use { it.readText() }
        json.decodeFromString(ShipData.serializer(), text)
    }

    /** Đúng phép chuẩn hoá mà ShipCache áp dụng khi đọc cache. */
    private val fixed: ShipData by lazy { raw.copy(quotes = raw.quotes.map { it.copy(skin = SkinMatch.canonicalGroupName(it.skin)) }) }

    private fun groupsOf(ship: ShipData) = SkinMatch.matchSkins(ship.skins, SkinMatch.quoteGroups(ship.quotes))

    @Test
    fun theRawCacheReallyHasRepeatedGroupNamesAndLeavesTheDefaultSkinWithoutQuotes() {
        assertTrue(SkinMatch.quoteGroups(raw.quotes).all { SkinMatch.collapseRepeated(it) != it }, "cả 7 nhóm đều lặp đôi")
        assertNull(groupsOf(raw)[0], "bản lỗi: trang phục Default không ghép được nhóm nào")
    }

    @Test
    fun afterCanonicalisationTheMappingMatchesPython() {
        // Kết quả của skinmatch.py (match_skins) trên cùng dữ liệu đã chuẩn hoá.
        assertEquals(
            listOf(
                "Default", null, "Great Fox's White Gown (Oath Skin)", "Great Fox's Respite", "Guardian Fox's Shining Furisode",
                "Guardian Fox's Vacation", "Guardian Fox's Procession", "Guardian Fox's Blessed Bonds",
            ),
            groupsOf(fixed),
        )
    }

    private fun engine(): InteractionEngine {
        val engine = InteractionEngine(Settings(), Random(1), { 1_700_000_000_000L }) { ChatSession(it) }
        engine.setCharacter(CharacterContext(fixed, 0, groupsOf(fixed)), "Default", 0)
        return engine
    }

    private fun List<Effect>.sayEvents() = filterIsInstance<Effect.Say>().mapNotNull { it.quote?.event }

    @Test
    fun longPressPlaysThePledgeVoiceOfTheDefaultSkin() {
        val fx = engine().onLongPress(0)
        assertTrue("Pledge" in fx.sayEvents(), "nhấn giữ phải phát Pledge, không báo 'không có voice': $fx")
        assertTrue(fx.any { it is Effect.PlayAudio })
    }

    @Test
    fun theGreetingIsTheLoginVoice() {
        val fx = engine().greet(0)
        assertEquals(listOf("Login"), fx.sayEvents())
        assertTrue(fx.any { it is Effect.PlayAudio })
    }

    // ------------------------------------------------------------------------------------------ chat trên DỮ LIỆU THẬT
    private fun chatEngine(points: Int, oathed: Boolean, skin: Int): InteractionEngine {
        val sessions = HashMap<String, ChatSession>()
        val settings = Settings(
            chatbotEnabled = true, chatApiKey = "k",
            interactionCounts = if (points > 0) mapOf("Nagato" to points) else emptyMap(),
            oathedCharacters = if (oathed) listOf("Nagato") else emptyList(),
        )
        val e = InteractionEngine(settings, Random(1), { 1_700_000_000_000L }) { sessions.getOrPut(it) { ChatSession(it) } }
        val groups = groupsOf(fixed)
        e.setCharacter(CharacterContext(fixed, skin, groups), fixed.skins[skin].name, 0)
        return e
    }

    @Test
    fun chatBuildsAPromptAndHandlesAReplyOnTheRealShipForEveryTierAndSkin() {
        for (skin in fixed.skins.indices) for (points in listOf(0, 60, 120, 200, 4500)) for (oathed in listOf(false, true)) {
            val label = "skin=$skin points=$points oathed=$oathed"
            val e = chatEngine(points, oathed, skin)
            val call = e.onChatSubmit("Chào em!", 1L).filterIsInstance<Effect.CallChat>().singleOrNull()?.call ?: error("phải có lời gọi chat ($label)")
            assertTrue("Nagato" in call.systemPrompt && "NHẬP VAI" in call.systemPrompt, label)
            assertEquals(listOf(ROLE_USER to "Chào em!"), call.turns, label)
            val fx = e.onChatReply(call.requestId, "Chào Chỉ huy.", 2L)
            assertTrue(fx.any { it is Effect.SaveChat } && fx.any { it is Effect.ShowReply }, label)
        }
    }

    // ------------------------------------------------------------------------------------------ hàm chuẩn hoá tên nhóm
    @Test
    fun collapseRepeatedOnlyTouchesExactDoubling() {
        assertEquals("Default Skin", SkinMatch.collapseRepeated("Default Skin Default Skin"))
        assertEquals("Great Fox's Respite", SkinMatch.collapseRepeated("Great Fox's Respite Great Fox's Respite"))
        assertEquals("誓约 / Starlight Oath", SkinMatch.collapseRepeated("誓约 / Starlight Oath 誓约 / Starlight Oath"))
        assertEquals("Wedding", SkinMatch.collapseRepeated("  Wedding   Wedding "))
        // không lặp -> giữ nguyên từng ký tự
        assertEquals("Default Skin", SkinMatch.collapseRepeated("Default Skin"))
        assertEquals("Guardian Fox's Vacation", SkinMatch.collapseRepeated("Guardian Fox's Vacation"))
        assertEquals("A B A", SkinMatch.collapseRepeated("A B A"))
        assertEquals("A B C A B D", SkinMatch.collapseRepeated("A B C A B D"))
        assertEquals("", SkinMatch.collapseRepeated(""))
    }

    @Test
    fun canonicalGroupNameMapsDefaultSkinToDefault() {
        assertEquals("Default", SkinMatch.canonicalGroupName("Default Skin Default Skin"))
        assertEquals("Default", SkinMatch.canonicalGroupName("Default Skin"))
        assertEquals("Default", SkinMatch.canonicalGroupName("Default"))
        assertEquals("Great Fox's White Gown (Oath Skin)", SkinMatch.canonicalGroupName("Great Fox's White Gown (Oath Skin) Great Fox's White Gown (Oath Skin)"))
        assertEquals("Defaulted Skin", SkinMatch.canonicalGroupName("Defaulted Skin")) // không phải tên mặc định
    }
}
