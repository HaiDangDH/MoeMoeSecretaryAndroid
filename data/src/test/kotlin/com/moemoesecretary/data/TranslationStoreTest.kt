package com.moemoesecretary.data

import com.moemoesecretary.core.TranslationCache
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TranslationStoreTest {
    private lateinit var dir: File
    private lateinit var store: TranslationStore

    @BeforeTest
    fun setUp() {
        dir = Files.createTempDirectory("tr-store").toFile()
        store = TranslationStore(File(dir, "ships"), File(dir, "tmp"))
    }

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun cacheWith(vi: String): TranslationCache = TranslationCache().also {
        it.usePair("em|anh")
        it.putTranslation("Default|Login|0", "おかえり", vi, "em|anh")
    }

    @Test
    fun theFileLivesNextToTheShipsOtherFiles() {
        assertEquals(File(dir, "ships/New_Jersey/translations_vi.json"), store.fileFor("New Jersey"))
        assertEquals(File(dir, "ships/Nagato/translations_vi.json"), store.fileFor("Nagato"))
    }

    @Test
    fun savedTranslationsAreReadBackOffline() {
        val c = cacheWith("Chào mừng về.")
        assertTrue(store.save("Nagato", c.revision, c.toJson()))
        val back = store.load("Nagato")
        assertEquals("em|anh", back.pair)
        assertEquals("Chào mừng về.", back.viFor("Default|Login|0", "おかえり"))
        assertTrue(store.fileFor("Nagato").isFile)
        assertFalse(File(dir, "tmp").listFiles().orEmpty().any { it.name.endsWith(".tmp") }, "không để lại tệp tạm")
    }

    @Test
    fun missingOrCorruptFilesMeanNotTranslatedAndNeverThrow() {
        assertEquals(0, store.load("Nobody").size)
        val f = store.fileFor("Nagato")
        f.parentFile.mkdirs()
        f.writeText("{ this is not json", Charsets.UTF_8)
        val c = store.load("Nagato")
        assertEquals(0, c.size)
        assertNull(c.viFor("Default|Login|0", "おかえり"))
        f.writeBytes(byteArrayOf(0x00, 0x01, 0x02, 0x7f))
        assertEquals(0, store.load("Nagato").size)
    }

    @Test
    fun anOlderSnapshotNeverOverwritesANewerOne() {
        val newer = cacheWith("Bản mới")
        newer.putTranslation("Default|Mail|0", "メール", "Thư", "em|anh")
        assertTrue(store.save("Nagato", newer.revision, newer.toJson()))
        val older = cacheWith("Bản cũ")
        assertTrue(older.revision < newer.revision)
        assertFalse(store.save("Nagato", older.revision, older.toJson()))
        assertEquals("Bản mới", store.load("Nagato").viFor("Default|Login|0", "おかえり"))
        assertTrue(store.save("Nagato", newer.revision, newer.toJson()), "cùng revision vẫn ghi được")
    }

    @Test
    fun loadingResetsTheWrittenMarkAndDeleteRemovesTheFile() {
        val c = cacheWith("A")
        store.save("Nagato", c.revision + 10, c.toJson())
        store.load("Nagato") // tải lại tàu: bộ đếm revision của bản nạp mới bắt đầu lại từ đầu
        assertTrue(store.save("Nagato", 0, cacheWith("B").toJson()))
        store.delete("Nagato")
        assertFalse(store.fileFor("Nagato").exists())
        assertEquals(0, store.load("Nagato").size)
    }
}
