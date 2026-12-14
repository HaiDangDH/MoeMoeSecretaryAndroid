package com.moemoesecretary.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Ép kiểu "kiểu Python" trên JSON (như `_as_bool/_as_float/_as_int` trong config.py): giá trị sai kiểu -> mặc định,
 * không bao giờ ném lỗi. Dùng cho sanitize cấu hình và phân tích phản hồi API.
 */
internal object JsonCoerce {
    private val PY_FLOAT = Regex(
        "[+-]?(?:\\d+(?:_\\d+)*(?:\\.(?:\\d+(?:_\\d+)*)?)?|\\.\\d+(?:_\\d+)*)(?:[eE][+-]?\\d+(?:_\\d+)*)?",
    )
    private val PY_NONFINITE = Regex("[+-]?(?:nan|inf|infinity)", RegexOption.IGNORE_CASE)
    private val INT_TEXT = Regex("-?\\d+")

    fun isNull(e: JsonElement?): Boolean = e == null || e is JsonNull

    /** Python `bool(value)` cho giá trị JSON. */
    fun truthy(e: JsonElement?): Boolean = when (e) {
        null, JsonNull -> false
        is JsonPrimitive -> when {
            e.isString -> e.content.isNotEmpty()
            e.content == "true" -> true
            e.content == "false" -> false
            else -> (e.content.toDoubleOrNull() ?: 1.0) != 0.0
        }
        is JsonArray -> e.isNotEmpty()
        is JsonObject -> e.isNotEmpty()
    }

    /** Python `str(value)` (đủ chính xác cho chuỗi / số / bool; mảng và đối tượng chỉ để dự phòng). */
    fun pyStr(e: JsonElement): String = when (e) {
        JsonNull -> "None"
        is JsonPrimitive -> when {
            e.isString -> e.content
            e.content == "true" -> "True"
            e.content == "false" -> "False"
            INT_TEXT.matches(e.content) -> e.content
            else -> e.content.toDoubleOrNull()?.let { d ->
                if (d.isFinite() && d == Math.rint(d) && Math.abs(d) < 1e16) "${d.toLong()}.0" else d.toString()
            } ?: e.content
        }
        else -> e.toString()
    }

    private fun parsePyFloat(raw: String): Double? {
        val s = PyText.strip(raw)
        if (PY_NONFINITE.matches(s)) return Double.NaN // không hữu hạn -> người gọi dùng mặc định
        if (!PY_FLOAT.matches(s)) return null
        return s.replace("_", "").toDoubleOrNull()
    }

    private fun toDouble(e: JsonElement?): Double? = when (e) {
        null, JsonNull -> null
        is JsonPrimitive -> when {
            e.isString -> parsePyFloat(e.content)
            e.content == "true" -> 1.0
            e.content == "false" -> 0.0
            else -> e.content.toDoubleOrNull()
        }
        else -> null
    }

    fun asFloat(e: JsonElement?, default: Double): Double {
        val d = toDouble(e) ?: return default
        return if (d.isFinite()) d else default
    }

    /** `int(float(value))`: cắt về 0; không hữu hạn / sai kiểu -> mặc định; bão hoà trong phạm vi Int. */
    fun asInt(e: JsonElement?, default: Int): Int {
        val d = toDouble(e) ?: return default
        if (!d.isFinite()) return default
        return d.toLong().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
    }

    private val TRUE_WORDS = setOf("true", "yes", "on", "1", "bật")
    private val FALSE_WORDS = setOf("false", "no", "off", "0", "tắt")

    fun asBool(e: JsonElement?, default: Boolean): Boolean {
        if (e !is JsonPrimitive || e is JsonNull) return default
        if (!e.isString) {
            return when (e.content) {
                "true" -> true
                "false" -> false
                else -> (e.content.toDoubleOrNull() ?: return default) != 0.0
            }
        }
        val v = PyText.strip(e.content).lowercase(java.util.Locale.ROOT)
        return when (v) {
            in TRUE_WORDS -> true
            in FALSE_WORDS -> false
            else -> default
        }
    }
}
