package com.moemoesecretary.data

import com.moemoesecretary.core.ChatSession
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Lịch sử hội thoại riêng của TỪNG tàu: `ships/<Tàu>/chat_history.json` (cùng thư mục với cache của tàu đó).
 * Ghi nguyên tử (tệp tạm + đổi tên); bản chụp cũ hơn bản đã ghi thì bị bỏ để không ghi đè dữ liệu mới.
 */
class ChatHistoryStore(
    private val shipsRoot: File,
    private val tempDir: File = File(shipsRoot, ".tmp"),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val written = ConcurrentHashMap<String, Int>() // tên tàu -> version đã ghi gần nhất

    fun fileFor(shipName: String): File = File(File(shipsRoot, ShipPaths.dirName(shipName)), "chat_history.json")

    /** Đọc lịch sử; tệp thiếu hoặc hỏng thì trả về phiên rỗng (không bao giờ ném lỗi). */
    fun load(shipName: String): ChatSession {
        written.remove(shipName)
        val file = fileFor(shipName)
        if (!file.isFile) return ChatSession(shipName)
        return try {
            ChatSession.fromJson(Json.parseToJsonElement(file.readText(Charsets.UTF_8)), shipName)
        } catch (e: Exception) {
            ChatSession(shipName)
        }
    }

    /** Ghi một BẢN CHỤP ([ChatSession.snapshot]) ở luồng nền. Trả về false nếu bỏ qua vì đã có bản mới hơn. */
    @Synchronized
    fun save(snapshot: ChatSession): Boolean {
        val last = written[snapshot.shipName]
        if (last != null && snapshot.version < last) return false
        AtomicFiles.writeText(fileFor(snapshot.shipName), Json.encodeToString(JsonObject.serializer(), snapshot.toJson(nowMs())), tempDir)
        written[snapshot.shipName] = snapshot.version
        return true
    }

    /** Xoá hẳn tệp lịch sử của một tàu (người dùng bấm "Xoá lịch sử"). */
    @Synchronized
    fun delete(shipName: String) {
        fileFor(shipName).delete()
        written.remove(shipName)
    }
}
