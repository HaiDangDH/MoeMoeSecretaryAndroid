package com.moemoesecretary.data

import com.moemoesecretary.core.ApiSettings
import com.moemoesecretary.core.ChatApiError
import com.moemoesecretary.core.ChatCall
import com.moemoesecretary.core.ROLE_USER
import com.moemoesecretary.core.TranslateCall
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate

/** Chạy qua HTTPS thật tới MockWebServer (chứng chỉ tự ký, client tin cậy riêng chứng chỉ đó). */
class ChatbotClientTest {
    private lateinit var server: MockWebServer
    private lateinit var http: OkHttpClient
    private lateinit var endpoint: String
    private var serverStopped = false

    private class Replay(replies: List<Pair<Int, String>>) : Dispatcher() {
        private val queue = ArrayDeque(replies)
        val requests = CopyOnWriteArrayList<RecordedRequest>()
        val bodies = CopyOnWriteArrayList<String>()

        @Synchronized
        override fun dispatch(request: RecordedRequest): MockResponse {
            requests.add(request)
            bodies.add(request.body.readUtf8())
            val (status, body) = if (queue.size > 1) queue.removeFirst() else queue.first()
            return MockResponse().setResponseCode(status).setBody(body)
        }
    }

    @BeforeTest
    fun setUp() {
        val host = InetAddress.getByName("localhost").canonicalHostName
        val held = HeldCertificate.Builder().addSubjectAlternativeName(host).build()
        val serverCerts = HandshakeCertificates.Builder().heldCertificate(held).build()
        val clientCerts = HandshakeCertificates.Builder().addTrustedCertificate(held.certificate).build()
        server = MockWebServer()
        server.useHttps(serverCerts.sslSocketFactory(), false)
        server.start()
        http = OkHttpClient.Builder().sslSocketFactory(clientCerts.sslSocketFactory(), clientCerts.trustManager).build()
        endpoint = server.url("/v1").toString().trimEnd('/')
    }

    @AfterTest
    fun tearDown() {
        if (!serverStopped) server.shutdown()
    }

    private fun call(settings: ApiSettings) = ChatCall(1, "Nagato", settings, "PERSONA", listOf(ROLE_USER to "hello"))

    private fun client(timeouts: ChatTimeouts = ChatTimeouts()) = ChatbotClient(http, sleepMs = {}, timeouts = timeouts)

    // ------------------------------------------------------------------------------------------ kịch bản từ Python
    @Test
    fun everyPythonScenarioBehavesTheSameOverRealHttp() {
        for (sc in GoldenData.arr("chatbot", "generate_scenarios")) {
            val o = sc.jsonObject
            val id = o.getValue("id").s()
            val st = o.getValue("settings").jsonObject
            val goldenEndpoint = st.getValue("endpoint").s()
            val settings = ApiSettings(
                st.getValue("api_key").s(), st.getValue("model").s(),
                if (goldenEndpoint.startsWith("https://api.groq.com") || goldenEndpoint == "https://x.com/v1") endpoint else goldenEndpoint,
                st.getValue("temperature").jsonPrimitive.content.toDouble(),
            )
            val replay = Replay(o.getValue("replies").jsonArray.map { it.jsonObject.getValue("status").jsonPrimitive.int to it.jsonObject.getValue("body").s() })
            server.dispatcher = replay

            val outcome = runCatching {
                runBlocking {
                    if (o.getValue("check").jsonPrimitive.content.toBoolean()) {
                        client().checkConnection(settings)
                        ""
                    } else client().send(call(settings))
                }
            }

            val err = o["error"]
            if (err == null || err is JsonNull) {
                val text = outcome.getOrThrow()
                if (!o.getValue("check").jsonPrimitive.content.toBoolean()) assertEquals(o.getValue("text").s(), text, id)
            } else {
                val ex = outcome.exceptionOrNull() as? ChatApiError ?: error("$id: mong đợi ChatApiError, nhận ${outcome.exceptionOrNull()}")
                assertEquals(err.jsonObject.getValue("kind").s(), ex.kind, id)
                assertEquals(err.jsonObject.getValue("status").jsonPrimitive.int, ex.status, id)
            }

            val wantCalls = o.getValue("calls").jsonArray
            assertEquals(wantCalls.size, replay.requests.size, "$id: số lần gọi API")
            for ((i, c) in wantCalls.withIndex()) {
                val req = replay.requests[i]
                assertEquals("/v1/chat/completions", req.path, "$id: đường dẫn lần ${i + 1}")
                assertEquals("POST", req.method)
                assertEquals("Bearer ${settings.apiKey}", req.getHeader("Authorization"), "$id: khoá API")
                assertTrue(req.getHeader("Content-Type").orEmpty().startsWith("application/json"), id)
                assertJsonEquals(c.jsonObject.getValue("payload"), Json.parseToJsonElement(replay.bodies[i]), "$id: payload lần ${i + 1}")
            }
        }
    }

    // ------------------------------------------------------------------------------------------ lỗi truyền tải
    @Test
    fun aSilentServerBecomesATimeout() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
        }
        val e = assertFailsWith<ChatApiError> {
            runBlocking { client(ChatTimeouts(readMs = 300)).send(call(ApiSettings("k", "m", endpoint))) }
        }
        assertEquals("timeout", e.kind)
    }

    @Test
    fun aDeadServerBecomesANetworkError() {
        server.shutdown()
        serverStopped = true
        val e = assertFailsWith<ChatApiError> { runBlocking { client().send(call(ApiSettings("k", "m", endpoint))) } }
        assertEquals("network", e.kind)
    }

    @Test
    fun redirectsAreNeverFollowed() {
        val replay = object : Dispatcher() {
            val seen = CopyOnWriteArrayList<String>()
            override fun dispatch(request: RecordedRequest): MockResponse {
                seen.add(request.path.orEmpty())
                return MockResponse().setResponseCode(302).setHeader("Location", "https://evil.example/steal")
            }
        }
        server.dispatcher = replay
        val e = assertFailsWith<ChatApiError> { runBlocking { client().send(call(ApiSettings("secret", "m", endpoint))) } }
        assertEquals("generic", e.kind)
        assertEquals(302, e.status)
        assertEquals(1, replay.seen.size, "khoá API không bao giờ được gửi sang địa chỉ khác")
    }

    @Test
    fun cleartextEndpointsAreRejectedBeforeAnyRequest() {
        val replay = Replay(listOf(200 to "{}"))
        server.dispatcher = replay
        val plain = endpoint.replaceFirst("https://", "http://")
        val e = assertFailsWith<ChatApiError> { runBlocking { client().send(call(ApiSettings("k", "m", plain))) } }
        assertEquals("endpoint", e.kind)
        assertEquals(0, replay.requests.size)
    }

    // ------------------------------------------------------------------------------------------ huỷ
    @Test
    fun cancellingTheCoroutineCutsTheWaitingRequestAtOnce() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
        }
        val started = System.nanoTime()
        runBlocking {
            val job = launch(Dispatchers.Default) { client().send(call(ApiSettings("k", "m", endpoint))) } // timeout mặc định 20 s
            delay(400)
            withTimeout(5_000) { job.cancelAndJoin() }
            assertTrue(job.isCancelled)
        }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue(elapsedMs < 8_000, "huỷ phải cắt ngay, không đợi hết timeout: $elapsedMs ms")
    }

    @Test
    fun aTrackerCancelledBeforeTheCallStillCancelsIt() {
        val tracker = CallTracker()
        tracker.cancel()
        val call = http.newCall(Request.Builder().url(endpoint).build())
        tracker.track(call)
        assertTrue(call.isCanceled())
        assertTrue(tracker.cancelled)
    }

    @Test
    fun theConnectionCheckSendsTheSmallestPossibleRequest() {
        val replay = Replay(listOf(200 to """{"choices":[{"message":{"content":""},"finish_reason":"stop"}]}"""))
        server.dispatcher = replay
        runBlocking { client().checkConnection(ApiSettings("k", "gpt-x", endpoint)) }
        val payload = Json.parseToJsonElement(replay.bodies.single()) as JsonObject
        assertEquals(16, payload.getValue("max_tokens").jsonPrimitive.int)
        assertEquals(0.0, payload.getValue("temperature").jsonPrimitive.content.toDouble())
        assertEquals("gpt-x", payload.getValue("model").s())
    }

    // ------------------------------------------------------------------------------------------ dịch lời thoại
    private fun translateCall(settings: ApiSettings, delayMs: Long = 0) =
        TranslateCall(7, "Nagato", settings, "SYSTEM DỊCH", listOf(ROLE_USER to "Dịch các câu sau:\n[]"), 4096, 0.3, delayMs)

    @Test
    fun translateSendsTheBatchWithTheCallsOwnTokenBudgetAndTemperature() {
        val replay = Replay(listOf(200 to """{"choices":[{"message":{"content":"[{\"i\":0,\"vi\":\"Xin chào\"}]"},"finish_reason":"stop"}]}"""))
        server.dispatcher = replay
        val text = runBlocking { client().translate(translateCall(ApiSettings("k", "gpt-x", endpoint, 1.2))) }
        assertEquals("[{\"i\":0,\"vi\":\"Xin chào\"}]", text)
        val payload = Json.parseToJsonElement(replay.bodies.single()) as JsonObject
        assertEquals(4096, payload.getValue("max_tokens").jsonPrimitive.int)
        assertEquals(0.3, payload.getValue("temperature").jsonPrimitive.content.toDouble(), "nhiệt độ của lệnh dịch, không phải của chat")
        assertEquals("gpt-x", payload.getValue("model").s())
        val messages = payload.getValue("messages").jsonArray
        assertEquals("SYSTEM DỊCH", messages[0].jsonObject.getValue("content").s())
        assertEquals("user", messages[1].jsonObject.getValue("role").s())
    }

    @Test
    fun translateWaitsForTheBackoffAndCancellingDuringTheWaitSendsNothing() {
        val replay = Replay(listOf(200 to """{"choices":[{"message":{"content":"[]x"},"finish_reason":"stop"}]}"""))
        server.dispatcher = replay
        val settings = ApiSettings("k", "m", endpoint)
        val t0 = System.nanoTime()
        runBlocking { client().translate(translateCall(settings, delayMs = 300)) }
        assertTrue((System.nanoTime() - t0) / 1_000_000 >= 250, "phải chờ lùi nhịp trước khi gửi")
        assertEquals(1, replay.requests.size)

        runBlocking {
            val job = launch(Dispatchers.IO) { client().translate(translateCall(settings, delayMs = 30_000)) }
            delay(100)
            withTimeout(3_000) { job.cancelAndJoin() }
        }
        assertEquals(1, replay.requests.size, "huỷ khi đang chờ: không gửi thêm yêu cầu nào")
    }

    @Test
    fun translateReportsClassifiedErrorsLikeChat() {
        server.dispatcher = Replay(listOf(429 to """{"error":{"message":"rate limit"}}"""))
        val e = assertFailsWith<ChatApiError> { runBlocking { client().translate(translateCall(ApiSettings("k", "m", endpoint))) } }
        assertEquals("quota", e.kind)
        assertEquals(429, e.status)
    }
}
