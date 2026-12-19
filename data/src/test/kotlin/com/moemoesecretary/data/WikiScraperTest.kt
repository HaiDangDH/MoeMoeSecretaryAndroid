package com.moemoesecretary.data

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

private const val ANUBIS = "<html><body>Making sure you're not a bot! Anubis could not load its JavaScript.</body></html>"
private const val MAIN_HTML = """<div class="mw-parser-output"><p>Hull Number CV-6</p></div>"""

/** MediaWiki giả: chuẩn hoá tên, theo chuyển hướng, trả action=parse / imageinfo / opensearch (port của FakeWiki trong test Python). */
private class FakeWiki(
    val pages: Map<String, String>,
    val redirects: Map<String, String> = emptyMap(),
    val shipPages: Set<String> = emptySet(),
    val files: Map<String, String> = emptyMap(),
) {
    private fun normTitle(t: String): String = t.replace("_", " ").trim().let { it.take(1).uppercase() + it.drop(1) }

    fun handle(p: Map<String, String>): Pair<Int, JsonElement> {
        when (p.getValue("action")) {
            "query" -> {
                val normalized = ArrayList<JsonObject>()
                val redirs = ArrayList<JsonObject>()
                val out = ArrayList<JsonObject>()
                val seen = HashSet<String>()
                for (raw in p.getValue("titles").split("|")) {
                    val n = normTitle(raw)
                    if (n != raw) normalized.add(buildJsonObject { put("fromencoded", false); put("from", raw); put("to", n) })
                    var final = n
                    if (p["redirects"] != null && n in redirects) {
                        final = redirects.getValue(n)
                        redirs.add(buildJsonObject { put("from", n); put("to", final) })
                    }
                    if (!seen.add(final)) continue
                    out.add(
                        if (final.startsWith("File:")) {
                            val url = files[final.substring(5)]
                            buildJsonObject {
                                put("ns", 6); put("title", final)
                                if (url != null) {
                                    put("pageid", 9)
                                    put("imageinfo", buildJsonArray { add(buildJsonObject { put("url", url) }) })
                                } else put("missing", true)
                            }
                        } else {
                            buildJsonObject {
                                put("ns", 0); put("title", final)
                                if (final in pages) {
                                    put("pageid", 1)
                                    if (p["prop"] == "templates" && final in shipPages) {
                                        put("templates", buildJsonArray { add(buildJsonObject { put("ns", 10); put("title", "Template:Ship") }) })
                                    }
                                } else put("missing", true)
                            }
                        },
                    )
                }
                val query = buildJsonObject {
                    put("pages", JsonArray(out))
                    if (normalized.isNotEmpty()) put("normalized", JsonArray(normalized))
                    if (redirs.isNotEmpty()) put("redirects", JsonArray(redirs))
                }
                return 200 to buildJsonObject { put("batchcomplete", true); put("query", query) }
            }
            "parse" -> {
                var t = normTitle(p.getValue("page"))
                t = redirects[t] ?: t
                return if (t in pages) {
                    200 to buildJsonObject { put("parse", buildJsonObject { put("title", t); put("pageid", 1); put("text", pages.getValue(t)) }) }
                } else {
                    200 to buildJsonObject { put("error", buildJsonObject { put("code", "missingtitle"); put("info", "The page you specified doesn't exist.") }) }
                }
            }
            "opensearch" -> {
                val search = p.getValue("search")
                val hits = pages.keys.filter { search.lowercase() in it.lowercase() && "/" !in it }
                return 200 to buildJsonArray { add(JsonPrimitive(search)); add(JsonArray(hits.map { JsonPrimitive(it) })); add(JsonArray(emptyList())); add(JsonArray(emptyList())) }
            }
        }
        return 400 to buildJsonObject { put("error", buildJsonObject { put("code", "badaction") }) }
    }
}

private class FakeWikiServer(val wiki: FakeWiki?) : Dispatcher() {
    val requests = CopyOnWriteArrayList<RecordedRequest>()
    val apiScript = ArrayList<Int>() // trạng thái ép cho các lần gọi API đầu tiên (200 = bình thường)
    @Volatile var blockEverything = false
    @Volatile var htmlFromApi = false
    @Volatile var assetStatus = 200

    val apiRequests: List<RecordedRequest> get() = requests.filter { it.requestUrl?.encodedPath == "/w/api.php" }
    val assetRequests: List<RecordedRequest> get() = requests.filter { it.requestUrl?.encodedPath?.startsWith("/images/") == true }

    override fun dispatch(request: RecordedRequest): MockResponse {
        requests.add(request)
        val url = request.requestUrl!!
        if (blockEverything) return MockResponse().setResponseCode(403).setHeader("server", "anubis").setBody(ANUBIS)
        if (url.encodedPath.startsWith("/images/")) {
            return if (assetStatus == 200) MockResponse().setBody("data") else MockResponse().setResponseCode(assetStatus).setBody("denied")
        }
        if (url.encodedPath != "/w/api.php") return MockResponse().setResponseCode(403).setHeader("content-type", "text/html").setBody(ANUBIS) // trang /wiki/ bị Anubis chặn
        if (htmlFromApi) return MockResponse().setResponseCode(200).setHeader("content-type", "text/html").setBody(ANUBIS)
        synchronized(apiScript) {
            if (apiScript.isNotEmpty()) {
                val status = apiScript.removeAt(0)
                if (status != 200) return MockResponse().setResponseCode(status).setHeader("server", "cloudflare").setBody("<html>error</html>")
            }
        }
        val params = url.queryParameterNames.associateWith { url.queryParameter(it)!! }
        val (status, payload) = wiki!!.handle(params)
        return MockResponse().setResponseCode(status).setBody(payload.toString())
    }
}

class WikiScraperTest {
    private lateinit var server: MockWebServer
    private lateinit var dispatcher: FakeWikiServer
    private lateinit var tmp: File
    private lateinit var urls: WikiUrls
    private lateinit var imagesBase: String

    private val quotesHtml get() = GoldenData.arr("scraper", "quotes")[0].jsonObject.getValue("html").s()
    private val galleryHtml get() = GoldenData.arr("scraper", "skins")[0].jsonObject.getValue("html").s()

    @BeforeTest
    fun setUp() {
        server = MockWebServer()
        server.start()
        tmp = Files.createTempDirectory("wiki-test").toFile()
        // Lấy host từ HttpUrl (OkHttp đã chuẩn hoá về chữ thường), KHÔNG ghép từ server.hostName: một số máy trả tên localhost có chữ hoa
        // (ví dụ "removeallblocksite.SW") làm URL kỳ vọng và URL thật lệch hoa / thường.
        val root = server.url("/")
        val base = root.toString().trimEnd('/')
        urls = WikiUrls(baseUrl = base, imageScheme = "http", imageAuthority = "${root.host}:${root.port}")
        imagesBase = "$base/images/"
    }

    @AfterTest
    fun tearDown() {
        server.shutdown()
        tmp.deleteRecursively()
    }

    private fun makeWiki() = FakeWiki(
        pages = mapOf(
            "Enterprise" to MAIN_HTML, "Enterprise/Quotes" to quotesHtml, "Enterprise/Gallery" to galleryHtml,
            "New Jersey" to MAIN_HTML, "New Jersey/Quotes" to quotesHtml, "Dockyard" to "<p>not a ship</p>",
            "Foo" to MAIN_HTML, // tàu mới: có Template:Ship nhưng chưa có /Quotes, /Gallery
        ),
        redirects = mapOf("Big E" to "Enterprise"),
        shipPages = setOf("Enterprise", "New Jersey", "Foo"),
        files = mapOf("Foo.png" to imagesBase + "a/ab/Foo.png", "Enterprise special.ogg" to imagesBase + "e/e1/Enterprise_Special.ogg"),
    )

    private fun scraper(wiki: FakeWiki? = makeWiki(), configure: FakeWikiServer.() -> Unit = {}): WikiScraper {
        dispatcher = FakeWikiServer(wiki).also(configure)
        server.dispatcher = dispatcher
        return WikiScraper(OkHttpClient(), File(tmp, "downloads"), urls, retryDelayMs = 0, sleep = {})
    }

    @Test
    fun fullFlowUsesOnlyTheApi() {
        val ship = scraper().fetchShip("enterprise") // gõ chữ thường
        assertEquals("Enterprise", ship.name)
        assertEquals("Enterprise", ship.wikiTitle)
        assertEquals(listOf("Default", "Starlight Oath", "Reindeer Master"), ship.skins.map { it.name })
        assertTrue(ship.skins.take(2).all { it.imageUrl.startsWith(imagesBase) }, ship.skins.toString())
        assertEquals(5, ship.quotes.size)
        assertTrue(ship.quotes.any { !it.audioUrl.isNullOrEmpty() })
        assertTrue(dispatcher.requests.isNotEmpty() && dispatcher.requests.all { it.requestUrl?.encodedPath == "/w/api.php" }, "không được đụng tới trang /wiki/ (bị Anubis chặn)")
    }

    @Test
    fun multiWordNamesAndRedirects() {
        val ship = scraper().fetchShip("new jersey") // "New jersey" không tồn tại, "New Jersey" có
        assertEquals("New Jersey", ship.name)
        assertEquals("New_Jersey", ship.wikiTitle)
        assertEquals("Enterprise", scraper().fetchShip("Big E").name) // chuyển hướng
    }

    @Test
    fun newShipWithoutSubpagesUsesTheImageFallback() {
        val ship = scraper().fetchShip("foo")
        assertTrue(ship.quotes.isEmpty())
        assertEquals(listOf("Default" to imagesBase + "a/ab/Foo.png"), ship.skins.map { it.name to it.imageUrl })
    }

    @Test
    fun notAShipOrUnknownThrowsShipNotFound() {
        for (name in listOf("Dockyard", "Zzzz", "   ")) {
            assertFailsWith<ShipNotFound>(name) { scraper().fetchShip(name) }
        }
    }

    @Test
    fun http403IsReportedAndNeverRetried() {
        val s = scraper { blockEverything = true }
        val e = assertFailsWith<AccessBlocked> { s.fetchShip("Enterprise") }
        assertTrue(e is NetworkError && "403" in e.message.orEmpty() && "bot" in e.message.orEmpty(), e.message)
        assertEquals(1, dispatcher.requests.size)
    }

    @Test
    fun anAnubisPageInsteadOfJsonIsAnAccessBlock() {
        val s = scraper { htmlFromApi = true }
        val e = assertFailsWith<AccessBlocked> { s.fetchShip("Enterprise") }
        assertTrue("bot" in e.message.orEmpty(), e.message)
    }

    @Test
    fun transientServerErrorsAreRetriedExactlyOnce() {
        assertEquals("Enterprise", scraper { apiScript.add(503) }.fetchShip("Enterprise").name)
        val dead = scraper { apiScript.addAll(listOf(503, 503)) }
        val e = assertFailsWith<NetworkError> { dead.fetchShip("Enterprise") }
        assertFalse(e is AccessBlocked)
        val rateLimited = scraper { apiScript.add(429) }
        assertEquals("Enterprise", rateLimited.fetchShip("Enterprise").name)
    }

    @Test
    fun downloadResolvesWikifileAndSendsRefererAndIdentity() {
        val s = scraper()
        val dest = File(tmp, "out/voice.ogg")
        s.download("wikifile:Enterprise_special.ogg", dest)
        assertEquals("data", dest.readText())
        val asset = dispatcher.assetRequests.single()
        assertEquals("/images/e/e1/Enterprise_Special.ogg", asset.requestUrl!!.encodedPath)
        assertEquals(urls.baseUrl + "/", asset.getHeader("Referer"))
        assertEquals(WikiScraper.USER_AGENT, asset.getHeader("User-Agent"))
        assertTrue(File(tmp, "downloads").listFiles().orEmpty().isEmpty(), "không để lại tệp .part")

        // URL cũ trỏ vào máy chủ trang -> tự sửa sang máy chủ ảnh
        s.download("https://azurlane.koumakan.jp/images/a/ab/X.png", File(tmp, "out/x.raw"))
        assertEquals("/images/a/ab/X.png", dispatcher.assetRequests.last().requestUrl!!.encodedPath)

        // file không có trên Wiki
        assertFailsWith<ScraperError> { s.download("wikifile:Khong_co.ogg", File(tmp, "out/n.ogg")) }
        assertFalse(File(tmp, "out/n.ogg").exists())
    }

    @Test
    fun resolveAudioUrlsBatchesTheRequests() {
        val files = (0 until 95).associate { "Voice $it.ogg" to imagesBase + "a/ab/Voice_$it.ogg" }
        val s = scraper(FakeWiki(emptyMap(), files = files))
        val urlsIn = (0 until 95).map { "wikifile:Voice_$it.ogg" } + listOf("wikifile:Khong_co.ogg", "https://azurlane.koumakan.jp/images/a/ab/Real.ogg")
        val resolved = s.resolveAudioUrls(urlsIn)

        assertEquals(3, dispatcher.apiRequests.size, "95 + 1 tên cần tra = 96 -> ceil(96 / 40) = 3 yêu cầu API (không phải 96)")
        assertEquals(imagesBase + "a/ab/Voice_7.ogg", resolved["wikifile:Voice_7.ogg"])
        assertFalse("wikifile:Khong_co.ogg" in resolved)
        assertEquals(imagesBase + "a/ab/Real.ogg", resolved["https://azurlane.koumakan.jp/images/a/ab/Real.ogg"])
        assertEquals(96, resolved.size)
        assertTrue(scraper(FakeWiki(emptyMap(), files = files)).resolveAudioUrls(emptyList()).isEmpty())
    }

    @Test
    fun download403IsAnAccessBlockWithoutRetryAndLeavesNothingBehind() {
        val s = scraper { assetStatus = 403 }
        val dest = File(tmp, "out/x.raw")
        assertFailsWith<AccessBlocked> { s.download(imagesBase + "a/ab/E.png", dest) }
        assertEquals(1, dispatcher.assetRequests.size)
        assertFalse(dest.exists())
        assertTrue(File(tmp, "downloads").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun otherDownloadErrorsAreRetriedThenReported() {
        val s = scraper { assetStatus = 500 }
        val e = assertFailsWith<NetworkError> { s.download(imagesBase + "a/ab/E.png", File(tmp, "out/y.raw")) }
        assertFalse(e is AccessBlocked)
        assertEquals(2, dispatcher.assetRequests.size)
        val missing = scraper { assetStatus = 404 }
        assertFailsWith<NetworkError> { missing.download(imagesBase + "a/ab/E.png", File(tmp, "out/z.raw")) }
    }

    @Test
    fun fetchQuoteGroupsAsksOnlyForTheQuotesPageThroughTheApi() {
        val s = scraper()
        val groups = s.fetchQuoteGroups("Enterprise")
        assertTrue(groups.isNotEmpty())
        assertEquals(listOf("Enterprise/Quotes"), dispatcher.apiRequests.mapNotNull { it.requestUrl?.queryParameter("page") })
        assertTrue(dispatcher.assetRequests.isEmpty(), "không tải ảnh / âm thanh khi chỉ làm mới chữ Nhật")
        assertTrue(dispatcher.requests.all { it.requestUrl?.encodedPath == "/w/api.php" })
        assertTrue(s.fetchQuoteGroups("Foo").isEmpty()) // tàu chưa có trang /Quotes
        assertFailsWith<AccessBlocked> { scraper { blockEverything = true }.fetchQuoteGroups("Enterprise") }
    }
}
