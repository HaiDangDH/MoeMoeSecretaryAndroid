package com.moemoesecretary.data

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.moemoesecretary.core.ChatApiError
import okhttp3.OkHttpClient

class CrashLogTest {
    private val dir: File = Files.createTempDirectory("moe-crash").toFile()

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    @Test
    fun recordsTheLatestEntryAndCanBeCleared() {
        assertNull(CrashLog.read(dir))
        CrashLog.record(dir, "chat", IllegalStateException("hỏng"), "main", 0L)
        val first = CrashLog.read(dir)!!
        assertTrue("[chat]" in first && "IllegalStateException: hỏng" in first && "thread=main" in first, first)
        CrashLog.record(dir, "sập", RuntimeException("mới hơn"), "worker", 0L)
        val second = CrashLog.read(dir)!!
        assertTrue("mới hơn" in second && "hỏng" !in second, "chỉ giữ mục mới nhất")
        CrashLog.clear(dir)
        assertNull(CrashLog.read(dir))
    }

    @Test
    fun truncatesLongTracesAndNeverThrows() {
        CrashLog.record(dir, "x", RuntimeException("a".repeat(50_000)), "main", 0L)
        assertEquals(CrashLog.MAX_CHARS, CrashLog.read(dir)!!.length)
        CrashLog.record(File(dir, "không/tồn\u0000tại"), "x", RuntimeException("boom")) // đường dẫn hỏng: bị nuốt, không làm sập thêm
        assertFalse(CrashLog.fileIn(File(dir, "không")).exists())
    }

    // API Key dán thừa xuống dòng / ký tự có dấu làm OkHttp ném IllegalArgumentException: phải thành lỗi đã phân loại, không được làm sập
    @Test
    fun illegalHeaderCharactersBecomeAClassifiedErrorInsteadOfACrash() {
        val transport = OkHttpChatTransport(OkHttpClient())
        for (bad in listOf("Bearer abc\ndef", "Bearer khóa-có-dấu", "Bearer abc\u0000")) {
            val e = assertFailsWith<ChatApiError>(bad) { transport.post("https://example.invalid/v1/chat/completions", mapOf("Authorization" to bad), "{}") }
            assertEquals("bad_key", e.kind, bad)
        }
    }
}
