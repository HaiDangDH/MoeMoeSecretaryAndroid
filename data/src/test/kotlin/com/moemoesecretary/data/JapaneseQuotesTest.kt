package com.moemoesecretary.data

import com.moemoesecretary.core.Quote
import com.moemoesecretary.core.QuoteGroup
import com.moemoesecretary.core.SCHEMA_VERSION
import com.moemoesecretary.core.ScriptLang
import com.moemoesecretary.core.ShipData
import com.moemoesecretary.core.needsJapaneseRefresh
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.jsoup.Jsoup

/** HTML của trang `<Tàu>/Quotes` thật (kết quả action=parse đã lưu trong src/test/resources/quotes). */
internal object QuotesFixture {
    fun html(ship: String): String {
        val stream = QuotesFixture::class.java.getResourceAsStream("/quotes/${ship}_Quotes.json") ?: error("Thiếu src/test/resources/quotes/${ship}_Quotes.json")
        val root = kotlinx.serialization.json.Json.parseToJsonElement(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        val parse = (root as kotlinx.serialization.json.JsonObject).getValue("parse") as kotlinx.serialization.json.JsonObject
        return (parse.getValue("text") as kotlinx.serialization.json.JsonPrimitive).content
    }
}

class JapaneseQuotesTest {
    private val parsers = WikiParsers(WikiUrls.PRODUCTION)

    private fun group(groups: List<QuoteGroup>, language: String) = groups.single { it.language == language }

    // ------------------------------------------------------------------------------------------ Nagato (trang thật)
    @Test
    fun nagatoHasThreeLanguageGroupsLabelledByScript() {
        val groups = parsers.parseQuoteGroups(QuotesFixture.html("Nagato"))
        assertEquals(setOf("en", "zh", "ja"), groups.map { it.language }.toSet())
        assertEquals(3, groups.size)
        assertEquals(120, group(groups, "en").lines.size)
        assertEquals(119, group(groups, "zh").lines.size)
        assertEquals(119, group(groups, "ja").lines.size)
        val skins = group(groups, "en").lines.map { it.skin }.distinct()
        assertEquals(7, skins.size)
        assertEquals("Default", skins.first())
        assertEquals(skins.toSet(), group(groups, "ja").lines.map { it.skin }.toSet(), "tên trang phục của nhóm Nhật phải trùng bản Anh (đã bỏ phần chữ Nhật trước dấu / và bỏ lặp đôi)")
    }

    @Test
    fun nagatoJapaneseCellsKeepOnlyTheJapaneseAndNeverTheGlossedEnglish() {
        val ja = group(parsers.parseQuoteGroups(QuotesFixture.html("Nagato")), "ja")
        for (line in ja.lines) {
            assertTrue(ScriptLang.classify(line.text) != ScriptLang.EN, "dòng phải là chữ Nhật/Hán: ${line.event} -> ${line.text}")
            assertFalse(line.text.contains("Battleship") || line.text.contains("Nagato-"), line.text)
            assertFalse(line.text.startsWith("("), "chú thích điều kiện (Sortie with ...) phải bị bỏ: ${line.text}")
        }
        val sortie = ja.lines.first { it.skin == "Default" && it.event == "Additional Voice Line 3" }
        assertEquals("陸奥，陸奥、質問は戦のあとにせんか！", sortie.text)
        val desc = ja.lines.first { it.skin == "Default" && it.event == "Ship Description" }
        assertEquals("長門型戰艦一番艦·長門", desc.text) // dòng toàn Hán tự vẫn là tiếng Nhật vì nhóm quyết định
    }

    @Test
    fun nagatoMergeKeepsEnglishAudioAndAddsJapanese() {
        val html = QuotesFixture.html("Nagato")
        val plain = parsers.parseQuotes(html)
        val merged = parsers.parseQuotesWithJapanese(html)
        assertEquals(120, merged.size)
        assertEquals(plain.map { listOf(it.event, it.text, it.skin, it.audioUrl) }, merged.map { listOf(it.event, it.text, it.skin, it.audioUrl) })
        assertEquals(118, merged.count { it.textJa != null })
        assertEquals(
            listOf("Default/Gift Description Valentine's 2020", "Default/Gift Description Valentine's 2021"),
            merged.filter { it.textJa == null }.map { it.skin + "/" + it.event }, // chỉ có ở bản Anh (bản Nhật có "2019")
        )
        val default = merged.filter { it.skin == "Default" }
        assertEquals("おかえれ…し、舌を噛んただけだぞ…", default.first { it.event == "Login" }.textJa)
        assertTrue(default.first { it.event == "Self Introduction" }.textJa!!.startsWith("重桜の魂、重桜の誇り"))
        assertTrue(default.first { it.event == "Self Introduction" }.audioUrl!!.endsWith("Nagato_SelfIntroJP.ogg"))
    }

    @Test
    fun nagatoGroupNamesAreNoLongerDoubledBecauseTheEditSectionTagIsRemoved() {
        val quotes = parsers.parseQuotes(QuotesFixture.html("Nagato"))
        assertTrue(quotes.none { it.skin.contains("Default Skin") }, quotes.map { it.skin }.distinct().toString())
        assertEquals("Great Fox's White Gown (Oath Skin)", quotes.map { it.skin }.distinct()[1])
    }

    @Test
    fun nagatoOrderOfTheTabsDoesNotMatter() {
        val doc = Jsoup.parse(QuotesFixture.html("Nagato"))
        val panels = doc.select("div.tabber__panel")
        assertEquals(3, panels.size)
        val section = panels[0].parent()!!
        section.prependChild(panels[2]) // Nhật lên đầu, Trung xuống cuối: thứ tự mới Nhật, Anh, Trung
        section.appendChild(panels[1])
        val groups = parsers.parseQuoteGroups(doc.outerHtml())
        assertEquals(listOf("ja", "en", "zh"), groups.map { it.language })
        assertEquals(listOf(119, 120, 119), groups.map { it.lines.size })
        assertEquals("長門型戰艦一番艦·長門", group(groups, "ja").lines.first { it.event == "Ship Description" && it.skin == "Default" }.text)
    }

    // ------------------------------------------------------------------------------------------ Enterprise (cấu trúc hơi khác)
    @Test
    fun enterpriseGroupsAndTheBrInsideAJapaneseCell() {
        val html = QuotesFixture.html("Enterprise")
        val groups = parsers.parseQuoteGroups(html)
        assertEquals(setOf("en", "zh", "ja"), groups.map { it.language }.toSet())
        assertTrue(group(groups, "ja").lines.none { it.text.startsWith("(") || it.text.contains("Sortie") })
        assertEquals(163, group(groups, "en").lines.size) // bản Anh có "ー" (katakana) và tên người vẽ bằng Hán tự: vẫn là tiếng Anh
        assertEquals(162, group(groups, "zh").lines.size)
        assertEquals(162, group(groups, "ja").lines.size)
        assertEquals(11, group(groups, "en").lines.map { it.skin }.distinct().size)
        val merged = parsers.parseQuotesWithJapanese(html)
        assertEquals(163, merged.size)
        assertEquals(161, merged.count { it.textJa != null })
        val intro = merged.first { it.skin == "Default" && it.event == "Self Introduction" }.textJa
        assertEquals(
            "私はヨークタウン型航空母艦のエンタープライズ。グレイゴーストは私が持つ数多くの異名の中の一つだ。" +
                "この硝煙と鮮血の戦歴こそ我が使命の証。これからも戦いの果てまで勝ち続けて見せる",
            intro,
        )
        val zhIntro = group(groups, "zh").lines.first { it.skin == "Default" && it.event == "Self Introduction" }.text
        assertTrue("我是约克城级航空母舰的企业" in zhIntro && "I am Enterprise" !in zhIntro, zhIntro)
    }

    // ------------------------------------------------------------------------------------------ HTML tổng hợp
    private fun table(vararg rows: Pair<String, String>) =
        "<table class=\"wikitable\"><tr><th>Event</th><th>VO</th><th>Transcription</th></tr>" +
            rows.joinToString("") { (event, cell) -> "<tr><td>$event</td><td></td><td>$cell</td></tr>" } + "</table>"

    private fun page(body: String) = "<div id=\"mw-content-text\"><div class=\"mw-parser-output\">$body</div></div>"

    @Test
    fun cellWithBrHrSupAndLangSpansIsSplitIntoSegments() {
        val cell = "<span lang=\"ja\">日本語の一行目。<br/>つづきの行<sup class=\"reference\">[JP 1]</sup></span><hr/><span lang=\"en\">English gloss.<sup class=\"reference\">[x]</sup></span>"
        val html = page("<h3>Default Skin</h3>" + table("Login" to cell, "Mail" to "<span lang=\"ja\">メール</span>"))
        val g = parsers.parseQuoteGroups(html).single()
        assertEquals("ja", g.language)
        assertEquals(listOf("日本語の一行目。つづきの行", "メール"), g.lines.map { it.text })
        assertEquals("Default", g.lines[0].skin)
    }

    @Test
    fun editSectionTagInTheHeadingDoesNotDoubleTheSkinName() {
        val html = page(
            "<h3 data-mw-anchor=\"Default_Skin\">Default Skin<mw:editsection page=\"Nagato/Quotes\" section=\"1\">Default Skin</mw:editsection></h3>" +
                table("Login" to "<span lang=\"en\">Hi</span>") +
                "<h3>御狐の寝間着 / Great Fox's Respite<mw:editsection page=\"x\" section=\"2\">御狐の寝間着 / Great Fox's Respite</mw:editsection></h3>" +
                table("Login" to "<span lang=\"en\">Hello</span>"),
        )
        assertEquals(listOf("Default", "Great Fox's Respite"), parsers.parseQuotes(html).map { it.skin })
    }

    @Test
    fun aTabChangeStartsANewGroupEvenWithoutARepeatedSkinName() {
        val html = page(
            "<div class=\"tabber__panel\"><h3>Alpha</h3>" + table("Login" to "<span lang=\"en\">Hi there</span>") + "</div>" +
                "<div class=\"tabber__panel\"><h3>Beta</h3>" + table("Login" to "<span lang=\"ja\">こんにちは</span>") + "</div>",
        )
        val groups = parsers.parseQuoteGroups(html)
        assertEquals(listOf("en", "ja"), groups.map { it.language })
        assertEquals("Alpha", groups[0].lines.single().skin)
        assertEquals("Beta", groups[1].lines.single().skin)
    }

    @Test
    fun withoutTabsARepeatedSkinNameStillStartsANewGroupAndJapaneseCanComeFirst() {
        val html = page(
            "<h3>Default Skin</h3>" + table("Login" to "<span lang=\"ja\">おかえり</span>") +
                "<h3>Default Skin</h3>" + table("Login" to "<span lang=\"en\">Welcome</span>"),
        )
        assertEquals(listOf("ja", "en"), parsers.parseQuoteGroups(html).map { it.language })
    }

    @Test
    fun pageWithoutJapaneseGivesNoTextJa() {
        val html = page("<h3>Default Skin</h3>" + table("Login" to "<span lang=\"en\">Welcome</span>"))
        val quotes = parsers.parseQuotesWithJapanese(html)
        assertEquals(1, quotes.size)
        assertNull(quotes[0].textJa)
    }

    // ------------------------------------------------------------------------------------------ làm mới cache cũ
    private lateinit var dir: File
    private lateinit var cache: ShipCache

    @BeforeTest
    fun setUp() {
        dir = Files.createTempDirectory("ja-test").toFile()
        cache = ShipCache(File(dir, "ships"), File(dir, "tmp"))
    }

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun oldShip() = ShipData(
        name = "Nagato", wikiTitle = "Nagato",
        quotes = listOf(Quote("Login", "Welcome", "Default"), Quote("Mail", "Mail text", "Default")),
        version = 2,
    )

    private val japanese = parsers.parseQuoteGroups(
        page("<h3>Default Skin</h3>" + table("Login" to "<span lang=\"ja\">おかえり</span><hr/><span lang=\"en\">Welcome</span>")),
    )

    @Test
    fun oldCacheIsRefreshedOnceFromTheQuotesPageOnly() {
        cache.store("nagato", oldShip())
        val asked = ArrayList<String>()
        val first = cache.ensureJapanese(cache.findByTitle("Nagato")!!) { title -> asked.add(title); japanese }
        assertEquals(listOf("Nagato"), asked)
        assertEquals(SCHEMA_VERSION, first.version)
        assertEquals(listOf("おかえり", null), first.quotes.map { it.textJa })
        assertEquals(first, cache.findByTitle("Nagato")) // đã ghi xuống ổ

        val second = cache.ensureJapanese(cache.findByTitle("Nagato")!!) { asked.add(it); emptyList() }
        assertEquals(listOf("Nagato"), asked, "lần sau không tải lại")
        assertEquals(first, second)
    }

    @Test
    fun networkErrorLeavesTheOldFileAndLetsTheNextAttemptRetry() {
        cache.store("nagato", oldShip())
        val ship = cache.findByTitle("Nagato")!!
        assertFailsWith<NetworkError> { cache.ensureJapanese(ship) { throw NetworkError("mất mạng") } }
        val after = cache.findByTitle("Nagato")!!
        assertEquals(2, after.version)
        assertTrue(after.needsJapaneseRefresh())
        assertTrue(after.quotes.all { it.textJa == null })
    }

    @Test
    fun pageWithoutJapaneseStillUpgradesTheSchemaSoItIsNotFetchedAgain() {
        cache.store("nagato", oldShip())
        var calls = 0
        val r = cache.ensureJapanese(cache.findByTitle("Nagato")!!) { calls++; emptyList() }
        assertEquals(SCHEMA_VERSION, r.version)
        assertTrue(r.quotes.all { it.textJa == null })
        cache.ensureJapanese(cache.findByTitle("Nagato")!!) { calls++; emptyList() }
        assertEquals(1, calls)
        assertNotNull(cache.findByTitle("Nagato"))
    }

    @Test
    fun alreadyCurrentShipNeverTouchesTheNetwork() {
        val current = oldShip().copy(version = SCHEMA_VERSION)
        val same = cache.ensureJapanese(current) { error("không được gọi") }
        assertEquals(current, same)
    }
}
