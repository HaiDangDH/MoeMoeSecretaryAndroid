package com.moemoesecretary.core

import kotlin.test.Test
import kotlin.test.assertEquals

class QuoteDisplayTest {
    private val full = Quote("Login", "Welcome back.", "Default", null, "おかえり")
    private val noJa = Quote("Login", "Welcome back.", "Default", null, null)

    @Test
    fun englishIsTheQuoteTextAsBefore() {
        assertEquals("Welcome back.", QuoteDisplay.displayText(full, "en", "Chào mừng"))
        assertEquals("Welcome back.", QuoteDisplay.displayText(full, "en", null))
    }

    @Test
    fun unknownLanguageBehavesLikeEnglish() {
        assertEquals("Welcome back.", QuoteDisplay.displayText(full, "fr", "Chào mừng"))
        assertEquals("Welcome back.", QuoteDisplay.displayText(full, "", null))
    }

    @Test
    fun vietnameseUsesTheTranslationAndFallsBackToEnglish() {
        assertEquals("Chào mừng về nhà.", QuoteDisplay.displayText(full, "vi", "Chào mừng về nhà."))
        assertEquals("Welcome back.", QuoteDisplay.displayText(full, "vi", null))
        assertEquals("Welcome back.", QuoteDisplay.displayText(full, "vi", ""))
        assertEquals("Welcome back.", QuoteDisplay.displayText(full, "vi", "  \n"))
        assertEquals("Chào", QuoteDisplay.displayText(noJa, "vi", "Chào"), "bản dịch có sẵn vẫn dùng dù không còn chữ Nhật")
    }

    @Test
    fun japaneseUsesTextJaAndFallsBackToEnglish() {
        assertEquals("おかえり", QuoteDisplay.displayText(full, "ja", "Chào mừng"))
        assertEquals("Welcome back.", QuoteDisplay.displayText(noJa, "ja", null))
        assertEquals("Welcome back.", QuoteDisplay.displayText(full.copy(textJa = " "), "ja", null))
        assertEquals("Welcome back.", QuoteDisplay.displayText(full.copy(textJa = ""), "ja", null))
    }
}
