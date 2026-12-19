package com.moemoesecretary.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Phiên bản lược đồ cache (2: Skin.aliases; 3: Quote.textJa — chữ Nhật từ trang Quotes). */
public const val SCHEMA_VERSION: Int = 3

/** Từ lược đồ này trở đi ship.json đã được ghép chữ Nhật (hoặc đã xác nhận trang Quotes không có). Nhỏ hơn thì cần tải lại trang Quotes MỘT lần. */
public const val JAPANESE_SCHEMA_VERSION: Int = 3

@Serializable
public data class Skin(
    val name: String,
    @SerialName("image_url") val imageUrl: String,
    val aliases: List<String> = emptyList(),
)

@Serializable
public data class Quote(
    val event: String,
    val text: String,
    val skin: String = "Default",
    @SerialName("audio_url") val audioUrl: String? = null,
    /** Lời thoại tiếng Nhật (nhóm "Japanese Server" của trang Quotes, khớp giọng đọc JP). Vắng / null = chưa có. */
    @SerialName("text_ja") val textJa: String? = null,
)

@Serializable
public data class ShipData(
    val name: String,
    @SerialName("wiki_title") val wikiTitle: String,
    val skins: List<Skin> = emptyList(),
    val quotes: List<Quote> = emptyList(),
    val version: Int = SCHEMA_VERSION,
)

/** Chuẩn hoá tên để so khớp: casefold rồi bỏ mọi ký tự không phải chữ/số (kể cả `_`). */
public fun norm(text: String): String {
    val folded = PyText.casefold(text)
    val sb = StringBuilder(folded.length)
    var i = 0
    while (i < folded.length) {
        val cp = folded.codePointAt(i)
        if (PyText.isAlnum(cp)) sb.appendCodePoint(cp)
        i += Character.charCount(cp)
    }
    return sb.toString()
}

public fun isDefaultName(name: String): Boolean {
    val n = norm(name)
    return n == "default" || n == "defaultskin" || n == "" || n.startsWith("default")
}
