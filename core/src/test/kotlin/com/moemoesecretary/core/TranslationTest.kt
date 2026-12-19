package com.moemoesecretary.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Test Kotlin thuần cho dịch lời thoại (bước B): cache, bộ đọc JSON chịu lỗi, prompt, máy trạng thái của lượt dịch, ghép vào engine. */
class TranslationTest {
    private fun q(event: String, text: String, skin: String = "Default", ja: String? = "日本語:$text") = Quote(event, text, skin, null, ja)
    private val pair = PronounPair("em", "anh")

    // ------------------------------------------------------------------------------------------ băm + khoá
    @Test
    fun textHashMatchesTheKnownFnv1aVectors() {
        assertEquals("cbf29ce484222325", TextHash.of(""))
        assertEquals("af63dc4c8601ec8c", TextHash.of("a"))
        assertEquals(16, TextHash.of("おかえり").length)
        assertTrue(TextHash.of("おかえり") != TextHash.of("おかえりなさい"))
    }

    @Test
    fun keysCountTheOccurrenceOfTheSameSkinAndEvent() {
        val quotes = listOf(
            q("Login", "a"), q("Secretary (Touch)", "b"), q("Secretary (Touch)", "c"), q("Login", "d", skin = "Oath"),
            q("secretary  (touch)", "e"), // tên sự kiện chuẩn hoá giống nhau: cùng một dãy đếm
        )
        assertEquals(
            listOf("Default|Login|0", "Default|Secretary (Touch)|0", "Default|Secretary (Touch)|1", "Oath|Login|0", "Default|secretary  (touch)|2"),
            TranslationKeys.of(quotes),
        )
    }

    // ------------------------------------------------------------------------------------------ cache
    @Test
    fun cacheRoundTripKeepsEntriesPairAndGivenUpMarks() {
        val c = TranslationCache()
        c.usePair("em|anh")
        c.putTranslation("Default|Login|0", "おかえり", "Chào mừng về.", "em|anh")
        c.markGivenUp("Default|Mail|0", "メール", "em|anh")
        val back = TranslationCache.fromJson(c.toJson())
        assertEquals("em|anh", back.pair)
        assertEquals("Chào mừng về.", back.viFor("Default|Login|0", "おかえり"))
        assertNull(back.viFor("Default|Mail|0", "メール"))
        val given = back.entry("Default|Mail|0")!!
        assertNull(given.vi)
        assertEquals(TranslationCache.MAX_TRIES, given.tries)
        assertEquals("em|anh", back.entry("Default|Login|0")!!.pair)
        assertEquals(2, back.size)
        assertTrue(back.hasAny())
    }

    @Test
    fun changedJapaneseTextInvalidatesTheEntry() {
        val c = TranslationCache()
        c.putTranslation("k", "おかえり", "Về rồi à.", "em|anh")
        assertEquals("Về rồi à.", c.viFor("k", "おかえり"))
        assertEquals("Về rồi à.", c.viFor("k", "  おかえり \n"), "khoảng trắng hai đầu không đổi băm")
        assertNull(c.viFor("k", "おかえりなさい"))
        assertNull(c.viFor("k", null))
        assertNull(c.viFor("nope", "おかえり"))
    }

    @Test
    fun revisionGrowsOnEveryChange() {
        val c = TranslationCache()
        assertEquals(0, c.revision)
        c.usePair("em|anh")
        c.usePair("em|anh")
        assertEquals(1, c.revision)
        c.putTranslation("k", "あ", "a", "em|anh")
        assertEquals(2, c.revision)
        c.markGivenUp("k2", "い", "em|anh")
        c.clear()
        assertEquals(4, c.revision)
        assertEquals(0, c.size)
        assertEquals("", c.pair)
    }

    @Test
    fun brokenOrForeignFilesAreTreatedAsNotTranslated() {
        for (bad in listOf(null, "", "   ", "not json", "[]", "{}", """{"version":2,"entries":{}}""", """{"version":1}""", """{"version":1,"entries":[1]}""")) {
            val c = TranslationCache.fromJson(bad)
            assertEquals(0, c.size, "văn bản: $bad")
            assertEquals("", c.pair)
        }
    }

    @Test
    fun badEntriesAreSkippedIndividuallyAndTheRestSurvives() {
        val text = """{"version":1,"pair":"em|anh","entries":{
            "ok|a|0":{"h":"0123456789abcdef","vi":"Tốt","p":"em|anh","t":0},
            "noHash|a|0":{"vi":"Thiếu băm","p":"em|anh"},
            "badVi|a|0":{"h":"0123456789abcdef","vi":5,"p":"em|anh"},
            "notObject|a|0":"x",
            "gaveUp|a|0":{"h":"fedcba9876543210","vi":null,"p":"em|anh","t":0},
            "blankVi|a|0":{"h":"fedcba9876543211","vi":"   ","p":"em|anh","t":1}}}"""
        val c = TranslationCache.fromJson(text)
        assertEquals(setOf("ok|a|0", "gaveUp|a|0", "blankVi|a|0"), listOf("ok|a|0", "noHash|a|0", "badVi|a|0", "notObject|a|0", "gaveUp|a|0", "blankVi|a|0").filter { c.entry(it) != null }.toSet())
        assertEquals("Tốt", c.entry("ok|a|0")!!.vi)
        assertNull(c.entry("gaveUp|a|0")!!.vi)
        assertEquals(TranslationCache.MAX_TRIES, c.entry("gaveUp|a|0")!!.tries) // vi = null luôn là "đã bỏ cuộc"
        assertNull(c.entry("blankVi|a|0")!!.vi)
        assertEquals("em|anh", c.pair)
    }

    @Test
    fun lookupFindsTranslationsByQuoteIdentityNotByContent() {
        val a = q("Login", "same")
        val b = q("Login", "same") // cùng nội dung, khác đối tượng: khoá khác nhau (số thứ tự 0 và 1)
        val cache = TranslationCache()
        val keys = TranslationKeys.of(listOf(a, b))
        cache.putTranslation(keys[0], a.textJa!!, "Một", pair.id)
        cache.putTranslation(keys[1], b.textJa!!, "Hai", pair.id)
        val lookup = TranslationLookup(listOf(a, b), cache)
        assertEquals("Một", lookup.viFor(a))
        assertEquals("Hai", lookup.viFor(b))
        assertNull(lookup.viFor(q("Other", "x")))
        assertEquals("Default|Login|1", lookup.keyOf(b))
    }

    // ------------------------------------------------------------------------------------------ bộ đọc JSON chịu lỗi
    @Test
    fun parserReadsThePlainArray() {
        assertEquals(mapOf(0 to "Một", 1 to "Hai"), TranslationParser.parse("""[{"i":0,"vi":"Một"},{"i":1,"vi":"Hai"}]"""))
    }

    @Test
    fun parserIgnoresCodeFencesAndChatter() {
        val raw = "Đây là bản dịch:\n```json\n[{\"i\":0,\"vi\":\"Một\"},\n {\"i\":1,\"vi\":\"Hai\"}]\n```\nHy vọng giúp được bạn!"
        assertEquals(mapOf(0 to "Một", 1 to "Hai"), TranslationParser.parse(raw))
    }

    @Test
    fun parserUnwrapsAnObjectAroundTheArray() {
        assertEquals(mapOf(0 to "Một", 1 to "Hai"), TranslationParser.parse("""{"translations":[{"i":0,"vi":"Một"},{"i":1,"vi":"Hai"}]}"""))
    }

    @Test
    fun parserKeepsTheCompleteObjectsOfATruncatedReply() {
        val cut = """[{"i":0,"vi":"Một"},{"i":1,"vi":"Hai"},{"i":2,"vi":"Ba đang dở"""
        assertEquals(mapOf(0 to "Một", 1 to "Hai"), TranslationParser.parse(cut))
        val cutInsideWrapper = """{"translations":[{"i":0,"vi":"Một"},{"i":1,"vi":"Ha"""
        assertEquals(mapOf(0 to "Một"), TranslationParser.parse(cutInsideWrapper))
    }

    @Test
    fun parserAcceptsIndexesAsStringsAndFloatsAndSkipsBadItems() {
        val raw = """[{"i":"0","vi":"Một"},{"i":1.0,"vi":"Hai"},{"i":2,"vi":""},{"i":3,"vi":7},{"vi":"Thiếu chỉ số"},{"i":"x","vi":"Sai"},{"i":4}]"""
        assertEquals(mapOf(0 to "Một", 1 to "Hai"), TranslationParser.parse(raw))
    }

    @Test
    fun parserHandlesBracesAndQuotesInsideStringsAndTakesTheFirstDuplicate() {
        val raw = """[{"i":0,"vi":"Câu có {ngoặc} và \"nháy\" bên trong"},{"i":0,"vi":"Bản trùng"},{"i":1,"vi":"Xuống\ndòng"}]"""
        val m = TranslationParser.parse(raw)
        assertEquals("Câu có {ngoặc} và \"nháy\" bên trong", m[0])
        assertEquals("Xuống\ndòng", m[1])
        assertEquals(2, m.size)
    }

    @Test
    fun parserGivesNothingForProseOrRefusals() {
        assertTrue(TranslationParser.parse("Xin lỗi, tôi không thể giúp việc này.").isEmpty())
        assertTrue(TranslationParser.parse("").isEmpty())
        assertTrue(TranslationParser.parse("[]").isEmpty())
    }

    // ------------------------------------------------------------------------------------------ prompt
    @Test
    fun systemPromptNamesTheShipThePronounsAndTheOutputContract() {
        val p = TranslationPrompts.systemPrompt("Nagato", PronounPair("tớ", "cậu"))
        assertTrue("Nagato" in p)
        assertTrue("tự xưng \"tớ\"" in p && "\"cậu\"" in p)
        assertTrue(TranslationPrompts.examples(PronounPair("tớ", "cậu")).all { it in p })
        assertTrue("Tớ sẽ bảo vệ cậu." in p, p)
        assertTrue("Cậu, vất vả rồi." in p, p)
        assertTrue("\"ja\"" in p && "\"en\"" in p && "tham khảo" in p) // nguồn chính là ja, en chỉ để tham khảo
        assertTrue("[{\"i\":0,\"vi\":\"...\"}]" in p && "markdown" in p)
        assertTrue("CHỈ áp dụng giữa Nagato và người chơi" in p) // xưng hô chỉ áp cho người dùng
        assertTrue("\"...\"" in p && "nhất quán" in p)
    }

    @Test
    fun userContentIsAJsonArrayIndexedFromZeroWithOptionalEnglish() {
        val lines = listOf(TranslateLine("k1", "おかえり", "Welcome back."), TranslateLine("k2", "……。", ""), TranslateLine("k3", "あ", "x".repeat(500)))
        val body = TranslationPrompts.userContent(lines)
        val arr = Json.parseToJsonElement(body.substringAfter("\n")).jsonArray
        assertEquals(3, arr.size)
        assertEquals(listOf("0", "1", "2"), arr.map { it.jsonObject["i"]!!.jsonPrimitive.content })
        assertEquals("おかえり", arr[0].jsonObject["ja"]!!.jsonPrimitive.content)
        assertEquals("Welcome back.", arr[0].jsonObject["en"]!!.jsonPrimitive.content)
        assertFalse(arr[1].jsonObject.containsKey("en"))
        assertEquals(TranslateLimits.EN_REF_CHARS, arr[2].jsonObject["en"]!!.jsonPrimitive.content.length)
    }

    // ------------------------------------------------------------------------------------------ chia lô + kế hoạch
    private fun lines(n: Int, ja: String = "あ") = List(n) { TranslateLine("k$it", ja, "en$it") }

    @Test
    fun batchesAreCappedByLineCountAndByJapaneseLength() {
        assertEquals(listOf(30, 30, 10), TranslationBatches.split(lines(70)).map { it.size })
        assertTrue(TranslationBatches.split(emptyList()).isEmpty())
        val longOnes = lines(6, "あ".repeat(1000)) // 2500 ký tự -> mỗi lô chứa tối đa 2 dòng
        assertEquals(listOf(2, 2, 2), TranslationBatches.split(longOnes).map { it.size })
        assertEquals(listOf(1), TranslationBatches.split(lines(1, "あ".repeat(9000))).map { it.size }) // dòng quá dài đứng riêng
        assertEquals((0 until 70).map { "k$it" }, TranslationBatches.split(lines(70)).flatten().map { it.key }) // giữ thứ tự
    }

    private val planQuotes = listOf(
        q("Login", "L", ja = "ろぐいん"), q("Touch", "T", ja = "たっち"), q("Mail", "M", ja = null), q("Task", "K", ja = "  "), q("Pledge", "P", ja = "ちかい"),
    )
    private val planKeys = TranslationKeys.of(planQuotes)

    private fun plan(cache: TranslationCache, mode: TranslateMode, p: PronounPair = pair, scope: List<Int> = planQuotes.indices.toList()) =
        TranslationPlanner.plan(planQuotes, planKeys, scope, cache, p, mode)

    @Test
    fun plannerSkipsLinesWithoutJapaneseAndTranslatesTheRest() {
        val plan = plan(TranslationCache(), TranslateMode.NORMAL)
        assertEquals(listOf("Default|Login|0", "Default|Touch|0", "Default|Pledge|0"), plan.lines.map { it.key })
        assertEquals("ろぐいん", plan.lines[0].ja)
        assertEquals("L", plan.lines[0].en)
        assertEquals(0, plan.stale)
        assertEquals(listOf("Default|Touch|0"), plan(TranslationCache(), TranslateMode.NORMAL, scope = listOf(1, 2)).lines.map { it.key })
    }

    @Test
    fun plannerNeverTranslatesValentineGiftLinesInAnyMode() {
        val quotes = listOf(
            q("Login", "L", ja = "ろぐいん"), q("Gift Description Valentine's 2019", "V1", ja = "ばれんたいん"),
            q("Gift Description Valentine's 2020", "V2", ja = "ばれんたいん2"), q("Valentine's Day Touch", "V3", ja = "ばれ"),
        )
        val keys = TranslationKeys.of(quotes)
        for (mode in TranslateMode.values()) {
            val lines = TranslationPlanner.plan(quotes, keys, quotes.indices.toList(), TranslationCache(), pair, mode).lines
            assertEquals(listOf("Default|Login|0"), lines.map { it.key }, mode.name)
        }
        assertTrue(TranslationPlanner.isUnusedEvent("Gift Description Valentine's 2021"))
        assertFalse(TranslationPlanner.isUnusedEvent("Gift Description"))
        assertFalse(TranslationPlanner.isUnusedEvent("Login"))
    }

    @Test
    fun plannerSkipsDoneLinesRetriesChangedTextAndRespectsGivenUpMarks() {
        val c = TranslationCache()
        c.putTranslation(planKeys[0], "ろぐいん", "Đăng nhập", pair.id) // xong
        c.putTranslation(planKeys[1], "chữ cũ", "Cũ", pair.id) // chữ Nhật đã đổi
        c.markGivenUp(planKeys[4], "ちかい", pair.id) // đã bỏ cuộc
        assertEquals(listOf(planKeys[1]), plan(c, TranslateMode.NORMAL).lines.map { it.key })
        assertEquals(listOf(planKeys[1], planKeys[4]), plan(c, TranslateMode.REDO_STALE).lines.map { it.key }) // dòng bỏ cuộc được thử lại khi người dùng yêu cầu
        assertEquals(listOf(planKeys[0], planKeys[1], planKeys[4]), plan(c, TranslateMode.REDO_ALL).lines.map { it.key })
    }

    @Test
    fun plannerCountsLinesDoneWithAnotherPronounPairAsStale() {
        val c = TranslationCache()
        c.putTranslation(planKeys[0], "ろぐいん", "Đăng nhập", "tớ|cậu")
        val normal = plan(c, TranslateMode.NORMAL)
        assertEquals(1, normal.stale)
        assertFalse(planKeys[0] in normal.lines.map { it.key }) // NORMAL không tự dịch lại
        val redo = plan(c, TranslateMode.REDO_STALE)
        assertTrue(planKeys[0] in redo.lines.map { it.key })
        assertEquals(1, redo.stale)
        assertEquals(0, plan(c, TranslateMode.NORMAL, PronounPair("tớ", "cậu")).stale)
    }

    // ------------------------------------------------------------------------------------------ máy trạng thái của lượt dịch
    private fun reply(vararg vi: String) = vi.mapIndexed { i, t -> """{"i":$i,"vi":"$t"}""" }.joinToString(",", "[", "]")

    private fun JobStep.call(): PlannedCall = (this as JobStep.Call).call

    @Test
    fun happyPathTranslatesBatchesInOrderAndFillsTheCache() {
        val cache = TranslationCache()
        val all = lines(35)
        val job = TranslationJob("Nagato", all, pair, cache)
        val first = job.start().call()
        assertEquals(30, first.lineCount)
        assertEquals(0L, first.delayMs)
        assertEquals(TranslateLimits.MAX_TOKENS, first.maxTokens)
        assertTrue("Nagato" in first.systemPrompt && "\"em\"" in first.systemPrompt)
        val second = job.onReply(reply(*Array(30) { "vi$it" })).call()
        assertEquals(5, second.lineCount)
        assertEquals(30, job.done)
        assertSame(JobStep.Finished, job.onReply(reply(*Array(5) { "vj$it" })))
        assertEquals(35, job.done)
        assertEquals(0, job.skipped)
        assertEquals("vi0", cache.viFor("k0", "あ"))
        assertEquals("vj4", cache.viFor("k34", "あ"))
        assertEquals("em|anh", cache.entry("k0")!!.pair)
    }

    @Test
    fun missingItemsAreRetriedAloneOnceThenGivenUp() {
        val cache = TranslationCache()
        val job = TranslationJob("Nagato", lines(4), pair, cache)
        job.start()
        val retry = job.onReply(reply("Một", "Hai")).call() // thiếu 2 dòng cuối
        assertEquals(2, retry.lineCount)
        assertEquals(2, job.done)
        val body = Json.parseToJsonElement(retry.userContent.substringAfter("\n")).jsonArray
        assertEquals(listOf("あ", "あ"), body.map { it.jsonObject["ja"]!!.jsonPrimitive.content })
        assertEquals(listOf("0", "1"), body.map { it.jsonObject["i"]!!.jsonPrimitive.content }) // đánh số lại trong lô mới
        assertEquals(listOf("en2", "en3"), body.map { it.jsonObject["en"]!!.jsonPrimitive.content })
        // vẫn chỉ về 1 trong 2 dòng: dòng còn lại bị bỏ cuộc, giữ tiếng Anh
        assertSame(JobStep.Finished, job.onReply(reply("Ba")))
        assertEquals(3, job.done)
        assertEquals(1, job.skipped)
        assertEquals("Ba", cache.viFor("k2", "あ"))
        val given = cache.entry("k3")!!
        assertNull(given.vi)
        assertEquals(TranslationCache.MAX_TRIES, given.tries)
    }

    @Test
    fun anUnreadableReplyIsRetriedOnceThenEveryLineIsGivenUp() {
        val cache = TranslationCache()
        val job = TranslationJob("Nagato", lines(2), pair, cache)
        job.start()
        assertEquals(2, job.onReply("Xin lỗi, tôi không thể.").call().lineCount)
        assertSame(JobStep.Finished, job.onReply("Vẫn không thể."))
        assertEquals(0, job.done)
        assertEquals(2, job.skipped)
        assertNull(cache.viFor("k0", "あ"))
        assertNotNull(cache.entry("k0"))
    }

    @Test
    fun aBlockedBatchIsBisectedUntilTheOffendingLineIsIsolated() {
        val cache = TranslationCache()
        val job = TranslationJob("Nagato", lines(5), pair, cache) // dòng k3 là dòng bị chặn
        var step: JobStep = job.start()
        var calls = 0
        while (step is JobStep.Call) {
            calls++
            val sent = Json.parseToJsonElement(step.call.userContent.substringAfter("\n")).jsonArray
            val enRefs = sent.map { it.jsonObject["en"]!!.jsonPrimitive.content }
            step = if ("en3" in enRefs) job.onError("blocked") else job.onReply(reply(*Array(sent.size) { "ok" }))
        }
        assertSame(JobStep.Finished, step)
        assertEquals(4, job.done)
        assertEquals(1, job.skipped)
        assertEquals("ok", cache.viFor("k0", "あ"))
        assertEquals("ok", cache.viFor("k4", "あ"))
        assertNull(cache.entry("k3")!!.vi)
        assertEquals(TranslationCache.MAX_TRIES, cache.entry("k3")!!.tries)
        assertTrue(calls in 4..8, "số lần gọi: $calls")
    }

    @Test
    fun anEmptyReplyErrorIsTreatedLikeABlockedBatch() {
        val job = TranslationJob("Nagato", lines(1), pair, TranslationCache())
        job.start()
        assertSame(JobStep.Finished, job.onError("empty"))
        assertEquals(1, job.skipped)
    }

    @Test
    fun quotaBacksOffThenFailsAfterTheLimitedRetries() {
        val job = TranslationJob("Nagato", lines(2), pair, TranslationCache())
        job.start()
        val delays = ArrayList<Long>()
        var step: JobStep = job.onError("quota")
        while (step is JobStep.Call) {
            delays.add(step.call.delayMs)
            step = job.onError("quota")
        }
        assertEquals(TranslateLimits.QUOTA_BACKOFF_MS, delays)
        assertTrue(step is JobStep.Failed && step.kind == "quota")
    }

    @Test
    fun aRetryThatSucceedsContinuesNormallyAndNetworkErrorsBackOffGently() {
        val cache = TranslationCache()
        val job = TranslationJob("Nagato", lines(2), pair, cache)
        job.start()
        assertEquals(TranslateLimits.NETWORK_BACKOFF_MS[0], job.onError("timeout").call().delayMs)
        assertEquals(TranslateLimits.NETWORK_BACKOFF_MS[1], job.onError("network").call().delayMs)
        assertSame(JobStep.Finished, job.onReply(reply("Một", "Hai")))
        assertEquals(2, job.done)
        val j2 = TranslationJob("Nagato", lines(1), pair, cache)
        j2.start()
        j2.onError("server"); j2.onError("server")
        val last = j2.onError("server")
        assertTrue(last is JobStep.Failed && last.kind == "server")
    }

    @Test
    fun fatalKindsStopImmediatelyWithoutRetry() {
        for (kind in listOf("no_key", "bad_key", "quota_day", "region", "model", "endpoint", "generic")) {
            val job = TranslationJob("Nagato", lines(3), pair, TranslationCache())
            job.start()
            val step = job.onError(kind)
            assertTrue(step is JobStep.Failed && step.kind == kind, kind)
        }
    }

    @Test
    fun theCallBudgetStopsRunawayRetriesAndGivesUpTheRest() {
        val cache = TranslationCache()
        val job = TranslationJob("Nagato", lines(3), pair, cache)
        var step: JobStep = job.start()
        var calls = 0
        while (step is JobStep.Call && calls < 200) { // máy chủ luôn trả đúng 1 mục (thiếu hai mục) -> không được quay vòng mãi
            calls++
            step = job.onReply(reply("x"))
        }
        assertSame(JobStep.Finished, step)
        assertTrue(calls < 50, "calls=$calls")
        assertEquals(3, job.done + job.skipped)
    }

    // ------------------------------------------------------------------------------------------ ghép vào engine
    private val oath = "Starlight Oath (Oath Skin)"

    private fun shipQuotes() = listOf(
        q("Login", "L", ja = "ろぐいん"), q("Secretary (Touch)", "T", ja = "たっち"), q("Mail", "M", ja = null),
        q("Married Login", "P", ja = "ちかい"), q("Login", "OL", skin = oath, ja = "ちかいろぐ"), // "Married..." = thoại chỉ dành cho nhân vật đã kết hôn
    )

    private class Env(val engine: InteractionEngine, val caches: MutableMap<String, TranslationCache>)

    private fun env(
        apiKey: String = "sk-test",
        skinIndex: Int = 0,
        withCharacter: Boolean = true,
        settings: Settings = Settings(chatApiKey = apiKey, chatUserName = "Chỉ huy"),
    ): Env {
        val caches = HashMap<String, TranslationCache>()
        val engine = InteractionEngine(settings, Random(1), { 1_700_000_000_000L }, translationsFor = { caches.getOrPut(it) { TranslationCache() } }) { ChatSession(it) }
        if (withCharacter) {
            val ship = ShipData("Nagato", "Nagato", listOf(Skin("Default", "u0"), Skin("Wedding", "u1")), shipQuotes())
            engine.setCharacter(CharacterContext(ship, skinIndex, listOf("Default", oath)), if (skinIndex == 1) "Wedding" else "Default", 0)
        }
        return Env(engine, caches)
    }

    private inline fun <reified T : Effect> List<Effect>.all(): List<T> = filterIsInstance<T>()
    private fun List<Effect>.call(): TranslateCall = all<Effect.CallTranslate>().single().call
    private fun List<Effect>.status(): TranslationStatus = all<Effect.TranslateProgress>().last().status

    @Test
    fun startingWithoutACharacterOrWithoutAnApiKeyFailsWithoutCallingTheApi() {
        val none = env(withCharacter = false).engine
        val a = none.startTranslation(TranslateScope.WHOLE_SHIP, "em", "anh")
        assertTrue(a.all<Effect.CallTranslate>().isEmpty())
        assertEquals("no_ship", a.status().errorKind)
        val noKey = env(apiKey = "  ").engine
        val b = noKey.startTranslation(TranslateScope.WHOLE_SHIP, "em", "anh")
        assertTrue(b.all<Effect.CallTranslate>().isEmpty())
        assertEquals(TranslateState.FAILED, b.status().state)
        assertEquals("no_key", b.status().errorKind)
        assertEquals(TranslateState.FAILED, noKey.translationStatus.state)
    }

    @Test
    fun currentSkinScopeTakesTheWornOutfitPlusDefaultAndHidesPostOathLinesBeforeTheOath() {
        val e = env().engine
        val effects = e.startTranslation(TranslateScope.CURRENT_SKIN, "em", "anh")
        val call = effects.call()
        assertEquals("Nagato", call.shipName)
        assertEquals("sk-test", call.settings.apiKey)
        assertEquals(TranslateLimits.TEMPERATURE, call.temperature)
        assertEquals(TranslateLimits.MAX_TOKENS, call.maxTokens)
        assertEquals(0L, call.delayMs)
        assertEquals(1, call.turns.size)
        assertEquals(ROLE_USER, call.turns[0].first)
        val sent = Json.parseToJsonElement(call.turns[0].second.substringAfter("\n")).jsonArray.map { it.jsonObject["ja"]!!.jsonPrimitive.content }
        assertEquals(listOf("ろぐいん", "たっち"), sent) // Mail (không có chữ Nhật) và thoại sau kết hôn bị bỏ; nhóm Oath không phải trang phục đang mặc
        assertTrue("\"em\"" in call.systemPrompt && "\"anh\"" in call.systemPrompt)
        assertEquals(TranslationStatus(TranslateState.RUNNING, "Nagato", 0, 2), effects.status())
        assertTrue(effects.all<Effect.SaveTranslations>().isNotEmpty(), "cặp xưng hô mới được ghi ngay")
    }

    @Test
    fun wearingTheOathOutfitAddsItsLinesAndWholeShipIncludesEverythingWithJapanese() {
        val wedding = env(skinIndex = 1).engine
        val sent = Json.parseToJsonElement(wedding.startTranslation(TranslateScope.CURRENT_SKIN, "em", "anh").call().turns[0].second.substringAfter("\n"))
            .jsonArray.map { it.jsonObject["ja"]!!.jsonPrimitive.content }
        assertEquals(listOf("ろぐいん", "たっち", "ちかい", "ちかいろぐ"), sent) // mặc Oath Skin thì thoại sau kết hôn dùng được
        val whole = env().engine.startTranslation(TranslateScope.WHOLE_SHIP, "em", "anh").call()
        assertEquals(4, Json.parseToJsonElement(whole.turns[0].second.substringAfter("\n")).jsonArray.size)
    }

    @Test
    fun aReplyFillsTheCacheSavesAndFinishes() {
        val env = env()
        val e = env.engine
        val call = e.startTranslation(TranslateScope.CURRENT_SKIN, "em", "anh").call()
        val after = e.onTranslateReply(call.requestId, reply("Đăng nhập", "Chạm"))
        assertTrue(after.all<Effect.CallTranslate>().isEmpty())
        assertTrue(after.all<Effect.SaveTranslations>().single().shipName == "Nagato")
        assertEquals(TranslationStatus(TranslateState.DONE, "Nagato", 2, 2, 0), after.status())
        assertEquals(after.status(), e.translationStatus)
        val cache = env.caches.getValue("Nagato")
        assertEquals("em|anh", cache.pair)
        assertEquals("Đăng nhập", cache.viFor("Default|Login|0", "ろぐいん"))
        assertTrue(e.translations() === cache, "engine và host dùng CÙNG một đối tượng")
        // dịch lần nữa: không còn gì để dịch, không gọi API
        val again = e.startTranslation(TranslateScope.CURRENT_SKIN, "em", "anh")
        assertTrue(again.all<Effect.CallTranslate>().isEmpty())
        assertEquals(TranslateState.NOTHING, again.status().state)
    }

    @Test
    fun aMissingItemTriggersASecondCallForThatItemOnly() {
        val e = env().engine
        val first = e.startTranslation(TranslateScope.CURRENT_SKIN, "em", "anh").call()
        val second = e.onTranslateReply(first.requestId, reply("Đăng nhập")).call()
        assertTrue(second.requestId != first.requestId)
        val sent = Json.parseToJsonElement(second.turns[0].second.substringAfter("\n")).jsonArray
        assertEquals(listOf("たっち"), sent.map { it.jsonObject["ja"]!!.jsonPrimitive.content })
        val done = e.onTranslateReply(second.requestId, reply("Chạm"))
        assertEquals(TranslateState.DONE, done.status().state)
        assertEquals(2, done.status().done)
    }

    @Test
    fun quotaErrorRetriesTheSameBatchAfterTheBackoffAndAFatalErrorReportsDetails() {
        val e = env().engine
        val first = e.startTranslation(TranslateScope.CURRENT_SKIN, "em", "anh").call()
        val retry = e.onTranslateError(first.requestId, ChatApiError("quota", "429", 429, "gemini")).call()
        assertEquals(TranslateLimits.QUOTA_BACKOFF_MS[0], retry.delayMs)
        assertEquals(first.turns, retry.turns)
        val failed = e.onTranslateError(retry.requestId, ChatApiError("bad_key", "401", 401, "gemini-x"))
        assertTrue(failed.all<Effect.CallTranslate>().isEmpty())
        val st = failed.status()
        assertEquals(TranslateState.FAILED, st.state)
        assertEquals("bad_key", st.errorKind)
        assertEquals(401, st.errorStatus)
        assertEquals("gemini-x", st.errorModel)
    }

    @Test
    fun cancelKeepsWhatWasTranslatedAndLateRepliesAreIgnored() {
        val env = env()
        val e = env.engine
        val first = e.startTranslation(TranslateScope.WHOLE_SHIP, "em", "anh").call()
        val cancel = e.cancelTranslation()
        assertTrue(cancel.any { it is Effect.CancelTranslate })
        assertEquals(TranslateState.CANCELLED, cancel.status().state)
        assertTrue(e.onTranslateReply(first.requestId, reply("a", "b", "c", "d")).isEmpty(), "phản hồi muộn bị bỏ")
        assertTrue(e.onTranslateError(first.requestId, ChatApiError("bad_key")).isEmpty())
        assertNull(env.caches.getValue("Nagato").viFor("Default|Login|0", "ろぐいん"))
        assertTrue(e.cancelTranslation().isEmpty(), "huỷ khi không có lượt nào chạy: không làm gì")
        // sau khi huỷ vẫn dịch được lại
        assertTrue(e.startTranslation(TranslateScope.WHOLE_SHIP, "em", "anh").all<Effect.CallTranslate>().size == 1)
    }

    @Test
    fun changingTheShipOrQuittingCancelsTheRunningJob() {
        val e = env().engine
        val first = e.startTranslation(TranslateScope.CURRENT_SKIN, "em", "anh").call()
        val ship2 = ShipData("Akagi", "Akagi", listOf(Skin("Default", "u")), listOf(q("Login", "x", ja = "あかぎ")))
        val change = e.setCharacter(CharacterContext(ship2, 0, listOf("Default")), "Default", 0)
        assertTrue(change.any { it is Effect.CancelTranslate })
        assertEquals(TranslateState.IDLE, e.translationStatus.state)
        assertTrue(e.onTranslateReply(first.requestId, reply("a", "b")).isEmpty())
        val running = e.startTranslation(TranslateScope.WHOLE_SHIP, "em", "anh").call()
        val bye = e.shutdown()
        assertTrue(bye.any { it is Effect.CancelTranslate })
        assertTrue(e.onTranslateReply(running.requestId, reply("a")).isEmpty())
        assertTrue(e.startTranslation(TranslateScope.WHOLE_SHIP, "em", "anh").isEmpty())
    }

    @Test
    fun startingWhileAJobIsRunningIsIgnored() {
        val e = env().engine
        e.startTranslation(TranslateScope.CURRENT_SKIN, "em", "anh")
        assertTrue(e.startTranslation(TranslateScope.WHOLE_SHIP, "em", "anh").isEmpty())
    }

    @Test
    fun aChangedPronounPairAsksBeforeRetranslatingAndRedoOnlyTouchesStaleLines() {
        val env = env()
        val e = env.engine
        val c1 = e.startTranslation(TranslateScope.CURRENT_SKIN, "em", "anh").call()
        e.onTranslateReply(c1.requestId, reply("Đăng nhập", "Chạm"))
        val ask = e.startTranslation(TranslateScope.CURRENT_SKIN, "tớ", "cậu")
        assertTrue(ask.all<Effect.CallTranslate>().isEmpty(), "không tự dịch lại: tốn hạn mức API")
        val st = ask.status()
        assertEquals(TranslateState.STALE, st.state)
        assertEquals("em|anh", st.oldPair)
        assertEquals("tớ|cậu", st.newPair)
        assertEquals("em|anh", env.caches.getValue("Nagato").pair, "chưa đổi gì trong cache")
        val redo = e.startTranslation(TranslateScope.CURRENT_SKIN, "tớ", "cậu", TranslateMode.REDO_STALE)
        val call = redo.call()
        assertTrue("\"tớ\"" in call.systemPrompt && "\"cậu\"" in call.systemPrompt)
        e.onTranslateReply(call.requestId, reply("Đăng nhập mới", "Chạm mới"))
        val cache = env.caches.getValue("Nagato")
        assertEquals("tớ|cậu", cache.pair)
        assertEquals("Đăng nhập mới", cache.viFor("Default|Login|0", "ろぐいん"))
        assertEquals("tớ|cậu", cache.entry("Default|Login|0")!!.pair)
    }

    @Test
    fun theOtherShipKeepsItsOwnTranslationsAndPair() {
        val env = env()
        val e = env.engine
        val c1 = e.startTranslation(TranslateScope.CURRENT_SKIN, "em", "anh").call()
        e.onTranslateReply(c1.requestId, reply("Đăng nhập", "Chạm"))
        val akagi = ShipData("Akagi", "Akagi", listOf(Skin("Default", "u")), listOf(q("Login", "x", ja = "あかぎ")))
        e.setCharacter(CharacterContext(akagi, 0, listOf("Default")), "Default", 0)
        val call = e.startTranslation(TranslateScope.WHOLE_SHIP, "ta", "ngươi").call() // cặp riêng của tàu này: không hỏi "Dịch lại?"
        assertTrue("\"ta\"" in call.systemPrompt && "Akagi" in call.systemPrompt)
        assertEquals("em|anh", env.caches.getValue("Nagato").pair)
    }

    @Test
    fun blankPronounsFallBackToTheDefaultSelfAndTheChatUserName() {
        val call = env().engine.startTranslation(TranslateScope.CURRENT_SKIN, "  ", "").call()
        assertTrue("tự xưng \"em\"" in call.systemPrompt, call.systemPrompt)
        assertTrue("là \"Chỉ huy\"" in call.systemPrompt, call.systemPrompt)
    }
}
