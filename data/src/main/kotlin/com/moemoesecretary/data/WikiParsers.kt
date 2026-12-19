package com.moemoesecretary.data

import com.moemoesecretary.core.PyText
import com.moemoesecretary.core.Quote
import com.moemoesecretary.core.QuoteGroup
import com.moemoesecretary.core.QuoteGroups
import com.moemoesecretary.core.QuoteMerge
import com.moemoesecretary.core.QuoteSegment
import com.moemoesecretary.core.RawQuoteRow
import com.moemoesecretary.core.Skin
import com.moemoesecretary.core.SkinMatch
import com.moemoesecretary.core.isDefaultName
import com.moemoesecretary.core.norm
import java.io.ByteArrayOutputStream
import java.net.URI
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/** Địa chỉ Wiki. Tách riêng để kiểm thử trỏ vào MockWebServer mà vẫn dùng đúng logic sửa host. */
class WikiUrls(
    val baseUrl: String = "https://azurlane.koumakan.jp",
    /** Máy chủ trang: bị Anubis chặn nên ảnh / âm thanh của nó phải đọc qua máy chủ ảnh. */
    val wikiHost: String = "azurlane.koumakan.jp",
    val imageScheme: String = "https",
    val imageAuthority: String = "azurlane.netojuu.com",
) {
    val apiUrl: String get() = "$baseUrl/w/api.php"

    companion object {
        val PRODUCTION = WikiUrls()
        const val WIKIFILE_PREFIX = "wikifile:" // "wikifile:Tên.ogg" = file trên Wiki, tìm URL thật qua API khi tải
        const val RESOLVE_BATCH = 40 // số tên file hỏi API mỗi lượt (MediaWiki cho tối đa 50 tiêu đề / yêu cầu)
        const val MAX_DOWNLOAD_BYTES = 40L * 1024 * 1024
    }
}

/**
 * Phân tích HTML của Wiki: port 1-1 các hàm `parse_*` trong scraper.py (Jsoup thay cho BeautifulSoup).
 * Hàm thuần, không mạng; được kiểm chứng bằng golden vector sinh từ Python.
 */
class WikiParsers(val urls: WikiUrls = WikiUrls.PRODUCTION) {
    // ---------------------------------------------------------------------------------------------- URL
    /** Ảnh / âm thanh nằm ở máy chủ ảnh, không phải máy chủ trang (đang bị Anubis chặn). */
    fun fixHost(url: String): String {
        val uri = try { URI(url) } catch (e: Exception) { return url }
        val host = uri.host?.lowercase() ?: return url
        val path = uri.rawPath ?: return url
        if (host != urls.wikiHost || !path.startsWith("/images/")) return url
        val authority = AUTHORITY.find(url) ?: return url
        return "${urls.imageScheme}://${urls.imageAuthority}" + url.substring(authority.range.last + 1)
    }

    /** `.../images/thumb/a/ab/Name.png/300px-Name.png` -> `.../images/a/ab/Name.png`. */
    fun toFullImageUrl(url: String): String {
        val clean = url.substringBefore('?')
        val m = THUMB.matchEntire(clean)
        return fixHost(if (m != null) "${m.groupValues[1]}/${m.groupValues[2]}" else clean)
    }

    private fun urlJoin(base: String, ref: String): String {
        if (ref.isEmpty()) return base
        return try {
            URI(base).resolve(ref).toString()
        } catch (e: Exception) {
            try {
                URI(base).resolve(ref.replace(" ", "%20")).toString()
            } catch (e2: Exception) {
                if (SCHEME.containsMatchIn(ref)) ref else base.trimEnd('/') + "/" + ref.trimStart('/')
            }
        }
    }

    private fun pathOf(url: String): String = url.replace(AUTHORITY, "").substringBefore('#').substringBefore('?')

    /** Python `urllib.parse.unquote`: giải mã %XX theo UTF-8 (byte hỏng -> ký tự thay thế). */
    private fun unquote(s: String): String {
        if ('%' !in s) return s
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length && Character.digit(s[i + 1], 16) >= 0 && Character.digit(s[i + 2], 16) >= 0) {
                out.write(Character.digit(s[i + 1], 16) * 16 + Character.digit(s[i + 2], 16))
                i += 3
            } else {
                val cp = s.codePointAt(i)
                out.write(String(Character.toChars(cp)).toByteArray(Charsets.UTF_8))
                i += Character.charCount(cp)
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    // ---------------------------------------------------------------------------------------------- văn bản
    private fun collectText(node: Node, out: MutableList<String>) {
        when (node) {
            is TextNode -> PyText.strip(node.wholeText).takeIf { it.isNotEmpty() }?.let { out.add(it) }
            is Element -> node.childNodes().forEach { collectText(it, out) }
            else -> Unit // chú thích HTML, nội dung script / style (DataNode) không phải văn bản
        }
    }

    /** Như `get_text(" ", strip=True)` của BeautifulSoup. */
    private fun textOf(el: Element): String {
        val parts = ArrayList<String>()
        collectText(el, parts)
        return parts.joinToString(" ")
    }

    private fun collapse(s: String): String = PyText.splitWords(s).joinToString(" ")

    private fun cleanText(tag: Element): String {
        val clone = tag.clone()
        clone.select("sup, style, script, .reference, .mw-editsection, .audio-button").remove()
        var text = textOf(clone).replace("\u200c", "").replace("\u200b", "")
        text = FOOTNOTE.replace(text, "")
        return collapse(text)
    }

    private fun headingText(tag: Element): String {
        val headline = tag.selectFirst(".mw-headline")
        if (headline != null) return collapse(textOf(headline))
        val clone = tag.clone()
        clone.select(".mw-editsection").remove()
        // Trang thật (Nagato, Enterprise) chèn thẻ <mw:editsection> lặp lại chữ tiêu đề: đây là gốc của tên nhóm "Default Skin Default Skin".
        clone.getAllElements().filter { it.tagName() == "mw:editsection" }.forEach { it.remove() }
        return collapse(textOf(clone))
    }

    /** `誓约的星光 / Starlight Oath` -> `Starlight Oath`; `Default Skin` -> `Default`. */
    private fun skinDisplayName(heading: String): String {
        val name = TRAILING_BRACKET.replace(PyText.strip(SkinMatch.collapseRepeated(heading).split("/").last()), "")
        if (isDefaultName(name) && norm(name) in setOf("default", "defaultskin")) return "Default"
        return name.ifEmpty { "Default" }
    }

    private fun contentRoot(doc: Element): Element =
        doc.selectFirst("#mw-content-text") ?: doc.selectFirst(".mw-parser-output") ?: doc.selectFirst("#content") ?: doc

    // ---------------------------------------------------------------------------------------------- câu thoại
    private fun audioFromUrl(value: String, pageUrl: String): String? {
        if (value.isEmpty()) return null
        val absolute = urlJoin(pageUrl, PyText.strip(value))
        val path = unquote(pathOf(absolute))
        if (AUDIO_EXT.containsMatchIn(absolute) && "/wiki/File:" !in path) return fixHost(absolute)
        // Liên kết trang "File:Xxx.ogg": đánh dấu để tìm URL thật bằng API khi cần phát
        val m = WIKI_FILE_LINK.find(path) ?: return null
        return WikiUrls.WIKIFILE_PREFIX + m.groupValues[1]
    }

    private fun findAudio(cell: Element, pageUrl: String): String? {
        for (el in cell.getAllElements()) { // chính ô đó rồi tới mọi phần tử con, theo thứ tự tài liệu
            for (attr in AUDIO_ATTRS) {
                audioFromUrl(el.attr(attr), pageUrl)?.let { return it }
            }
        }
        return null
    }

    /**
     * Phân tích trang `<Ship>/Quotes`. Trang chứa lần lượt các nhóm ngôn ngữ (Anh, Trung, Nhật), mỗi nhóm lặp lại các mục
     * "Default Skin" + từng trang phục. Chỉ lấy nhóm đầu tiên (bản tiếng Anh).
     */
    fun parseQuotes(html: String, pageUrl: String = urls.baseUrl): List<Quote> {
        val root = contentRoot(Jsoup.parse(html))
        val groups = arrayListOf<MutableList<Quote>>(ArrayList())
        val seen = arrayListOf<MutableSet<String>>(HashSet())
        var heading = "Default Skin"
        for (el in root.select("h1, h2, h3, h4, h5, h6, table")) {
            if (el.tagName() != "table") {
                heading = headingText(el)
                continue
            }
            val headerCells = el.select("th").map { textOf(it).lowercase() }
            if (headerCells.none { "transcription" in it || "event" in it }) continue // không phải bảng câu thoại
            val skin = skinDisplayName(heading)
            val key = norm(skin)
            if (key in seen.last()) { // gặp lại tên trang phục -> sang nhóm ngôn ngữ kế
                groups.add(ArrayList())
                seen.add(HashSet())
            }
            seen.last().add(key)
            for (tr in el.select("tr")) {
                val cells = tr.children().filter { it.tagName() == "td" }.ifEmpty { tr.select("td").toList() }
                if (cells.size < 2) continue
                val event = cleanText(cells.first())
                val text = cleanText(cells.last())
                if (event.isEmpty() || text.isEmpty()) continue
                var audio: String? = null
                for (cell in if (cells.size > 2) cells.subList(1, cells.size - 1) else emptyList()) {
                    audio = findAudio(cell, pageUrl)
                    if (audio != null) break
                }
                groups.last().add(Quote(event = event, text = text, skin = skin, audioUrl = audio))
            }
        }
        return groups.first()
    }

    /** Vùng (tab) chứa phần tử: `.tabber__panel` / `.tabbertab` / role=tabpanel; null nếu không nằm trong tab nào. */
    private fun tabPanelOf(el: Element): Element? {
        for (parent in el.parents()) {
            if (parent.hasClass("tabber__panel") || parent.hasClass("tabbertab") || parent.attr("role") == "tabpanel") return parent
        }
        return null
    }

    /**
     * Ô "Transcription" -> các đoạn văn, tách theo `<hr>`, `<br>` và từng phần tử có thuộc tính lang. Ô thật có dạng
     * `<span lang="ja">...</span><hr/><span lang="en">...</span>` (chữ Nhật, rồi bản dịch Anh nối ngay trong cùng ô);
     * chú thích `<sup>` bị bỏ. Giữ lại thuộc tính lang chỉ làm gợi ý phụ.
     */
    private fun cellSegments(cell: Element): List<QuoteSegment> {
        val clone = cell.clone()
        clone.select("sup, style, script, .reference, .mw-editsection, .audio-button").remove()
        val out = ArrayList<QuoteSegment>()
        val buf = StringBuilder()
        var lang: String? = null
        fun flush() {
            var text = buf.toString().replace("\u200c", "").replace("\u200b", "")
            text = collapse(FOOTNOTE.replace(text, ""))
            if (text.isNotEmpty()) out.add(QuoteSegment(text, lang))
            buf.setLength(0)
        }
        fun walk(node: Node) {
            when (node) {
                is TextNode -> buf.append(node.wholeText)
                is Element -> when (node.tagName()) {
                    "br", "hr" -> flush()
                    else -> {
                        val own = node.attr("lang").trim().takeIf { it.isNotEmpty() }
                        if (own != null) {
                            flush()
                            val saved = lang
                            lang = own
                            node.childNodes().forEach { walk(it) }
                            flush()
                            lang = saved
                        } else {
                            node.childNodes().forEach { walk(it) }
                        }
                    }
                }
                else -> Unit
            }
        }
        clone.childNodes().forEach { walk(it) }
        flush()
        return out
    }

    /**
     * Phân tích trang `<Ship>/Quotes` và trả TẤT CẢ nhóm ngôn ngữ (Anh, Trung, Nhật), mỗi nhóm đã gắn nhãn theo CHỮ VIẾT
     * (không theo thứ tự nhóm) và chỉ còn chữ của chính ngôn ngữ đó. Ranh giới nhóm: đổi tab (`.tabber__panel`) hoặc gặp lại tên trang phục.
     * Không thay thế [parseQuotes] (vẫn là nguồn của bản Anh + âm thanh, đối chiếu với Python).
     */
    fun parseQuoteGroups(html: String): List<QuoteGroup> {
        val root = contentRoot(Jsoup.parse(html))
        val groups = arrayListOf<MutableList<RawQuoteRow>>(ArrayList())
        val seen = arrayListOf<MutableSet<String>>(HashSet())
        var lastPanel: Element? = null
        var heading = "Default Skin"
        for (el in root.select("h1, h2, h3, h4, h5, h6, table")) {
            if (el.tagName() != "table") {
                heading = headingText(el)
                continue
            }
            val headerCells = el.select("th").map { textOf(it).lowercase() }
            if (headerCells.none { "transcription" in it || "event" in it }) continue
            val skin = skinDisplayName(heading)
            val key = norm(skin)
            val panel = tabPanelOf(el)
            val panelChanged = panel != null && lastPanel != null && panel !== lastPanel
            if (panel != null) lastPanel = panel
            if ((key in seen.last() || panelChanged) && groups.last().isNotEmpty()) {
                groups.add(ArrayList())
                seen.add(HashSet())
            }
            seen.last().add(key)
            for (tr in el.select("tr")) {
                val cells = tr.children().filter { it.tagName() == "td" }.ifEmpty { tr.select("td").toList() }
                if (cells.size < 2) continue
                val event = cleanText(cells.first())
                val segments = cellSegments(cells.last())
                if (event.isEmpty() || segments.isEmpty()) continue
                groups.last().add(RawQuoteRow(skin, event, segments))
            }
        }
        return QuoteGroups.build(groups)
    }

    /** Câu thoại (bản Anh + âm thanh, như [parseQuotes]) kèm chữ Nhật ghép theo (trang phục, sự kiện, thứ tự). */
    fun parseQuotesWithJapanese(html: String, pageUrl: String = urls.baseUrl): List<Quote> =
        QuoteMerge.attachJapanese(parseQuotes(html, pageUrl), parseQuoteGroups(html))

    // ---------------------------------------------------------------------------------------------- ảnh trang phục
    /** Tab (trang phục) chứa ảnh: (tên tab, phần tử tab). Hỗ trợ Tabber cũ lẫn mới. */
    private fun tabPanel(img: Element): Pair<String?, Element?> {
        for (parent in img.parents()) {
            val tag = parent.tagName()
            if (tag == "body" || tag == "html") break
            if (tag !in TAB_TAGS) continue
            for (attr in TAB_TITLE_ATTRS) {
                if (parent.hasAttr(attr)) {
                    val v = PyText.strip(parent.attr(attr))
                    if (v.isNotEmpty()) return v to parent
                }
            }
            val pid = parent.attr("id")
            val classes = parent.classNames().joinToString(" ")
            if (pid.isNotEmpty() && "tab" in classes && TRAILING_INDEX.containsMatchIn(pid)) {
                return TRAILING_INDEX.replace(pid, "").replace("_", " ") to parent
            }
        }
        return null to null
    }

    private fun intAttr(tag: Element, name: String): Int? = PyText.strip(tag.attr(name)).toIntOrNull()

    private fun collectAliases(panel: Element?, fname: String, shipName: String, label: String): List<String> {
        val aliases = ArrayList<String>()
        fun add(raw: String) {
            val value = PyText.strip(collapse(raw)).trim { it in ALIAS_TRIM }
            if (value.length in 2..60 && value != label && value !in aliases) aliases.add(value)
        }
        if (panel != null) {
            val text = collapse(textOf(panel))
            for (m in Regex("EN client\\s*:?\\s*(.+?)$ALIAS_END").findAll(text)) add(m.groupValues[1])
            for (m in Regex(Regex.escape(shipName) + "\\s*:\\s*(.+?)$ALIAS_END").findAll(text)) add(m.groupValues[1])
        }
        var stem = fname.substringBeforeLast('.', fname)
        stem = Regex("^" + Regex.escape(shipName.replace(" ", "")) + "[_\\s]*", RegexOption.IGNORE_CASE).replace(stem, "")
        stem = PyText.strip(CAMEL_BREAK.replace(stem, " ").replace("_", " "))
        if (stem.isNotEmpty() && !Regex("(?:skin\\s*)?\\d*", RegexOption.IGNORE_CASE).matches(stem)) add(stem)
        return aliases
    }

    private class Found(val label: String?, val panel: Element?, val fname: String, val full: String, val height: Int, val order: Int)

    /** Tìm ảnh nhân vật theo từng trang phục trong một trang (trang chính hoặc /Gallery). */
    fun parseSkins(html: String, pageUrl: String, shipName: String): List<Skin> {
        val root = contentRoot(Jsoup.parse(html))
        val shipKey = norm(shipName)

        val found = ArrayList<Found>()
        for ((order, img) in root.select("img").withIndex()) {
            val src = img.attr("data-src").ifEmpty { img.attr("src") }
            if ("/images/" !in src) continue
            val full = toFullImageUrl(urlJoin(pageUrl, src))
            val fname = unquote(full.substringAfterLast('/'))
            if (!IMAGE_EXT.containsMatchIn(fname) || EXCLUDED_IMAGE.containsMatchIn(fname)) continue
            val height = intAttr(img, "data-file-height") ?: 0
            if (height != 0 && height < 500) continue // biểu tượng nhỏ, huy hiệu phe, ngôi sao độ hiếm...
            val (label, panel) = tabPanel(img)
            found.add(Found(label, panel, fname, full, height, order))
        }

        val skins = ArrayList<Skin>()
        val usedUrls = HashSet<String>()
        val usedLabels = HashSet<String>()

        val labelled = found.filter { it.label != null }
        if (labelled.isNotEmpty()) {
            val byLabel = LinkedHashMap<String, MutableList<Found>>()
            for (f in labelled) byLabel.getOrPut(f.label!!) { ArrayList() }.add(f)
            for ((label, items) in byLabel) {
                val best = items.sortedWith(compareBy({ -it.height }, { it.order })).first() // cao nhất trước, rồi theo thứ tự trang
                val name = if (isDefaultName(label) && norm(label) in setOf("default", "defaultskin")) "Default" else label
                if (best.full in usedUrls || norm(name) in usedLabels) continue
                usedUrls.add(best.full)
                usedLabels.add(norm(name))
                skins.add(Skin(name = name, imageUrl = best.full, aliases = collectAliases(best.panel, best.fname, shipName, name)))
            }
        }

        // Ảnh không nằm trong tab nào: chỉ nhận ảnh có tên file bắt đầu bằng tên tàu
        for (f in found) {
            if (f.label != null || f.full in usedUrls) continue
            val stem = norm(f.fname.substringBeforeLast('.', f.fname))
            if (!stem.startsWith(shipKey)) continue
            val name = if (norm("Default") !in usedLabels) {
                "Default"
            } else {
                var rest = f.fname.substringBeforeLast('.', f.fname)
                rest = Regex("^" + Regex.escape(shipName.replace(" ", "")) + "[_\\s]*", RegexOption.IGNORE_CASE).replace(rest, "")
                PyText.strip(Regex("_+").replace(rest, " ")).ifEmpty { "Skin ${skins.size + 1}" }
            }
            if (norm(name) in usedLabels) continue
            usedUrls.add(f.full)
            usedLabels.add(norm(name))
            skins.add(Skin(name = name, imageUrl = f.full))
        }

        return skins.sortedBy { if (it.name == "Default") 0 else 1 } // đưa "Default" lên đầu (sắp xếp ổn định)
    }

    private class MutableSkin(val name: String, val imageUrl: String, val aliases: MutableList<String>)

    /** Gộp danh sách trang phục từ nhiều trang; trùng tên / ảnh thì hợp nhất tên phụ. */
    fun mergeSkins(vararg lists: List<Skin>): List<Skin> {
        val merged = ArrayList<MutableSkin>()
        for (list in lists) for (skin in list) {
            val same = merged.firstOrNull { norm(it.name) == norm(skin.name) || it.imageUrl == skin.imageUrl }
            if (same == null) {
                merged.add(MutableSkin(skin.name, skin.imageUrl, skin.aliases.toMutableList()))
                continue
            }
            for (alias in skin.aliases) if (alias != same.name && alias !in same.aliases) same.aliases.add(alias)
        }
        return merged.sortedBy { if (it.name == "Default") 0 else 1 }.map { Skin(it.name, it.imageUrl, it.aliases.toList()) }
    }

    companion object {
        private val AUTHORITY = Regex("^[A-Za-z][A-Za-z0-9+.\\-]*://[^/?#]*")
        private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.\\-]*:")
        private val THUMB = Regex("^(.*?/images)/thumb/(.+?)/[^/]+$")
        private val AUDIO_EXT = Regex("\\.(?:ogg|oga|opus|mp3|wav)(?:\\?.*)?$", RegexOption.IGNORE_CASE)
        private val IMAGE_EXT = Regex("\\.(?:png|webp|jpe?g)$", RegexOption.IGNORE_CASE)
        private val EXCLUDED_IMAGE = Regex(
            "(icon|chibi|banner|shopicon|wallpaper|_sd\\b|background|[_\\-\\s]bg\\d*\\.|BG\\d*\\.\\w+$|dmg|damaged)",
            RegexOption.IGNORE_CASE,
        )
        private val WIKI_FILE_LINK = Regex("/wiki/(?:File|Tập_tin):(.+\\.(?:ogg|oga|opus|mp3|wav))$", RegexOption.IGNORE_CASE)
        private val FOOTNOTE = Regex("\\s*\\[(?:[A-Za-z0-9]+\\s)?\\d+\\]")
        private val TRAILING_BRACKET = Regex("\\s*\\[.*?\\]\\s*$")
        private val TRAILING_INDEX = Regex("-\\d+$")
        private val CAMEL_BREAK = Regex("(?<=[a-z])(?=[A-Z])")
        private val AUDIO_ATTRS = listOf("href", "src", "data-src", "data-sound", "data-audio", "data-mwsrc")
        private val TAB_TAGS = setOf("div", "article", "section", "li")
        private val TAB_TITLE_ATTRS = listOf("data-title", "data-tab-title", "title")
        private const val ALIAS_TRIM = " :·-–—"
        private const val ALIAS_END =
            "(?=\\s*·|\\s+(?:EN|CN|JP|KR) client|\\s+Obtained from|\\s+Cost|\\s+Released|\\s+Icons" +
                "|\\s+Live2D|\\s+Has ASMR|\\s+Permanently available|\\s+Limited|\\s+Event limited|\$)"

        /** Các cách viết tên người dùng gõ có thể là tiêu đề trang Wiki (không gồm dấu cách, thay bằng `_`). */
        fun titleCandidates(query: String): List<String> {
            val base = collapseSpaces(query)
            val variants = listOf(
                base,
                base.split(" ").joinToString(" ") { w -> w.take(1).uppercase() + w.drop(1) },
                base.split(" ").joinToString(" ") { w -> w.take(1).uppercase() + w.drop(1).lowercase() },
                base.take(1).uppercase() + base.drop(1),
            )
            val out = ArrayList<String>()
            for (v in variants) {
                val t = v.replace(" ", "_")
                if (t.isNotEmpty() && t !in out) out.add(t)
            }
            return out
        }

        private fun collapseSpaces(s: String): String = PyText.splitWords(s).joinToString(" ")
    }
}
