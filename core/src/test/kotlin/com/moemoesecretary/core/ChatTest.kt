package com.moemoesecretary.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

class ChatTest {
    private val chat = Golden.obj("chatbot")

    private fun quotesOf(el: kotlinx.serialization.json.JsonElement): List<Quote> =
        el.jsonArray.map { Quote(it.jsonObject.getValue("event").s(), it.jsonObject.getValue("text").s(), it.jsonObject["skin"].sOrNull() ?: "Default") }

    private fun turnsOf(el: kotlinx.serialization.json.JsonElement): List<Pair<String, String>> =
        el.jsonArray.map { it.jsonArray[0].s() to it.jsonArray[1].s() }

    @Test
    fun constantsMatchPython() {
        val c = chat.getValue("constants").jsonObject
        assertEquals(c.getValue("FULL_HISTORY_MAX").i(), ChatLimits.FULL_HISTORY_MAX)
        assertEquals(c.getValue("MAX_INPUT_CHARS").i(), ChatLimits.MAX_INPUT_CHARS)
        assertEquals(c.getValue("MAX_REPLY_CHARS").i(), ChatLimits.MAX_REPLY_CHARS)
        assertEquals(c.getValue("CHAT_TOKENS").i(), ChatLimits.CHAT_TOKENS)
        assertEquals(c.getValue("CONNECT_TIMEOUT_S").d(), ChatLimits.CONNECT_TIMEOUT_S)
        assertEquals(c.getValue("READ_TIMEOUT_S").d(), ChatLimits.READ_TIMEOUT_S)
        assertEquals(c.getValue("sample_min").i(), ChatLimits.SAMPLE_MIN)
        assertEquals(c.getValue("sample_max").i(), ChatLimits.SAMPLE_MAX)
        assertEquals(c.getValue("check_system").s(), ChatLimits.CHECK_SYSTEM)
        assertEquals(c.getValue("check_user").s(), ChatLimits.CHECK_USER)
        assertEquals(c.getValue("check_tokens").i(), ChatLimits.CHECK_TOKENS)
        assertEquals(c.getValue("check_temperature").d(), ChatLimits.CHECK_TEMPERATURE)
    }

    @Test
    fun textHelpers() {
        for (r in Golden.arr("chatbot", "display_seconds")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").d(), displaySeconds("a".repeat(o.getValue("text_len").i())), 1e-9, o.toString())
        }
        for (r in Golden.arr("chatbot", "limit")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").s(), limitText(o.getValue("text").s(), o.getValue("limit").i()), o.toString().take(80))
        }
        for (r in Golden.arr("chatbot", "file_stem")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").s(), chatFileStem(o.getValue("character").s()), o.toString().take(80))
        }
        for (r in Golden.arr("chatbot", "normalize_input")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").s(), normalizeInput(o.getValue("text").s()), "normalizeInput(${o.getValue("text").s().take(30)})")
        }
        for (r in Golden.arr("chatbot", "normalize_output")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").s(), normalizeOutput(o.getValue("text").s()), "normalizeOutput(${o.getValue("text").s().take(30)})")
        }
    }

    @Test
    fun contextWindowTrimmingMatchesPython() {
        for (r in Golden.arr("chatbot", "context")) {
            val o = r.jsonObject
            val session = ChatSession("Nagato")
            for ((i, m) in o.getValue("messages").jsonArray.withIndex()) {
                session.add(m.jsonObject.getValue("role").s(), m.jsonObject.getValue("content").s(), i.toLong(), "Default")
            }
            assertEquals(turnsOf(o.getValue("expected")), session.contextTurns(o.getValue("limit").i()), "${o.getValue("id").s()} limit=${o.getValue("limit").i()}")
        }
    }

    @Test
    fun personaIsByteIdenticalToReference() {
        for (c in Golden.arr("chatbot", "persona")) {
            val o = c.jsonObject; val a = o.getValue("args").jsonObject
            val quotes = quotesOf(o.getValue("quotes"))
            val tier = a.getValue("tier").s(); val oathed = a.getValue("oathed").b()
            val id = o.getValue("id").s()
            assertEquals(o.getValue("samples").strings(), ChatbotEngine.selectSampleLines(quotes, tier, oathed), "$id: câu mẫu")
            assertEquals(o.getValue("intro").strings(), ChatbotEngine.selectIntroLines(quotes), "$id: giới thiệu")
            assertEquals(
                o.getValue("expected").s(),
                ChatbotEngine.buildPersona(
                    o.getValue("ship").s(), quotes, a.getValue("user_name").s(), tier, oathed, a.getValue("oath_skin").b(),
                    a.getValue("language").s(), a.getValue("skin_name").s(), a.getValue("custom_prompt").s(),
                ),
                "$id: persona",
            )
        }
    }

    // ------------------------------------------------------------------------------------------ API
    @Test
    fun requestsMatchPython() {
        val req = chat.getValue("requests").jsonObject
        val parts = req.getValue("parts").strings(); val turns = turnsOf(req.getValue("turns"))
        for (r in req.getValue("rows").jsonArray) {
            val o = r.jsonObject
            val settings = ApiSettings("sk-abc", "llama-3.3-70b", o.getValue("endpoint").s())
            val temp = o.getValue("temperature").d(); val max = o.getValue("max_tokens").i()
            val err = o["error"].sOrNull()
            val tag = "${o.getValue("endpoint").s()} t=$temp"
            if (err != null) {
                assertEquals(err, assertFailsWith<ChatApiError>(tag) { ChatProtocol.openaiRequest(settings, parts, turns, max, temp) }.kind, tag)
            } else {
                val got = ChatProtocol.openaiRequest(settings, parts, turns, max, temp)
                assertEquals(o.getValue("url").s(), got.url, tag)
                assertEquals(o.getValue("headers").jsonObject.mapValues { it.value.s() }, got.headers, tag)
                assertJsonEquals(o.getValue("payload"), got.payload, tag)
            }
        }
        val two = req.getValue("two_parts").jsonObject
        val got = ChatProtocol.openaiRequest(
            ApiSettings("sk-abc", "llama-3.3-70b", "https://api.groq.com/openai/v1"), two.getValue("parts").strings(), turns,
            two.getValue("max_tokens").i(), two.getValue("temperature").d(),
        )
        assertEquals(two.getValue("url").s(), got.url)
        assertJsonEquals(two.getValue("payload"), got.payload)
    }

    @Test
    fun temperatureDefaultsToTheSettingsValue() {
        val s = ApiSettings("k", "m", "https://x.com/v1", temperature = 0.3)
        val req = ChatProtocol.openaiRequest(s, listOf("P"), listOf(ROLE_USER to "hi"), 10)
        assertJsonEquals(kotlinx.serialization.json.JsonPrimitive(0.3), req.payload.getValue("temperature"))
    }

    @Test
    fun responseParsersMatchPython() {
        for (r in Golden.arr("chatbot", "parse")) {
            val o = r.jsonObject; val body = Json.parseToJsonElement(o.getValue("body").s()).jsonObject
            val err = o["error"].sOrNull(); val tag = o.getValue("id").s()
            if (err != null) assertEquals(err, assertFailsWith<ChatApiError>(tag) { ChatProtocol.parseOpenai(body) }.kind, tag)
            else assertEquals(o.getValue("text").s(), ChatProtocol.parseOpenai(body), tag)
        }
    }

    @Test
    fun httpErrorClassification() {
        for (r in Golden.arr("chatbot", "http_errors")) {
            val o = r.jsonObject
            val e = ChatProtocol.httpError(o.getValue("status").i(), o.getValue("body").s(), "gpt-x")
            val tag = o.toString().take(120)
            assertEquals(o.getValue("kind").s(), e.kind, tag)
            assertEquals(o.getValue("detail").s(), e.detail, tag)
            assertEquals(o.getValue("model").s(), e.model, tag)
            assertEquals(o.getValue("status").i(), e.status, tag)
        }
    }

    @Test
    fun everyErrorKindHasAMessageInBothLanguages() {
        for (lang in listOf("vi", "en")) {
            val texts = Golden.obj("chatbot", "error_texts").getValue(lang).jsonArray
            val kinds = texts.map { it.jsonObject.getValue("kind").s() }.toSet()
            for (k in ChatErrorKinds.ALL) assertEquals(true, k in kinds, "$lang thiếu thông báo lỗi '$k'")
        }
    }

    @Test
    fun generateAndConnectionCheckMatchPython() {
        for (sc in Golden.arr("chatbot", "generate_scenarios")) {
            val o = sc.jsonObject; val id = o.getValue("id").s()
            val st = o.getValue("settings").jsonObject
            val settings = ApiSettings(st.getValue("api_key").s(), st.getValue("model").s(), st.getValue("endpoint").s(), st.getValue("temperature").d())
            val queue = ArrayDeque(o.getValue("replies").jsonArray.map { HttpReply(it.jsonObject.getValue("status").i(), it.jsonObject.getValue("body").s()) })
            val calls = ArrayList<Pair<String, JsonObject>>()
            val transport = ChatTransport { url, _, body ->
                calls.add(url to Json.parseToJsonElement(body).jsonObject)
                if (queue.size > 1) queue.removeFirst() else queue.first()
            }
            val outcome = runCatching {
                if (o.getValue("check").b()) {
                    ChatProtocol.checkConnection(settings, transport, sleepMs = {}); ""
                } else {
                    ChatProtocol.generate(settings, listOf("PERSONA"), listOf(ROLE_USER to "hello"), transport, sleepMs = {})
                }
            }
            val err = o["error"]
            if (err == null || err is JsonNull) {
                val text = outcome.getOrThrow()
                if (!o.getValue("check").b()) assertEquals(o.getValue("text").s(), text, id)
            } else {
                val ex = outcome.exceptionOrNull() as? ChatApiError ?: error("$id: mong đợi ChatApiError, nhận ${outcome.exceptionOrNull()}")
                assertEquals(err.jsonObject.getValue("kind").s(), ex.kind, id)
                assertEquals(err.jsonObject.getValue("status").i(), ex.status, id)
            }
            val wantCalls = o.getValue("calls").jsonArray
            assertEquals(wantCalls.size, calls.size, "$id: số lần gọi API")
            for ((i, c) in wantCalls.withIndex()) {
                assertEquals(c.jsonObject.getValue("url").s(), calls[i].first, "$id: url lần ${i + 1}")
                assertJsonEquals(c.jsonObject.getValue("payload"), calls[i].second, "$id: payload lần ${i + 1}")
            }
        }
    }

    @Test
    fun cancellationStopsBeforeAnyNetworkCall() {
        var calls = 0
        val transport = ChatTransport { _, _, _ -> calls++; HttpReply(200, "{}") }
        val e = assertFailsWith<ChatApiError> {
            ChatProtocol.generate(ApiSettings("k", "m", "https://x.com/v1"), listOf("P"), listOf(ROLE_USER to "hi"), transport, cancel = { true })
        }
        assertEquals("network", e.kind)
        assertEquals(0, calls)
    }
}
