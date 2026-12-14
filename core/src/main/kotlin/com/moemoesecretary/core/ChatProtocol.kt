package com.moemoesecretary.core

import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Lỗi gọi API đã PHÂN LOẠI: [kind] = no_key | bad_key | quota | quota_day | network | timeout | model | server | blocked | empty | region | endpoint | generic. */
public class ChatApiError(
    public val kind: String,
    public val detail: String = "",
    public val status: Int = 0,
    public val model: String = "",
) : Exception(if (detail.isNotEmpty()) "$kind: $detail" else kind)

public object ChatErrorKinds {
    public val ALL: List<String> = listOf(
        "no_key", "bad_key", "quota", "quota_day", "network", "timeout", "model", "server", "blocked", "empty", "region", "endpoint", "generic",
    )
}

/** Cấu hình gọi API (chuẩn OpenAI `/chat/completions`: OpenAI, Groq, OpenRouter, Gemini OpenAI-compat...). */
public data class ApiSettings(
    val apiKey: String = "",
    val model: String = DEFAULT_CHAT_MODEL,
    val endpoint: String = DEFAULT_CHAT_ENDPOINT, // địa chỉ gốc https, ví dụ https://api.groq.com/openai/v1
    val temperature: Double = DEFAULT_CHAT_TEMPERATURE,
) {
    public companion object {
        public fun from(s: Settings): ApiSettings = ApiSettings(s.chatApiKey, s.chatModel, s.chatEndpoint, s.chatTemperature)
    }
}

public data class ChatRequest(val url: String, val headers: Map<String, String>, val payload: JsonObject)

public data class HttpReply(val status: Int, val body: String)

/** Lớp mạng: :data cài bằng OkHttp. Phải ném [ChatApiError] kind "timeout" / "network" khi lỗi truyền tải. KHÔNG tự theo chuyển hướng. */
public fun interface ChatTransport {
    public fun post(url: String, headers: Map<String, String>, body: String): HttpReply
}

/** Dựng yêu cầu / phân tích phản hồi / phân loại lỗi cho API tương thích OpenAI. */
public object ChatProtocol {
    public fun openaiRequest(
        s: ApiSettings,
        parts: List<String>,
        turns: List<Pair<String, String>>,
        maxTokens: Int,
        temperature: Double = s.temperature,
    ): ChatRequest {
        val base = PyText.strip(s.endpoint).trimEnd('/')
        if (!base.lowercase(Locale.ROOT).startsWith("https://")) throw ChatApiError("endpoint", "chat_endpoint phải là địa chỉ https")
        val url = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        val messages = buildJsonArray {
            add(buildJsonObject { put("role", "system"); put("content", parts.joinToString("\n\n")) })
            for ((role, text) in turns) {
                add(buildJsonObject { put("role", if (role == ROLE_ASSISTANT) "assistant" else "user"); put("content", text) })
            }
        }
        val payload = buildJsonObject {
            put("model", s.model)
            put("messages", messages)
            put("temperature", temperature)
            put("max_tokens", maxTokens)
        }
        val headers = linkedMapOf("Content-Type" to "application/json", "Authorization" to "Bearer ${s.apiKey}")
        return ChatRequest(url, headers, payload)
    }

    private fun strOrEmpty(e: JsonElement?): String = (e as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""

    public fun parseOpenai(data: JsonObject): String {
        val choices = data["choices"] as? JsonArray
        val first = choices?.firstOrNull() as? JsonObject
        if (choices == null || choices.isEmpty() || first == null) throw ChatApiError("empty", "không có choices")
        val rawContent = (first["message"] as? JsonObject)?.get("content")
        val content: String? = when (rawContent) {
            is JsonArray -> rawContent.filterIsInstance<JsonObject>().joinToString("") { strOrEmpty(it["text"]) }
            is JsonPrimitive -> if (rawContent !is JsonNull && rawContent.isString) rawContent.content else null
            else -> null
        }
        val finish = (first["finish_reason"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (finish == "content_filter" && PyText.strip(content ?: "").isEmpty()) throw ChatApiError("blocked", "content_filter")
        return content ?: ""
    }

    private fun errorDetail(body: String): String = try {
        val el = Json.parseToJsonElement(body)
        if (el !is JsonObject) throw IllegalArgumentException("not an object")
        val err = el["error"]
        val text = if (err is JsonObject) JsonCoerce.pyStr(err["message"] ?: JsonPrimitive("")) else if (err == null) "None" else JsonCoerce.pyStr(err)
        PyText.takeCodePoints(text, 200)
    } catch (e: Exception) {
        PyText.takeCodePoints(body, 120)
    }

    /** Phân loại lỗi HTTP: region / bad_key / model / quota(_day) / server / generic. */
    public fun httpError(status: Int, body: String, model: String): ChatApiError {
        val low = body.lowercase(Locale.ROOT)
        val detail = errorDetail(body)
        val kind = when {
            "location is not supported" in low || "not available in your" in low -> "region"
            status == 401 || "api key not valid" in low || "api_key_invalid" in low || "invalid api key" in low -> "bad_key"
            status == 403 -> "bad_key"
            status == 404 -> "model"
            status == 429 -> if (listOf("perday", "per day", "daily").any { it in low }) "quota_day" else "quota"
            status >= 500 -> "server"
            else -> "generic"
        }
        return ChatApiError(kind, detail, status, model)
    }

    /**
     * Một lượt gọi API (chạy ở luồng NỀN / coroutine IO). Trả về văn bản thô; lỗi -> [ChatApiError].
     * Tự thử lại đúng MỘT lần khi máy chủ quá tải (500/502/503/504). [cancel] được hỏi trước mỗi lần gửi
     * (đóng khung chat / đổi nhân vật / dừng service).
     */
    public fun generate(
        settings: ApiSettings,
        parts: List<String>,
        turns: List<Pair<String, String>>,
        transport: ChatTransport,
        maxTokens: Int = ChatLimits.CHAT_TOKENS,
        temperature: Double = settings.temperature,
        allowEmpty: Boolean = false,
        cancel: (() -> Boolean)? = null,
        sleepMs: (Long) -> Unit = { Thread.sleep(it) },
    ): String {
        if (PyText.strip(settings.apiKey).isEmpty()) throw ChatApiError("no_key")
        val request = openaiRequest(settings, parts, turns, maxTokens, temperature)
        var retriedServer = false
        while (true) {
            if (cancel != null && cancel()) throw ChatApiError("network", "đang thoát ứng dụng")
            val reply = transport.post(request.url, request.headers, request.payload.toString())
            if (reply.status == 200) {
                val text = try {
                    val data = Json.parseToJsonElement(reply.body) as? JsonObject ?: throw IllegalArgumentException("not an object")
                    parseOpenai(data)
                } catch (e: ChatApiError) {
                    throw e
                } catch (e: Exception) {
                    throw ChatApiError("empty", "phản hồi không phải JSON")
                }
                if (PyText.strip(text).isEmpty() && !allowEmpty) throw ChatApiError("empty", "không có nội dung")
                return text
            }
            if (reply.status in intArrayOf(500, 502, 503, 504) && !retriedServer) {
                retriedServer = true
                sleepMs(1000L)
                continue
            }
            throw httpError(reply.status, reply.body, settings.model)
        }
    }

    /** Nút "Kiểm tra kết nối API": gửi yêu cầu nhỏ nhất; thành công khi máy chủ trả 200 (kể cả nội dung rỗng). */
    public fun checkConnection(
        settings: ApiSettings,
        transport: ChatTransport,
        cancel: (() -> Boolean)? = null,
        sleepMs: (Long) -> Unit = { Thread.sleep(it) },
    ) {
        generate(
            settings, listOf(ChatLimits.CHECK_SYSTEM), listOf(ROLE_USER to ChatLimits.CHECK_USER), transport,
            maxTokens = ChatLimits.CHECK_TOKENS, temperature = ChatLimits.CHECK_TEMPERATURE, allowEmpty = true, cancel = cancel, sleepMs = sleepMs,
        )
    }
}
