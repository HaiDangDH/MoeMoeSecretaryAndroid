package com.moemoesecretary.data

import com.moemoesecretary.core.PyText
import com.moemoesecretary.core.Quote
import com.moemoesecretary.core.QuoteGroup
import com.moemoesecretary.core.ShipData
import com.moemoesecretary.core.Skin
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Nguồn tải tệp (ảnh / âm thanh) cho cache. [WikiScraper] là bản thật; kiểm thử dùng bản giả. */
interface AssetSource {
    /** URL trong cache (có thể là `wikifile:Tên.ogg`) -> URL thật, tra THEO LÔ. URL không có trên Wiki thì vắng mặt. */
    fun resolveAudioUrls(urls: List<String>): Map<String, String>

    /** Tải một tệp về [dest] (ghi tạm rồi đổi tên). Ném [AccessBlocked] / [NetworkError] / [ScraperError]. */
    fun download(url: String, dest: File)
}

/**
 * Bộ thu thập dữ liệu cho https://azurlane.koumakan.jp — CHỈ qua MediaWiki API (giao diện chính thức cho chương trình đọc Wiki).
 * Các trang `/wiki/...` được bảo vệ bởi Anubis; KHÔNG giải thử thách, KHÔNG giả danh trình duyệt: gặp 403 / Anubis thì báo
 * [AccessBlocked] rõ ràng, không thử lại.
 *
 * Mọi hàm là BLOCKING: gọi từ luồng nền (Dispatchers.IO / WorkManager), không bao giờ từ luồng chính.
 */
class WikiScraper(
    private val client: OkHttpClient,
    private val tempDir: File,
    val urls: WikiUrls = WikiUrls.PRODUCTION,
    private val retryDelayMs: Long = RETRY_DELAY_MS,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) : AssetSource {
    private val parsers = WikiParsers(urls)

    private class Reply(val status: Int, val headers: Headers, val body: String)

    // ------------------------------------------------------------------------------------------ HTTP
    private fun baseRequest(url: okhttp3.HttpUrl, extra: Map<String, String>): Request {
        val b = Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Accept-Language", "en-US,en;q=0.9")
        for ((k, v) in extra) b.header(k, v)
        return b.build()
    }

    /** GET; null nếu 404; [AccessBlocked] nếu 403; [NetworkError] nếu mạng / 5xx kéo dài. Thử lại đúng một lần với lỗi tạm thời. */
    private fun get(url: String, params: Map<String, String> = emptyMap(), headers: Map<String, String> = emptyMap()): Reply? {
        val httpUrl = url.toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        var last: Exception? = null
        for (attempt in 0 until 2) {
            if (attempt > 0) sleep(retryDelayMs)
            val reply = try {
                client.newCall(baseRequest(httpUrl, headers)).execute().use { Reply(it.code, it.headers, it.body?.string() ?: "") }
            } catch (e: IOException) {
                last = e
                continue
            }
            val code = reply.status
            if (code == 404) return null
            if (code == 403) throw AccessBlocked(describe(reply.status, reply.headers, reply.body)) // không thử lại: chỉ làm bộ lọc bot nghi ngờ hơn
            if (code >= 500 || code == 429) {
                last = ScraperError(describe(reply.status, reply.headers, reply.body))
                continue
            }
            if (code >= 400) return null
            return reply
        }
        throw NetworkError(last?.message, last)
    }

    private fun api(params: Map<String, String>): JsonElement? {
        val query = linkedMapOf("format" to "json", "formatversion" to "2") + params
        val reply = get(urls.apiUrl, query, mapOf("Accept" to "application/json")) ?: return null
        val data = try {
            Json.parseToJsonElement(reply.body)
        } catch (e: Exception) {
            val info = describe(reply.status, reply.headers, reply.body)
            if (looksLikeAnubis(reply.body)) throw AccessBlocked(info)
            throw NetworkError("API không trả về JSON: $info")
        }
        if (data is JsonObject && "error" in data) return null // API báo lỗi nội dung (ví dụ trang không tồn tại)
        return data
    }

    // ------------------------------------------------------------------------------------------ tìm tàu
    private fun parseHtml(title: String): String? {
        val data = api(
            mapOf("action" to "parse", "page" to title, "prop" to "text", "redirects" to "1", "disableeditsection" to "1", "disablelimitreport" to "1"),
        ) as? JsonObject ?: return null
        val parse = data["parse"] as? JsonObject ?: return null
        return when (val text = parse["text"]) {
            is JsonPrimitive -> text.takeIf { it.isString }?.content
            is JsonObject -> (text["*"] as? JsonPrimitive)?.takeIf { it.isString }?.content // formatversion=1
            else -> null
        }
    }

    private class Query(val normalized: Map<String, String>, val redirects: Map<String, String>, val pages: Map<String, JsonObject>, val list: List<JsonObject>)

    private fun queryOf(data: JsonElement?): Query {
        val query = (data as? JsonObject)?.get("query") as? JsonObject
        fun pairs(key: String): Map<String, String> =
            (query?.get(key) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                .associate { (it["from"] as? JsonPrimitive)?.content.orEmpty() to (it["to"] as? JsonPrimitive)?.content.orEmpty() }
        val list = (query?.get("pages") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val pages = LinkedHashMap<String, JsonObject>()
        for (p in list) (p["title"] as? JsonPrimitive)?.content?.let { pages[it] = p }
        return Query(pairs("normalized"), pairs("redirects"), pages, list)
    }

    private fun flag(page: JsonObject, key: String): Boolean = (page[key] as? JsonPrimitive)?.booleanOrNull == true

    /** Tiêu đề cuối (đã chuẩn hoá + theo chuyển hướng) của các trang CÓ tồn tại, đúng thứ tự yêu cầu, không trùng. */
    private fun existingTitles(data: JsonElement?, requested: List<String>): List<String> {
        val q = queryOf(data)
        val found = ArrayList<String>()
        for (name in requested) {
            var title = q.normalized[name] ?: name
            title = q.redirects[title] ?: title
            val page = q.pages[title]
            if (page != null && !flag(page, "missing") && !flag(page, "invalid") && title !in found) found.add(title)
        }
        return found
    }

    /** Trang tàu: dùng Template:Ship, hoặc có trang con /Quotes hoặc /Gallery. */
    private fun isShip(title: String): Boolean {
        val data = api(
            mapOf("action" to "query", "titles" to "$title|$title/Quotes|$title/Gallery", "prop" to "templates", "tltemplates" to "Template:Ship", "redirects" to "1"),
        )
        for (page in queryOf(data).list) {
            if (flag(page, "missing") || flag(page, "invalid")) continue
            val pageTitle = (page["title"] as? JsonPrimitive)?.content.orEmpty()
            if (pageTitle == title && (page["templates"] as? JsonArray).orEmpty().isNotEmpty()) return true
            if (pageTitle.startsWith("$title/")) return true
        }
        return false
    }

    /** Tên người dùng gõ -> tiêu đề trang tàu trên Wiki (có dấu cách), hoặc ném [ShipNotFound]. */
    private fun resolve(queryText: String): String {
        val query = PyText.takeCodePoints(PyText.strip(queryText.replace("|", " ")), 100)
        if (query.isEmpty()) throw ShipNotFound(query)
        val requested = WikiParsers.titleCandidates(query).map { it.replace("_", " ") }
        val data = api(mapOf("action" to "query", "titles" to requested.joinToString("|"), "redirects" to "1"))
        for (title in existingTitles(data, requested)) if (isShip(title)) return title

        // Dự phòng: tìm kiếm gần đúng của Wiki
        val found = api(mapOf("action" to "opensearch", "search" to query, "limit" to "5", "namespace" to "0"))
        if (found is JsonArray && found.size > 1) {
            for (el in (found[1] as? JsonArray).orEmpty().take(5)) {
                val title = (el as? JsonPrimitive)?.content ?: continue
                if ("/" !in title && isShip(title)) return title
            }
        }
        throw ShipNotFound(query)
    }

    /** Tên file trên Wiki (không gồm "File:") -> URL ảnh / âm thanh thật, qua API. */
    private fun fileUrls(names: List<String>): Map<String, String> {
        if (names.isEmpty()) return emptyMap()
        val titles = names.map { "File:" + it.replace("_", " ") }
        val data = api(mapOf("action" to "query", "titles" to titles.joinToString("|"), "prop" to "imageinfo", "iiprop" to "url", "redirects" to "1"))
        val q = queryOf(data)
        val result = LinkedHashMap<String, String>()
        for ((name, title) in names.zip(titles)) {
            val normalized = q.normalized[title] ?: title
            val final = q.redirects[normalized] ?: normalized
            val info = (q.pages[final]?.get("imageinfo") as? JsonArray).orEmpty().firstOrNull() as? JsonObject
            val url = (info?.get("url") as? JsonPrimitive)?.content
            if (!url.isNullOrEmpty()) result[name] = parsers.fixHost(url)
        }
        return result
    }

    /** Dự phòng cuối: tìm `File:<Tên>.png` bằng API. */
    private fun defaultImageFallback(title: String, display: String): List<Skin> {
        val names = ArrayList<String>()
        for (base in listOf(title, display.replace(" ", ""), display.replace(" ", "_"))) {
            if ("$base.png" !in names) names.add("$base.png")
        }
        val found = fileUrls(names)
        for (name in names) found[name]?.let { return listOf(Skin(name = "Default", imageUrl = it)) }
        return emptyList()
    }

    // ------------------------------------------------------------------------------------------ API chính
    /** Lấy trọn dữ liệu một tàu (trang phục + câu thoại) chỉ bằng MediaWiki API. Ném [ShipNotFound] / [AccessBlocked] / [NetworkError]. */
    fun fetchShip(query: String): ShipData {
        val title = resolve(query) // ví dụ "New Jersey"
        val wikiTitle = title.replace(" ", "_")
        val pageUrl = urls.baseUrl + "/wiki/" + wikiTitle // chỉ dùng để ghép link tương đối, không gọi tới

        var quotes: List<Quote> = emptyList()
        parseHtml("$title/Quotes")?.takeIf { it.isNotEmpty() }?.let { quotes = parsers.parseQuotesWithJapanese(it, pageUrl) }

        val skinLists = ArrayList<List<Skin>>()
        for (page in listOf(title, "$title/Gallery")) {
            parseHtml(page)?.takeIf { it.isNotEmpty() }?.let { skinLists.add(parsers.parseSkins(it, pageUrl, title)) }
        }
        var skins = parsers.mergeSkins(*skinLists.toTypedArray())
        if (skins.isEmpty()) skins = defaultImageFallback(wikiTitle, title)
        return ShipData(name = title, wikiTitle = wikiTitle, skins = skins, quotes = quotes)
    }

    /**
     * Chỉ tải lại trang `<Tàu>/Quotes` (MỘT yêu cầu /w/api.php) và trả các nhóm ngôn ngữ; không đụng tới ảnh / âm thanh.
     * Trang không tồn tại / rỗng -> danh sách rỗng. Ném [AccessBlocked] / [NetworkError] như các hàm khác.
     */
    fun fetchQuoteGroups(wikiTitle: String): List<QuoteGroup> {
        val html = parseHtml(wikiTitle.replace("_", " ") + "/Quotes")?.takeIf { it.isNotEmpty() } ?: return emptyList()
        return parsers.parseQuoteGroups(html)
    }

    override fun resolveAudioUrls(urls: List<String>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val wikiNames = LinkedHashMap<String, String>()
        for (url in urls) {
            if (url.startsWith(WikiUrls.WIKIFILE_PREFIX)) wikiNames[url] = url.removePrefix(WikiUrls.WIKIFILE_PREFIX)
            else if (url.isNotEmpty()) result[url] = parsers.fixHost(url) // URL thật sẵn rồi, không cần hỏi API
        }
        val names = wikiNames.values.distinct()
        val found = LinkedHashMap<String, String>()
        for (chunk in names.chunked(WikiUrls.RESOLVE_BATCH)) found.putAll(fileUrls(chunk))
        for ((url, name) in wikiNames) found[name]?.let { result[url] = it }
        return result
    }

    override fun download(url: String, dest: File) {
        var target = url
        if (target.startsWith(WikiUrls.WIKIFILE_PREFIX)) {
            val name = target.removePrefix(WikiUrls.WIKIFILE_PREFIX)
            target = fileUrls(listOf(name))[name] ?: throw ScraperError("Không tìm thấy file $name trên Wiki")
        }
        target = parsers.fixHost(target)

        dest.parentFile?.mkdirs()
        tempDir.mkdirs()
        val tmp = File(tempDir, "${dest.name}.${UUID.randomUUID()}.part")
        var last: Exception? = null
        for (attempt in 0 until 2) {
            if (attempt > 0) sleep(retryDelayMs)
            try {
                val request = baseRequest(target.toHttpUrl(), assetHeaders(target, urls.baseUrl))
                client.newCall(request).execute().use { resp ->
                    if (resp.code == 403) throw AccessBlocked(describe(resp.code, resp.headers, resp.body?.string().orEmpty()))
                    if (resp.code >= 400) throw ScraperError("HTTP ${resp.code}")
                    var total = 0L
                    val body = resp.body ?: throw ScraperError("Phản hồi rỗng")
                    tmp.outputStream().buffered().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        body.byteStream().use { input ->
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                total += n
                                if (total > WikiUrls.MAX_DOWNLOAD_BYTES) throw ScraperError("File quá lớn")
                                out.write(buffer, 0, n)
                            }
                        }
                    }
                }
                AtomicFiles.move(tmp, dest)
                return
            } catch (e: AccessBlocked) {
                tmp.delete()
                throw e // không thử lại khi bị 403
            } catch (e: Exception) {
                last = e
            }
        }
        tmp.delete()
        throw NetworkError(last?.message, last)
    }

    companion object {
        const val RETRY_DELAY_MS = 1500L

        /**
         * Tên ứng dụng ghi rõ để chủ Wiki nhận ra. Chuỗi "Mozilla/5.0 (Linux; Android)" chỉ là tiền tố tương thích chuẩn
         * mà nhiều ứng dụng trung thực vẫn dùng; KHÔNG giả danh trình duyệt cụ thể.
         */
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android) MoeMoeSecretaryAndroid/1.0 (fan app; reads the public MediaWiki API only; no /wiki scraping)"

        private val AUDIO_EXT = Regex("\\.(?:ogg|oga|opus|mp3|wav)(?:\\?.*)?$", RegexOption.IGNORE_CASE)

        /** Header khi tải ảnh / âm thanh (máy chủ ảnh yêu cầu Referer là trang Wiki). */
        fun assetHeaders(url: String, baseUrl: String = WikiUrls.PRODUCTION.baseUrl): Map<String, String> {
            val audio = AUDIO_EXT.containsMatchIn(url)
            return linkedMapOf(
                "Accept" to if (audio) "*/*" else "image/avif,image/webp,image/apng,image/*,*/*;q=0.8",
                "Referer" to "$baseUrl/",
            )
        }

        /** Tóm tắt một phản hồi lỗi để ghi log (không gồm cookie). */
        fun describe(status: Int, headers: Headers, body: String): String {
            val parts = arrayListOf("HTTP $status")
            for (name in listOf("server", "cf-ray", "cf-mitigated", "content-type", "retry-after")) {
                headers[name]?.takeIf { it.isNotEmpty() }?.let { parts.add("$name=$it") }
            }
            val text = PyText.splitWords(Regex("<[^>]+>").replace(PyText.takeCodePoints(body, 4000), " ")).joinToString(" ")
            val snippet = PyText.takeCodePoints(text, 200)
            if (snippet.isNotEmpty()) parts.add("body='$snippet'")
            return parts.joinToString(" | ")
        }

        fun looksLikeAnubis(body: String): Boolean {
            val low = body.take(8000).lowercase()
            return "anubis" in low || "making sure you're not a bot" in low || "within.website" in low
        }
    }
}
