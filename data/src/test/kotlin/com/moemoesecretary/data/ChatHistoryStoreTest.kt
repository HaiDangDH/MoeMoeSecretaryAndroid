package com.moemoesecretary.data

import com.moemoesecretary.core.ChatMessage
import com.moemoesecretary.core.ChatSession
import com.moemoesecretary.core.ROLE_ASSISTANT
import com.moemoesecretary.core.ROLE_USER
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChatHistoryStoreTest {
    private lateinit var dir: File
    private lateinit var store: ChatHistoryStore

    @BeforeTest
    fun setUp() {
        dir = Files.createTempDirectory("chat-test").toFile()
        store = ChatHistoryStore(File(dir, "ships"), File(dir, "tmp")) { 1_700_000_000_000L }
    }

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun sessionWith(ship: String, vararg lines: Pair<String, String>): ChatSession {
        val s = ChatSession(ship)
        lines.forEachIndexed { i, (role, text) -> s.add(role, text, 1_000L + i, "Default") }
        return s
    }

    @Test
    fun savedHistoryComesBackIdentical() {
        val s = sessionWith("Saint Louis", ROLE_USER to "xin chào", ROLE_ASSISTANT to "Chào Chỉ huy!")
        assertTrue(store.save(s.snapshot()))
        val back = store.load("Saint Louis")
        assertEquals(s.messages, back.messages)
        assertTrue(File(dir, "ships/Saint_Louis/chat_history.json").isFile, "cùng thư mục với cache của tàu")
        assertTrue(File(dir, "tmp").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun eachShipHasItsOwnFile() {
        store.save(sessionWith("Enterprise", ROLE_USER to "a").snapshot())
        store.save(sessionWith("Belfast", ROLE_USER to "b").snapshot())
        assertEquals(listOf("a"), store.load("Enterprise").messages.map { it.content })
        assertEquals(listOf("b"), store.load("Belfast").messages.map { it.content })
        assertTrue(store.load("Unknown").isEmpty())
    }

    @Test
    fun aMissingOrCorruptFileGivesAnEmptySession() {
        assertTrue(store.load("Nobody").isEmpty())
        val file = store.fileFor("Broken")
        file.parentFile!!.mkdirs()
        file.writeText("{{{ not json")
        assertTrue(store.load("Broken").isEmpty())
        file.writeText("""{"messages":[{"role":"user","content":"ok"},{"role":"x","content":"bad"}]}""")
        assertEquals(listOf("ok"), store.load("Broken").messages.map { it.content })
    }

    @Test
    fun anOlderSnapshotNeverOverwritesANewerOne() {
        val s = ChatSession("Nagato")
        s.addUser("q", 1, "")
        val older = s.snapshot()
        s.addAssistant("a", 2, "")
        val newer = s.snapshot()
        assertTrue(store.save(newer))
        assertFalse(store.save(older))
        assertEquals(listOf("q", "a"), store.load("Nagato").messages.map { it.content })
    }

    @Test
    fun loadingResetsTheBaselineSoAFreshSessionCanSave() {
        val first = sessionWith("Nagato", ROLE_USER to "1", ROLE_ASSISTANT to "2", ROLE_USER to "3")
        assertTrue(store.save(first.snapshot()))
        val reloaded = store.load("Nagato")
        reloaded.addAssistant("4", 5, "")
        assertTrue(store.save(reloaded.snapshot()), "phiên nạp lại có version thấp hơn vẫn phải ghi được")
        assertEquals(4, store.load("Nagato").messages.size)
    }

    @Test
    fun deleteRemovesTheHistory() {
        store.save(sessionWith("Nagato", ROLE_USER to "x").snapshot())
        store.delete("Nagato")
        assertFalse(store.fileFor("Nagato").exists())
        assertTrue(store.load("Nagato").isEmpty())
        store.delete("Nagato") // xoá lần nữa không lỗi
    }

    @Test
    fun clearedSessionsAreSavedAsEmpty() {
        val s = sessionWith("Nagato", ROLE_USER to "x")
        store.save(s.snapshot())
        s.clear()
        assertTrue(store.save(s.snapshot()))
        assertTrue(store.load("Nagato").isEmpty())
    }

    @Test
    fun timestampsShipAndSkinAreKept() {
        val s = ChatSession("Nagato")
        s.addUser("hi", 1_234_567L, "Wedding")
        store.save(s.snapshot())
        assertEquals(listOf(ChatMessage(ROLE_USER, "hi", 1_234_567L, "Nagato", "Wedding")), store.load("Nagato").messages)
    }
}
