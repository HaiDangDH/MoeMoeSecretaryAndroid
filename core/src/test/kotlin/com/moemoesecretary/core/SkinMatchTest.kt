package com.moemoesecretary.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

class SkinMatchTest {
    private val g = Golden.obj("skinmatch")

    private fun skinsOf(el: kotlinx.serialization.json.JsonElement): List<Skin> =
        el.jsonArray.mapIndexed { i, s -> Skin(s.jsonObject.getValue("name").s(), "https://x/images/$i.png", s.jsonObject.getValue("aliases").strings()) }

    @Test
    fun everyCaseMatchesPython() {
        for (c in Golden.arr("skinmatch", "cases")) {
            val o = c.jsonObject
            val id = o.getValue("id").s()
            val skins = skinsOf(o.getValue("skins"))
            val groups = o.getValue("groups").strings()
            val actual = SkinMatch.matchSkinsWithMethod(skins, groups)
            val expected = o.getValue("matches").jsonArray.map { it.jsonObject.getValue("group").sOrNull() to it.jsonObject.getValue("method").s() }
            assertEquals(expected, actual.map { it.group to it.method }, "ghép trang phục, ca '$id'")
            assertEquals(o.getValue("labels").strings(), SkinMatch.skinLabels(skins, actual.map { it.group }), "nhãn, ca '$id'")
            val variants = SkinMatch.findVariants(skins).entries.sortedBy { it.key }.map { Triple(it.key, it.value.first, it.value.second) }
            val expectedVariants = o.getValue("variants").jsonArray.map {
                Triple(it.jsonObject.getValue("index").i(), it.jsonObject.getValue("base").i(), it.jsonObject.getValue("suffix").s())
            }
            assertEquals(expectedVariants, variants, "biến thể, ca '$id'")
        }
    }

    @Test
    fun explicitLabels() {
        val e = g.getValue("labels_explicit").jsonObject
        val skins = e.getValue("skins").strings().mapIndexed { i, n -> Skin(n, "u$i") }
        val matched = e.getValue("matched").jsonArray.map { if (it is JsonNull) null else it.s() }
        assertEquals(e.getValue("expected").strings(), SkinMatch.skinLabels(skins, matched))
    }

    @Test
    fun helpers() {
        assertEquals(0.6, g.getValue("constants").jsonObject.getValue("min_token_score").d())
        assertEquals(SkinMatch.MIN_TOKEN_SCORE, 0.6)
        for (r in Golden.arr("skinmatch", "tokens")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").strings(), SkinMatch.tokens(o.getValue("name").s()).sorted(), "tokens('${o.getValue("name").s()}')")
        }
        for (r in Golden.arr("skinmatch", "pretty_name")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").s(), SkinMatch.prettyName(o.getValue("name").s()), o.toString())
        }
        for (r in Golden.arr("skinmatch", "strip_parenthetical")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").s(), SkinMatch.stripParenthetical(o.getValue("name").s()), o.toString())
        }
        val qg = g.getValue("quote_groups").jsonObject
        val quotes = qg.getValue("quotes").jsonArray.map { Quote(it.jsonObject.getValue("event").s(), "t", it.jsonObject.getValue("skin").s()) }
        assertEquals(qg.getValue("expected").strings(), SkinMatch.quoteGroups(quotes))
    }
}
