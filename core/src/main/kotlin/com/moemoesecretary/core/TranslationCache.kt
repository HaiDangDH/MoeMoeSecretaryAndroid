package com.moemoesecretary.core

import java.util.IdentityHashMap
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Tàu tự xưng mặc định khi người dùng chưa chọn. */
public const val DEFAULT_SELF_PRONOUN: String = "em"

/** Cặp xưng hô HIỆU LỰC dùng để dịch: [self] = tàu tự xưng, [user] = tàu gọi người dùng. */
public data class PronounPair(val self: String, val user: String) {
    /** Dạng chuỗi lưu trong tệp cache để so sánh. */
    public val id: String get() = "$self|$user"
}

/** Băm ổn định (FNV-1a 64 bit trên UTF-8, 16 chữ số hex) của chữ Nhật: chữ Nhật đổi thì băm đổi và mục đó phải dịch lại. */
public object TextHash {
    public fun of(text: String): String {
        var h = -3750763034362895579L // 0xcbf29ce484222325
        for (b in text.toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toLong() and 0xffL)
            h *= 1099511628211L // 0x100000001b3
        }
        return java.lang.Long.toHexString(h).padStart(16, '0')
    }
}

public object TranslationKeys {
    /**
     * Khoá của từng câu (cùng chỉ số với [quotes]): `trang phục|sự kiện|số thứ tự`. Số thứ tự là lần xuất hiện thứ mấy của cùng
     * (trang phục, sự kiện) theo thứ tự danh sách, đếm bằng tên đã chuẩn hoá — giống cách ghép chữ Nhật ([QuoteMerge]).
     */
    public fun of(quotes: List<Quote>): List<String> {
        val counts = HashMap<String, Int>()
        return quotes.map { q ->
            val base = "${norm(q.skin)}\u0000${norm(q.event)}"
            val n = counts[base] ?: 0
            counts[base] = n + 1
            "${q.skin}|${q.event}|$n"
        }
    }
}

/**
 * Bản dịch tiếng Việt của MỘT tàu (`ships/<Tàu>/translations_vi.json`). Đối tượng có thể thay đổi; chỉ dùng ở một luồng
 * (luồng của engine); host ghi tệp từ chuỗi [toJson] chụp ngay tại luồng đó. Host phải giữ MỘT đối tượng duy nhất cho mỗi tàu.
 */
public class TranslationCache(pair: String = "") {
    /** Một câu: [hash] = băm chữ Nhật lúc dịch; [vi] = null nghĩa là đã thử nhưng không có bản dịch; [pair] = cặp xưng hô lúc dịch; [tries] = số lần đã thử hỏng. */
    public class Entry(public val hash: String, public val vi: String?, public val pair: String, public val tries: Int)

    private val map = LinkedHashMap<String, Entry>()

    /** Cặp xưng hô hiệu lực của lần dịch gần nhất ("tự xưng|gọi người dùng"); rỗng = chưa dịch lần nào. */
    public var pair: String = pair
        private set

    /** Tăng sau mỗi lần thay đổi (để host bỏ qua bản ghi cũ hơn bản đã ghi, và UI biết cần vẽ lại). */
    public var revision: Int = 0
        private set

    public val size: Int get() = map.size

    public fun entry(key: String): Entry? = map[key]

    /** Ghi nhận cặp xưng hô hiệu lực của lượt dịch sắp chạy. */
    public fun usePair(id: String) {
        if (pair == id) return
        pair = id
        revision++
    }

    public fun hasAny(): Boolean = map.values.any { it.vi != null }

    /** Bản dịch còn hợp lệ của câu có chữ Nhật [ja]; null nếu chưa có / chữ Nhật đã đổi / dòng đã bị bỏ cuộc. */
    public fun viFor(key: String, ja: String?): String? {
        val e = map[key] ?: return null
        val text = ja?.trim().orEmpty()
        if (e.vi == null || text.isEmpty() || e.hash != TextHash.of(text)) return null
        return e.vi
    }

    public fun putTranslation(key: String, ja: String, vi: String, pairId: String) {
        map[key] = Entry(TextHash.of(ja.trim()), vi, pairId, 0)
        revision++
    }

    /** Dòng không dịch được (bị chặn / không có trong phản hồi): giữ tiếng Anh, đánh dấu đã thử đủ số lần để không tự thử lại. */
    public fun markGivenUp(key: String, ja: String, pairId: String) {
        map[key] = Entry(TextHash.of(ja.trim()), null, pairId, MAX_TRIES)
        revision++
    }

    /** Xoá mọi bản dịch của tàu (nút "Dịch lại" toàn bộ có thể dùng; cũng dùng khi tệp hỏng). */
    public fun clear() {
        if (map.isEmpty() && pair.isEmpty()) return
        map.clear()
        pair = ""
        revision++
    }

    public fun toJson(): String {
        val entries = buildJsonObject {
            for ((key, e) in map) {
                put(
                    key,
                    buildJsonObject {
                        put("h", e.hash)
                        if (e.vi == null) put("vi", JsonNull) else put("vi", e.vi)
                        put("p", e.pair)
                        put("t", e.tries)
                    },
                )
            }
        }
        return buildJsonObject {
            put("version", FILE_VERSION)
            put("pair", pair)
            put("entries", entries)
        }.toString()
    }

    public companion object {
        public const val FILE_VERSION: Int = 1

        /** Số lần thử hỏng tối đa cho một dòng trước khi ngừng tự thử lại. */
        public const val MAX_TRIES: Int = 2

        private fun str(e: JsonElement?): String? = (e as? JsonPrimitive)?.takeIf { it.isString }?.content

        /** Đọc tệp; thiếu / hỏng / sai phiên bản -> bộ nhớ trống (coi như chưa dịch), không bao giờ ném lỗi. Mục sai dạng bị bỏ riêng từng mục. */
        public fun fromJson(text: String?): TranslationCache {
            val cache = TranslationCache()
            if (text.isNullOrBlank()) return cache
            try {
                val root = Json.parseToJsonElement(text) as? JsonObject ?: return cache
                val version = (root["version"] as? JsonPrimitive)?.content?.toIntOrNull()
                if (version != FILE_VERSION) return cache
                val entries = root["entries"] as? JsonObject ?: return cache
                for ((key, raw) in entries) {
                    val o = raw as? JsonObject ?: continue
                    val hash = str(o["h"])?.takeIf { it.isNotEmpty() } ?: continue
                    val viEl = o["vi"]
                    val vi = if (viEl == null || viEl is JsonNull) null else (str(viEl) ?: continue).trim().ifEmpty { null }
                    val tries = (o["t"] as? JsonPrimitive)?.content?.toIntOrNull()?.coerceIn(0, 99) ?: 0
                    cache.map[key] = Entry(hash, vi, str(o["p"]).orEmpty(), if (vi == null) maxOf(tries, MAX_TRIES) else tries)
                }
                cache.pair = str(root["pair"]).orEmpty()
            } catch (e: Exception) {
                return TranslationCache()
            }
            return cache
        }
    }
}

/**
 * Tra bản dịch cho từng [Quote] của một tàu (dùng ở chỗ hiện chữ): khoá tính MỘT lần từ danh sách câu thoại của tàu.
 * Khớp theo ĐỊNH DANH đối tượng, nên phải truyền đúng danh sách `ship.quotes` mà engine đang dùng.
 */
public class TranslationLookup(quotes: List<Quote>, private val cache: TranslationCache) {
    private val keys = IdentityHashMap<Quote, String>()

    init {
        val all = TranslationKeys.of(quotes)
        for (i in quotes.indices) keys[quotes[i]] = all[i]
    }

    public fun keyOf(quote: Quote): String? = keys[quote]

    public fun viFor(quote: Quote): String? {
        val key = keys[quote] ?: return null
        return cache.viFor(key, quote.textJa)
    }
}
