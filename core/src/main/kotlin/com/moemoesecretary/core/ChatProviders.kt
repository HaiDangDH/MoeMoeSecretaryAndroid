package com.moemoesecretary.core

import java.util.Locale

/**
 * Nhà cung cấp chat (khoá JSON `chat_provider`; cùng tên với khoá của bản Python nhưng ngữ nghĩa theo đặc tả Android). Mọi nhà đều dùng
 * giao thức OpenAI `/chat/completions`; chỉ "custom" mới cho nhập địa chỉ. Mỗi nhà có sẵn địa chỉ + model mặc định.
 */
public object ChatProviders {
    public data class Provider(val id: String, val endpoint: String, val defaultModel: String)

    public const val CUSTOM: String = "custom"
    public const val CUSTOM_DEFAULT_MODEL: String = "gpt-4o-mini"

    public val PRESETS: List<Provider> = listOf(
        Provider("gemini", DEFAULT_CHAT_ENDPOINT, DEFAULT_CHAT_MODEL),
        Provider("openai", "https://api.openai.com/v1", "gpt-4o-mini"),
        Provider("groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
        Provider("openrouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini"),
    )

    /** Thứ tự hiện trong danh sách chọn: các nhà có sẵn rồi "custom". */
    public val IDS: List<String> = PRESETS.map { it.id } + CUSTOM

    public fun preset(id: String): Provider? = PRESETS.firstOrNull { it.id == id }

    public fun defaultModel(id: String): String = preset(id)?.defaultModel ?: CUSTOM_DEFAULT_MODEL

    private fun same(a: String, b: String): Boolean = a.trimEnd('/').lowercase(Locale.ROOT) == b.trimEnd('/').lowercase(Locale.ROOT)

    /**
     * (nhà cung cấp, địa chỉ) sau khi làm sạch. [endpoint] đã qua bộ lọc https ("" = thiếu / sai).
     * Nhà có sẵn mà địa chỉ khác địa chỉ của nó -> "custom" (giữ địa chỉ của người dùng); không rõ nhà -> đoán theo địa chỉ; không có gì -> mặc định.
     */
    public fun resolve(provider: String, endpoint: String): Pair<String, String> {
        val preset = preset(provider)
        return when {
            preset != null -> if (endpoint.isEmpty() || same(endpoint, preset.endpoint)) preset.id to preset.endpoint else CUSTOM to endpoint
            provider == CUSTOM && endpoint.isNotEmpty() -> CUSTOM to endpoint
            endpoint.isEmpty() || provider == CUSTOM -> DEFAULT_CHAT_PROVIDER to DEFAULT_CHAT_ENDPOINT
            else -> PRESETS.firstOrNull { same(endpoint, it.endpoint) }?.let { it.id to it.endpoint } ?: (CUSTOM to endpoint)
        }
    }

    /**
     * Đổi nhà cung cấp trong màn hình cài đặt: nhà có sẵn -> địa chỉ + model mặc định của nhà đó; "custom" -> giữ địa chỉ / model hiện có để người dùng sửa.
     * (Chỉ dùng để tính giá trị xem trước; giá trị lưu vẫn đi qua [Settings.sanitize].)
     */
    public fun switchTo(s: Settings, id: String): Settings {
        val preset = preset(id) ?: return s.copy(chatProvider = CUSTOM)
        return s.copy(chatProvider = preset.id, chatEndpoint = preset.endpoint, chatModel = preset.defaultModel)
    }

    /** Địa chỉ tuỳ chỉnh hợp lệ (https, không khoảng trắng): dùng để báo lỗi trước khi lưu thay vì lặng lẽ quay về mặc định. */
    public fun isValidEndpoint(url: String): Boolean {
        val t = PyText.strip(url).trimEnd('/')
        return t.lowercase(Locale.ROOT).startsWith("https://") && t.length > "https://".length && !t.contains(' ')
    }
}
