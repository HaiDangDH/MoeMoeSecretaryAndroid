package com.moemoesecretary.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

public const val ROLE_USER: String = "user"
public const val ROLE_ASSISTANT: String = "assistant"

/** Hằng số của Chatbot (giá trị lấy từ chatbot.py; chỉ phần còn dùng ở bản Android). */
public object ChatLimits {
    public const val FULL_HISTORY_MAX: Int = 5000 // số tin lưu tối đa trong chat_history.json của một tàu
    public const val MAX_INPUT_CHARS: Int = 500
    public const val MAX_REPLY_CHARS: Int = 700
    public const val CHAT_TOKENS: Int = 1024
    public const val CONNECT_TIMEOUT_S: Double = 6.0
    public const val READ_TIMEOUT_S: Double = 20.0
    public const val SAMPLE_MIN: Int = 8 // số câu thoại mẫu đưa vào persona
    public const val SAMPLE_MAX: Int = 12
    public const val FILE_VERSION: Int = 1

    // Bộ nhớ dài hạn (port từ ChatMemory của chatbot.py)
    public const val SUMMARIZE_COUNT: Int = 10 // đủ chừng này tin CŨ nằm ngoài cửa sổ ngữ cảnh thì tóm tắt một lượt
    public const val LONG_TERM_MAX_CHARS: Int = 2400
    public const val SUMMARY_RETRY_GAP: Int = 6 // tóm tắt lỗi: chờ thêm chừng này tin mới rồi mới thử lại
    public const val SUMMARY_TOKENS: Int = 1500
    public const val SUMMARY_TEMPERATURE: Double = 0.3

    // Nút "Kiểm tra kết nối API": một yêu cầu nhỏ nhất có thể
    public const val CHECK_SYSTEM: String = "Reply with OK."
    public const val CHECK_USER: String = "ping"
    public const val CHECK_TOKENS: Int = 16
    public const val CHECK_TEMPERATURE: Double = 0.0
}

/**
 * Một tin nhắn trong phiên hội thoại của MỘT tàu. [role] = `user` | `assistant`; [timestamp] = mili giây epoch;
 * [shipName] / [skinName] ghi lại nhân vật và trang phục đang hiển thị lúc nhắn (lịch sử khoá theo TÊN TÀU nên đổi
 * trang phục không làm mất hội thoại). So sánh danh tính bằng `===`.
 */
public data class ChatMessage(
    val role: String,
    val content: String,
    val timestamp: Long,
    val shipName: String,
    val skinName: String = "",
) {
    public fun toJson(): JsonObject = buildJsonObject {
        put("role", role)
        put("content", content)
        put("timestamp", timestamp)
        put("ship_name", shipName)
        put("skin_name", skinName)
    }

    public companion object {
        /** Đọc một tin từ JSON, rộng lượng: sai role / nội dung rỗng -> null; thiếu trường -> mặc định. */
        public fun fromJson(raw: JsonElement?, defaultShip: String): ChatMessage? {
            val o = raw as? JsonObject ?: return null
            fun str(key: String): String? = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val role = str("role")
            val content = str("content")
            if ((role != ROLE_USER && role != ROLE_ASSISTANT) || content == null || PyText.strip(content).isEmpty()) return null
            val tsEl = o["timestamp"]
            val ts = if (JsonCoerce.truthy(tsEl)) JsonCoerce.asFloat(tsEl, 0.0).toLong().coerceAtLeast(0L) else 0L
            return ChatMessage(role!!, content, ts, str("ship_name")?.ifEmpty { null } ?: defaultShip, str("skin_name") ?: "")
        }
    }
}

/** Tin nhắn -> các lượt (vai, nội dung) gửi lên API: gộp tin liền nhau cùng vai, lượt đầu luôn là của người dùng. */
public fun apiTurns(messages: Iterable<ChatMessage>): List<Pair<String, String>> {
    val turns = ArrayList<Pair<String, String>>()
    for (m in messages) {
        if (turns.isNotEmpty() && turns.last().first == m.role) {
            turns[turns.size - 1] = m.role to (turns.last().second + "\n" + m.content)
        } else turns.add(m.role to m.content)
    }
    while (turns.isNotEmpty() && turns.first().first != ROLE_USER) turns.removeAt(0)
    return turns
}

private val LINE_BREAKS = setOf('\n', '\u000B', '\u000C', '\u001C', '\u001D', '\u001E', '\u0085', '\u2028', '\u2029')

/** Python `str.splitlines()` (không có phần tử rỗng ở cuối). */
internal fun splitLines(s: String): List<String> {
    val out = ArrayList<String>()
    val sb = StringBuilder()
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '\r') {
            out.add(sb.toString()); sb.setLength(0)
            if (i + 1 < s.length && s[i + 1] == '\n') i++
        } else if (c in LINE_BREAKS) {
            out.add(sb.toString()); sb.setLength(0)
        } else sb.append(c)
        i++
    }
    if (sb.isNotEmpty()) out.add(sb.toString())
    return out
}

/** Cắt [text] xuống [limit] ký tự, ưu tiên cắt ở cuối câu gần nhất. */
internal fun limitText(text: String, limit: Int): String {
    if (PyText.codePointLength(text) <= limit) return text
    val cut = PyText.takeCodePoints(text, limit)
    val best = listOf('.', '!', '?', '…', '。', '\n').maxOf { cut.lastIndexOf(it) }
    return PyText.rstrip(if (best >= limit / 2) cut.substring(0, best + 1) else cut)
}

private val MANY_NEWLINES = Regex("\n{3,}")

private fun unifyNewlines(s: String): String = s.replace("\r\n", "\n").replace("\r", "\n")

/** Chuẩn hoá câu người dùng gõ: thống nhất xuống dòng, bỏ dòng trống thừa, cắt khoảng trắng, tối đa 500 ký tự. */
public fun normalizeInput(text: String?): String {
    val t = PyText.strip(MANY_NEWLINES.replace(unifyNewlines(text ?: ""), "\n\n"))
    return PyText.rstrip(PyText.takeCodePoints(t, ChatLimits.MAX_INPUT_CHARS))
}

/** Chuẩn hoá câu trả lời của AI: bỏ `**` markdown, dòng trống thừa, cắt gọn (ưu tiên cuối câu) tối đa 700 ký tự. */
public fun normalizeOutput(text: String?): String {
    val t = PyText.strip(MANY_NEWLINES.replace(unifyNewlines((text ?: "").replace("**", "")), "\n\n"))
    return limitText(t, ChatLimits.MAX_REPLY_CHARS)
}

// Android (engine ICU) không hỗ trợ cờ Unicode nội tuyến: ném PatternSyntaxException dù JVM chạy được.
// Lớp ký tự này = \s của re Python, cho kết quả giống nhau trên cả hai.
private const val PY_SPACE = "[\\t-\\r\\u001C-\\u001F\\u0085\\p{Z}]"
private val MEMORY_BULLET = Regex("^$PY_SPACE*(?:#+|[-*•])$PY_SPACE+")

/** Chuẩn hoá bản tóm tắt: bỏ `**`, ký hiệu markdown ở đầu dòng, dòng trống thừa, cắt gọn (ưu tiên cuối câu) tối đa 2400 ký tự. */
public fun cleanMemory(text: String?): String {
    val lines = splitLines((text ?: "").replace("**", "")).map { PyText.strip(MEMORY_BULLET.replace(it, "")) }
    val joined = PyText.strip(MANY_NEWLINES.replace(lines.joinToString("\n"), "\n\n"))
    return limitText(joined, ChatLimits.LONG_TERM_MAX_CHARS)
}

private val BAD_NAME_CHARS = Regex("[<>:\"/\\\\|?*\\u0000-\\u001f]")

/** Tên thư mục / tệp an toàn cho một tàu (`filesDir/ships/<tên>/chat_history.json`), không chứa ký tự cấm của hệ tệp. */
public fun chatFileStem(character: String): String {
    var stem = PyText.strip(BAD_NAME_CHARS.replace(character, "_"))
    stem = stem.trimEnd { it == '.' || it == ' ' }
    stem = PyText.takeCodePoints(stem, 80)
    return stem.ifEmpty { "character" }
}

/** Thời gian bong bóng thoại giữ câu trả lời của AI: `max(6, 0.08 * số ký tự)` giây, tối đa 30. */
public fun displaySeconds(text: String): Double = minOf(30.0, maxOf(6.0, PyText.codePointLength(text) * 0.08))

/**
 * Lịch sử hội thoại của MỘT tàu (lưu ở `chat_history.json` riêng của tàu đó). Không an toàn đa luồng: chỉ sửa ở luồng
 * điều phối; luồng ghi tệp dùng [snapshot].
 */
public class ChatSession(public val shipName: String) {
    private var items: MutableList<ChatMessage> = ArrayList()

    /** Ký ức dài hạn: bản tóm tắt tự động của các tin cũ, ghim sau persona mỗi lượt gọi API. */
    public var longTerm: String = ""
        private set

    /** Số tin CŨ NHẤT đã được gộp vào [longTerm] (vẫn xem lại được trong lịch sử, không còn cần gửi kèm). */
    public var summarizedCount: Int = 0
        private set

    /** Đang có một tác vụ tóm tắt chạy nền (chỉ trong bộ nhớ, không lưu). */
    public var summarizing: Boolean = false

    private var seq = 0 // số tin đã thêm trong phiên chạy này (không lưu): đếm khoảng chờ thử lại
    private var retryAt = 0

    public val messages: List<ChatMessage> get() = items

    /** Tăng sau mỗi thay đổi: nơi lưu so sánh để biết có cần ghi tệp không. */
    public var version: Int = 0
        private set

    public fun isEmpty(): Boolean = items.isEmpty()

    public fun add(role: String, content: String, nowMs: Long, skinName: String): ChatMessage {
        val msg = ChatMessage(role, PyText.strip(content), nowMs, shipName, skinName)
        items.add(msg)
        seq++
        if (items.size > ChatLimits.FULL_HISTORY_MAX) {
            val drop = items.size - ChatLimits.FULL_HISTORY_MAX
            items.subList(0, drop).clear()
            summarizedCount = maxOf(0, summarizedCount - drop) // tin cũ bị bỏ khỏi lịch sử: con trỏ tóm tắt dịch theo
        }
        version++
        return msg
    }

    public fun addUser(text: String, nowMs: Long, skinName: String): ChatMessage = add(ROLE_USER, text, nowMs, skinName)
    public fun addAssistant(text: String, nowMs: Long, skinName: String): ChatMessage = add(ROLE_ASSISTANT, text, nowMs, skinName)

    /** Hoàn tác [msg] nếu nó vẫn là tin CUỐI (gửi lỗi nên không có hồi đáp). */
    public fun dropLast(msg: ChatMessage): Boolean {
        if (items.isEmpty() || items.last() !== msg) return false
        items.removeAt(items.size - 1)
        version++
        return true
    }

    /** Cắt tỉa ngữ cảnh: chỉ [limit] tin gần nhất (cài đặt "số tin nhắn ngữ cảnh tối đa") được gửi kèm mỗi lượt. */
    public fun contextTurns(limit: Int): List<Pair<String, String>> =
        apiTurns(if (limit <= 0) emptyList() else items.takeLast(limit))

    // ---- bộ nhớ dài hạn ----
    /**
     * Các tin cũ nhất cần tóm tắt: những tin nằm NGOÀI cửa sổ [limit] tin gần nhất mà chưa vào [longTerm]; rỗng nếu chưa đủ
     * [ChatLimits.SUMMARIZE_COUNT], đang tóm tắt, hoặc đang chờ thử lại sau lỗi.
     */
    public fun summaryChunk(limit: Int): List<ChatMessage> {
        val outside = items.size - maxOf(0, limit)
        if (summarizing || outside - summarizedCount < ChatLimits.SUMMARIZE_COUNT || seq < retryAt) return emptyList()
        return items.subList(summarizedCount, summarizedCount + ChatLimits.SUMMARIZE_COUNT).toList()
    }

    /**
     * Gộp bản tóm tắt [text] cho [chunk] vào [longTerm]. False (và đặt chờ thử lại) nếu bản tóm tắt rỗng hoặc [chunk] không còn
     * đúng là các tin kế tiếp chưa tóm tắt (lịch sử đã đổi trong lúc chờ).
     */
    public fun applySummary(chunk: List<ChatMessage>, text: String): Boolean {
        summarizing = false
        val memory = cleanMemory(text)
        val stillValid = chunk.isNotEmpty() && summarizedCount + chunk.size <= items.size &&
            chunk.indices.all { items[summarizedCount + it] === chunk[it] }
        if (memory.isEmpty() || !stillValid) {
            summaryFailed()
            return false
        }
        longTerm = memory
        summarizedCount += chunk.size
        version++
        return true
    }

    public fun summaryFailed() {
        summarizing = false
        retryAt = seq + ChatLimits.SUMMARY_RETRY_GAP
    }

    /** Tăng mỗi lần [clear]: câu trả lời về muộn của lịch sử đã bị xoá phải bị bỏ ("mồ côi"). */
    public var epoch: Int = 0
        private set

    public fun clear() {
        items = ArrayList()
        longTerm = ""
        summarizedCount = 0
        summarizing = false
        retryAt = 0
        epoch++
        version++
    }

    /** Bản sao nông để luồng nền ghi tệp trong khi giao diện vẫn sửa bản gốc. */
    public fun snapshot(): ChatSession {
        val snap = ChatSession(shipName)
        snap.items = ArrayList(items)
        snap.longTerm = longTerm
        snap.summarizedCount = summarizedCount
        snap.version = version
        return snap
    }

    /** Xuất văn bản thuần: `[giờ] Người nói: nội dung`, mỗi tin cách nhau một dòng trống. */
    public fun exportText(userName: String, formatTime: (Long) -> String): String =
        items.joinToString("\n\n") { m ->
            val who = if (m.role == ROLE_USER) userName else m.shipName
            "[${formatTime(m.timestamp)}] $who: ${m.content}"
        }

    public fun toJson(updatedMs: Long): JsonObject = buildJsonObject {
        put("version", ChatLimits.FILE_VERSION)
        put("ship_name", shipName)
        put("updated", updatedMs)
        put("long_term_memory", longTerm)
        put("summarized_count", summarizedCount)
        put("messages", JsonArray(items.map { it.toJson() }))
    }

    public companion object {
        public fun fromJson(data: JsonElement?, shipName: String): ChatSession {
            val session = ChatSession(shipName)
            val o = data as? JsonObject ?: return session
            val array = o["messages"] as? JsonArray ?: return session
            session.items = array.mapNotNull { ChatMessage.fromJson(it, shipName) }
                .takeLast(ChatLimits.FULL_HISTORY_MAX).toMutableList()
            val memory = (o["long_term_memory"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            session.longTerm = if (memory != null) cleanMemory(memory) else ""
            val saved = o["summarized_count"]
            // tệp cũ (chưa có con trỏ): coi phần lịch sử cũ là "đã qua", chỉ tóm tắt những tin mới, kẻo lần trả lời đầu phải gọi API hàng chục lần
            session.summarizedCount = if (saved != null && !JsonCoerce.isNull(saved)) JsonCoerce.asInt(saved, 0).coerceIn(0, session.items.size)
            else maxOf(0, session.items.size - DEFAULT_CHAT_HISTORY_LIMIT)
            return session
        }
    }
}
