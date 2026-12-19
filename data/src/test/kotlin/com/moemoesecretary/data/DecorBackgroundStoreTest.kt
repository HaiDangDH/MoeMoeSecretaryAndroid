package com.moemoesecretary.data

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DecorBackgroundStoreTest {
    private lateinit var root: File
    private lateinit var store: DecorBackgroundStore

    @BeforeTest
    fun setUp() {
        root = Files.createTempDirectory("decor-bg-test").toFile()
        store = DecorBackgroundStore(File(root, "decor"))
    }

    @AfterTest
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun bytes(text: String) = ByteArrayInputStream(text.toByteArray())

    @Test
    fun startsEmptyAndSavesAnImage() {
        assertFalse(store.exists())
        assertEquals("", store.stamp())
        assertEquals(BackgroundSaveResult.OK, store.save(bytes("anh-1")))
        assertTrue(store.exists())
        assertEquals("anh-1", store.userFile.readText())
        assertTrue(store.stamp().isNotEmpty())
    }

    @Test
    fun aNewImageReplacesTheOldOneAndChangesTheStamp() {
        store.save(bytes("anh-cu"))
        val before = store.stamp()
        assertEquals(BackgroundSaveResult.OK, store.save(bytes("anh-moi-dai-hon")))
        assertEquals("anh-moi-dai-hon", store.userFile.readText())
        assertTrue(store.stamp() != before, "khoá nạp lại phải đổi để màn decor nạp ảnh mới")
    }

    @Test
    fun anOversizedImageIsRejectedAndTheOldOneStays() {
        store.save(bytes("anh-cu"))
        assertEquals(BackgroundSaveResult.TOO_BIG, store.save(bytes("x".repeat(100)), maxBytes = 50))
        assertEquals("anh-cu", store.userFile.readText())
        assertNoLeftovers()
    }

    @Test
    fun anUnreadableImageIsRejectedAndTheOldOneStays() {
        store.save(bytes("anh-cu"))
        assertEquals(BackgroundSaveResult.INVALID, store.save(bytes("khong-phai-anh"), validate = { false }))
        assertEquals("anh-cu", store.userFile.readText())
        assertEquals(BackgroundSaveResult.INVALID, store.save(bytes("")), "tệp rỗng không phải ảnh")
        assertEquals("anh-cu", store.userFile.readText())
        assertNoLeftovers()
    }

    @Test
    fun validateSeesTheCompleteCopyBeforeItBecomesTheImage() {
        var seen = ""
        store.save(bytes("noi-dung"), validate = { seen = it.readText(); true })
        assertEquals("noi-dung", seen)
    }

    @Test
    fun aReadErrorLeavesNothingBehind() {
        store.save(bytes("anh-cu"))
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("mất kết nối")
            override fun read(b: ByteArray, off: Int, len: Int): Int = throw IOException("mất kết nối")
        }
        assertEquals(BackgroundSaveResult.FAILED, store.save(broken))
        assertEquals("anh-cu", store.userFile.readText())
        assertNoLeftovers()
    }

    @Test
    fun clearRemovesTheImage() {
        store.save(bytes("anh"))
        store.clear()
        assertFalse(store.exists())
        store.clear() // xoá khi không có gì: không lỗi
    }

    private fun assertNoLeftovers() {
        val names = store.userFile.parentFile!!.list().orEmpty().toList()
        assertTrue(names.all { it == DecorBackgroundStore.USER_FILE_NAME }, "không để lại tệp tạm: $names")
    }
}
