package com.moemoesecretary.core

/**
 * Chữ của một lời thoại theo ngôn ngữ hiển thị (khoá `quote_language`): hàm thuần dùng ở MỌI nơi hiện chữ lời thoại.
 * Thời gian hiện bong bóng tính theo chính chữ này (host truyền chuỗi đã chọn vào bong bóng).
 */
public object QuoteDisplay {
    /**
     * `vi`: bản dịch [vi] (từ [TranslationLookup.viFor]), thiếu / rỗng thì rơi về tiếng Anh. `ja`: [Quote.textJa], thiếu / rỗng thì rơi về tiếng Anh.
     * Mọi giá trị khác (`en`, lạ): [Quote.text] như trước nay.
     */
    public fun displayText(quote: Quote, language: String, vi: String?): String = when (language) {
        "vi" -> vi?.takeIf { it.isNotBlank() } ?: quote.text
        "ja" -> quote.textJa?.takeIf { it.isNotBlank() } ?: quote.text
        else -> quote.text
    }
}
