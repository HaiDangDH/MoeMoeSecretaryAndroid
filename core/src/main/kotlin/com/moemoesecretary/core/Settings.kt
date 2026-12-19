package com.moemoesecretary.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Vị trí điểm "chân" (giữa-đáy) của nhân vật, tính theo TỈ LỆ màn hình 0..1 (khôi phục được khi xoay / gập màn hình). */
@Serializable
public data class OverlayPosition(val x: Double, val y: Double)

public const val DEFAULT_SHIP: String = "Nagato"

/** Ngôn ngữ chữ lời thoại trên bong bóng (chỉ có ở Android): `en` = bản Anh của Wiki (mặc định), `vi` = bản dịch, `ja` = chữ Nhật. */
public const val DEFAULT_QUOTE_LANGUAGE: String = "en"

/** Nền màn hình decor (chỉ có ở Android): `default` | `user` (ảnh người dùng chọn) | `asset:<tên tệp>` (ảnh có sẵn trong app). Xem [DecorBackgrounds]. */
public const val DEFAULT_DECOR_BACKGROUND: String = "default"

/** Cặp xưng hô RIÊNG của một tàu (ghi đè xưng hô chung): [self] = tàu tự xưng, [user] = tàu gọi người dùng; rỗng = dùng giá trị chung. */
@Serializable
public data class ShipPronouns(val self: String = "", val user: String = "")
/**
 * Chatbot chỉ dùng chuẩn OpenAI `/chat/completions` (mọi dịch vụ tương thích: Gemini OpenAI-compat, OpenAI, Groq, OpenRouter...).
 * Mặc định là Gemini; danh sách nhà cung cấp và model mặc định của từng nhà nằm ở [ChatProviders].
 */
public const val DEFAULT_THEME_MODE: String = "system" // system | light | dark (chỉ có ở Android)
public const val DEFAULT_CHAT_PROVIDER: String = "gemini"
public const val DEFAULT_CHAT_MODEL: String = "gemini-3.5-flash-lite"
public const val DEFAULT_CHAT_ENDPOINT: String = "https://generativelanguage.googleapis.com/v1beta/openai"
public const val DEFAULT_CHAT_TEMPERATURE: Double = 0.9
public const val DEFAULT_CHAT_HISTORY_LIMIT: Int = 20
public const val DEFAULT_USER_NAME: String = "Chỉ huy"

/**
 * Cài đặt bất biến. Tên khoá JSON GIỮ NGUYÊN như config.yaml của bản Python; bỏ `hover_hotkey` và `always_on_top`,
 * thêm `overlay_position`. Dữ liệu theo từng nhân vật khoá bằng TÊN TÀU (đổi trang phục không mất điểm / quà / nhẫn).
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class Settings(
    @SerialName("ship_name") val shipName: String = DEFAULT_SHIP,
    @SerialName("skin_name") val skinName: String = "",
    val language: String = "vi",
    @SerialName("theme_mode") val themeMode: String = DEFAULT_THEME_MODE,
    val scale: Double = 1.0,
    val floating: Boolean = true,
    @SerialName("audio_volume") val audioVolume: Int = 50,
    @SerialName("skin_voice") val skinVoice: Boolean = true,
    val flipped: Boolean = false,
    val opacity: Double = 1.0,
    @SerialName("idle_voice_interval") val idleVoiceInterval: Int = 300,
    @SerialName("idle_voice_unit") val idleVoiceUnit: String = "min",
    @SerialName("interaction_counts") val interactionCounts: Map<String, Int> = emptyMap(),
    @SerialName("pending_gifts") val pendingGifts: Map<String, List<Int>> = emptyMap(),
    @SerialName("claimed_gifts") val claimedGifts: Map<String, List<Int>> = emptyMap(),
    @SerialName("oathed_characters") val oathedCharacters: List<String> = emptyList(),
    @SerialName("focus_last_seconds") val focusLastSeconds: Int = DEFAULT_FOCUS_SECONDS,
    @SerialName("chatbot_enabled") val chatbotEnabled: Boolean = false,
    @SerialName("chat_api_key") val chatApiKey: String = "",
    @SerialName("chat_provider") val chatProvider: String = DEFAULT_CHAT_PROVIDER, // gemini | openai | groq | openrouter | custom (xem ChatProviders)
    @SerialName("chat_user_name") val chatUserName: String = DEFAULT_USER_NAME,
    @SerialName("chat_model") val chatModel: String = DEFAULT_CHAT_MODEL,
    @SerialName("chat_endpoint") val chatEndpoint: String = DEFAULT_CHAT_ENDPOINT,
    @SerialName("chat_system_prompt") val chatSystemPrompt: String = "",
    @SerialName("chat_temperature") val chatTemperature: Double = DEFAULT_CHAT_TEMPERATURE,
    @SerialName("chat_history_limit") val chatHistoryLimit: Int = DEFAULT_CHAT_HISTORY_LIMIT,
    @SerialName("overlay_position") val overlayPosition: OverlayPosition? = null,
    // ---- chỉ có ở Android: ngôn ngữ lời thoại + xưng hô khi dịch (xem Pronouns / TranslationCache)
    @SerialName("quote_language") val quoteLanguage: String = DEFAULT_QUOTE_LANGUAGE, // en | vi | ja
    @SerialName("translate_self_pronoun") val translateSelfPronoun: String = DEFAULT_SELF_PRONOUN,
    @SerialName("translate_user_pronoun") val translateUserPronoun: String = "", // rỗng = dùng chat_user_name
    @SerialName("translate_ship_pronouns") val translateShipPronouns: Map<String, ShipPronouns> = emptyMap(), // khoá = tên tàu trên Wiki
    // ---- chỉ có ở Android: màn hình decor
    @SerialName("decor_background") val decorBackground: String = DEFAULT_DECOR_BACKGROUND, // default | user | asset:<tên tệp>
) {
    public companion object {
        public val THEME_MODES: List<String> = listOf("system", "light", "dark")
        public val QUOTE_LANGUAGES: List<String> = listOf("en", "vi", "ja")
        public const val PRONOUN_MAX: Int = 24
        public const val PRONOUN_SHIPS_MAX: Int = 200
        public const val SCALE_MIN: Double = 0.2
        public const val SCALE_MAX: Double = 3.0
        public const val OPACITY_MIN: Double = 0.1
        public const val OPACITY_MAX: Double = 1.0
        public const val IDLE_VOICE_MIN: Int = 10
        public const val IDLE_VOICE_MAX: Int = 86400
        public const val FOCUS_MIN: Int = TimeUtil.FOCUS_MIN
        public const val FOCUS_MAX: Int = TimeUtil.FOCUS_MAX
        public const val DEFAULT_FOCUS_SECONDS: Int = 25 * 60
        public const val USER_NAME_MAX: Int = 40
        public const val CHAT_MODEL_MAX: Int = 80
        public val SUPPORTED_LANGUAGES: List<String> = listOf("vi", "en")
        public val IDLE_UNITS: List<String> = listOf("min", "sec")
        public const val CHAT_TEMPERATURE_MIN: Double = 0.0
        public const val CHAT_TEMPERATURE_MAX: Double = 2.0
        public const val CHAT_HISTORY_MIN: Int = 2
        public const val CHAT_HISTORY_MAX: Int = 100
        public const val SYSTEM_PROMPT_MAX: Int = 2000

        /** Opacity ở mức trần khi Hover Mode (Android 12+ chỉ cho chạm xuyên qua khi alpha <= 0.8). */
        public const val HOVER_OPACITY_CAP: Double = 0.80

        private val CODEC: Json = Json { encodeDefaults = true; explicitNulls = true; ignoreUnknownKeys = true }

        /** Làm sạch một đối tượng JSON thô (đọc từ DataStore / tệp sao lưu): giá trị sai -> mặc định, kẹp phạm vi. */
        public fun sanitize(raw: JsonElement?): Settings = SettingsSanitizer.sanitize(raw)

        public fun decodeLenient(text: String): Settings = try {
            sanitize(Json.parseToJsonElement(text))
        } catch (e: Exception) {
            Settings()
        }

        public fun encode(settings: Settings): String = CODEC.encodeToString(serializer(), settings)

        public fun toJsonObject(settings: Settings): JsonObject = CODEC.encodeToJsonElement(serializer(), settings).jsonObject
    }

    /** Opacity thực sự dùng khi vẽ: bị kẹp 0.80 trong Hover Mode. */
    public fun effectiveOpacity(hover: Boolean): Double = if (hover) minOf(opacity, HOVER_OPACITY_CAP) else opacity

    public fun pointsOf(ship: String): Int = interactionCounts[ship] ?: 0
    public fun isOathed(ship: String): Boolean = oathedCharacters.any { PyText.casefold(it) == PyText.casefold(ship) }
}

internal object SettingsSanitizer {
    private val MODEL_RE = Regex("[A-Za-z0-9][A-Za-z0-9._:/\\-]*")

    private fun obj(raw: JsonElement?): JsonObject = raw as? JsonObject ?: JsonObject(emptyMap())

    /** `str(raw.get(key) or default)` rồi `.strip()`. */
    private fun strOr(e: JsonElement?, default: String): String =
        if (JsonCoerce.truthy(e)) PyText.strip(JsonCoerce.pyStr(e!!)) else default

    private fun round2(d: Double): Double = BigDecimal(d).setScale(2, RoundingMode.HALF_EVEN).toDouble()

    private fun countMap(e: JsonElement?): Map<String, Int> {
        val src = e as? JsonObject ?: return emptyMap()
        val out = LinkedHashMap<String, Int>()
        for ((k, v) in src) {
            val name = PyText.strip(k)
            val n = JsonCoerce.asInt(v, 0)
            if (name.isNotEmpty() && n > 0) out[name] = n
        }
        return out
    }

    private fun giftMap(e: JsonElement?): Map<String, List<Int>> {
        val src = e as? JsonObject ?: return emptyMap()
        val out = LinkedHashMap<String, List<Int>>()
        for ((k, v) in src) {
            val name = PyText.strip(k)
            val items: List<JsonElement> = if (v is JsonArray) v else listOf(v)
            val milestones = items.map { JsonCoerce.asInt(it, 0) }.filter { it > 0 }.toSortedSet().toList()
            if (name.isNotEmpty() && milestones.isNotEmpty()) out[name] = milestones
        }
        return out
    }

    /** Danh sách tên không rỗng, không trùng (không phân biệt hoa/thường), giữ thứ tự xuất hiện. */
    private fun nameList(e: JsonElement?): List<String> {
        val items: List<JsonElement> = when {
            e is JsonPrimitive && e !is JsonNull && e.isString -> listOf(e)
            e is JsonArray -> e
            else -> return emptyList()
        }
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        for (item in items) {
            val name = if (item is JsonNull) "" else PyText.strip(JsonCoerce.pyStr(item))
            if (name.isNotEmpty() && seen.add(PyText.casefold(name))) out.add(name)
        }
        return out
    }

    private fun apiKey(e: JsonElement?): String {
        if (JsonCoerce.isNull(e)) return ""
        val joined = JsonCoerce.pyStr(e!!).filterNot { PyText.isSpace(it) }
        return joined.trim('"', '\'')
    }

    private fun userName(e: JsonElement?): String {
        val collapsed = if (JsonCoerce.isNull(e)) "" else PyText.splitWords(JsonCoerce.pyStr(e!!)).joinToString(" ")
        val cut = PyText.strip(PyText.takeCodePoints(collapsed, Settings.USER_NAME_MAX))
        return cut.ifEmpty { DEFAULT_USER_NAME }
    }

    /** Model hợp lệ, hoặc [fallback] (model mặc định của nhà cung cấp đang chọn). */
    private fun model(e: JsonElement?, fallback: String): String {
        val m = if (JsonCoerce.isNull(e)) "" else PyText.strip(JsonCoerce.pyStr(e!!))
        return if (m.isNotEmpty() && PyText.codePointLength(m) <= Settings.CHAT_MODEL_MAX && MODEL_RE.matches(m)) m else fallback
    }

    /** Chỉ nhận địa chỉ https (API Key không bao giờ được gửi dạng chữ rõ); sai -> rỗng (người gọi thay bằng mặc định). */
    private fun endpoint(e: JsonElement?): String {
        val url = if (JsonCoerce.isNull(e)) "" else PyText.strip(JsonCoerce.pyStr(e!!)).trimEnd('/')
        val ok = url.lowercase(Locale.ROOT).startsWith("https://") && url.length > "https://".length && !url.contains(' ')
        return if (ok) url else ""
    }

    /** Persona / chỉ dẫn riêng của người dùng: chuẩn hoá xuống dòng, bỏ khoảng trắng hai đầu, tối đa 2000 ký tự. */
    private fun systemPrompt(e: JsonElement?): String {
        val raw = if (JsonCoerce.isNull(e)) "" else JsonCoerce.pyStr(e!!)
        val text = PyText.strip(raw.replace("\r\n", "\n").replace("\r", "\n"))
        return PyText.strip(PyText.takeCodePoints(text, Settings.SYSTEM_PROMPT_MAX))
    }

    /** Một từ xưng hô: không phải chuỗi -> rỗng; gom mọi khoảng trắng (kể cả xuống dòng) thành một dấu cách, cắt còn tối đa 24 ký tự. */
    private fun pronoun(e: JsonElement?): String {
        val p = e as? JsonPrimitive ?: return ""
        if (p is JsonNull || !p.isString) return ""
        return Pronouns.clean(p.content)
    }

    /** Xưng hô riêng theo tàu: khoá cắt khoảng trắng; mục không phải đối tượng / có hai trường rỗng / khoá rỗng bị bỏ; tối đa 200 tàu. */
    private fun shipPronouns(e: JsonElement?): Map<String, ShipPronouns> {
        val src = e as? JsonObject ?: return emptyMap()
        val out = LinkedHashMap<String, ShipPronouns>()
        for ((k, v) in src) {
            val name = PyText.strip(k)
            val o = v as? JsonObject ?: continue
            if (name.isEmpty()) continue
            val pair = ShipPronouns(pronoun(o["self"]), pronoun(o["user"]))
            if (pair.self.isEmpty() && pair.user.isEmpty()) continue
            if (out.size >= Settings.PRONOUN_SHIPS_MAX && name !in out) continue
            out[name] = pair
        }
        return out
    }

    /** Nền decor: không phải chuỗi -> mặc định; chuỗi thì chuẩn hoá theo [DecorBackgrounds.normalize] (giá trị lạ -> mặc định). */
    private fun decorBackground(e: JsonElement?): String {
        val p = e as? JsonPrimitive ?: return DEFAULT_DECOR_BACKGROUND
        if (p is JsonNull || !p.isString) return DEFAULT_DECOR_BACKGROUND
        return DecorBackgrounds.normalize(p.content)
    }

    private fun position(e: JsonElement?): OverlayPosition? {
        val o = e as? JsonObject ?: return null
        val x = JsonCoerce.asFloat(o["x"], Double.NaN)
        val y = JsonCoerce.asFloat(o["y"], Double.NaN)
        if (x.isNaN() || y.isNaN()) return null
        return OverlayPosition(x.coerceIn(0.0, 1.0), y.coerceIn(0.0, 1.0))
    }

    fun sanitize(rawElement: JsonElement?): Settings {
        val raw = obj(rawElement)
        val d = Settings()

        val ship = strOr(raw["ship_name"], d.shipName).ifEmpty { d.shipName }
        var lang = strOr(raw["language"], d.language).lowercase(Locale.ROOT)
        if (lang !in Settings.SUPPORTED_LANGUAGES) lang = d.language

        var theme = strOr(raw["theme_mode"], d.themeMode).lowercase(Locale.ROOT)
        if (theme !in Settings.THEME_MODES) theme = d.themeMode

        var quoteLang = strOr(raw["quote_language"], d.quoteLanguage).lowercase(Locale.ROOT)
        if (quoteLang !in Settings.QUOTE_LANGUAGES) quoteLang = d.quoteLanguage

        val skinEl = raw["skin_name"]
        val skin = if (JsonCoerce.isNull(skinEl)) d.skinName else PyText.strip(JsonCoerce.pyStr(skinEl!!))

        val scale = JsonCoerce.asFloat(raw["scale"], d.scale).coerceIn(Settings.SCALE_MIN, Settings.SCALE_MAX)
        val volume = JsonCoerce.asInt(raw["audio_volume"], d.audioVolume).coerceIn(0, 100)
        val opacity = round2(JsonCoerce.asFloat(raw["opacity"], d.opacity).coerceIn(Settings.OPACITY_MIN, Settings.OPACITY_MAX))

        var idle = JsonCoerce.asInt(raw["idle_voice_interval"], d.idleVoiceInterval)
        idle = if (idle <= 0) 0 else idle.coerceIn(Settings.IDLE_VOICE_MIN, Settings.IDLE_VOICE_MAX)
        var unit = strOr(raw["idle_voice_unit"], "").lowercase(Locale.ROOT)
        if (unit !in Settings.IDLE_UNITS) unit = if (idle % 60 == 0) "min" else "sec"

        val temperature = round2(
            JsonCoerce.asFloat(raw["chat_temperature"], d.chatTemperature).coerceIn(Settings.CHAT_TEMPERATURE_MIN, Settings.CHAT_TEMPERATURE_MAX),
        )
        // nhà cung cấp + địa chỉ: có sẵn mà địa chỉ khác -> "custom"; không rõ nhà cung cấp -> đoán theo địa chỉ (xem ChatProviders.resolve)
        val (resolvedProvider, resolvedEndpoint) = ChatProviders.resolve(strOr(raw["chat_provider"], "").lowercase(Locale.ROOT), endpoint(raw["chat_endpoint"]))
        val historyLimit = JsonCoerce.asInt(raw["chat_history_limit"], d.chatHistoryLimit).coerceIn(Settings.CHAT_HISTORY_MIN, Settings.CHAT_HISTORY_MAX)

        return Settings(
            shipName = ship,
            skinName = skin,
            language = lang,
            themeMode = theme,
            scale = scale,
            floating = JsonCoerce.asBool(raw["floating"], d.floating),
            audioVolume = volume,
            skinVoice = JsonCoerce.asBool(raw["skin_voice"], d.skinVoice),
            flipped = JsonCoerce.asBool(raw["flipped"], d.flipped),
            opacity = opacity,
            idleVoiceInterval = idle,
            idleVoiceUnit = unit,
            interactionCounts = countMap(raw["interaction_counts"]),
            pendingGifts = giftMap(raw["pending_gifts"]),
            claimedGifts = giftMap(raw["claimed_gifts"]),
            oathedCharacters = nameList(raw["oathed_characters"]),
            focusLastSeconds = JsonCoerce.asInt(raw["focus_last_seconds"], d.focusLastSeconds)
                .coerceIn(Settings.FOCUS_MIN, Settings.FOCUS_MAX),
            chatbotEnabled = JsonCoerce.asBool(raw["chatbot_enabled"], d.chatbotEnabled),
            chatApiKey = apiKey(raw["chat_api_key"]),
            chatUserName = userName(raw["chat_user_name"]),
            chatProvider = resolvedProvider,
            chatModel = model(raw["chat_model"], ChatProviders.defaultModel(resolvedProvider)),
            chatEndpoint = resolvedEndpoint,
            chatSystemPrompt = systemPrompt(raw["chat_system_prompt"]),
            chatTemperature = temperature,
            chatHistoryLimit = historyLimit,
            overlayPosition = position(raw["overlay_position"]),
            quoteLanguage = quoteLang,
            translateSelfPronoun = pronoun(raw["translate_self_pronoun"]).ifEmpty { d.translateSelfPronoun },
            translateUserPronoun = pronoun(raw["translate_user_pronoun"]),
            translateShipPronouns = shipPronouns(raw["translate_ship_pronouns"]),
            decorBackground = decorBackground(raw["decor_background"]),
        )
    }
}
