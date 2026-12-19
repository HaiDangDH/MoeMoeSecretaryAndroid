package com.moemoesecretary.data

import com.moemoesecretary.core.TranslationCache
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Bản dịch tiếng Việt của TỪNG tàu: `ships/<Tàu>/translations_vi.json` (cùng thư mục với cache và lịch sử chat của tàu đó).
 * Ghi nguyên tử ([AtomicFiles]); bản chụp cũ hơn bản đã ghi thì bị bỏ. Tệp thiếu / hỏng -> coi như chưa dịch.
 */
class TranslationStore(
    private val shipsRoot: File,
    private val tempDir: File = File(shipsRoot, ".tmp"),
) {
    private val written = ConcurrentHashMap<String, Int>() // tên tàu -> revision đã ghi gần nhất

    fun fileFor(shipName: String): File = File(File(shipsRoot, ShipPaths.dirName(shipName)), "translations_vi.json")

    /** Đọc bản dịch của tàu; không bao giờ ném lỗi (tệp hỏng / sai phiên bản -> bộ nhớ trống, tệp cũ giữ nguyên tới lần ghi sau). */
    fun load(shipName: String): TranslationCache {
        written.remove(shipName)
        val file = fileFor(shipName)
        if (!file.isFile) return TranslationCache()
        return try {
            TranslationCache.fromJson(file.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            TranslationCache()
        }
    }

    /** Ghi một BẢN CHỤP ([TranslationCache.toJson]) ở luồng nền. Trả về false nếu bỏ qua vì đã có bản mới hơn. */
    @Synchronized
    fun save(shipName: String, revision: Int, json: String): Boolean {
        val last = written[shipName]
        if (last != null && revision < last) return false
        AtomicFiles.writeText(fileFor(shipName), json, tempDir)
        written[shipName] = revision
        return true
    }

    /** Xoá tệp bản dịch của một tàu. */
    @Synchronized
    fun delete(shipName: String) {
        fileFor(shipName).delete()
        written.remove(shipName)
    }
}
