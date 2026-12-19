package com.moemoesecretary.core

/**
 * Nhận diện ngôn ngữ của lời thoại theo CHỮ VIẾT (không dựa vào thứ tự nhóm trên trang):
 * có hiragana / katakana = tiếng Nhật; chỉ có Hán tự = tiếng Trung; còn lại = tiếng Anh.
 *
 * Hai điểm rút ra từ trang Quotes thật (Nagato, Enterprise):
 *  - Một số dòng tiếng Nhật chỉ toàn Hán tự (ví dụ "長門型戰艦一番艦·長門") nên đoạn đó một mình trông như tiếng Trung: phải quyết định theo CẢ NHÓM.
 *  - Câu tiếng Anh có thể chứa "ー" (dấu kéo dài katakana, U+30FC) hoặc vài chữ Hán trong tên người vẽ: không được coi là tiếng Nhật.
 */
public object ScriptLang {
    public const val EN: String = "en"
    public const val JA: String = "ja"
    public const val ZH: String = "zh"

    /** Một nhóm tiếng Nhật được nhận khi ít nhất 1/4 số đoạn CJK của nhóm có kana. */
    private const val GROUP_KANA_NUM = 1
    private const val GROUP_KANA_DEN = 4

    public class Counts(public val kana: Int, public val han: Int, public val latin: Int)

    /** Chữ kana thật: không tính "ー" (U+30FC), "・" (U+30FB), "゠" (U+30A0). */
    public fun isKanaLetter(cp: Int): Boolean =
        cp in 0x3041..0x3096 || cp in 0x309D..0x309F || cp in 0x30A1..0x30FA || cp in 0x30FD..0x30FF ||
            cp in 0x31F0..0x31FF || cp in 0xFF66..0xFF9D

    public fun isHan(cp: Int): Boolean =
        cp in 0x3400..0x4DBF || cp in 0x4E00..0x9FFF || cp in 0xF900..0xFAFF || cp in 0x20000..0x2FA1F || cp == 0x3005 || cp == 0x3007

    private fun isLatinLetter(cp: Int): Boolean = cp in 0x41..0x5A || cp in 0x61..0x7A || cp in 0xC0..0x24F

    public fun count(text: String): Counts {
        var kana = 0
        var han = 0
        var latin = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            when {
                isKanaLetter(cp) -> kana++
                isHan(cp) -> han++
                isLatinLetter(cp) -> latin++
            }
            i += Character.charCount(cp)
        }
        return Counts(kana, han, latin)
    }

    /** Ngôn ngữ của MỘT đoạn văn: [JA] | [ZH] | [EN]. Chữ Latin áp đảo (gấp hơn 3 lần chữ CJK) thì vẫn là tiếng Anh. */
    public fun classify(text: String): String {
        val c = count(text)
        val cjk = c.kana + c.han
        if (cjk == 0) return EN
        if (c.latin > cjk * 3) return EN
        return if (c.kana > 0) JA else ZH
    }

    /**
     * Ngôn ngữ của CẢ NHÓM (các đoạn của mọi ô trong nhóm). Đoạn tiếng Anh (bản dịch kèm theo) bị bỏ qua.
     * [langHints] là thuộc tính `lang` của trang (cùng thứ tự với [texts], có thể thiếu): CHỈ dùng khi nhóm toàn Hán tự
     * (chữ viết không phân biệt được tiếng Trung với tiếng Nhật không kana) và mọi đoạn đó đều ghi `ja`.
     */
    public fun classifyGroup(texts: List<String>, langHints: List<String?> = emptyList()): String {
        var kanaSegments = 0
        var hanSegments = 0
        var allHanHintedJa = true
        for ((i, t) in texts.withIndex()) {
            when (classify(t)) {
                JA -> kanaSegments++
                ZH -> {
                    hanSegments++
                    val hint = langHints.getOrNull(i)
                    if (hint == null || !hint.startsWith("ja", ignoreCase = true)) allHanHintedJa = false
                }
            }
        }
        val cjk = kanaSegments + hanSegments
        if (cjk == 0) return EN
        if (kanaSegments > 0 && kanaSegments * GROUP_KANA_DEN >= cjk * GROUP_KANA_NUM) return JA
        if (kanaSegments == 0 && allHanHintedJa) return JA
        return ZH
    }

    /**
     * Bỏ (các) chú thích tiếng Anh đứng ĐẦU câu, dạng "(Sortie with Mutsu) 陸奥…": đó là điều kiện kích hoạt do Wiki ghi chú
     * ngay trong ô tiếng Nhật (thấy ở các dòng "Additional Voice Line" của Nagato, Enterprise), không phải lời nói.
     * Chỉ bỏ khi phần còn lại có chữ CJK; chú thích có chữ Hán / kana bên trong thì giữ nguyên.
     */
    public fun stripLeadingNotes(text: String): String {
        var rest = text
        while (true) {
            val t = rest.trimStart()
            if (!t.startsWith("(")) break
            val close = t.indexOf(')')
            if (close < 0) break
            val c = count(t.substring(1, close))
            if (c.latin == 0 || c.kana + c.han > 0) break
            rest = t.substring(close + 1)
        }
        val out = rest.trim()
        val c = count(out)
        return if (out.isNotEmpty() && c.kana + c.han > 0) out else text
    }

    /**
     * Nối các đoạn cùng một ô: giữa hai đoạn CJK liền nhau (ví dụ tách bởi `<br>`) không chèn khoảng trắng,
     * các trường hợp khác nối bằng một dấu cách.
     */
    public fun joinSegments(parts: List<String>): String {
        val sb = StringBuilder()
        for (part in parts) {
            if (part.isEmpty()) continue
            if (sb.isNotEmpty()) {
                val bothWide = sb.codePointBefore(sb.length) > 0x7F && part.codePointAt(0) > 0x7F
                if (!bothWide) sb.append(' ')
            }
            sb.append(part)
        }
        return sb.toString()
    }
}

/** Một đoạn văn trong ô thoại (tách theo `<hr>`, `<br>` và từng phần tử có thuộc tính lang). [lang] chỉ là gợi ý phụ. */
public data class QuoteSegment(val text: String, val lang: String? = null)

/** Một dòng thoại thô của một nhóm: tên trang phục (đã chuẩn hoá), tên sự kiện, các đoạn của ô "Transcription". */
public data class RawQuoteRow(val skin: String, val event: String, val segments: List<QuoteSegment>)

/** Một dòng thoại của một nhóm ngôn ngữ, chỉ còn chữ của chính ngôn ngữ đó. */
public data class QuoteLine(val skin: String, val event: String, val text: String)

/** Một nhóm ngôn ngữ của trang Quotes: [language] = "en" | "zh" | "ja". */
public data class QuoteGroup(val language: String, val lines: List<QuoteLine>)

public object QuoteGroups {
    /** Dựng các nhóm ngôn ngữ từ các nhóm thô (mỗi nhóm là các dòng của một tab, theo thứ tự xuất hiện). Nhóm rỗng bị bỏ. */
    public fun build(rawGroups: List<List<RawQuoteRow>>): List<QuoteGroup> =
        rawGroups.filter { it.isNotEmpty() }.map { rawRows ->
            val rows = rawRows.map { row -> row.copy(segments = row.segments.map { QuoteSegment(ScriptLang.stripLeadingNotes(it.text), it.lang) }) }
            val allSegments = rows.flatMap { it.segments }
            val language = ScriptLang.classifyGroup(allSegments.map { it.text }, allSegments.map { it.lang })
            val lines = ArrayList<QuoteLine>()
            for (row in rows) {
                val text = pickText(row.segments, language)
                if (text.isNotEmpty()) lines.add(QuoteLine(row.skin, row.event, text))
            }
            QuoteGroup(language, lines)
        }

    /** Chữ của chính ngôn ngữ nhóm trong một ô; phần bản dịch Anh nối kèm bị bỏ. */
    internal fun pickText(segments: List<QuoteSegment>, language: String): String {
        if (language == ScriptLang.EN) return ScriptLang.joinSegments(segments.map { it.text })
        var picked = segments.filter { ScriptLang.classify(it.text) != ScriptLang.EN }
        if (picked.isEmpty()) { // dòng chỉ có chữ Latin (ví dụ "Zzz..."): nhờ thuộc tính lang của trang
            picked = segments.filter { it.lang != null && it.lang.startsWith(language, ignoreCase = true) }
        }
        return ScriptLang.joinSegments(picked.map { it.text })
    }
}

public object QuoteMerge {
    private const val SKIN_TOKEN_MIN = 0.6

    private fun tokenScore(a: String, b: String): Double {
        val ta = SkinMatch.tokens(a)
        val tb = SkinMatch.tokens(b)
        if (ta.isEmpty() || tb.isEmpty()) return 0.0
        return ta.intersect(tb).size.toDouble() / minOf(ta.size, tb.size)
    }

    /** Tên trang phục trong nhóm Nhật -> tên trang phục tương ứng của bản Anh: trùng tên trước, rồi giống từ ngữ. */
    internal fun mapSkins(jaSkins: List<String>, enSkins: List<String>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val used = HashSet<String>()
        for (ja in jaSkins) { // 1) trùng tên (kể cả Default / Default Skin)
            val hit = enSkins.firstOrNull { it !in used && (norm(it) == norm(ja) || (SkinMatch.isDefault(it) && SkinMatch.isDefault(ja))) }
            if (hit != null) { result[ja] = hit; used.add(hit) }
        }
        for (ja in jaSkins) { // 2) giống nhau về từ ngữ (điểm cao nhất, còn trống)
            if (ja in result) continue
            var best: String? = null
            var bestScore = SKIN_TOKEN_MIN
            for (en in enSkins) {
                if (en in used) continue
                val sc = tokenScore(ja, en)
                if (sc >= bestScore) { best = en; bestScore = sc }
            }
            if (best != null) { result[ja] = best; used.add(best) }
        }
        return result
    }

    private fun key(skin: String, event: String, occurrence: Int): String = "${norm(skin)}\u0000${norm(event)}\u0000$occurrence"

    /**
     * Ghép bản Nhật vào danh sách câu thoại (bản Anh) theo (tên trang phục, tên sự kiện, số thứ tự lần xuất hiện).
     * Dòng Nhật không có dòng Anh tương ứng bị bỏ; dòng Anh không có bản Nhật giữ nguyên [Quote.textJa] hiện có (thường null).
     * Không có nhóm tiếng Nhật nào thì trả về danh sách y nguyên.
     */
    public fun attachJapanese(quotes: List<Quote>, groups: List<QuoteGroup>): List<Quote> {
        val ja = groups.firstOrNull { it.language == ScriptLang.JA } ?: return quotes
        val skinMap = mapSkins(ja.lines.map { it.skin }.distinct(), quotes.map { it.skin }.distinct())
        val byKey = HashMap<String, String>()
        val seen = HashMap<String, Int>()
        for (line in ja.lines) {
            val enSkin = skinMap[line.skin] ?: continue
            val base = "${norm(enSkin)}\u0000${norm(line.event)}"
            val n = seen[base] ?: 0
            seen[base] = n + 1
            byKey.putIfAbsent(key(enSkin, line.event, n), line.text)
        }
        val counts = HashMap<String, Int>()
        return quotes.map { q ->
            val base = "${norm(q.skin)}\u0000${norm(q.event)}"
            val n = counts[base] ?: 0
            counts[base] = n + 1
            val text = byKey[key(q.skin, q.event, n)]?.trim()?.takeIf { it.isNotEmpty() }
            if (text == null || text == q.textJa) q else q.copy(textJa = text)
        }
    }
}

/** ship.json từ lược đồ cũ (chưa ghép chữ Nhật): cần tải lại trang Quotes đúng một lần. */
public fun ShipData.needsJapaneseRefresh(): Boolean = version < JAPANESE_SCHEMA_VERSION

/** Ghép chữ Nhật (từ các nhóm vừa phân tích) và nâng lược đồ lên bản hiện tại — kể cả khi trang không có nhóm Nhật (để không tải lại mãi). */
public fun ShipData.withJapanese(groups: List<QuoteGroup>): ShipData =
    copy(quotes = QuoteMerge.attachJapanese(quotes, groups), version = SCHEMA_VERSION)
