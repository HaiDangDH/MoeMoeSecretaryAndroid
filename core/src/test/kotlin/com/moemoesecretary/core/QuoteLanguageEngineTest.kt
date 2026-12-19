package com.moemoesecretary.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Bước C: engine chọn chữ hiển thị theo `quote_language`, tải chữ Nhật (updateShip) và dịch lười trang phục hiện tại khi đang chọn "Việt". */
class QuoteLanguageEngineTest {
    private val oath = "Starlight Oath (Oath Skin)"

    private fun q(event: String, text: String, skin: String = "Default", ja: String? = "日本語:$text") = Quote(event, text, skin, null, ja)

    private fun quotes() = listOf(
        q("Login", "L", ja = "ろぐいん"), q("Secretary (Touch)", "T", ja = "たっち"), q("Mail", "M", ja = null),
        q("Married Login", "P", ja = "ちかい"), q("Login", "OL", skin = oath, ja = "ちかいろぐ"),
    )

    private fun ship(version: Int = SCHEMA_VERSION, name: String = "Nagato") =
        ShipData(name, name, listOf(Skin("Default", "u0"), Skin("Wedding", "u1")), quotes(), version)

    private class Env(val engine: InteractionEngine, val caches: MutableMap<String, TranslationCache>, val setup: List<Effect>)

    private fun env(
        language: String = "vi",
        key: String = "sk-test",
        skinIndex: Int = 0,
        version: Int = SCHEMA_VERSION,
        withCharacter: Boolean = true,
        settings: Settings = Settings(chatApiKey = key, quoteLanguage = language, chatUserName = "Chỉ huy"),
    ): Env {
        val caches = HashMap<String, TranslationCache>()
        val engine = InteractionEngine(settings, Random(1), { 1_700_000_000_000L }, translationsFor = { caches.getOrPut(it) { TranslationCache() } }) { ChatSession(it) }
        val setup = if (withCharacter) {
            engine.setCharacter(CharacterContext(ship(version), skinIndex, listOf("Default", oath)), if (skinIndex == 1) "Wedding" else "Default", 0)
        } else emptyList()
        return Env(engine, caches, setup)
    }

    private fun reply(vararg vi: String) = vi.mapIndexed { i, t -> """{"i":$i,"vi":"$t"}""" }.joinToString(",", "[", "]")
    private fun List<Effect>.calls(): List<TranslateCall> = filterIsInstance<Effect.CallTranslate>().map { it.call }
    private fun List<Effect>.statuses(): List<TranslationStatus> = filterIsInstance<Effect.TranslateProgress>().map { it.status }
    private fun TranslateCall.sentJa(): List<String> =
        Json.parseToJsonElement(turns[0].second.substringAfter("\n")).jsonArray.map { it.jsonObject["ja"]!!.jsonPrimitive.content }

    // ------------------------------------------------------------------------------------------ displayText
    @Test
    fun displayTextFollowsTheLanguageForTheQuotesTheEngineChose() {
        val e = env().engine
        e.translations()!!.putTranslation("Default|Login|0", "ろぐいん", "Đăng nhập", "em|Chỉ huy")
        val said = e.greet(0).filterIsInstance<Effect.Say>().mapNotNull { it.quote }.first() // Login của trang phục mặc định (đối tượng của ship.quotes)
        assertEquals("L", said.text)
        assertEquals("Đăng nhập", e.displayText(said))
        // dòng chưa dịch -> tiếng Anh
        val touch = e.character!!.ship.quotes[1]
        assertEquals("T", e.displayText(touch))
        // đổi sang Nhật / Anh
        e.applySettings(e.settings.copy(quoteLanguage = "ja"), 0)
        assertEquals("ろぐいん", e.displayText(said))
        assertEquals("M", e.displayText(e.character!!.ship.quotes[2]), "không có chữ Nhật -> tiếng Anh")
        e.applySettings(e.settings.copy(quoteLanguage = "en"), 0)
        assertEquals("L", e.displayText(said))
    }

    @Test
    fun aTranslationAddedLaterShowsUpAtOnceAndAChangedJapaneseTextHidesIt() {
        val env = env(key = "")
        val e = env.engine
        val login = e.character!!.ship.quotes[0]
        assertEquals("L", e.displayText(login))
        env.caches.getValue("Nagato").putTranslation("Default|Login|0", "ろぐいん", "Đăng nhập", "em|Chỉ huy")
        assertEquals("Đăng nhập", e.displayText(login))
        env.caches.getValue("Nagato").putTranslation("Default|Login|0", "ふるいぶん", "Bản cũ", "em|Chỉ huy") // bản dịch của chữ Nhật khác
        assertEquals("L", e.displayText(login), "băm chữ Nhật không khớp -> tiếng Anh")
    }

    @Test
    fun aQuoteThatIsNotAnObjectOfTheShipFallsBackToEnglish() {
        val e = env(key = "").engine
        e.translations()!!.putTranslation("Default|Login|0", "ろぐいん", "Đăng nhập", "em|Chỉ huy")
        val stranger = q("Login", "L", ja = "ろぐいん") // cùng nội dung nhưng không phải đối tượng của ship.quotes
        assertEquals("L", e.displayText(stranger))
    }

    @Test
    fun withoutACharacterTheEnglishTextIsReturned() {
        val e = env(withCharacter = false).engine
        assertEquals("x", e.displayText(q("Login", "x", ja = "あ")))
        e.applySettings(e.settings.copy(quoteLanguage = "ja"), 0)
        assertEquals("あ", e.displayText(q("Login", "x", ja = "あ")))
    }

    @Test
    fun theLookupIsRebuiltWhenTheShipOrItsCacheObjectChanges() {
        val env = env(key = "")
        val e = env.engine
        e.translations()!!.putTranslation("Default|Login|0", "ろぐいん", "Đăng nhập", "em|Chỉ huy")
        assertEquals("Đăng nhập", e.displayText(e.character!!.ship.quotes[0]))
        // nạp lại cùng tàu: danh sách câu thoại mới + host thay đối tượng cache bằng bản đã nạp từ tệp
        env.caches["Nagato"] = TranslationCache().also { it.putTranslation("Default|Login|0", "ろぐいん", "Bản mới", "em|Chỉ huy") }
        e.setCharacter(CharacterContext(ship(), 0, listOf("Default", oath)), "Default", 0)
        assertEquals("Bản mới", e.displayText(e.character!!.ship.quotes[0]))
        // cùng danh sách câu thoại nhưng host đổi đối tượng cache giữa chừng
        env.caches["Nagato"] = TranslationCache().also { it.putTranslation("Default|Login|0", "ろぐいん", "Bản thứ ba", "em|Chỉ huy") }
        assertEquals("Bản thứ ba", e.displayText(e.character!!.ship.quotes[0]))
    }

    // ------------------------------------------------------------------------------------------ chữ Nhật: needsJapanese + updateShip
    @Test
    fun needsJapaneseOnlyWhenNotEnglishAndTheSchemaIsOld() {
        assertTrue(env(language = "vi", version = 2).engine.needsJapanese())
        assertTrue(env(language = "ja", version = 2).engine.needsJapanese())
        assertFalse(env(language = "en", version = 2).engine.needsJapanese())
        assertFalse(env(language = "vi", version = SCHEMA_VERSION).engine.needsJapanese())
        assertFalse(env(language = "vi", withCharacter = false).engine.needsJapanese())
    }

    @Test
    fun updateShipSwapsTheDataKeepingSkinAndIgnoresAnotherShip() {
        val env = env(language = "ja", version = 2, skinIndex = 0)
        val e = env.engine
        e.onSkinApplied(1, "Wedding", 0)
        val updated = ship(version = SCHEMA_VERSION)
        val effects = e.updateShip(updated)
        assertTrue(effects.isEmpty(), "chọn Nhật: không dịch gì thêm")
        assertSame(updated, e.character!!.ship)
        assertEquals(1, e.character!!.skinIndex)
        assertEquals(listOf("Default", oath), e.character!!.skinGroups)
        assertFalse(e.needsJapanese())
        val other = ship(name = "Akagi")
        assertTrue(e.updateShip(other).isEmpty())
        assertSame(updated, e.character!!.ship, "tàu khác tên: bỏ qua")
        assertTrue(env(withCharacter = false).engine.updateShip(updated).isEmpty())
    }

    @Test
    fun japaneseTextShowsOnceTheShipIsUpdated() {
        val e = env(language = "ja", version = 2).engine
        val old = ship(version = 2).copy(quotes = quotes().map { it.copy(textJa = null) })
        e.setCharacter(CharacterContext(old, 0, listOf("Default", oath)), "Default", 0)
        assertEquals("L", e.displayText(e.character!!.ship.quotes[0]), "chưa có chữ Nhật -> tiếng Anh")
        e.updateShip(ship())
        assertEquals("ろぐいん", e.displayText(e.character!!.ship.quotes[0]))
    }

    // ------------------------------------------------------------------------------------------ dịch lười
    @Test
    fun loadingAShipWhileViIsChosenTranslatesTheCurrentSkinWithTheResolvedPair() {
        val env = env()
        val call = env.setup.calls().single()
        assertEquals(listOf("ろぐいん", "たっち"), call.sentJa())
        assertTrue("tự xưng \"em\"" in call.systemPrompt && "là \"Chỉ huy\"" in call.systemPrompt, call.systemPrompt)
        assertEquals(TranslateScope.CURRENT_SKIN, env.engine.translateScope)
        assertEquals(TranslateState.RUNNING, env.engine.translationStatus.state)
        env.engine.onTranslateReply(call.requestId, reply("Đăng nhập", "Chạm"))
        assertEquals("Đăng nhập", env.engine.displayText(env.engine.character!!.ship.quotes[0]))
    }

    @Test
    fun theShipOverrideAndGeneralPronounsFeedTheAutomaticTranslation() {
        val s = Settings(
            chatApiKey = "k", quoteLanguage = "vi", chatUserName = "Chỉ huy", translateSelfPronoun = "tớ", translateUserPronoun = "cậu",
            translateShipPronouns = mapOf("Nagato" to ShipPronouns("ta", "")),
        )
        val call = env(settings = s).setup.calls().single()
        assertTrue("tự xưng \"ta\"" in call.systemPrompt && "là \"cậu\"" in call.systemPrompt, call.systemPrompt)
    }

    @Test
    fun nothingIsTranslatedForEnglishJapaneseNoKeyOrAShipWaitingForItsJapaneseText() {
        for (language in listOf("en", "ja")) {
            val env = env(language = language)
            assertTrue(env.setup.calls().isEmpty(), language)
            assertEquals(TranslateState.IDLE, env.engine.translationStatus.state, language)
        }
        val noKey = env(key = "  ")
        assertTrue(noKey.setup.calls().isEmpty())
        assertEquals(TranslateState.IDLE, noKey.engine.translationStatus.state, "không có khoá: im lặng, không báo lỗi")
        val old = env(version = 2)
        assertTrue(old.setup.calls().isEmpty())
        assertEquals(TranslateState.IDLE, old.engine.translationStatus.state)
        // chữ Nhật về xong -> dịch trang phục hiện tại
        val after = old.engine.updateShip(ship())
        assertEquals(listOf("ろぐいん", "たっち"), after.calls().single().sentJa())
    }

    @Test
    fun switchingToViOrAddingTheKeyWhileViStartsTheTranslationButOtherChangesDoNot() {
        val en = env(language = "en").engine
        val toVi = en.applySettings(en.settings.copy(quoteLanguage = "vi"), 0)
        assertEquals(listOf("ろぐいん", "たっち"), toVi.calls().single().sentJa())

        val noKey = env(key = "").engine
        assertTrue(noKey.applySettings(noKey.settings.copy(chatTemperature = 0.5), 0).calls().isEmpty())
        val withKey = noKey.applySettings(noKey.settings.copy(chatApiKey = "k"), 0)
        assertEquals(1, withKey.calls().size, "vừa có API Key khi đang ở Việt")

        val running = env()
        // đang dịch: chỉnh cài đặt khác không gọi thêm
        assertTrue(running.engine.applySettings(running.engine.settings.copy(scale = 1.2), 0).calls().isEmpty())
        // vi -> en: không dịch
        assertTrue(running.engine.applySettings(running.engine.settings.copy(quoteLanguage = "en"), 0).calls().isEmpty())

        val imp = env(language = "en").engine
        assertEquals(1, imp.importSettings(imp.settings.copy(quoteLanguage = "vi"), 0).calls().size, "nhập file cũng bật dịch lười")
    }

    @Test
    fun changingThePronounPairNeverRetranslatesByItselfItOnlyAsks() {
        val env = env()
        val e = env.engine
        val first = env.setup.calls().single()
        e.onTranslateReply(first.requestId, reply("Đăng nhập", "Chạm"))
        assertEquals("em|Chỉ huy", env.caches.getValue("Nagato").pair)
        val changed = e.applySettings(e.settings.copy(translateSelfPronoun = "tớ"), 0)
        assertTrue(changed.calls().isEmpty())
        // đổi trang phục: dịch lười chạy ở chế độ NORMAL -> thấy dòng cũ khác cặp -> chỉ hỏi
        val skin = e.onSkinApplied(1, "Wedding", 0)
        assertTrue(skin.calls().isEmpty(), "không tự dịch lại: tốn hạn mức")
        val st = skin.statuses().last()
        assertEquals(TranslateState.STALE, st.state)
        assertEquals("em|Chỉ huy", st.oldPair)
        assertEquals("tớ|Chỉ huy", st.newPair)
        // người dùng đồng ý: giao diện gọi REDO_STALE với phạm vi của lượt gần nhất
        val redo = e.startTranslation(e.translateScope, "tớ", "Chỉ huy", TranslateMode.REDO_STALE)
        assertEquals(1, redo.calls().size)
    }

    @Test
    fun changingSkinWhileACurrentSkinJobRunsTranslatesTheNewSkinRightAfter() {
        val env = env()
        val e = env.engine
        val first = env.setup.calls().single()
        val during = e.onSkinApplied(1, "Wedding", 0)
        assertTrue(during.calls().isEmpty(), "một lượt tại một thời điểm")
        val after = e.onTranslateReply(first.requestId, reply("Đăng nhập", "Chạm"))
        val second = after.calls().single()
        assertEquals(listOf("ちかい", "ちかいろぐ"), second.sentJa(), "chỉ các dòng mới của trang phục Oath (dòng chung đã dịch)")
        val done = e.onTranslateReply(second.requestId, reply("Lời thề", "Đăng nhập Oath"))
        assertTrue(done.calls().isEmpty())
        assertEquals(TranslateState.DONE, e.translationStatus.state)
    }

    @Test
    fun aWholeShipJobAlreadyCoversEverySkinSoNothingIsQueued() {
        val env = env(language = "en") // không dịch lười
        val e = env.engine
        val whole = e.startTranslation(TranslateScope.WHOLE_SHIP, "em", "Chỉ huy").calls().single()
        assertEquals(TranslateScope.WHOLE_SHIP, e.translateScope)
        e.applySettings(e.settings.copy(quoteLanguage = "vi"), 0) // job đang chạy: dịch lười bị bỏ qua
        assertTrue(e.onSkinApplied(1, "Wedding", 0).calls().isEmpty())
        val done = e.onTranslateReply(whole.requestId, reply("a", "b", "c", "d"))
        assertTrue(done.calls().isEmpty(), "không làm lại sau lượt cả tàu")
        assertEquals(TranslateState.DONE, done.statuses().last().state)
    }

    @Test
    fun cancelOrAFatalErrorDropsThePendingAutomaticRun() {
        val a = env()
        val c1 = a.setup.calls().single()
        a.engine.onSkinApplied(1, "Wedding", 0) // hẹn dịch trang phục mới
        assertTrue(a.engine.cancelTranslation().calls().isEmpty())
        assertTrue(a.engine.onTranslateReply(c1.requestId, reply("x", "y")).isEmpty(), "phản hồi muộn bị bỏ")

        val b = env()
        val c2 = b.setup.calls().single()
        b.engine.onSkinApplied(1, "Wedding", 0)
        val failed = b.engine.onTranslateError(c2.requestId, ChatApiError("bad_key", "401", 401, "m"))
        assertTrue(failed.calls().isEmpty(), "lỗi nặng: không tự gọi API lại")
        assertEquals(TranslateState.FAILED, b.engine.translationStatus.state)
        // sau khi lỗi, lần đổi trang phục kế tiếp lại thử một lần
        assertEquals(1, b.engine.onSkinApplied(0, "Default", 0).calls().size)
    }

    @Test
    fun nothingToTranslateReportsNothingAndDoesNotCallTheApi() {
        val env = env()
        val e = env.engine
        e.onTranslateReply(env.setup.calls().single().requestId, reply("Đăng nhập", "Chạm"))
        val again = e.onSkinApplied(0, "Default", 0)
        assertTrue(again.calls().isEmpty())
        assertEquals(TranslateState.NOTHING, e.translationStatus.state)
    }

    @Test
    fun userStartedTranslationRemembersItsScopeForTheRedoPrompt() {
        val e = env(language = "en").engine
        assertEquals(TranslateScope.CURRENT_SKIN, e.translateScope)
        e.startTranslation(TranslateScope.WHOLE_SHIP, "em", "anh")
        assertEquals(TranslateScope.WHOLE_SHIP, e.translateScope)
        assertNotNull(e.translationStatus)
    }
}
