package com.moemoesecretary.core

import kotlin.math.abs
import kotlin.math.min

/** Cách ghép một trang phục với nhóm thoại: "default" | "name" | "words" | "order" | "variant" | "" (không ghép). */
public data class SkinMatchResult(val group: String?, val method: String)

/** Trang phục [index] là biến thể (hậu tố [suffix], ví dụ "CN") của trang phục [base] đứng trước nó. */
public data class SkinVariant(val index: Int, val base: Int, val suffix: String)

/** Port 1-1 của skinmatch.py: ghép từng trang phục (ảnh) với nhóm câu thoại riêng của nó. */
public object SkinMatch {
    private val STOP = setOf("the", "of", "a", "an", "and", "in", "to", "skin", "permanently", "available", "limited", "event")
    private val SYNONYMS = mapOf("wedding" to "oath")
    public const val MIN_TOKEN_SCORE: Double = 0.6
    private val VARIANT_SUFFIX = Regex("(cn|jp|en|kr|tw|alt|b|v?\\p{Nd}{1,2})")

    public fun isDefault(name: String): Boolean = norm(name).let { it == "default" || it == "defaultskin" }

    public fun tokens(name: String): Set<String> =
        PyText.alnumRuns(PyText.casefold(name))
            .filter { PyText.codePointLength(it) >= 2 && it !in STOP }
            .map { SYNONYMS[it] ?: it }
            .toSet()

    /** 'RaceQueen' -> 'Race Queen', 'Hot SpringsCN' -> 'Hot Springs CN'. */
    public fun prettyName(name: String): String {
        val spaced = Regex("(?<=[a-z])(?=[A-Z])").replace(name.replace("_", " "), " ")
        val collapsed = PyText.strip(PyText.splitWords(spaced).joinToString(" "))
        return collapsed.ifEmpty { name }
    }

    /** 'Starlight Oath (Oath Skin)' -> 'Starlight Oath'. */
    public fun stripParenthetical(name: String): String {
        val cut = PyText.strip(Regex("\\s*\\([^)]*\\)\\s*$").replace(name, ""))
        return cut.ifEmpty { name }
    }

    /**
     * "Default Skin Default Skin" -> "Default Skin". Wiki trả tiêu đề nhóm thoại LẶP ĐÔI (thấy ở Nagato: cả 7 nhóm) nên nhóm mặc định
     * không bao giờ khớp "Default" -> không có thoại mặc định (Pledge, dự phòng, chào đều hỏng). Tên không lặp thì giữ nguyên.
     */
    public fun collapseRepeated(name: String): String {
        val words = PyText.splitWords(name)
        if (words.size < 2 || words.size % 2 != 0) return name
        val half = words.size / 2
        return if (words.subList(0, half) == words.subList(half, words.size)) words.subList(0, half).joinToString(" ") else name
    }

    /** Tên nhóm thoại chuẩn như parse_quotes tạo ra: bỏ lặp đôi, và "Default Skin" -> "Default". Dùng cả khi đọc cache cũ. */
    public fun canonicalGroupName(name: String): String = collapseRepeated(name).let { if (isDefault(it)) "Default" else it }

    public fun quoteGroups(quotes: List<Quote>): List<String> {
        val groups = ArrayList<String>()
        for (q in quotes) if (q.skin !in groups) groups.add(q.skin)
        return groups
    }

    public fun findVariants(skins: List<Skin>): Map<Int, Pair<Int, String>> {
        val keys = skins.map { norm(it.name) }
        val found = LinkedHashMap<Int, Pair<Int, String>>()
        for (j in skins.indices) {
            if (isDefault(skins[j].name)) continue
            for (i in 0 until j) {
                if (i in found || isDefault(skins[i].name) || keys[i].isEmpty()) continue
                if (keys[j].startsWith(keys[i]) && keys[j].length > keys[i].length) {
                    val rest = keys[j].substring(keys[i].length)
                    if (VARIANT_SUFFIX.matches(rest)) {
                        found[j] = i to rest.uppercase()
                        break
                    }
                }
            }
        }
        return found
    }

    private fun score(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        return a.intersect(b).size.toDouble() / min(a.size, b.size)
    }

    private class Pair4(val score: Double, val dist: Int, val skin: Int, val group: String)

    public fun matchSkinsWithMethod(skins: List<Skin>, groups: List<String>): List<SkinMatchResult> {
        val n = skins.size
        val result = arrayOfNulls<String>(n)
        val method = Array(n) { "" }
        val used = HashSet<String>()
        val variants = findVariants(skins)

        fun assign(i: Int, group: String, how: String) {
            result[i] = group; method[i] = how; used.add(group)
        }
        fun names(i: Int): List<String> = listOf(skins[i].name) + skins[i].aliases

        // 1) trang phục mặc định
        for (i in 0 until n) {
            if (isDefault(skins[i].name)) {
                for (g in groups) {
                    if (isDefault(g) && g !in used) { assign(i, g, "default"); break }
                }
            }
        }

        var openSkins = (0 until n).filter { result[it] == null && !isDefault(skins[it].name) && it !in variants }

        // 2) trùng tên hoàn toàn (kể cả tên phụ)
        for (i in openSkins.toList()) {
            val keys = names(i).map { norm(it) }.filter { it.isNotEmpty() }.toSet()
            for (g in groups) {
                if (g !in used && !isDefault(g) && norm(g) in keys) { assign(i, g, "name"); break }
            }
        }
        openSkins = openSkins.filter { result[it] == null }

        // 3) giống nhau về từ ngữ: cặp điểm cao nhất trước (ổn định theo thứ tự phát sinh)
        val pairs = ArrayList<Pair4>()
        for (i in openSkins) {
            for ((gi, g) in groups.withIndex()) {
                if (g in used || isDefault(g)) continue
                val sc = names(i).maxOfOrNull { score(tokens(it), tokens(g)) } ?: 0.0
                if (sc >= MIN_TOKEN_SCORE) pairs.add(Pair4(sc, abs(gi - i), i, g))
            }
        }
        for (p in pairs.sortedWith(compareBy<Pair4>({ -it.score }, { it.dist }))) {
            if (result[p.skin] == null && p.group !in used) assign(p.skin, p.group, "words")
        }
        openSkins = openSkins.filter { result[it] == null }

        // 4) theo thứ tự, giữa các "mốc" đã ghép chắc chắn
        if (openSkins.isNotEmpty()) {
            val groupIndex = HashMap<String, Int>()
            for ((gi, g) in groups.withIndex()) groupIndex[g] = gi
            val anchors = (0 until n)
                .filter { result[it] != null && !isDefault(skins[it].name) && it !in variants }
                .map { it to groupIndex.getValue(result[it]!!) }
                .sortedWith(compareBy({ it.first }, { it.second }))
            val sBounds = listOf(-1) + anchors.map { it.first } + listOf(n)
            val gBounds = listOf(-1) + anchors.map { it.second } + listOf(groups.size)
            val openSet = openSkins.toSet()
            for (k in 0 until sBounds.size - 1) {
                val segSkins = ((sBounds[k] + 1) until sBounds[k + 1]).filter { it in openSet }
                val segGroups = ((gBounds[k] + 1) until gBounds[k + 1]).filter { groups[it] !in used && !isDefault(groups[it]) }
                if (segSkins.isEmpty() || segGroups.isEmpty()) continue
                val isLast = k == sBounds.size - 2
                if (segSkins.size == segGroups.size || isLast) {
                    for ((i, gi) in segSkins.zip(segGroups)) assign(i, groups[gi], "order")
                }
            }
        }

        // 5) biến thể dùng chung nhóm với bản gốc
        for ((j, baseSuffix) in variants) {
            val base = baseSuffix.first
            result[j] = result[base]
            method[j] = if (result[base] != null) "variant" else ""
        }
        return (0 until n).map { SkinMatchResult(result[it], method[it]) }
    }

    public fun matchSkins(skins: List<Skin>, groups: List<String>): List<String?> =
        matchSkinsWithMethod(skins, groups).map { it.group }

    /** Tên hiển thị thân thiện: ưu tiên tên chính thức từ mục thoại, nếu không thì làm đẹp tên file. */
    public fun skinLabels(skins: List<Skin>, matched: List<String?>): List<String> {
        val variants = findVariants(skins)
        return skins.mapIndexed { i, skin ->
            val (base, suffix) = variants[i] ?: (i to "")
            val group = if (base < matched.size) matched[base] else null
            val label = when {
                isDefault(skin.name) -> "Default"
                !group.isNullOrEmpty() && !isDefault(group) -> stripParenthetical(group)
                else -> prettyName(skins[base].name)
            }
            if (suffix.isNotEmpty()) "$label ($suffix)" else label
        }
    }
}
