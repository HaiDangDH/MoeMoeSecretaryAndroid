package com.moemoesecretary.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Hằng số dịch (nhiệt độ thấp để bám sát nghĩa; lô 25-40 dòng). */
public object TranslateLimits {
    public const val TEMPERATURE: Double = 0.3
    public const val MAX_TOKENS: Int = 4096
    public const val BATCH_LINES: Int = 30
    public const val BATCH_JA_CHARS: Int = 2500
    public const val EN_REF_CHARS: Int = 400
    public val QUOTA_BACKOFF_MS: List<Long> = listOf(8_000L, 20_000L, 45_000L)
    public val NETWORK_BACKOFF_MS: List<Long> = listOf(2_000L, 6_000L)
}

/** Một dòng cần dịch: [key] xem [TranslationKeys]; [ja] là nguồn chính; [en] chỉ để tham khảo khi bản Nhật mơ hồ. */
public data class TranslateLine(val key: String, val ja: String, val en: String)

public object TranslationPrompts {
    private fun cap(text: String): String = text.replaceFirstChar { it.uppercase() }

    /** Vài câu mẫu cho thấy cặp xưng hô được dùng thế nào (chỉ minh hoạ cách xưng hô, không phải câu để dịch). */
    public fun examples(pair: PronounPair): List<String> = listOf(
        "指揮官、お疲れ様です。 -> ${cap(pair.user)}, vất vả rồi.",
        "私が指揮官をお守りします。 -> ${cap(pair.self)} sẽ bảo vệ ${pair.user}.",
        "指揮官のこと、信じています。 -> ${cap(pair.self)} tin tưởng ${pair.user}.",
    )

    public fun systemPrompt(shipName: String, pair: PronounPair): String = buildString {
        append("Bạn là người dịch lời thoại nhân vật trong game Azur Lane. Nhân vật: ").append(shipName).append(".\n")
        append("Nhiệm vụ: dịch các câu thoại của ").append(shipName).append(" từ tiếng Nhật sang tiếng Việt.\n\n")
        append("Quy tắc:\n")
        append("1. Nguồn chính là trường \"ja\". Trường \"en\" là bản dịch tiếng Anh trên Wiki, CHỈ để tham khảo khi bản Nhật mơ hồ ")
        append("(đại từ bị lược, chơi chữ, từ đồng âm); bản Nhật đã rõ thì không dịch theo bản Anh.\n")
        append("2. Dịch sát nghĩa, không thêm, không bớt, không giải thích, không chú thích. Giữ giọng điệu và cách nói đặc trưng của ")
        append(shipName).append(".\n")
        append("3. Xưng hô giữa ").append(shipName).append(" và người chơi: ").append(shipName).append(" tự xưng \"").append(pair.self)
        append("\", gọi người chơi (指揮官 / Commander) là \"").append(pair.user).append("\". Ví dụ:\n")
        for (line in examples(pair)) append("   ").append(line).append("\n")
        append("   Cặp xưng hô này CHỈ áp dụng giữa ").append(shipName).append(" và người chơi; khi ").append(shipName)
        append(" nhắc đến chị em, tàu khác, kẻ địch hay người thứ ba thì tự chọn cách gọi hợp ngữ cảnh.\n")
        append("4. Giữ nguyên các dấu \"...\", \"…\", \"♪\", \"～\", \"!\", \"?\" và mọi ký hiệu, emoji như bản gốc.\n")
        append("5. Tên riêng (tên tàu, phe phái, địa danh, tên sự kiện) giữ ở dạng chữ Latin như trong trường \"en\" và viết nhất quán ")
        append("trong toàn bộ các câu; không dịch nghĩa tên riêng.\n")
        append("6. Chỉ trả về MỘT mảng JSON hợp lệ, không dùng markdown, không thêm lời dẫn: [{\"i\":0,\"vi\":\"...\"}]. ")
        append("Mỗi \"i\" của đầu vào phải xuất hiện đúng một lần. Câu chỉ gồm ký hiệu thì giữ nguyên ký hiệu.")
    }

    /** Lượt người dùng: mảng JSON `[{"i":0,"ja":"...","en":"..."}]` với `i` đánh số từ 0 trong CHÍNH lô này. */
    public fun userContent(lines: List<TranslateLine>): String {
        val array = buildJsonArray {
            lines.forEachIndexed { i, line ->
                add(
                    buildJsonObject {
                        put("i", i)
                        put("ja", line.ja)
                        val en = PyText.takeCodePoints(PyText.strip(line.en), TranslateLimits.EN_REF_CHARS)
                        if (en.isNotEmpty()) put("en", en)
                    },
                )
            }
        }
        return "Dịch các câu sau:\n$array"
    }
}

/** Đọc phản hồi của model: chịu được code fence, lời dẫn thừa, bọc thêm một đối tượng, bị cắt giữa chừng, chỉ số dạng chuỗi. */
public object TranslationParser {
    private const val MAX_DEPTH = 4

    /** Chỉ số (theo đầu vào) -> bản dịch. Mục thiếu `i` / `vi`, `vi` rỗng hoặc không phải chuỗi bị bỏ; trùng chỉ số thì lấy mục đầu. */
    public fun parse(raw: String): Map<Int, String> {
        val text = raw.replace(FENCE, "")
        val out = LinkedHashMap<Int, String>()
        collect(text, 0, text.length, out, 0)
        return out
    }

    private val FENCE = Regex("```[A-Za-z0-9]*")

    /** Vị trí ngay sau dấu `}` đóng của đối tượng mở ở [start]; -1 nếu không cân (chuỗi bị cắt / hỏng). Biết bỏ qua `{` `}` trong chuỗi. */
    private fun matchEnd(text: String, start: Int, end: Int): Int {
        var depth = 0
        var inString = false
        var i = start
        while (i < end) {
            val c = text[i]
            if (inString) {
                if (c == '\\') i++ else if (c == '"') inString = false
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> { depth--; if (depth == 0) return i + 1 }
                }
            }
            i++
        }
        return -1
    }

    private fun indexOf(el: kotlinx.serialization.json.JsonElement?): Int? {
        val p = el as? JsonPrimitive ?: return null
        val t = p.content.trim()
        t.toIntOrNull()?.let { return it }
        val d = t.toDoubleOrNull() ?: return null
        return if (d == Math.floor(d) && d >= 0 && d < 1_000_000) d.toInt() else null
    }

    private fun collect(text: String, from: Int, to: Int, out: MutableMap<Int, String>, depth: Int) {
        var p = from
        while (p < to) {
            if (text[p] != '{') { p++; continue }
            val end = matchEnd(text, p, to)
            if (end < 0) { p++; continue } // đối tượng bị cắt: thử các `{` bên trong
            val obj = try {
                Json.parseToJsonElement(text.substring(p, end)) as? JsonObject
            } catch (e: Exception) {
                null
            }
            if (obj == null) { p++; continue }
            val idx = indexOf(obj["i"])
            val viEl = obj["vi"] as? JsonPrimitive
            if (idx != null && viEl != null && viEl.isString) {
                val vi = PyText.strip(viEl.content)
                if (vi.isNotEmpty()) out.putIfAbsent(idx, vi)
                p = end
            } else {
                if (depth < MAX_DEPTH) collect(text, p + 1, end - 1, out, depth + 1) // bọc ngoài, ví dụ {"translations":[...]}
                p = end
            }
        }
    }
}

public object TranslationBatches {
    /** Chia thành lô: tối đa [TranslateLimits.BATCH_LINES] dòng và [TranslateLimits.BATCH_JA_CHARS] ký tự Nhật; dòng quá dài đứng riêng một lô. */
    public fun split(lines: List<TranslateLine>): List<List<TranslateLine>> {
        val batches = ArrayList<List<TranslateLine>>()
        var cur = ArrayList<TranslateLine>()
        var chars = 0
        for (line in lines) {
            val n = PyText.codePointLength(line.ja)
            if (cur.isNotEmpty() && (cur.size >= TranslateLimits.BATCH_LINES || chars + n > TranslateLimits.BATCH_JA_CHARS)) {
                batches.add(cur)
                cur = ArrayList()
                chars = 0
            }
            cur.add(line)
            chars += n
        }
        if (cur.isNotEmpty()) batches.add(cur)
        return batches
    }
}
