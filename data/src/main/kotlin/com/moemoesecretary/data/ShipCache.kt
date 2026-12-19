package com.moemoesecretary.data

import com.moemoesecretary.core.PyText
import com.moemoesecretary.core.Quote
import com.moemoesecretary.core.QuoteGroup
import com.moemoesecretary.core.ShipData
import com.moemoesecretary.core.Skin
import com.moemoesecretary.core.SkinMatch
import com.moemoesecretary.core.needsJapaneseRefresh
import com.moemoesecretary.core.norm
import com.moemoesecretary.core.withJapanese
import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Tên thư mục / băm dùng chung cho cache và lịch sử chat (cùng một thư mục cho mỗi tàu). */
object ShipPaths {
    /** `New_Jersey`, `Saint Louis` -> `New_Jersey`, `Saint_Louis`: bỏ ký tự cấm của hệ tệp, giữ chữ Unicode. */
    fun dirName(title: String): String {
        val sb = StringBuilder()
        var lastUnderscoreRun = false
        var i = 0
        while (i < title.length) {
            val cp = title.codePointAt(i)
            val keep = PyText.isAlnum(cp) || cp == '_'.code || cp == '-'.code || cp == '.'.code
            if (keep) {
                sb.appendCodePoint(cp)
                lastUnderscoreRun = false
            } else if (!lastUnderscoreRun) {
                sb.append('_')
                lastUnderscoreRun = true
            }
            i += Character.charCount(cp)
        }
        return sb.toString().trim('_').ifEmpty { "ship" }
    }

    /** 14 ký tự hex đầu của SHA-1 (UTF-8). */
    fun shortHash(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(14)
}

/** Kết quả một lần tải trước trọn bộ giọng nói. */
data class PreloadResult(
    var total: Int = 0,
    var downloaded: Int = 0, // vừa tải mới
    var cached: Int = 0, // đã có sẵn trên ổ
    var missing: Int = 0, // Wiki không có file này (không thể tải)
    var failed: Int = 0, // lỗi riêng của từng file
    var complete: Boolean = false, // đã ghi dấu mốc -> lần sau bỏ qua hoàn toàn
    var stopped: Boolean = false, // dừng giữa chừng vì không còn cần (đổi trang phục / thoát)
    var networkError: Boolean = false, // mất mạng / bị chặn: chưa ghi dấu mốc, sẽ thử lại lần sau
)

/**
 * Cache trên bộ nhớ trong của ứng dụng — mỗi nhân vật chỉ tải từ mạng một lần.
 *
 *     ships/
 *       index.json                       tên người dùng gõ (đã chuẩn hoá) -> tiêu đề trang Wiki
 *       <Ship>/ship.json                 trang phục + câu thoại
 *       <Ship>/skins/skin_<hash>.webp    ảnh đã cắt viền trong suốt + thu nhỏ
 *       <Ship>/audio/<hash>.ogg          giọng nói đã tải
 *       <Ship>/audio/voices_<hash>.json  dấu mốc "bộ thoại này đã tải trọn bộ"
 *       <Ship>/chat_history.json         lịch sử hội thoại (do ChatHistoryStore ghi)
 */
class ShipCache(val root: File, private val tempDir: File = File(root, ".tmp")) {
    private val json = Json { prettyPrint = true; encodeDefaults = true; explicitNulls = true; ignoreUnknownKeys = true }
    private val indexFile = File(root, "index.json")
    private val lock = Any()

    init {
        root.mkdirs()
    }

    // ------------------------------------------------------------------------------------------ index + ship.json
    private fun readIndex(): Map<String, String> = try {
        (Json.parseToJsonElement(indexFile.readText(Charsets.UTF_8)) as? JsonObject)
            ?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { k to it } }?.toMap() ?: emptyMap()
    } catch (e: Exception) {
        emptyMap()
    }

    fun shipDir(wikiTitle: String): File = File(root, ShipPaths.dirName(wikiTitle))

    private fun readShip(dir: File): ShipData? = try {
        json.decodeFromString(ShipData.serializer(), File(dir, "ship.json").readText(Charsets.UTF_8)).withCanonicalGroups()
    } catch (e: Exception) {
        null // cache hỏng: coi như chưa có, lần sau tải lại
    }

    /** Tìm trong cache theo tên người dùng gõ (không cần mạng). */
    fun find(query: String): ShipData? {
        val title = synchronized(lock) { readIndex()[norm(query)] } ?: return null
        return readShip(shipDir(title))
    }

    fun findByTitle(wikiTitle: String): ShipData? = readShip(shipDir(wikiTitle))

    fun store(query: String, ship: ShipData) {
        synchronized(lock) {
            AtomicFiles.writeText(File(shipDir(ship.wikiTitle), "ship.json"), json.encodeToString(ShipData.serializer(), ship), tempDir)
            val index = LinkedHashMap(readIndex())
            for (key in listOf(query, ship.name, ship.wikiTitle, ship.wikiTitle.replace("_", " "))) index[norm(key)] = ship.wikiTitle
            AtomicFiles.writeText(
                indexFile,
                json.encodeToString(JsonObject.serializer(), JsonObject(index.mapValues { JsonPrimitive(it.value) })),
                tempDir,
            )
        }
    }

    /**
     * Ship.json lược đồ cũ (chưa có chữ Nhật): gọi [fetchGroups] (tải lại ĐÚNG trang Quotes, thường là `WikiScraper::fetchQuoteGroups`) MỘT lần,
     * ghép chữ Nhật, nâng lược đồ rồi ghi nguyên tử. Đã là lược đồ mới thì trả nguyên [ship], không đụng tới mạng.
     * [fetchGroups] ném lỗi mạng -> lỗi truyền ra ngoài và KHÔNG ghi gì (lần sau thử lại). Ghi tệp lỗi -> vẫn trả bản đã ghép trong bộ nhớ.
     */
    fun ensureJapanese(ship: ShipData, fetchGroups: (String) -> List<QuoteGroup>): ShipData {
        if (!ship.needsJapaneseRefresh()) return ship
        val updated = ship.withJapanese(fetchGroups(ship.wikiTitle))
        synchronized(lock) {
            try {
                AtomicFiles.writeText(File(shipDir(ship.wikiTitle), "ship.json"), json.encodeToString(ShipData.serializer(), updated), tempDir)
            } catch (e: java.io.IOException) {
                // không ghi được: dùng bản trong bộ nhớ, lần sau tải lại
            }
        }
        return updated
    }

    // ------------------------------------------------------------------------------------------ ảnh / âm thanh
    fun skinPath(ship: ShipData, skin: Skin): File = File(shipDir(ship.wikiTitle), "skins/skin_${ShipPaths.shortHash(skin.imageUrl)}.webp")

    /** Ảnh gốc vừa tải, chờ xử lý (cắt viền / thu nhỏ). */
    fun rawPath(ship: ShipData, skin: Skin): File = File(skinPath(ship, skin).parentFile, "skin_${ShipPaths.shortHash(skin.imageUrl)}.raw")

    fun audioPath(ship: ShipData, url: String): File {
        val name = url.substringBefore('?').substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        var ext = if (dot <= 0 || dot == name.length - 1) "" else name.substring(dot).lowercase()
        if (ext.isEmpty() || ext.length > 6) ext = ".ogg"
        return File(shipDir(ship.wikiTitle), "audio/${ShipPaths.shortHash(url)}$ext")
    }

    fun audioReady(ship: ShipData, url: String): Boolean = audioPath(ship, url).let { it.isFile && it.length() > 0 }

    // ------------------------------------------------------------------------------------------ tải trước trọn bộ giọng nói
    /** Khoá theo NHÓM THOẠI (không phải ảnh trang phục): nhiều trang phục có thể dùng chung một nhóm. */
    private fun voiceMarker(ship: ShipData, group: String): File =
        File(shipDir(ship.wikiTitle), "audio/voices_${ShipPaths.shortHash(norm(group))}.json")

    fun voiceSignature(urls: Iterable<String>): String = ShipPaths.shortHash(urls.filter { it.isNotEmpty() }.toSortedSet().joinToString("\n"))

    /** Bộ thoại này đã từng được tải trọn bộ (và Wiki chưa thêm / đổi file nào kể từ đó)? */
    fun voicesPreloaded(ship: ShipData, group: String, urls: Iterable<String>): Boolean = try {
        val data = Json.parseToJsonElement(voiceMarker(ship, group).readText(Charsets.UTF_8)) as? JsonObject
        (data?.get("signature") as? JsonPrimitive)?.content == voiceSignature(urls.toList())
    } catch (e: Exception) {
        false
    }

    private fun markVoicesPreloaded(ship: ShipData, group: String, urls: List<String>, result: PreloadResult) {
        val payload = buildJsonObject {
            put("group", group)
            put("signature", voiceSignature(urls))
            put("total", result.total)
            put("downloaded", result.downloaded)
            put("missing", result.missing)
            put("failed", result.failed)
            put("time", System.currentTimeMillis() / 1000)
        }
        AtomicFiles.writeText(voiceMarker(ship, group), json.encodeToString(JsonObject.serializer(), payload), tempDir) // ghi nguyên tử
    }

    /**
     * Tải toàn bộ file âm thanh của một nhóm thoại vào cache (chạy ở luồng nền).
     *
     * - Đã có dấu mốc khớp chữ ký danh sách URL -> bỏ qua hoàn toàn, không đụng tới mạng.
     * - File đã có trên ổ không tải lại; Wiki được hỏi URL thật THEO LÔ (ít yêu cầu API).
     * - Chỉ ghi dấu mốc khi đã thử HẾT các file. Mất mạng / 403 / bị dừng giữa chừng thì KHÔNG ghi, lần sau tiếp tục phần còn thiếu.
     *   Một file hỏng riêng lẻ không chặn dấu mốc (khi phát, file thiếu vẫn được tải theo yêu cầu).
     * - [shouldContinue] được kiểm tra trước mỗi file để dừng nhanh khi đổi trang phục / thoát.
     */
    fun preloadVoices(
        ship: ShipData,
        group: String,
        urls: Iterable<String>,
        source: AssetSource?,
        shouldContinue: () -> Boolean = { true },
        pauseMs: Long = 120,
        sleep: (Long) -> Unit = { Thread.sleep(it) },
    ): PreloadResult {
        val list = urls.filter { it.isNotEmpty() }.distinct()
        val result = PreloadResult(total = list.size)
        if (voicesPreloaded(ship, group, list)) {
            result.cached = list.size
            result.complete = true
            return result
        }

        val pending = list.filter { !audioReady(ship, it) }
        result.cached = list.size - pending.size

        if (pending.isNotEmpty()) {
            if (!shouldContinue()) { result.stopped = true; return result }
            if (source == null) { result.networkError = true; return result }
            val realUrls = try {
                source.resolveAudioUrls(pending)
            } catch (e: AccessBlocked) {
                result.networkError = true; return result
            } catch (e: NetworkError) {
                result.networkError = true; return result
            }

            var consecutiveErrors = 0
            for (url in pending) {
                if (!shouldContinue()) { result.stopped = true; return result }
                val target = realUrls[url]
                if (target == null) { result.missing++; continue }
                try {
                    source.download(target, audioPath(ship, url))
                    result.downloaded++
                    consecutiveErrors = 0
                } catch (e: AccessBlocked) {
                    result.networkError = true; return result
                } catch (e: NetworkError) {
                    result.failed++
                    consecutiveErrors++
                    if (consecutiveErrors >= 3) { // nhiều lỗi liên tiếp: coi như mất mạng, đừng gõ cửa Wiki nữa
                        result.networkError = true; return result
                    }
                } catch (e: ScraperError) {
                    result.failed++
                    consecutiveErrors = 0
                }
                sleep(pauseMs) // lịch sự với máy chủ Wiki
            }
        }

        result.complete = true
        try {
            markVoicesPreloaded(ship, group, list, result)
        } catch (e: java.io.IOException) { // không ghi được dấu mốc: lần sau chỉ tốn một lượt kiểm tra file
            result.complete = false
        }
        return result
    }

    companion object {
        /** URL giọng nói của một nhóm thoại (không rỗng, không trùng, theo thứ tự xuất hiện). */
        fun voiceUrlsFor(quotes: List<Quote>, group: String): List<String> =
            quotes.filter { it.skin == group }.mapNotNull { it.audioUrl?.takeIf(String::isNotEmpty) }.distinct()
    }
}

/** Sửa tên nhóm thoại của cache cũ (lặp đôi, "Default Skin") về dạng chuẩn mà không cần tải lại từ Wiki. */
internal fun ShipData.withCanonicalGroups(): ShipData {
    if (quotes.all { SkinMatch.canonicalGroupName(it.skin) == it.skin }) return this
    return copy(quotes = quotes.map { q -> SkinMatch.canonicalGroupName(q.skin).let { if (it == q.skin) q else q.copy(skin = it) } })
}
