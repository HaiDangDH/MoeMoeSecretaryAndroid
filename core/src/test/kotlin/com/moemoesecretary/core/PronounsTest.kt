package com.moemoesecretary.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Khoá cài đặt mới của bước C (chỉ có ở Android, không có vector Python): `quote_language`, `translate_self_pronoun`,
 * `translate_user_pronoun`, `translate_ship_pronouns`, cùng [Pronouns.resolve] / [Pronouns.withOverride].
 * Không dùng codec thật (`Settings.encode`) để chạy được ở mọi môi trường; vòng encode -> sanitize qua codec nằm ở SettingsTest.
 */
class PronounsTest {
    private fun sanitize(vararg fields: Pair<String, JsonElement>): Settings =
        Settings.sanitize(buildJsonObject { for ((k, v) in fields) put(k, v) })

    private fun str(s: String): JsonElement = JsonPrimitive(s)
    private fun obj(vararg fields: Pair<String, JsonElement>): JsonObject = buildJsonObject { for ((k, v) in fields) put(k, v) }
    private fun ships(vararg entries: Pair<String, JsonElement>): JsonElement = obj(*entries)
    private fun pair(self: String? = null, user: String? = null): JsonElement = buildJsonObject {
        if (self != null) put("self", self)
        if (user != null) put("user", user)
    }

    /** Dựng lại JSON thô của bốn khoá mới từ một Settings đã làm sạch (thay cho codec) để kiểm tra tính lũy đẳng. */
    private fun rawOf(s: Settings): JsonObject = buildJsonObject {
        put("quote_language", s.quoteLanguage)
        put("translate_self_pronoun", s.translateSelfPronoun)
        put("translate_user_pronoun", s.translateUserPronoun)
        put("translate_ship_pronouns", buildJsonObject {
            for ((name, p) in s.translateShipPronouns) put(name, buildJsonObject { put("self", p.self); put("user", p.user) })
        })
    }

    // ------------------------------------------------------------------------------------------ mặc định
    @Test
    fun defaultsAreEnglishWithEmAndNoOverrides() {
        val d = Settings()
        assertEquals("en", d.quoteLanguage)
        assertEquals("em", d.translateSelfPronoun)
        assertEquals("", d.translateUserPronoun)
        assertTrue(d.translateShipPronouns.isEmpty())
        val s = Settings.sanitize(JsonNull)
        assertEquals(Triple("en", "em", ""), Triple(s.quoteLanguage, s.translateSelfPronoun, s.translateUserPronoun))
        assertTrue(s.translateShipPronouns.isEmpty())
        assertEquals(listOf("en", "vi", "ja"), Settings.QUOTE_LANGUAGES)
    }

    // ------------------------------------------------------------------------------------------ quote_language
    @Test
    fun quoteLanguageAcceptsOnlyEnViJaAndAnythingElseBecomesEnglish() {
        for ((raw, want) in listOf("vi" to "vi", "VI" to "vi", " ja " to "ja", "en" to "en", "fr" to "en", "" to "en", "zh" to "en", "vietnamese" to "en")) {
            assertEquals(want, sanitize("quote_language" to str(raw)).quoteLanguage, "'$raw'")
        }
        assertEquals("en", sanitize("quote_language" to JsonNull).quoteLanguage)
        assertEquals("en", sanitize("quote_language" to JsonPrimitive(5)).quoteLanguage)
        assertEquals("en", sanitize("quote_language" to JsonArray(listOf(str("vi")))).quoteLanguage)
        assertEquals("en", sanitize().quoteLanguage)
    }

    // ------------------------------------------------------------------------------------------ xưng hô chung
    @Test
    fun generalPronounsAreTrimmedSingleLineAndCapped() {
        assertEquals("tớ", sanitize("translate_self_pronoun" to str("  tớ  ")).translateSelfPronoun)
        assertEquals("chị gái", sanitize("translate_user_pronoun" to str("chị\n  gái")).translateUserPronoun, "xuống dòng / nhiều khoảng trắng -> một dấu cách")
        assertEquals("a b c", sanitize("translate_self_pronoun" to str("a\r\nb\tc")).translateSelfPronoun)
        val long = "x".repeat(30)
        assertEquals("x".repeat(24), sanitize("translate_self_pronoun" to str(long)).translateSelfPronoun)
        assertEquals("x".repeat(24), sanitize("translate_user_pronoun" to str(long)).translateUserPronoun)
        // cắt theo ký tự Unicode, không cắt đôi cặp thay thế (emoji)
        val emoji = "😀".repeat(30)
        assertEquals("😀".repeat(24), sanitize("translate_self_pronoun" to str(emoji)).translateSelfPronoun)
        // cắt xong còn khoảng trắng ở cuối thì bỏ
        val cutAtSpace = "a".repeat(23) + " bbb"
        assertEquals("a".repeat(23), sanitize("translate_self_pronoun" to str(cutAtSpace)).translateSelfPronoun)
    }

    @Test
    fun emptyOrWrongTypedSelfPronounFallsBackToEmButTheUserPronounMayStayEmpty() {
        for (e in listOf(str(""), str("   "), JsonNull, JsonPrimitive(5), JsonPrimitive(true), JsonArray(listOf(str("tớ"))), obj("a" to str("b")))) {
            assertEquals("em", sanitize("translate_self_pronoun" to e).translateSelfPronoun, e.toString())
            assertEquals("", sanitize("translate_user_pronoun" to e).translateUserPronoun, e.toString())
        }
    }

    // ------------------------------------------------------------------------------------------ xưng hô riêng theo tàu
    @Test
    fun shipPronounMapIsCleanedEntryByEntry() {
        val s = sanitize(
            "translate_ship_pronouns" to ships(
                "  Nagato  " to pair("  ta  ", "ngươi"),
                "Akagi" to pair(self = "tớ"), // chỉ một trường: giữ, trường kia rỗng
                "Kaga" to pair(user = "cậu"),
                "Empty" to pair("", "  "), // cả hai rỗng: bỏ cả mục
                "NoFields" to obj(),
                "" to pair("a", "b"), // khoá rỗng
                "   " to pair("a", "b"),
                "NotObject" to str("ta"),
                "AnArray" to JsonArray(listOf(str("ta"))),
                "Null" to JsonNull,
                "WrongTypes" to obj("self" to JsonPrimitive(5), "user" to JsonPrimitive(true)),
                "Mixed" to obj("self" to JsonPrimitive(5), "user" to str("anh")),
                "Newline" to pair("em\ngái", "a".repeat(40)),
            ),
        )
        assertEquals(
            mapOf(
                "Nagato" to ShipPronouns("ta", "ngươi"),
                "Akagi" to ShipPronouns("tớ", ""),
                "Kaga" to ShipPronouns("", "cậu"),
                "Mixed" to ShipPronouns("", "anh"),
                "Newline" to ShipPronouns("em gái", "a".repeat(24)),
            ),
            s.translateShipPronouns,
        )
        assertEquals(listOf("Nagato", "Akagi", "Kaga", "Mixed", "Newline"), s.translateShipPronouns.keys.toList(), "giữ thứ tự")
    }

    @Test
    fun aMapThatIsNotAnObjectGivesNoOverrides() {
        for (e in listOf(JsonNull, str("Nagato"), JsonPrimitive(3), JsonArray(listOf(pair("a", "b"))))) {
            assertTrue(sanitize("translate_ship_pronouns" to e).translateShipPronouns.isEmpty(), e.toString())
        }
    }

    @Test
    fun atMostTwoHundredShipsAreKeptInOrder() {
        val many = (1..250).map { "Ship$it" to pair("ta", "anh") }.toTypedArray()
        val kept = sanitize("translate_ship_pronouns" to ships(*many)).translateShipPronouns
        assertEquals(Settings.PRONOUN_SHIPS_MAX, kept.size)
        assertEquals("Ship1", kept.keys.first())
        assertEquals("Ship200", kept.keys.last())
        // mục rỗng không chiếm chỗ trong hạn mức
        val mixed = (1..210).map { i -> "S$i" to (if (i % 2 == 0) pair("", "") else pair("ta", "anh")) }.toTypedArray()
        assertEquals(105, sanitize("translate_ship_pronouns" to ships(*mixed)).translateShipPronouns.size)
    }

    @Test
    fun sanitizingASanitizedSettingsChangesNothing() {
        val first = sanitize(
            "quote_language" to str("VI"),
            "translate_self_pronoun" to str(" tớ \n"),
            "translate_user_pronoun" to str("cậu"),
            "translate_ship_pronouns" to ships("Nagato" to pair("ta", ""), "Akagi" to pair("", "anh"), "Junk" to str("x")),
        )
        val again = Settings.sanitize(rawOf(first))
        assertEquals(first.quoteLanguage, again.quoteLanguage)
        assertEquals(first.translateSelfPronoun, again.translateSelfPronoun)
        assertEquals(first.translateUserPronoun, again.translateUserPronoun)
        assertEquals(first.translateShipPronouns, again.translateShipPronouns)
        assertEquals(first, Settings.sanitize(rawOf(first)).copy(), "so cả Settings: các khoá còn lại đều là mặc định")
    }

    // ------------------------------------------------------------------------------------------ Pronouns.resolve
    @Test
    fun withoutAnySettingTheDefaultsAreEmAndTheChatUserName() {
        assertEquals(PronounPair("em", "Chỉ huy"), Pronouns.resolve(Settings(), "Nagato"))
        assertEquals(PronounPair("em", "Anh Hai"), Pronouns.resolve(Settings(chatUserName = "Anh Hai"), "Nagato"))
    }

    @Test
    fun theGeneralValuesApplyWhenTheShipHasNoOverride() {
        val s = Settings(translateSelfPronoun = "tớ", translateUserPronoun = "cậu", chatUserName = "Bạn")
        assertEquals(PronounPair("tớ", "cậu"), Pronouns.resolve(s, "Nagato"))
        val onlySelf = Settings(translateSelfPronoun = "ta", translateUserPronoun = "", chatUserName = "Bạn")
        assertEquals(PronounPair("ta", "Bạn"), Pronouns.resolve(onlySelf, "Nagato"), "user rỗng -> chat_user_name")
    }

    @Test
    fun eachFieldIsResolvedIndependentlyShipOverrideThenGeneralThenDefault() {
        val general = Settings(translateSelfPronoun = "tớ", translateUserPronoun = "cậu", chatUserName = "Chỉ huy")
        val cases = listOf(
            ShipPronouns("ta", "ngươi") to PronounPair("ta", "ngươi"),
            ShipPronouns("ta", "") to PronounPair("ta", "cậu"),
            ShipPronouns("", "ngươi") to PronounPair("tớ", "ngươi"),
        )
        for ((o, want) in cases) assertEquals(want, Pronouns.resolve(general.copy(translateShipPronouns = mapOf("Nagato" to o)), "Nagato"), o.toString())
        // tàu khác không bị ảnh hưởng
        val withOverride = general.copy(translateShipPronouns = mapOf("Nagato" to ShipPronouns("ta", "ngươi")))
        assertEquals(PronounPair("tớ", "cậu"), Pronouns.resolve(withOverride, "Akagi"))
        // không có giá trị chung: rơi về mặc định ở từng trường
        val bare = Settings(translateSelfPronoun = "", translateUserPronoun = "", chatUserName = "Chỉ huy")
        assertEquals(PronounPair("em", "ngươi"), Pronouns.resolve(bare.copy(translateShipPronouns = mapOf("Nagato" to ShipPronouns("", "ngươi"))), "Nagato"))
        assertEquals(PronounPair("ta", "Chỉ huy"), Pronouns.resolve(bare.copy(translateShipPronouns = mapOf("Nagato" to ShipPronouns("ta", ""))), "Nagato"))
        assertEquals(PronounPair("em", "Chỉ huy"), Pronouns.resolve(bare, "Nagato"))
    }

    @Test
    fun theOverrideIsFoundByNormalizedShipNameAndExactKeyWins() {
        val map = mapOf("saint-louis" to ShipPronouns("tớ", ""), "Saint Louis" to ShipPronouns("em", "anh"))
        val s = Settings(translateShipPronouns = map)
        assertEquals(PronounPair("em", "anh"), Pronouns.resolve(s, "Saint Louis"), "khoá khớp đúng được ưu tiên")
        val lower = Settings(translateShipPronouns = mapOf("nagato" to ShipPronouns("ta", "ngươi")))
        assertEquals(PronounPair("ta", "ngươi"), Pronouns.resolve(lower, "Nagato"), "khác hoa / thường vẫn khớp")
        assertNull(Pronouns.overrideFor(lower, "Akagi"))
        assertNull(Pronouns.overrideFor(lower, ""))
        assertNull(Pronouns.overrideFor(Settings(), "Nagato"))
    }

    @Test
    fun aLongChatUserNameIsNotCutLikeAPronounButAnOverrideIsCleaned() {
        val name = "N".repeat(40)
        assertEquals(name, Pronouns.resolve(Settings(chatUserName = name), "Nagato").user)
        val dirty = Settings(translateShipPronouns = mapOf("Nagato" to ShipPronouns("  ta \n", "x".repeat(40)))) // cài đặt dựng tay, chưa qua sanitize
        assertEquals(PronounPair("ta", "x".repeat(24)), Pronouns.resolve(dirty, "Nagato"))
        assertEquals(PronounPair("em", DEFAULT_USER_NAME), Pronouns.resolve(Settings(translateSelfPronoun = " ", chatUserName = " "), "Nagato"))
    }

    // ------------------------------------------------------------------------------------------ Pronouns.withOverride
    @Test
    fun withOverrideAddsUpdatesAndRemovesWithoutDuplicatingTheKey() {
        val s0 = Settings()
        val s1 = Pronouns.withOverride(s0, "Nagato", ShipPronouns(" ta ", "ngươi"))
        assertEquals(mapOf("Nagato" to ShipPronouns("ta", "ngươi")), s1.translateShipPronouns)
        val s2 = Pronouns.withOverride(s1, "Nagato", ShipPronouns("tớ", ""))
        assertEquals(mapOf("Nagato" to ShipPronouns("tớ", "")), s2.translateShipPronouns)
        // khoá cũ viết khác hoa / thường: sửa đúng mục đó
        val s3 = Pronouns.withOverride(Settings(translateShipPronouns = mapOf("nagato" to ShipPronouns("ta", ""))), "Nagato", ShipPronouns("em", "anh"))
        assertEquals(mapOf("nagato" to ShipPronouns("em", "anh")), s3.translateShipPronouns)
        // xoá bằng null hoặc cả hai rỗng
        assertTrue(Pronouns.withOverride(s2, "Nagato", null).translateShipPronouns.isEmpty())
        assertTrue(Pronouns.withOverride(s2, "nagato", ShipPronouns(" ", "")).translateShipPronouns.isEmpty())
        // các tàu khác giữ nguyên
        val two = Pronouns.withOverride(s1, "Akagi", ShipPronouns("em", ""))
        assertEquals(setOf("Nagato", "Akagi"), two.translateShipPronouns.keys)
        assertEquals(setOf("Nagato"), Pronouns.withOverride(two, "Akagi", null).translateShipPronouns.keys)
    }

    @Test
    fun withOverrideIsANoOpForUnknownRemovalsBlankNamesAndAFullMap() {
        val s = Settings(translateShipPronouns = mapOf("Nagato" to ShipPronouns("ta", "")))
        assertSame(s, Pronouns.withOverride(s, "Akagi", null))
        assertSame(s, Pronouns.withOverride(s, "  ", ShipPronouns("a", "b")))
        val full = Settings(translateShipPronouns = (1..Settings.PRONOUN_SHIPS_MAX).associate { "S$it" to ShipPronouns("a", "") })
        assertSame(full, Pronouns.withOverride(full, "Extra", ShipPronouns("a", "b")), "đầy 200 tàu: không thêm mục mới")
        val edited = Pronouns.withOverride(full, "S7", ShipPronouns("b", ""))
        assertEquals("b", edited.translateShipPronouns.getValue("S7").self, "nhưng sửa mục có sẵn thì được")
        assertEquals(Settings.PRONOUN_SHIPS_MAX, edited.translateShipPronouns.size)
    }

    @Test
    fun overridesWrittenByWithOverrideSurviveSanitizing() {
        val s = Pronouns.withOverride(Pronouns.withOverride(Settings(), "Nagato", ShipPronouns("ta", "ngươi")), "Akagi", ShipPronouns("", "anh"))
        assertEquals(s.translateShipPronouns, Settings.sanitize(rawOf(s)).translateShipPronouns)
    }

    // ------------------------------------------------------------------------------------------ mẫu chọn nhanh + làm sạch
    @Test
    fun presetsAreCleanDistinctAndIncludeTheDefault() {
        for (list in listOf(Pronouns.SELF_PRESETS, Pronouns.USER_PRESETS)) {
            assertTrue(list.isNotEmpty())
            assertEquals(list.size, list.toSet().size)
            for (p in list) assertEquals(p, Pronouns.clean(p), "'$p' phải đã sạch và ngắn hơn giới hạn")
        }
        assertTrue(DEFAULT_SELF_PRONOUN in Pronouns.SELF_PRESETS)
        assertEquals(listOf("em", "tôi", "tớ", "ta", "mình"), Pronouns.SELF_PRESETS)
    }

    @Test
    fun cleanCollapsesWhitespaceAndCutsByCodePoints() {
        assertEquals("", Pronouns.clean(" \n\t "))
        assertEquals("a b", Pronouns.clean("  a \n\n b  "))
        assertEquals(24, Pronouns.clean("y".repeat(100)).length)
        assertEquals(Pronouns.clean("em"), Pronouns.clean(Pronouns.clean("em")), "lũy đẳng")
    }
}
