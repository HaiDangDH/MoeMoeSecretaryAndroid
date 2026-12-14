package com.moemoesecretary.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.jsonObject

class VoiceAndOathTest {
    private val voice = Golden.obj("voice")
    private val oath = Golden.obj("oath")

    @Test
    fun nameSetsMatchPython() {
        val expected = voice.getValue("name_sets").jsonObject.mapValues { it.value.strings() }
        assertEquals(expected, VoiceNames.byPythonName)
        assertEquals(voice.getValue("keys").strings(), VoiceRules.VOICE_KEYS)
    }

    @Test
    fun categoryOfEveryEvent() {
        for (row in Golden.arr("voice", "category")) {
            val event = row.jsonObject.getValue("event").s()
            assertEquals(row.jsonObject.getValue("category").sOrNull(), VoiceRules.voiceCategory(event), "voiceCategory('$event')")
        }
    }

    @Test
    fun matchesAgainstEveryNameSet() {
        for (row in Golden.arr("voice", "matches")) {
            val event = row.jsonObject.getValue("event").s()
            val expected = row.jsonObject.getValue("matches").strings().toSet()
            val actual = VoiceNames.byPythonName.filter { VoiceRules.voiceMatches(event, it.value) }.keys
            assertEquals(expected, actual, "voiceMatches('$event')")
        }
        for (row in Golden.arr("voice", "matches_custom")) {
            val o = row.jsonObject
            assertEquals(o.getValue("expected").b(), VoiceRules.voiceMatches(o.getValue("event").s(), o.getValue("names").strings()), o.toString())
        }
    }

    @Test
    fun normAndDefaultName() {
        for (row in Golden.arr("voice", "norm")) {
            val o = row.jsonObject
            assertEquals(o.getValue("expected").s(), norm(o.getValue("text").s()), "norm('${o.getValue("text").s()}')")
        }
        for (row in Golden.arr("voice", "is_default_name")) {
            val o = row.jsonObject
            assertEquals(o.getValue("expected").b(), isDefaultName(o.getValue("name").s()), o.toString())
        }
    }

    @Test
    fun oathRules() {
        for (row in Golden.arr("oath", "is_oath_skin")) {
            val o = row.jsonObject
            val aliases = o["aliases"]?.strings() ?: emptyList()
            val group = o["group"].sOrNull()
            assertEquals(o.getValue("expected").b(), VoiceRules.isOathSkin(o.getValue("name").s(), aliases, group), o.toString())
        }
        for (row in Golden.arr("oath", "is_post_oath_event")) {
            val o = row.jsonObject
            assertEquals(o.getValue("expected").b(), VoiceRules.isPostOathEvent(o.getValue("event").s()), o.toString())
        }
        for (row in Golden.arr("oath", "oath_status_key")) {
            val o = row.jsonObject
            assertEquals(o.getValue("expected").s(), Affinity.oathStatusKey(o.getValue("oathed").b(), o.getValue("oath_skin").b()), o.toString())
        }
    }
}
