package com.moemoesecretary.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Kiểm thử hành vi riêng của bản Android (không có tương đương trong Python): lịch sử theo tàu, lưu / đọc, xuất. */
class ChatSessionTest {
    @Test
    fun messagesRememberShipAndSkinAndAreTrimmed() {
        val s = ChatSession("Nagato")
        val m = s.addUser("  xin chào  ", 1_000L, "Wedding")
        assertEquals(ChatMessage(ROLE_USER, "xin chào", 1_000L, "Nagato", "Wedding"), m)
        s.addAssistant("Chào Chỉ huy.", 2_000L, "Default")
        assertEquals(listOf(ROLE_USER, ROLE_ASSISTANT), s.messages.map { it.role })
        assertEquals(2, s.version)
    }

    @Test
    fun dropLastOnlyRemovesTheVeryLastMessage() {
        val s = ChatSession("Nagato")
        val a = s.addUser("a", 1, "")
        val b = s.addUser("b", 2, "")
        assertFalse(s.dropLast(a))
        assertTrue(s.dropLast(b))
        assertEquals(listOf("a"), s.messages.map { it.content })
        assertTrue(s.dropLast(a))
        assertTrue(s.isEmpty())
        assertFalse(s.dropLast(a))
    }

    @Test
    fun contextLimitIsAHardCeilingOnMessages() {
        val s = ChatSession("Nagato")
        repeat(10) { s.add(if (it % 2 == 0) ROLE_USER else ROLE_ASSISTANT, "m$it", it.toLong(), "") }
        assertEquals(listOf(ROLE_USER to "m8", ROLE_ASSISTANT to "m9"), s.contextTurns(2))
        assertEquals(emptyList(), s.contextTurns(0))
        assertEquals(emptyList(), s.contextTurns(-3))
        assertEquals(10, s.contextTurns(1000).size)
        // cắt giữa chừng làm lượt đầu là của trợ lý -> bỏ để lượt đầu luôn là của người dùng
        assertEquals(listOf(ROLE_USER to "m6", ROLE_ASSISTANT to "m7", ROLE_USER to "m8", ROLE_ASSISTANT to "m9"), s.contextTurns(5))
    }

    @Test
    fun storedHistoryIsBounded() {
        val s = ChatSession("Nagato")
        repeat(ChatLimits.FULL_HISTORY_MAX + 3) { s.add(ROLE_USER, "t$it", it.toLong(), "") }
        assertEquals(ChatLimits.FULL_HISTORY_MAX, s.messages.size)
        assertEquals("t3", s.messages.first().content)
    }

    @Test
    fun clearEmptiesAndBumpsVersion() {
        val s = ChatSession("Nagato")
        s.addUser("a", 1, "")
        val before = s.version
        s.clear()
        assertTrue(s.isEmpty())
        assertTrue(s.version > before)
    }

    @Test
    fun snapshotIsIndependentOfLaterEdits() {
        val s = ChatSession("Nagato")
        s.addUser("a", 1, "")
        val snap = s.snapshot()
        s.addUser("b", 2, "")
        assertEquals(1, snap.messages.size)
        assertEquals(2, s.messages.size)
    }

    @Test
    fun jsonRoundTrip() {
        val s = ChatSession("Saint Louis")
        s.addUser("hi", 1_700_000_000_123L, "Default")
        s.addAssistant("hello", 1_700_000_001_000L, "Wedding")
        val json = s.toJson(42L)
        // "long_term_memory" + "summarized_count": khoá THÊM của bộ nhớ dài hạn (bản đọc cũ bỏ qua; tệp cũ thiếu khoá thì mặc định)
        assertEquals(setOf("version", "ship_name", "updated", "long_term_memory", "summarized_count", "messages"), json.keys)
        assertEquals("", json.getValue("long_term_memory").jsonPrimitive.content)
        assertEquals(0, json.getValue("summarized_count").jsonPrimitive.content.toInt())
        assertEquals("Saint Louis", json.getValue("ship_name").jsonPrimitive.content)
        val back = ChatSession.fromJson(Json.parseToJsonElement(json.toString()), "Saint Louis")
        assertEquals(s.messages, back.messages)
    }

    @Test
    fun loadingIsLenientAboutBadData() {
        val raw = Json.parseToJsonElement(
            """{"messages":[
                null, "x", {"role":"system","content":"nope"}, {"role":"user","content":"  "}, {"role":"user"},
                {"role":"user","content":"ok1","timestamp":"abc"},
                {"role":"assistant","content":"ok2","timestamp":12.9,"ship_name":"","skin_name":5},
                {"role":"user","content":"ok3","timestamp":-5,"ship_name":"Other","skin_name":"Maid"}
            ]}""",
        )
        val s = ChatSession.fromJson(raw, "Nagato")
        assertEquals(
            listOf(
                ChatMessage(ROLE_USER, "ok1", 0L, "Nagato", ""),
                ChatMessage(ROLE_ASSISTANT, "ok2", 12L, "Nagato", ""),
                ChatMessage(ROLE_USER, "ok3", 0L, "Other", "Maid"),
            ),
            s.messages,
        )
        assertTrue(ChatSession.fromJson(Json.parseToJsonElement("[1,2]"), "Nagato").isEmpty())
        assertTrue(ChatSession.fromJson(null, "Nagato").isEmpty())
        assertTrue(ChatSession.fromJson(Json.parseToJsonElement("""{"messages":"x"}"""), "Nagato").isEmpty())
    }

    @Test
    fun exportIsPlainTextInOrder() {
        val s = ChatSession("Nagato")
        s.addUser("hi", 1, "")
        s.addAssistant("hello", 2, "")
        assertEquals("[t1] Kai: hi\n\n[t2] Nagato: hello", s.exportText("Kai") { "t$it" })
        assertEquals("", ChatSession("Nagato").exportText("Kai") { "t$it" })
    }

    @Test
    fun dropLastUsesIdentityNotEquality() {
        val s = ChatSession("Nagato")
        val first = s.addUser("same", 1, "")
        val second = s.addUser("same", 1, "")
        assertEquals(first, second) // data class: bằng nhau theo giá trị
        assertSame(second, s.messages.last())
        assertFalse(s.dropLast(first)) // nhưng hoàn tác phải theo DANH TÍNH
        assertTrue(s.dropLast(second))
        assertEquals(1, s.toJson(0).getValue("messages").jsonArray.size)
    }
}
