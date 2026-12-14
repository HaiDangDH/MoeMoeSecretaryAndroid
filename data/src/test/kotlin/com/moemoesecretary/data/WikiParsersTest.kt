package com.moemoesecretary.data

import com.moemoesecretary.core.Skin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Headers

/** Đối chiếu bản Jsoup với kết quả của bản Python (BeautifulSoup) trên cùng HTML. */
class WikiParsersTest {
    private val parsers = WikiParsers(WikiUrls.PRODUCTION)
    private val scraper = GoldenData.obj("scraper")

    private fun skinsOf(el: JsonElement): List<Skin> =
        el.jsonArray.map { Skin(it.jsonObject.getValue("name").s(), it.jsonObject.getValue("image_url").s(), it.jsonObject.getValue("aliases").strings()) }

    @Test
    fun constantsMatchPython() {
        val c = scraper.getValue("constants").jsonObject
        val u = WikiUrls.PRODUCTION
        assertEquals(c.getValue("BASE_URL").s(), u.baseUrl)
        assertEquals(c.getValue("API_URL").s(), u.apiUrl)
        assertEquals(c.getValue("IMAGE_HOST").s(), u.imageAuthority)
        assertEquals(c.getValue("WIKI_HOST").s(), u.wikiHost)
        assertEquals(c.getValue("WIKIFILE_PREFIX").s(), WikiUrls.WIKIFILE_PREFIX)
        assertEquals(c.getValue("RESOLVE_BATCH").jsonPrimitive.int, WikiUrls.RESOLVE_BATCH)
        assertEquals(c.getValue("MAX_DOWNLOAD_BYTES").jsonPrimitive.content.toLong(), WikiUrls.MAX_DOWNLOAD_BYTES)
    }

    @Test
    fun quotesMatchPython() {
        for (case in Golden.quotes()) {
            val o = case.jsonObject
            val actual = parsers.parseQuotes(o.getValue("html").s(), o.getValue("page_url").s())
            val expected = o.getValue("expected").jsonArray.map {
                listOf(it.jsonObject.getValue("event").s(), it.jsonObject.getValue("text").s(), it.jsonObject.getValue("skin").s(), it.jsonObject["audio_url"].sOrNull())
            }
            assertEquals(expected, actual.map { listOf(it.event, it.text, it.skin, it.audioUrl) }, "câu thoại, ca '${o.getValue("id").s()}'")
        }
    }

    @Test
    fun skinsMatchPython() {
        for (case in Golden.skins()) {
            val o = case.jsonObject
            val actual = parsers.parseSkins(o.getValue("html").s(), o.getValue("page_url").s(), o.getValue("ship").s())
            assertEquals(skinsOf(o.getValue("expected")), actual, "trang phục, ca '${o.getValue("id").s()}'")
        }
    }

    @Test
    fun mergeMatchesPython() {
        val parsed = Golden.skins().associate { c ->
            val o = c.jsonObject
            o.getValue("id").s() to parsers.parseSkins(o.getValue("html").s(), o.getValue("page_url").s(), o.getValue("ship").s())
        }
        for (case in GoldenData.arr("scraper", "merge")) {
            val o = case.jsonObject
            val inputs = o.getValue("inputs").strings().map { parsed.getValue(it) }
            assertEquals(skinsOf(o.getValue("expected")), parsers.mergeSkins(*inputs.toTypedArray()), "gộp, ca '${o.getValue("id").s()}'")
        }
    }

    @Test
    fun urlHelpersMatchPython() {
        for (r in GoldenData.arr("scraper", "fix_host")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").s(), parsers.fixHost(o.getValue("url").s()), "fixHost('${o.getValue("url").s()}')")
        }
        for (r in GoldenData.arr("scraper", "to_full_image_url")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").s(), parsers.toFullImageUrl(o.getValue("url").s()), "toFullImageUrl('${o.getValue("url").s()}')")
        }
        for (r in GoldenData.arr("scraper", "title_candidates")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").strings(), WikiParsers.titleCandidates(o.getValue("query").s()), "titleCandidates('${o.getValue("query").s()}')")
        }
    }

    @Test
    fun shipDirectoryNamesAndHashesMatchPython() {
        for (r in GoldenData.arr("scraper", "dir_names")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").s(), ShipPaths.dirName(o.getValue("title").s()), "dirName('${o.getValue("title").s()}')")
        }
        for (r in GoldenData.arr("scraper", "short_hash")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").s(), ShipPaths.shortHash(o.getValue("text").s()), "shortHash('${o.getValue("text").s()}')")
        }
    }

    @Test
    fun audioAcceptHeaderFollowsTheFileType() {
        for (r in GoldenData.arr("scraper", "asset_is_audio")) {
            val o = r.jsonObject
            val accept = WikiScraper.assetHeaders(o.getValue("url").s()).getValue("Accept")
            assertEquals(o.getValue("expected").jsonPrimitive.content.toBoolean(), accept == "*/*", o.toString())
        }
        assertEquals("https://azurlane.koumakan.jp/", WikiScraper.assetHeaders("https://x/a.png").getValue("Referer"))
    }

    @Test
    fun responseDescriptionAndAnubisDetection() {
        val text = WikiScraper.describe(403, Headers.headersOf("server", "x"), "<html><body>Access denied</body></html>")
        assertEquals(true, "HTTP 403" in text && "server=x" in text && "Access denied" in text, text)
        assertEquals(true, WikiScraper.looksLikeAnubis("<html>Making sure you're not a bot! Anubis could not load</html>"))
        assertEquals(false, WikiScraper.looksLikeAnubis("<html>ordinary page</html>"))
        assertEquals(true, WikiScraper.USER_AGENT.startsWith("Mozilla/5.0") && "MoeMoeSecretaryAndroid" in WikiScraper.USER_AGENT)
    }

    private object Golden {
        fun quotes() = GoldenData.arr("scraper", "quotes")
        fun skins() = GoldenData.arr("scraper", "skins")
    }

    /** Wiki thực tế (Nagato) trả tiêu đề nhóm thoại lặp đôi: phải gom về một lần để trang phục Default ghép được nhóm "Default". */
    @Test
    fun repeatedHeadingTextIsCollapsed() {
        fun table(event: String, text: String) =
            "<table><tr><th>Event</th><th>VO</th><th>Transcription</th></tr>" +
                "<tr><td>$event</td><td><a href=\"https://azurlane.netojuu.com/images/c/ca/$event.ogg\">Play</a></td><td>$text</td></tr></table>"
        val html = "<html><body><div id=\"mw-content-text\"><div class=\"mw-parser-output\">" +
            "<h3><span class=\"mw-headline\" id=\"Default_Skin\">Default Skin Default Skin</span></h3>" + table("Pledge", "p1") +
            "<h3><span class=\"mw-headline\">Great Fox's White Gown (Oath Skin) Great Fox's White Gown (Oath Skin)</span></h3>" + table("Login", "l1") +
            "<h3>\u8a93\u7ea6 / Starlight Oath \u8a93\u7ea6 / Starlight Oath</h3>" + table("Mail", "m1") +
            "<h3><span class=\"mw-headline\">Great Fox's Respite</span></h3>" + table("Task", "t1") +
            "</div></div></body></html>"
        val quotes = parsers.parseQuotes(html)
        assertEquals(
            listOf("Default", "Great Fox's White Gown (Oath Skin)", "Starlight Oath", "Great Fox's Respite"),
            quotes.map { it.skin },
        )
        assertEquals(listOf("Pledge", "Login", "Mail", "Task"), quotes.map { it.event })
    }
}
