package com.moemoesecretary.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** Nền màn hình decor (bước 4): chuẩn hoá khoá `decor_background`, chọn nguồn ảnh, sắp xếp danh sách ảnh có sẵn. Khoá chỉ có ở Android. */
class DecorBackgroundsTest {
    private val bundled = listOf("default.png", "bg_101.png", "bg_320.png")

    private fun sanitized(value: JsonElement?): String =
        Settings.sanitize(buildJsonObject { if (value != null) put("decor_background", value) }).decorBackground

    @Test
    fun normalizeKeepsKnownShapesAndFallsBackToDefault() {
        assertEquals("default", DecorBackgrounds.normalize("default"))
        assertEquals("default", DecorBackgrounds.normalize(""))
        assertEquals("user", DecorBackgrounds.normalize("  USER "))
        assertEquals("asset:bg_101.png", DecorBackgrounds.normalize("asset:bg_101.png"))
        assertEquals("asset:bg_101.png", DecorBackgrounds.normalize(" ASSET: bg_101.png "), "tiền tố viết thường, tên tệp cắt khoảng trắng")
        assertEquals("asset:Bg_101.PNG", DecorBackgrounds.normalize("asset:Bg_101.PNG"), "tên tệp giữ nguyên hoa thường")
        assertEquals("default", DecorBackgrounds.normalize("asset:"))
        assertEquals("default", DecorBackgrounds.normalize("asset:../secret.png"), "không thoát ra ngoài thư mục ảnh")
        assertEquals("default", DecorBackgrounds.normalize("asset:a/b.png"))
        assertEquals("default", DecorBackgrounds.normalize("asset:a b.png"))
        assertEquals("default", DecorBackgrounds.normalize("asset:" + "x".repeat(81)), "tên quá dài")
        assertEquals("asset:" + "x".repeat(80), DecorBackgrounds.normalize("asset:" + "x".repeat(80)))
        assertEquals("default", DecorBackgrounds.normalize("hình lạ"))
    }

    @Test
    fun resolveFollowsTheChoiceAndFallsBackToDefault() {
        assertEquals(DecorBackgrounds.Source.Default, DecorBackgrounds.resolve("default", bundled, userExists = true))
        assertEquals(DecorBackgrounds.Source.User, DecorBackgrounds.resolve("user", bundled, userExists = true))
        assertEquals(DecorBackgrounds.Source.Default, DecorBackgrounds.resolve("user", bundled, userExists = false), "nhập sang máy thiếu ảnh -> về mặc định")
        assertEquals(DecorBackgrounds.Source.Asset("bg_101.png"), DecorBackgrounds.resolve("asset:bg_101.png", bundled, userExists = false))
        assertEquals(DecorBackgrounds.Source.Default, DecorBackgrounds.resolve("asset:bg_999.png", bundled, userExists = true), "tệp không còn trong app")
        assertEquals(DecorBackgrounds.Source.Default, DecorBackgrounds.resolve("asset:default.png", bundled, userExists = true))
        assertEquals(DecorBackgrounds.Source.Default, DecorBackgrounds.resolve("???", bundled, userExists = true))
        assertEquals(DecorBackgrounds.Source.Default, DecorBackgrounds.resolve("asset:bg_101.png", emptyList(), userExists = true), "không có ảnh có sẵn nào")
    }

    @Test
    fun choiceOfIsTheInverseOfResolve() {
        for (source in listOf(DecorBackgrounds.Source.Default, DecorBackgrounds.Source.User, DecorBackgrounds.Source.Asset("bg_320.png"))) {
            assertEquals(source, DecorBackgrounds.resolve(DecorBackgrounds.choiceOf(source), bundled, userExists = true))
        }
        assertEquals("default", DecorBackgrounds.choiceOf(DecorBackgrounds.Source.Default))
        assertEquals("user", DecorBackgrounds.choiceOf(DecorBackgrounds.Source.User))
        assertEquals("asset:bg_320.png", DecorBackgrounds.choiceOf(DecorBackgrounds.Source.Asset("bg_320.png")))
    }

    @Test
    fun bundledListPutsDefaultFirstThenSortsByNumberAndDropsOddFiles() {
        val names = listOf("bg_320.png", "default.png", "bg_1000.png", "bg_101.png", "notes.txt", "bg_5.PNG", "sub/dir.png", "bg_101.png")
        assertEquals(listOf("default.png", "bg_5.PNG", "bg_101.png", "bg_320.png", "bg_1000.png"), DecorBackgrounds.sortedAssets(names))
        assertEquals(emptyList(), DecorBackgrounds.sortedAssets(emptyList()))
    }

    @Test
    fun numberInTheFileNameLabelsTheThumbnail() {
        assertEquals("101", DecorBackgrounds.numberOf("bg_101.png"))
        assertNull(DecorBackgrounds.numberOf("default.png"))
    }

    @Test
    fun settingsKeyDefaultsAndSanitizes() {
        assertEquals("default", Settings().decorBackground)
        assertEquals("default", sanitized(null), "thiếu khoá")
        assertEquals("default", sanitized(JsonNull))
        assertEquals("default", sanitized(JsonPrimitive(5)))
        assertEquals("default", sanitized(JsonPrimitive(true)))
        assertEquals("default", sanitized(JsonArray(listOf(JsonPrimitive("user")))))
        assertEquals("user", sanitized(JsonPrimitive("User")))
        assertEquals("asset:bg_101.png", sanitized(JsonPrimitive("asset:bg_101.png")))
        assertEquals("default", sanitized(JsonPrimitive("asset:../x.png")))
    }
}
