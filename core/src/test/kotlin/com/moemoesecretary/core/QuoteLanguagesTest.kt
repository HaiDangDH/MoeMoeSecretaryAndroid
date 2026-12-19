package com.moemoesecretary.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Test Kotlin thuần cho phần chữ Nhật (không có bản Python để đối chiếu). Các ca lấy từ trang Quotes thật của Nagato / Enterprise. */
class QuoteLanguagesTest {
    // ------------------------------------------------------------------------------------------ chữ viết
    @Test
    fun classifyBySegment() {
        assertEquals(ScriptLang.JA, ScriptLang.classify("おかえれ…し、舌を噛んただけだぞ…"))
        assertEquals(ScriptLang.JA, ScriptLang.classify("ヨークタウン級航空母艦・エンタープライズ（CV-6)"))
        assertEquals(ScriptLang.ZH, ScriptLang.classify("谢谢，汝是第一个知道吾喜欢什么的人呢。"))
        assertEquals(ScriptLang.EN, ScriptLang.classify("Welcome be-... I-I merely bit my tongue there..."))
        assertEquals(ScriptLang.EN, ScriptLang.classify(""))
        assertEquals(ScriptLang.EN, ScriptLang.classify("..."))
    }

    @Test
    fun katakanaProlongedMarkAndStrayHanDoNotMakeEnglishLookAsian() {
        // thật: bản Anh của Enterprise có "ー" (U+30FC) và tên người vẽ bằng Hán tự
        assertEquals(ScriptLang.EN, ScriptLang.classify("Yorktown-class aircraft carrier \u30fc Enterprise, Hull Number CV-6!"))
        assertEquals(ScriptLang.EN, ScriptLang.classify("(3 characters drawn by 八才提督) All are old friends, so I will see to everyone's needs."))
        assertFalse(ScriptLang.isKanaLetter(0x30FC))
        assertFalse(ScriptLang.isKanaLetter(0x30FB))
        assertTrue(ScriptLang.isKanaLetter('あ'.code))
        assertTrue(ScriptLang.isKanaLetter('ン'.code))
    }

    @Test
    fun hanOnlyJapaneseLineLooksChineseAloneButGroupDecidesJapanese() {
        assertEquals(ScriptLang.ZH, ScriptLang.classify("長門型戰艦一番艦·長門"))
        val group = listOf("長門型戰艦一番艦·長門", "重桜の魂、重桜の誇り", "余は重桜連合艦隊旗艦――長門である。", "Nagato-Class Battleship Number One - Nagato", "ありがとう。余の好みを知ってる人間はお主が初めてだ")
        assertEquals(ScriptLang.JA, ScriptLang.classifyGroup(group))
    }

    @Test
    fun chineseGroupStaysChineseEvenWithEnglishGlossAndOneStrayKana() {
        val zh = List(40) { "谢谢，汝是第一个知道吾喜欢什么的人呢。" } + List(20) { "Nagato-class battleship 1st ship - Nagato" }
        assertEquals(ScriptLang.ZH, ScriptLang.classifyGroup(zh))
        assertEquals(ScriptLang.ZH, ScriptLang.classifyGroup(zh + "の"))
        assertEquals(ScriptLang.EN, ScriptLang.classifyGroup(List(5) { "Hello there" }))
        assertEquals(ScriptLang.EN, ScriptLang.classifyGroup(emptyList()))
    }

    @Test
    fun hanOnlyGroupUsesPageLangHintOnlyWhenEveryLineSaysJa() {
        val texts = listOf("長門型戰艦", "余は")
        assertEquals(ScriptLang.JA, ScriptLang.classifyGroup(listOf("長門型戰艦一番艦"), listOf("ja")))
        assertEquals(ScriptLang.ZH, ScriptLang.classifyGroup(listOf("长门型战列舰"), listOf("zh")))
        assertEquals(ScriptLang.ZH, ScriptLang.classifyGroup(listOf("長門型戰艦", "长门级"), listOf("ja", "zh")))
        assertEquals(ScriptLang.ZH, ScriptLang.classifyGroup(listOf("長門型戰艦"), listOf(null)))
        assertEquals(ScriptLang.JA, ScriptLang.classifyGroup(texts)) // có "余は" (kana) -> nhóm Nhật dù không có gợi ý
    }

    @Test
    fun leadingEnglishConditionNoteIsRemovedFromTheJapaneseLine() {
        // thật: ô tiếng Nhật của "Additional Voice Line" có chú thích điều kiện bằng tiếng Anh ngay trong cùng span
        assertEquals("陸奥，陸奥、質問は戦のあとにせんか！", ScriptLang.stripLeadingNotes("(Sortie with Mutsu) 陸奥，陸奥、質問は戦のあとにせんか！"))
        assertEquals("むぅ…！", ScriptLang.stripLeadingNotes("(Sortie with at least 1 of: Rodney, Nelson, West Virginia) むぅ…！"))
        assertEquals("あ", ScriptLang.stripLeadingNotes("(One) (Two) あ"))
        assertEquals("(注：日本語) こんにちは", ScriptLang.stripLeadingNotes("(注：日本語) こんにちは")) // chú thích có chữ Nhật: giữ
        assertEquals("(Sortie with Mutsu)", ScriptLang.stripLeadingNotes("(Sortie with Mutsu)")) // chỉ có chú thích: không biến thành rỗng
        assertEquals("Plain English", ScriptLang.stripLeadingNotes("Plain English"))
        assertEquals("ヨークタウン級航空母艦・エンタープライズ（CV-6)", ScriptLang.stripLeadingNotes("ヨークタウン級航空母艦・エンタープライズ（CV-6)"))
    }

    @Test
    fun groupsDropTheConditionNoteInJapaneseButLeaveTheEnglishGroupAlone() {
        val ja = QuoteGroups.build(
            listOf(
                listOf(
                    row("Default", "Additional Voice Line 3", "(Sortie with Mutsu) 陸奥、質問は戦のあとにせんか！" to "ja"),
                    row("Default", "Login", "おかえり" to "ja"),
                ),
            ),
        ).single()
        assertEquals(ScriptLang.JA, ja.language)
        assertEquals(listOf("陸奥、質問は戦のあとにせんか！", "おかえり"), ja.lines.map { it.text })
        val en = QuoteGroups.build(listOf(listOf(row("Default", "Additional Voice Line 3", "(Sortie with Mutsu) Ask me later!" to "en")))).single()
        assertEquals(ScriptLang.EN, en.language)
        assertEquals("(Sortie with Mutsu) Ask me later!", en.lines.single().text)
    }

    @Test
    fun joinSegmentsKeepsJapaneseTogetherAndSeparatesLatinWithASpace() {
        assertEquals("私は…だ。この硝煙と鮮血", ScriptLang.joinSegments(listOf("私は…だ。", "この硝煙と鮮血")))
        assertEquals("Hello world", ScriptLang.joinSegments(listOf("Hello", "world")))
        assertEquals("OK ありがとう", ScriptLang.joinSegments(listOf("OK", "ありがとう")))
        assertEquals("", ScriptLang.joinSegments(listOf("", "")))
    }

    // ------------------------------------------------------------------------------------------ dựng nhóm
    private fun row(skin: String, event: String, vararg segs: Pair<String, String?>) =
        RawQuoteRow(skin, event, segs.map { QuoteSegment(it.first, it.second) })

    @Test
    fun japaneseCellKeepsOnlyJapaneseAndDropsTheGlossedEnglish() {
        val groups = QuoteGroups.build(
            listOf(
                listOf(
                    row("Default", "Login", "おかえれ…し、舌を噛んただけだぞ…" to "ja", "Welcome be-… I-I merely bit my tongue there…" to "en"),
                    row("Default", "Ship Description", "長門型戰艦一番艦·長門" to "ja", "Nagato-Class Battleship Number One - Nagato" to "en"),
                    row("Default", "Self Introduction", "私は…だ。" to "ja", "この硝煙と鮮血" to "ja", "I am Enterprise." to "en"),
                ),
            ),
        )
        assertEquals(1, groups.size)
        assertEquals(ScriptLang.JA, groups[0].language)
        assertEquals(
            listOf("おかえれ…し、舌を噛んただけだぞ…", "長門型戰艦一番艦·長門", "私は…だ。この硝煙と鮮血"),
            groups[0].lines.map { it.text },
        )
    }

    @Test
    fun latinOnlyJapaneseCellFallsBackToThePageLangHint() {
        val rows = listOf(
            row("Default", "Sleep", "Zzz..." to "ja"),
            row("Default", "Login", "おかえり" to "ja"),
            row("Default", "Mail", "Plain English only" to "en"),
        )
        val g = QuoteGroups.build(listOf(rows)).single()
        assertEquals(ScriptLang.JA, g.language)
        assertEquals(listOf("Sleep" to "Zzz...", "Login" to "おかえり"), g.lines.map { it.event to it.text })
    }

    @Test
    fun emptyGroupsAreDropped() {
        assertTrue(QuoteGroups.build(listOf(emptyList(), emptyList())).isEmpty())
    }

    // ------------------------------------------------------------------------------------------ ghép
    private val enQuotes = listOf(
        Quote("Ship Description", "Nagato-class battleship", "Default"),
        Quote("Login", "Welcome", "Default"),
        Quote("Secretary (Touch)", "Touch A", "Default"),
        Quote("Secretary (Touch)", "Touch B", "Default"),
        Quote("Gift Description Valentine's 2020", "Gift 2020", "Default"),
        Quote("Login", "Oath login", "Great Fox's White Gown (Oath Skin)"),
        Quote("Login", "Respite login", "Great Fox's Respite"),
    )

    private fun jaGroup(vararg lines: Triple<String, String, String>) = QuoteGroup(ScriptLang.JA, lines.map { QuoteLine(it.first, it.second, it.third) })

    @Test
    fun attachBySkinEventAndOccurrence() {
        val ja = jaGroup(
            Triple("Default", "Login", "おかえり"),
            Triple("Default", "Ship Description", "長門型戰艦一番艦·長門"),
            Triple("Default", "Secretary (Touch)", "触れ A"),
            Triple("Default", "Secretary (Touch)", "触れ B"),
            Triple("Default", "Gift Description Valentine's 2019", "只在日服"),
            Triple("Great Fox's White Gown (Oath Skin)", "Login", "誓約のログイン"),
            Triple("Great Fox's Respite", "Login", "寝間着のログイン"),
        )
        val merged = QuoteMerge.attachJapanese(enQuotes, listOf(QuoteGroup(ScriptLang.EN, emptyList()), ja))
        assertEquals(
            listOf("長門型戰艦一番艦·長門", "おかえり", "触れ A", "触れ B", null, "誓約のログイン", "寝間着のログイン"),
            merged.map { it.textJa },
        )
        assertEquals(enQuotes.map { it.text }, merged.map { it.text }) // bản Anh không đổi
    }

    @Test
    fun skinNamesAreMatchedLooselyWhenTheWikiSpellsThemDifferently() {
        val ja = jaGroup(
            Triple("Default Skin", "Login", "おかえり"),
            Triple("Great Fox's White Gown", "Login", "誓約のログイン"), // thiếu "(Oath Skin)"
        )
        val merged = QuoteMerge.attachJapanese(enQuotes, listOf(ja))
        assertEquals("おかえり", merged[1].textJa)
        assertEquals("誓約のログイン", merged[5].textJa)
        assertNull(merged[6].textJa)
    }

    @Test
    fun noJapaneseGroupLeavesTheListUntouched() {
        val same = QuoteMerge.attachJapanese(enQuotes, listOf(QuoteGroup(ScriptLang.EN, emptyList()), QuoteGroup(ScriptLang.ZH, emptyList())))
        assertSame(enQuotes, same)
    }

    @Test
    fun missingJapaneseLineKeepsExistingTextJaAndOrderDoesNotMatter() {
        val before = enQuotes.map { if (it.event == "Login" && it.skin == "Default") it.copy(textJa = "cũ") else it }
        val ja = jaGroup(Triple("Default", "Ship Description", "長門型戰艦一番艦·長門"))
        val merged = QuoteMerge.attachJapanese(before, listOf(ja, QuoteGroup(ScriptLang.EN, emptyList()))) // nhóm Nhật đứng đầu
        assertEquals("cũ", merged[1].textJa)
        assertEquals("長門型戰艦一番艦·長門", merged[0].textJa)
    }

    @Test
    fun blankJapaneseTextIsNotStored() {
        val merged = QuoteMerge.attachJapanese(enQuotes, listOf(jaGroup(Triple("Default", "Login", "   "))))
        assertNull(merged[1].textJa)
    }

    // ------------------------------------------------------------------------------------------ lược đồ 3
    @Test
    fun schemaIsThreeAndOldSchemaNeedsOneRefresh() {
        assertEquals(3, SCHEMA_VERSION)
        val old = ShipData(name = "Nagato", wikiTitle = "Nagato", quotes = enQuotes, version = 2)
        assertTrue(old.needsJapaneseRefresh())
        assertFalse(old.copy(version = 3).needsJapaneseRefresh())
        val refreshed = old.withJapanese(emptyList()) // trang không có nhóm Nhật: vẫn nâng lược đồ để không tải lại mãi
        assertEquals(3, refreshed.version)
        assertFalse(refreshed.needsJapaneseRefresh())
        assertEquals(enQuotes, refreshed.quotes)
    }

    @Test
    fun oldFilesStillDecodeAndTextJaUsesTheSnakeCaseKey() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = true }
        val oldFile = """{"name":"Nagato","wiki_title":"Nagato","skins":[],"quotes":[{"event":"Login","text":"Hi","skin":"Default","audio_url":null}],"version":2}"""
        val ship = json.decodeFromString(ShipData.serializer(), oldFile)
        assertEquals(2, ship.version)
        assertNull(ship.quotes[0].textJa)
        assertTrue(ship.needsJapaneseRefresh())

        val withJa = ship.withJapanese(listOf(jaGroup(Triple("Default", "Login", "おかえり"))))
        val encoded = json.parseToJsonElement(json.encodeToString(ShipData.serializer(), withJa)).jsonObject
        val quote = (encoded.getValue("quotes") as kotlinx.serialization.json.JsonArray)[0] as JsonObject
        assertEquals(JsonPrimitive("おかえり"), quote.getValue("text_ja"))
        assertEquals(JsonPrimitive(3), encoded.getValue("version"))
        assertEquals(withJa, json.decodeFromString(ShipData.serializer(), json.encodeToString(ShipData.serializer(), withJa)))
    }
}
