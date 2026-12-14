package com.moemoesecretary.core

import kotlin.test.assertEquals
import kotlin.test.fail
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Bộ vector chuẩn sinh từ mã Python bằng `MoeMoeSecretary/tools/export_golden_vectors.py`. */
internal object Golden {
    val root: JsonObject by lazy {
        val stream = Golden::class.java.getResourceAsStream("/golden_vectors.json")
            ?: error("Thiếu golden_vectors.json: chạy python MoeMoeSecretary/tools/export_golden_vectors.py")
        Json.parseToJsonElement(stream.bufferedReader(Charsets.UTF_8).use { it.readText() }).jsonObject
    }

    fun obj(vararg path: String): JsonObject = walk(path).jsonObject
    fun arr(vararg path: String): JsonArray = walk(path).jsonArray

    private fun walk(path: Array<out String>): JsonElement {
        var cur: JsonElement = root
        for (p in path) cur = cur.jsonObject[p] ?: error("Không có mục '$p' trong golden_vectors.json")
        return cur
    }
}

internal fun JsonElement.s(): String = jsonPrimitive.content
internal fun JsonElement.i(): Int = jsonPrimitive.int
internal fun JsonElement.d(): Double = jsonPrimitive.double
internal fun JsonElement.b(): Boolean = jsonPrimitive.boolean
internal fun JsonElement?.sOrNull(): String? = if (this == null || this is JsonNull) null else jsonPrimitive.content
internal fun JsonElement.strings(): List<String> = jsonArray.map { it.s() }
internal fun JsonElement.ints(): List<Int> = jsonArray.map { it.i() }
internal fun JsonElement.doubles(): List<Double> = jsonArray.map { it.d() }

/** So sánh cấu trúc JSON; số so theo giá trị (1 == 1.0), còn lại so đúng từng ký tự. */
internal fun assertJsonEquals(expected: JsonElement, actual: JsonElement, path: String = "$") {
    when {
        expected is JsonObject && actual is JsonObject -> {
            assertEquals(expected.keys, actual.keys, "khác tập khoá tại $path")
            for (k in expected.keys) assertJsonEquals(expected.getValue(k), actual.getValue(k), "$path.$k")
        }
        expected is JsonArray && actual is JsonArray -> {
            assertEquals(expected.size, actual.size, "khác độ dài tại $path")
            for (i in expected.indices) assertJsonEquals(expected[i], actual[i], "$path[$i]")
        }
        expected is JsonPrimitive && actual is JsonPrimitive -> {
            val numeric = expected !is JsonNull && actual !is JsonNull && !expected.isString && !actual.isString
            val e = if (numeric) expected.content.toDoubleOrNull() else null
            val a = if (numeric) actual.content.toDoubleOrNull() else null
            if (e != null && a != null) assertEquals(e, a, 1e-9, "khác số tại $path")
            else assertEquals(expected, actual, "khác giá trị tại $path")
        }
        else -> fail("khác kiểu tại $path: $expected != $actual")
    }
}
