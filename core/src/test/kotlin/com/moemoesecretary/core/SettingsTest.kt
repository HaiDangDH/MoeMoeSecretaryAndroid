package com.moemoesecretary.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

class SettingsTest {
    /** JSON của Settings bỏ `overlay_position` (chỉ có ở Android, Python không có). */
    private fun pythonShaped(s: Settings): JsonObject = JsonObject(Settings.toJsonObject(s).filterKeys { it != "overlay_position" })

    @Test
    fun constants() {
        val c = Golden.obj("settings", "constants")
        assertEquals(c.getValue("scale").doubles(), listOf(Settings.SCALE_MIN, Settings.SCALE_MAX))
        assertEquals(c.getValue("opacity").doubles(), listOf(Settings.OPACITY_MIN, Settings.OPACITY_MAX))
        assertEquals(c.getValue("idle_voice").ints(), listOf(Settings.IDLE_VOICE_MIN, Settings.IDLE_VOICE_MAX))
        assertEquals(c.getValue("focus").ints(), listOf(Settings.FOCUS_MIN, Settings.FOCUS_MAX))
        assertEquals(c.getValue("default_focus_seconds").i(), Settings.DEFAULT_FOCUS_SECONDS)
        assertEquals(c.getValue("default_ship").s(), DEFAULT_SHIP)
        assertEquals(c.getValue("default_chat_model").s(), DEFAULT_CHAT_MODEL)
        assertEquals(c.getValue("default_user_name").s(), DEFAULT_USER_NAME)
        assertEquals(c.getValue("user_name_max").i(), Settings.USER_NAME_MAX)
        assertEquals(c.getValue("chat_model_max").i(), Settings.CHAT_MODEL_MAX)
        assertEquals(c.getValue("languages").strings(), Settings.SUPPORTED_LANGUAGES)
        assertEquals(c.getValue("idle_units").strings(), Settings.IDLE_UNITS)
        assertEquals(c.getValue("default_chat_endpoint").s(), DEFAULT_CHAT_ENDPOINT)
        assertEquals(c.getValue("default_chat_provider").s(), DEFAULT_CHAT_PROVIDER)
        assertEquals(c.getValue("default_theme_mode").s(), DEFAULT_THEME_MODE)
        assertEquals(c.getValue("theme_modes").strings(), Settings.THEME_MODES)
        assertEquals(c.getValue("custom_default_model").s(), ChatProviders.CUSTOM_DEFAULT_MODEL)
        val providers = c.getValue("providers").jsonObject
        assertEquals(providers.keys.toList(), ChatProviders.PRESETS.map { it.id }, "cùng danh sách và thứ tự nhà cung cấp")
        for ((id, v) in providers) {
            assertEquals(v.jsonObject.getValue("endpoint").s(), ChatProviders.preset(id)!!.endpoint, id)
            assertEquals(v.jsonObject.getValue("default_model").s(), ChatProviders.preset(id)!!.defaultModel, id)
        }
        assertEquals(c.getValue("chat_temperature").doubles(), listOf(Settings.CHAT_TEMPERATURE_MIN, Settings.CHAT_TEMPERATURE_MAX))
        assertEquals(c.getValue("default_chat_temperature").d(), DEFAULT_CHAT_TEMPERATURE)
        assertEquals(c.getValue("chat_history_limit").ints(), listOf(Settings.CHAT_HISTORY_MIN, Settings.CHAT_HISTORY_MAX))
        assertEquals(c.getValue("default_chat_history_limit").i(), DEFAULT_CHAT_HISTORY_LIMIT)
        assertEquals(c.getValue("chat_system_prompt_max").i(), Settings.SYSTEM_PROMPT_MAX)
    }

    @Test
    fun defaultsMatchPython() {
        assertJsonEquals(Golden.obj("settings", "defaults"), pythonShaped(Settings()))
    }

    @Test
    fun sanitizeMatchesPythonForEveryCase() {
        for (case in Golden.arr("settings", "sanitize")) {
            val o = case.jsonObject
            val id = o.getValue("id").s()
            val actual = pythonShaped(Settings.sanitize(o.getValue("raw")))
            assertJsonEquals(o.getValue("expected"), actual, "ca '$id'")
        }
    }

    @Test
    fun sanitizeIsIdempotent() {
        for (case in Golden.arr("settings", "sanitize")) {
            val once = Settings.sanitize(case.jsonObject.getValue("raw"))
            val twice = Settings.sanitize(Settings.toJsonObject(once))
            assertEquals(once, twice, "ca '${case.jsonObject.getValue("id").s()}'")
        }
    }

    @Test
    fun androidOnlyOverlayPosition() {
        assertNull(Settings.sanitize(JsonNull).overlayPosition)
        val ok = Settings.sanitize(buildJsonObject { put("overlay_position", buildJsonObject { put("x", 1.7); put("y", -0.2) }) })
        assertEquals(OverlayPosition(1.0, 0.0), ok.overlayPosition)
        val bad = Settings.sanitize(buildJsonObject { put("overlay_position", buildJsonObject { put("x", "abc") }) })
        assertNull(bad.overlayPosition)
    }

    @Test
    fun chatSettingsFeedTheApiClient() {
        val s = Settings.sanitize(buildJsonObject {
            put("chat_api_key", " sk-123 "); put("chat_model", "llama-3.3-70b"); put("chat_endpoint", "https://api.groq.com/openai/v1/")
            put("chat_temperature", 0.7)
        })
        assertEquals(ApiSettings("sk-123", "llama-3.3-70b", "https://api.groq.com/openai/v1", 0.7), ApiSettings.from(s))
        val json = Settings.toJsonObject(Settings())
        assertTrue("chat_voice" !in json && "hover_hotkey" !in json && "always_on_top" !in json)
        assertEquals("gemini", json.getValue("chat_provider").s(), "chat_provider vẫn được lưu (mặc định Gemini)")
    }

    @Test
    fun chatProviderRulesAndSwitching() {
        // đổi sang nhà có sẵn: địa chỉ + model mặc định đi theo
        val groq = ChatProviders.switchTo(Settings(chatApiKey = "k"), "groq")
        assertEquals(Triple("groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"), Triple(groq.chatProvider, groq.chatEndpoint, groq.chatModel))
        assertEquals("k", groq.chatApiKey)
        assertEquals(groq, Settings.decodeLenient(Settings.encode(groq)), "giá trị đã đổi đứng vững qua bộ làm sạch")
        // sang "custom": giữ địa chỉ và model hiện có để người dùng sửa
        val custom = ChatProviders.switchTo(groq, "custom")
        assertEquals(Triple("custom", groq.chatEndpoint, groq.chatModel), Triple(custom.chatProvider, custom.chatEndpoint, custom.chatModel))
        assertEquals("custom", Settings.decodeLenient(Settings.encode(custom)).chatProvider, "custom với địa chỉ hợp lệ vẫn là custom")
        // mặc định mới: Gemini
        assertEquals(Triple("gemini", "gemini-3.5-flash-lite", "https://generativelanguage.googleapis.com/v1beta/openai"), Triple(Settings().chatProvider, Settings().chatModel, Settings().chatEndpoint))
        // địa chỉ tuỳ chỉnh: chỉ https
        assertTrue(ChatProviders.isValidEndpoint(" https://my.proxy/v1/ "))
        assertFalse(ChatProviders.isValidEndpoint("http://my.proxy/v1"))
        assertFalse(ChatProviders.isValidEndpoint("https://"))
        assertFalse(ChatProviders.isValidEndpoint("https://a b"))
    }

    @Test
    fun hoverOpacityIsCappedAtEightyPercent() {
        assertEquals(0.8, Settings(opacity = 1.0).effectiveOpacity(hover = true))
        assertEquals(0.5, Settings(opacity = 0.5).effectiveOpacity(hover = true))
        assertEquals(1.0, Settings(opacity = 1.0).effectiveOpacity(hover = false))
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val s = Settings(shipName = "Saint Louis", interactionCounts = mapOf("Saint Louis" to 77), pendingGifts = mapOf("Saint Louis" to listOf(1000)))
        assertEquals(s, Settings.decodeLenient(Settings.encode(s)))
        assertEquals(Settings(), Settings.decodeLenient("không phải json"))
        assertTrue(Settings(oathedCharacters = listOf("Nagato")).isOathed("NAGATO"))
    }
}
