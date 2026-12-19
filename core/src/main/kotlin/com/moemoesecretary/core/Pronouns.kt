package com.moemoesecretary.core

/**
 * Xưng hô khi dịch lời thoại (chỉ có ở Android; không có vector Python). Hàm thuần.
 *
 * Thứ tự ưu tiên của TỪNG trường (tàu tự xưng / tàu gọi người dùng): ghi đè riêng của tàu -> giá trị chung trong cài đặt -> mặc định
 * (tự xưng: [DEFAULT_SELF_PRONOUN]; gọi người dùng: `chat_user_name`). Hai trường độc lập: tàu chỉ ghi đè "tự xưng" thì "gọi người dùng" vẫn theo giá trị chung.
 */
public object Pronouns {
    /** Mẫu chọn nhanh cho ô "tàu tự xưng" (vẫn gõ tự do được). */
    public val SELF_PRESETS: List<String> = listOf("em", "tôi", "tớ", "ta", "mình")

    /** Mẫu chọn nhanh cho ô "tàu gọi người dùng". */
    public val USER_PRESETS: List<String> = listOf("anh", "chị", "cậu", "bạn", "chỉ huy")

    /** Làm sạch một từ xưng hô: gom mọi khoảng trắng (kể cả xuống dòng) thành MỘT dấu cách, cắt tối đa [Settings.PRONOUN_MAX] ký tự. */
    public fun clean(text: String): String =
        PyText.strip(PyText.takeCodePoints(PyText.splitWords(text).joinToString(" "), Settings.PRONOUN_MAX))

    /** Xưng hô riêng của [shipName]: khớp đúng khoá trước, rồi khớp không phân biệt hoa thường / dấu cách. null = tàu này không có ghi đè. */
    public fun overrideFor(settings: Settings, shipName: String): ShipPronouns? {
        val map = settings.translateShipPronouns
        if (map.isEmpty() || shipName.isBlank()) return null
        map[shipName]?.let { return it }
        val wanted = norm(shipName)
        if (wanted.isEmpty()) return null
        return map.entries.firstOrNull { norm(it.key) == wanted }?.value
    }

    /** Khoá thật sự đang dùng trong bản đồ ghi đè cho [shipName] (null nếu chưa có): để sửa / xoá đúng mục thay vì tạo mục trùng. */
    private fun keyFor(settings: Settings, shipName: String): String? {
        val map = settings.translateShipPronouns
        if (shipName in map) return shipName
        val wanted = norm(shipName)
        if (wanted.isEmpty()) return null
        return map.keys.firstOrNull { norm(it) == wanted }
    }

    /** Cặp xưng hô HIỆU LỰC để dịch lời thoại của [shipName]. */
    public fun resolve(settings: Settings, shipName: String): PronounPair {
        val o = overrideFor(settings, shipName)
        val self = clean(o?.self.orEmpty())
            .ifEmpty { clean(settings.translateSelfPronoun) }
            .ifEmpty { DEFAULT_SELF_PRONOUN }
        val user = clean(o?.user.orEmpty())
            .ifEmpty { clean(settings.translateUserPronoun) }
            .ifEmpty { PyText.strip(settings.chatUserName) } // tên người dùng giữ nguyên độ dài (tối đa 40 ký tự), không cắt như từ xưng hô
            .ifEmpty { DEFAULT_USER_NAME }
        return PronounPair(self, user)
    }

    /**
     * Đặt (hoặc xoá, khi [value] null / cả hai trường rỗng) ghi đè xưng hô của [shipName]; giá trị được làm sạch. Tàu đã có mục dưới
     * khoá viết khác hoa / thường thì sửa đúng mục đó. Vượt [Settings.PRONOUN_SHIPS_MAX] tàu thì không thêm mục mới.
     */
    public fun withOverride(settings: Settings, shipName: String, value: ShipPronouns?): Settings {
        val name = PyText.strip(shipName)
        if (name.isEmpty()) return settings
        val existing = keyFor(settings, name)
        val cleaned = value?.let { ShipPronouns(clean(it.self), clean(it.user)) }?.takeIf { it.self.isNotEmpty() || it.user.isNotEmpty() }
        val map = LinkedHashMap(settings.translateShipPronouns)
        if (cleaned == null) {
            if (existing == null) return settings
            map.remove(existing)
        } else {
            val key = existing ?: name
            if (existing == null && map.size >= Settings.PRONOUN_SHIPS_MAX) return settings
            map[key] = cleaned
        }
        return settings.copy(translateShipPronouns = map)
    }
}
