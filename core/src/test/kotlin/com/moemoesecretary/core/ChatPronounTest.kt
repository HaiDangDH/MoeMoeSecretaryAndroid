package com.moemoesecretary.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Bước D: cặp xưng hô hiệu lực được ghim vào system prompt chatbot (không đụng buildPersona / vector Python). */
class ChatPronounTest {
    // ------------------------------------------------------------------------------------------ pronounPart + systemPrompt
    @Test
    fun thePronounPartNamesBothPronounsAndTakesPriorityOverThePersonaRule() {
        val part = ChatbotEngine.pronounPart("em", "anh")
        assertTrue("Tự xưng là \"em\"" in part && "gọi người dùng là \"anh\"" in part, part)
        assertTrue("ưu tiên hơn quy tắc 2" in part, part)
        assertTrue(part.startsWith("## "), "một mục riêng, cùng kiểu memoryPart")
        assertEquals(part, ChatbotEngine.pronounPart(" em ", " anh "), "khoảng trắng thừa bị cắt")
    }

    @Test
    fun withoutPronounsTheSystemPromptIsExactlyTheOldOne() {
        assertEquals("P", ChatbotEngine.systemPrompt("P", "   ", "Kai"))
        assertEquals("P\n\n" + ChatbotEngine.memoryPart("M", "Kai"), ChatbotEngine.systemPrompt("P", "M", "Kai"))
        assertEquals(ChatbotEngine.systemPrompt("P", "M", "Kai"), ChatbotEngine.systemPrompt("P", "M", "Kai", null))
    }

    @Test
    fun theOrderIsPersonaThenPronounsThenMemory() {
        val pair = PronounPair("tớ", "cậu")
        val pronoun = ChatbotEngine.pronounPart("tớ", "cậu")
        assertEquals("P\n\n$pronoun", ChatbotEngine.systemPrompt("P", "  ", "Kai", pair), "không có ký ức: persona + xưng hô")
        assertEquals("P\n\n$pronoun\n\n" + ChatbotEngine.memoryPart("M", "Kai"), ChatbotEngine.systemPrompt("P", "M", "Kai", pair))
    }

    // ------------------------------------------------------------------------------------------ engine
    private val defaultGroup = "Default"

    private fun shipData() = ShipData(
        "Nagato", "Nagato", listOf(Skin("Default", "u0")),
        listOf(Quote("Login", "Hello", defaultGroup, null), Quote("Secretary (Touch)", "Hmph", defaultGroup, null)),
    )

    private fun engineWith(settings: Settings): InteractionEngine {
        val sessions = HashMap<String, ChatSession>()
        val e = InteractionEngine(settings, Random(1), { 1_700_000_000_000L }) { sessions.getOrPut(it) { ChatSession(it) } }
        e.setCharacter(CharacterContext(shipData(), 0, listOf(defaultGroup)), "Default", 0)
        return e
    }

    private fun promptOf(settings: Settings): String {
        val fx = engineWith(settings).onChatSubmit("hi", 0)
        return fx.filterIsInstance<Effect.CallChat>().single().call.systemPrompt
    }

    private fun chat(vararg tweak: (Settings) -> Settings, base: Settings = Settings(chatbotEnabled = true, chatApiKey = "k", chatUserName = "Chỉ huy")): Settings =
        tweak.fold(base) { s, f -> f(s) }

    @Test
    fun theChatPromptCarriesTheResolvedPairAfterThePersona() {
        val prompt = promptOf(chat())
        assertTrue("Tự xưng là \"em\"; gọi người dùng là \"Chỉ huy\"" in prompt, prompt)
        val persona = prompt.indexOf("## Quy tắc nhập vai BẮT BUỘC")
        val pronoun = prompt.indexOf("## Cách xưng hô khi nói tiếng Việt")
        assertTrue(persona in 0 until pronoun, "xưng hô nằm SAU persona")
        assertTrue(prompt.startsWith("Bạn đang NHẬP VAI Nagato"))
    }

    @Test
    fun generalAndPerShipPronounsFeedTheChatPrompt() {
        val general = promptOf(chat({ it.copy(translateSelfPronoun = "tớ", translateUserPronoun = "cậu") }))
        assertTrue("Tự xưng là \"tớ\"; gọi người dùng là \"cậu\"" in general, general)
        val perShip = promptOf(chat({ it.copy(translateSelfPronoun = "tớ", translateUserPronoun = "cậu", translateShipPronouns = mapOf("Nagato" to ShipPronouns("ta", ""))) }))
        assertTrue("Tự xưng là \"ta\"; gọi người dùng là \"cậu\"" in perShip, perShip)
        val otherShip = promptOf(chat({ it.copy(translateShipPronouns = mapOf("Akagi" to ShipPronouns("ta", "ngươi"))) }))
        assertTrue("Tự xưng là \"em\"; gọi người dùng là \"Chỉ huy\"" in otherShip, "ghi đè của tàu khác không ảnh hưởng")
    }

    @Test
    fun thePersonaItselfIsUntouchedAndEnglishChatHasNoPronounSection() {
        val ship = shipData()
        val tier = Affinity.effectiveTier(0, false).key
        fun persona(language: String) = ChatbotEngine.buildPersona("Nagato", ship.quotes, "Chỉ huy", tier, false, false, language, "Default", "")
        val vi = promptOf(chat())
        assertEquals(persona("vi") + "\n\n" + ChatbotEngine.pronounPart("em", "Chỉ huy"), vi, "persona nguyên vẹn + đúng một mục xưng hô")
        val en = promptOf(chat({ it.copy(language = "en") }))
        assertEquals(persona("en"), en, "chat tiếng Anh: chỉ có persona, không có mục xưng hô tiếng Việt")
    }

    @Test
    fun theLongTermMemoryStillComesLast() {
        val s = ChatSession("Nagato")
        for (i in 0 until 40) s.add(if (i % 2 == 0) ROLE_USER else ROLE_ASSISTANT, "tin $i", i.toLong(), "Default")
        assertTrue(s.applySummary(s.summaryChunk(20), "Kai thích trà."))
        val e = InteractionEngine(chat(), Random(1), { 1_700_000_000_000L }) { s }
        e.setCharacter(CharacterContext(shipData(), 0, listOf(defaultGroup)), "Default", 0)
        val prompt = e.onChatSubmit("hi", 0).filterIsInstance<Effect.CallChat>().single().call.systemPrompt
        val pronoun = prompt.indexOf("## Cách xưng hô khi nói tiếng Việt")
        val memory = prompt.indexOf(ChatbotEngine.memoryPart(s.longTerm, "Chỉ huy"))
        assertTrue(pronoun in 0 until memory, prompt)
        assertTrue(prompt.endsWith(ChatbotEngine.memoryPart(s.longTerm, "Chỉ huy")), "ký ức vẫn ở CUỐI")
    }
}
