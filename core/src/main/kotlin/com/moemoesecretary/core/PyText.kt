package com.moemoesecretary.core

import java.util.Locale

/**
 * Tiện ích chuỗi khớp ngữ nghĩa của Python `str` (casefold, `\w`, `strip`, `split`) để các luật nhận diện
 * cho CÙNG kết quả với bản Python (đã kiểm chứng bằng golden_vectors.json).
 */
public object PyText {
    /** Python `str.casefold()` (xấp xỉ rất sát: upper -> lower, cộng ς -> σ). */
    fun casefold(s: String): String =
        s.uppercase(Locale.ROOT).lowercase(Locale.ROOT).replace('ς', 'σ')

    /** Ký tự "chữ/số" theo Python `str.isalnum()` (không tính dấu gạch dưới). */
    fun isAlnum(cp: Int): Boolean {
        if (Character.isLetter(cp)) return true
        return when (Character.getType(cp)) {
            Character.DECIMAL_DIGIT_NUMBER.toInt(),
            Character.LETTER_NUMBER.toInt(),
            Character.OTHER_NUMBER.toInt() -> true
            else -> false
        }
    }

    /** Python `str.isspace()` cho một ký tự. */
    fun isSpace(c: Char): Boolean = c.isWhitespace() || c == '\u0085'

    fun strip(s: String): String = s.trim { isSpace(it) }

    fun rstrip(s: String): String = s.trimEnd { isSpace(it) }

    /** Python `str.split()` không đối số: tách theo khoảng trắng, bỏ phần rỗng. */
    fun splitWords(s: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (c in s) {
            if (isSpace(c)) {
                if (sb.isNotEmpty()) { out.add(sb.toString()); sb.setLength(0) }
            } else sb.append(c)
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }

    /** `re.findall(r"[^\W_]+", text)`: các đoạn liên tiếp gồm chữ/số. */
    fun alnumRuns(text: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (isAlnum(cp)) sb.appendCodePoint(cp)
            else if (sb.isNotEmpty()) { out.add(sb.toString()); sb.setLength(0) }
            i += Character.charCount(cp)
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }

    fun codePointLength(s: String): Int = s.codePointCount(0, s.length)

    /** Python `s[:n]` theo điểm mã (không cắt đôi cặp thay thế). */
    fun takeCodePoints(s: String, n: Int): String {
        if (n <= 0) return ""
        if (codePointLength(s) <= n) return s
        return s.substring(0, s.offsetByCodePoints(0, n))
    }
}
