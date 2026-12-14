package com.moemoesecretary.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** Bộ nhớ dài hạn tự tóm tắt (port của ChatMemory trong chatbot.py, con trỏ thay cho việc cắt cửa sổ) + luật persona. */
class ChatMemoryTest {
    private val memory = Golden.obj("chatbot", "memory")

    // ------------------------------------------------------------------------------------------ vector từ Python
    @Test
    fun constantsMatchPython() {
        val c = memory.getValue("constants").jsonObject
        assertEquals(c.getValue("SUMMARIZE_COUNT").i(), ChatLimits.SUMMARIZE_COUNT)
        assertEquals(c.getValue("LONG_TERM_MAX_CHARS").i(), ChatLimits.LONG_TERM_MAX_CHARS)
        assertEquals(c.getValue("SUMMARY_RETRY_GAP").i(), ChatLimits.SUMMARY_RETRY_GAP)
        assertEquals(c.getValue("SUMMARY_TOKENS").i(), ChatLimits.SUMMARY_TOKENS)
        assertEquals(c.getValue("SUMMARY_TEMPERATURE").d(), ChatLimits.SUMMARY_TEMPERATURE)
    }

    @Test
    fun cleanMemoryMatchesPython() {
        for ((i, r) in memory.getValue("clean").jsonArray.withIndex()) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").s(), cleanMemory(o.getValue("text").s()), "ca #$i")
        }
        assertEquals("", cleanMemory(null))
    }

    @Test
    fun memoryPartAndSummaryPromptMatchPython() {
        for (r in memory.getValue("part").jsonArray) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").s(), ChatbotEngine.memoryPart(o.getValue("long_term").s(), o.getValue("user_name").s()))
        }
        for ((i, r) in memory.getValue("summary_prompt").jsonArray.withIndex()) {
            val o = r.jsonObject
            val chunk = o.getValue("chunk").jsonArray.mapIndexed { k, m ->
                ChatMessage(m.jsonObject.getValue("role").s(), m.jsonObject.getValue("content").s(), k.toLong(), o.getValue("ship").s())
            }
            val (system, user) = ChatbotEngine.summaryPrompt(o.getValue("ship").s(), o.getValue("user_name").s(), o.getValue("old").s(), chunk)
            assertEquals(o.getValue("expected_system").s(), system, "system #$i")
            assertEquals(o.getValue("expected_user").s(), user, "user #$i")
        }
    }

    @Test
    fun systemPromptPinsTheMemoryRightAfterThePersona() {
        assertEquals("P", ChatbotEngine.systemPrompt("P", "   ", "Kai"))
        assertEquals("P\n\n" + ChatbotEngine.memoryPart("M", "Kai"), ChatbotEngine.systemPrompt("P", "M", "Kai"))
    }

    // ------------------------------------------------------------------------------------------ ChatSession
    private fun session(n: Int): ChatSession = ChatSession("Nagato").also { s ->
        for (i in 0 until n) if (i % 2 == 0) s.addUser("u$i", i.toLong(), "Default") else s.addAssistant("a$i", i.toLong(), "Default")
    }

    @Test
    fun chunkAppearsOnlyWhenTenOldMessagesAreOutsideTheWindow() {
        assertTrue(session(29).summaryChunk(20).isEmpty(), "29 tin, cửa sổ 20: mới 9 tin ngoài cửa sổ")
        val s = session(30)
        val chunk = s.summaryChunk(20)
        assertEquals(10, chunk.size)
        assertEquals((0 until 10).map { it.toLong() }, chunk.map { it.timestamp }, "10 tin CŨ NHẤT")
        assertEquals(10, s.summaryChunk(0).size, "cửa sổ 0: mọi tin đều ở ngoài")
        assertTrue(s.summaryChunk(100).isEmpty(), "cửa sổ lớn hơn lịch sử: chưa có gì ở ngoài")
    }

    @Test
    fun applyingASummaryAdvancesThePointerAndKeepsTheHistory() {
        val s = session(40)
        val chunk = s.summaryChunk(20)
        assertTrue(s.applySummary(chunk, "## Ký ức\n- Kai thích trà.\n**Đậm**"))
        assertEquals("Ký ức\nKai thích trà.\nĐậm", s.longTerm)
        assertEquals(10, s.summarizedCount)
        assertEquals(40, s.messages.size, "lịch sử đầy đủ vẫn còn để xem lại")
        assertEquals((10 until 20).map { it.toLong() }, s.summaryChunk(20).map { it.timestamp }, "còn dư 10 tin cũ: tóm tiếp")
        assertEquals(20, s.contextTurns(20).size, "cửa sổ gửi kèm vẫn đúng giới hạn")
    }

    @Test
    fun aSummaryInFlightBlocksTheNextOneAndAFailureBacksOff() {
        val s = session(30)
        val chunk = s.summaryChunk(20)
        s.summarizing = true
        assertTrue(s.summaryChunk(20).isEmpty(), "đang tóm tắt: không bắt đầu lượt nữa")
        assertFalse(s.applySummary(chunk, "   "), "bản tóm tắt rỗng = thất bại")
        assertFalse(s.summarizing)
        assertTrue(s.summaryChunk(20).isEmpty(), "chờ thử lại")
        for (i in 0 until ChatLimits.SUMMARY_RETRY_GAP - 1) s.addUser("x$i", 100L + i, "Default")
        assertTrue(s.summaryChunk(20).isEmpty())
        s.addUser("x-last", 200L, "Default")
        assertEquals(10, s.summaryChunk(20).size, "đủ 6 tin mới: thử lại")
    }

    @Test
    fun aStaleChunkIsRejectedAfterTheHistoryChanged() {
        val s = session(30)
        val chunk = s.summaryChunk(20)
        s.clear()
        for (i in 0 until 30) s.addUser("n$i", i.toLong(), "Default")
        assertFalse(s.applySummary(chunk, "ký ức cũ"))
        assertEquals("", s.longTerm)
        assertEquals(0, s.summarizedCount)
    }

    @Test
    fun clearForgetsTheMemoryToo() {
        val s = session(30)
        s.applySummary(s.summaryChunk(20), "Kai thích trà.")
        s.clear()
        assertEquals("", s.longTerm)
        assertEquals(0, s.summarizedCount)
        assertTrue(s.messages.isEmpty())
    }

    @Test
    fun theMemoryRoundTripsThroughTheHistoryFile() {
        val s = session(30)
        s.applySummary(s.summaryChunk(20), "Kai thích trà.")
        val back = ChatSession.fromJson(s.toJson(1L), "Nagato")
        assertEquals("Kai thích trà.", back.longTerm)
        assertEquals(10, back.summarizedCount)
        assertEquals(30, back.messages.size)
        // snapshot (luồng ghi tệp) mang theo cả ký ức
        assertEquals(s.longTerm, s.snapshot().longTerm)
        assertEquals(s.summarizedCount, s.snapshot().summarizedCount)
    }

    @Test
    fun anOldFileWithoutThePointerSkipsTheLegacyHistoryInsteadOfSummarisingItAll() {
        val legacy = session(100).toJson(1L).let { JsonObject(it.filterKeys { k -> k != "long_term_memory" && k != "summarized_count" }) }
        val s = ChatSession.fromJson(legacy, "Nagato")
        assertEquals("", s.longTerm)
        assertEquals(100 - DEFAULT_CHAT_HISTORY_LIMIT, s.summarizedCount)
        assertTrue(s.summaryChunk(DEFAULT_CHAT_HISTORY_LIMIT).isEmpty(), "không tóm tắt hàng loạt lịch sử cũ ngay lần trả lời đầu")
        // con trỏ ghi rõ là 0 thì giữ đúng 0
        val explicit = JsonObject(session(100).toJson(1L).toMutableMap().also { it["summarized_count"] = JsonPrimitive(0) })
        assertEquals(0, ChatSession.fromJson(explicit, "Nagato").summarizedCount)
        // con trỏ bị sửa bừa vẫn nằm trong [0, số tin]
        val wild = JsonObject(session(5).toJson(1L).toMutableMap().also { it["summarized_count"] = JsonPrimitive(999) })
        assertEquals(5, ChatSession.fromJson(wild, "Nagato").summarizedCount)
    }

    // ------------------------------------------------------------------------------------------ engine
    private fun engine(limit: Int = 2): InteractionEngine {
        val settings = Settings(chatbotEnabled = true, chatApiKey = "k", chatHistoryLimit = limit)
        // host giữ phiên theo tên tàu: sessionFor phải trả CÙNG một đối tượng (engine so sánh bằng ===), nếu không câu trả lời không bao giờ "hiện hành"
        val sessions = HashMap<String, ChatSession>()
        val e = InteractionEngine(settings, Random(1), { 1_700_000_000_000L }) { sessions.getOrPut(it) { ChatSession(it) } }
        e.setCharacter(CharacterContext(ShipData("Nagato", "Nagato", listOf(Skin("Default", "u0")), emptyList()), 0, listOf(null)), "Default", 0)
        return e
    }

    private var tick = 0L

    /** Một cặp hỏi - đáp; trả về (lời gọi chat, các effect sau khi AI trả lời). */
    private fun exchange(e: InteractionEngine, i: Int): Pair<ChatCall, List<Effect>> {
        val ask = e.onChatSubmit("câu hỏi $i", ++tick)
        val call = ask.filterIsInstance<Effect.CallChat>().single().call
        return call to e.onChatReply(call.requestId, "trả lời $i", ++tick)
    }

    private fun List<Effect>.summaryCalls() = filterIsInstance<Effect.CallSummary>().map { it.call }

    @Test
    fun engineAsksForASummaryOnlyOnceTenOldMessagesFallOutOfTheWindow() {
        val e = engine(limit = 2)
        for (i in 0 until 5) assertTrue(exchange(e, i).second.summaryCalls().isEmpty(), "cặp #$i")
        val call = exchange(e, 5).second.summaryCalls().single() // 12 tin, cửa sổ 2: đúng 10 tin ngoài cửa sổ
        assertEquals("Nagato", call.shipName)
        assertEquals(ROLE_USER, call.turns.single().first)
        val text = call.turns.single().second
        assertTrue("(chưa có)" in text && "Chỉ huy: câu hỏi 0" in text && "Nagato: trả lời 4" in text, text)
        assertTrue("câu hỏi 5" !in text, "chỉ 10 tin cũ nhất")
        assertTrue(call.systemPrompt.contains("bộ nhớ dài hạn của nhân vật Nagato"))
        // đang tóm tắt: các lượt chat tiếp theo không sinh yêu cầu thứ hai
        assertTrue(exchange(e, 6).second.summaryCalls().isEmpty())
    }

    @Test
    fun theSummaryIsPinnedIntoTheNextPromptAndSaved() {
        val e = engine(limit = 2)
        for (i in 0 until 5) exchange(e, i)
        val call = exchange(e, 5).second.summaryCalls().single()
        val fx = e.onSummaryReply(call.requestId, "Chỉ huy thích trà đen.")
        assertTrue(fx.contains(Effect.SaveChat("Nagato")))
        val next = e.onChatSubmit("còn nhớ gì không?", ++tick).filterIsInstance<Effect.CallChat>().single().call
        val prompt = next.systemPrompt
        val persona = prompt.indexOf("NHẬP VAI Nagato")
        val mem = prompt.indexOf("## Ký ức dài hạn")
        assertTrue(persona >= 0 && mem > persona, "ký ức ghim SAU persona")
        assertTrue("Chỉ huy thích trà đen." in prompt)
        assertTrue(next.turns.size <= 2, "cửa sổ vẫn giữ giới hạn 2 tin")
    }

    @Test
    fun aFailedSummaryBacksOffThenRetries() {
        val e = engine(limit = 2)
        for (i in 0 until 5) exchange(e, i)
        val call = exchange(e, 5).second.summaryCalls().single()
        assertTrue(e.onSummaryError(call.requestId).isEmpty(), "lỗi tóm tắt không hiện gì cho người dùng")
        assertTrue(exchange(e, 6).second.summaryCalls().isEmpty())
        assertTrue(exchange(e, 7).second.summaryCalls().isEmpty())
        assertEquals(1, exchange(e, 8).second.summaryCalls().size, "sau 6 tin mới thì thử lại")
    }

    @Test
    fun unknownSummaryRepliesAreIgnoredAndEmptyOnesAreNotSaved() {
        val e = engine(limit = 2)
        for (i in 0 until 5) exchange(e, i)
        val call = exchange(e, 5).second.summaryCalls().single()
        assertTrue(e.onSummaryReply(call.requestId + 99, "lạ").isEmpty(), "số hiệu lạ bị bỏ")
        assertTrue(e.onSummaryReply(call.requestId, "  ").none { it is Effect.SaveChat }, "bản tóm tắt rỗng không lưu")
        assertTrue(e.onSummaryReply(call.requestId, "đã xử lý rồi").isEmpty(), "mỗi yêu cầu chỉ xử lý một lần")
    }

    @Test
    fun noApiKeyMeansNoSummaryRequest() {
        val e = engine(limit = 2)
        for (i in 0 until 5) exchange(e, i)
        val ask = e.onChatSubmit("câu hỏi 5", ++tick).filterIsInstance<Effect.CallChat>().single().call
        e.applySettings(e.settings.copy(chatApiKey = ""), ++tick) // người dùng xoá Key trong lúc chờ trả lời
        assertTrue(e.onChatReply(ask.requestId, "trả lời 5", ++tick).summaryCalls().isEmpty())
    }

    // ------------------------------------------------------------------------------------------ luật persona
    @Test
    fun personaAsksForACasualToneWithoutDroppingTheCharacter() {
        val persona = ChatbotEngine.buildPersona("Nagato", emptyList(), "Chỉ huy", "stranger", false)
        val rule = persona.lines().first { it.startsWith("4. ") }
        assertTrue("tránh giọng quá trang nghiêm" in rule && "giữ đúng tính cách" in rule.lowercase(), rule)
        // luật an toàn (khủng hoảng) vẫn là luật cuối và vẫn cho phép dừng đùa
        val last = persona.lines().last { it.matches(Regex("^\\d\\. .*")) }
        assertTrue(last.startsWith("6. Giữ nội dung lành mạnh") && "dừng đùa" in last)
    }
}
