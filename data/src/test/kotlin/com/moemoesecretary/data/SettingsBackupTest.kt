package com.moemoesecretary.data

import com.moemoesecretary.core.ProgressEditor
import com.moemoesecretary.core.Settings
import com.moemoesecretary.core.ShipPronouns
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsBackupTest {
    private val sample = Settings(shipName = "Belfast", scale = 1.5, chatApiKey = "sk-secret", chatSystemPrompt = "Nói ngắn gọn.", chatHistoryLimit = 30)

    @Test
    fun exportLeavesTheApiKeyOutByDefault() {
        val text = SettingsBackup.toJson(sample)
        assertFalse("sk-secret" in text)
        assertTrue("Belfast" in text)
        assertTrue("sk-secret" in SettingsBackup.toJson(sample, includeApiKey = true))
    }

    @Test
    fun importRestoresEverythingAndKeepsTheCurrentKey() {
        val text = SettingsBackup.toJson(sample)
        val restored = SettingsBackup.fromJson(text, keepApiKeyFrom = sample)
        assertEquals(sample, restored)
        assertEquals("", SettingsBackup.fromJson(text).chatApiKey)
        assertEquals(sample, SettingsBackup.fromJson(SettingsBackup.toJson(sample, includeApiKey = true)))
    }

    @Test
    fun garbageInputGivesDefaultsAndBadValuesAreClamped() {
        assertEquals(Settings(), SettingsBackup.fromJson("không phải json"))
        val clamped = SettingsBackup.fromJson("""{"scale": 99, "chat_temperature": -4, "chat_history_limit": 1000, "chat_endpoint": "http://x"}""")
        assertEquals(Settings.SCALE_MAX, clamped.scale)
        assertEquals(0.0, clamped.chatTemperature)
        assertEquals(Settings.CHAT_HISTORY_MAX, clamped.chatHistoryLimit)
        assertEquals(com.moemoesecretary.core.DEFAULT_CHAT_ENDPOINT, clamped.chatEndpoint)
    }

    @Test
    fun affinityEditedInAnExportedFileIsAppliedByTheImportPath() {
        val current = Settings(shipName = "Nagato", interactionCounts = mapOf("Nagato" to 120, "Belfast" to 30), oathedCharacters = listOf("Belfast"))
        val edited = SettingsBackup.toJson(current).replace(Regex("\"Nagato\"\\s*:\\s*120"), "\"Nagato\": 2050")
        assertTrue("2050" in edited, "sửa được điểm trong file xuất")
        val result = ProgressEditor.reconcileImport(current, SettingsBackup.fromJson(edited, keepApiKeyFrom = current))
        assertEquals(2050, result.interactionCounts["Nagato"])
        assertEquals(listOf(1000, 2000), result.pendingGifts["Nagato"], "chỉ sửa điểm: quà đối soát theo điểm mới")
        assertEquals(30, result.interactionCounts["Belfast"])
        assertEquals(listOf("Belfast"), result.oathedCharacters)
    }

    @Test
    fun quoteLanguageAndPronounsSurviveExportAndImport() {
        val s = Settings(
            quoteLanguage = "vi", translateSelfPronoun = "tớ", translateUserPronoun = "cậu",
            translateShipPronouns = mapOf("Nagato" to ShipPronouns("ta", "ngươi"), "Akagi" to ShipPronouns("em", "")),
        )
        val text = SettingsBackup.toJson(s)
        assertTrue("\"quote_language\"" in text && "\"translate_ship_pronouns\"" in text && "Nagato" in text)
        assertEquals(s, SettingsBackup.fromJson(text))
    }

    @Test
    fun anOldBackupWithoutTheNewKeysImportsWithDefaults() {
        val restored = SettingsBackup.fromJson("""{"ship_name": "Belfast", "scale": 1.5}""")
        assertEquals(Triple("en", "em", ""), Triple(restored.quoteLanguage, restored.translateSelfPronoun, restored.translateUserPronoun))
        assertTrue(restored.translateShipPronouns.isEmpty())
    }

    @Test
    fun badTranslateValuesInAnImportedFileAreSanitized() {
        val restored = SettingsBackup.fromJson(
            """{"quote_language": "klingon", "translate_self_pronoun": "  ", "translate_user_pronoun": "${"x".repeat(60)}",
               "translate_ship_pronouns": {" Nagato ": {"self": " ta ", "user": 5}, "Junk": "x", "Empty": {"self": "", "user": ""}, "": {"self": "a"}}}""",
        )
        assertEquals("en", restored.quoteLanguage)
        assertEquals("em", restored.translateSelfPronoun)
        assertEquals("x".repeat(24), restored.translateUserPronoun)
        assertEquals(mapOf("Nagato" to ShipPronouns("ta", "")), restored.translateShipPronouns)
    }

    @Test
    fun decorBackgroundSurvivesExportAndImportAndBadValuesFallBack() {
        val s = Settings(decorBackground = "asset:bg_101.png")
        val text = SettingsBackup.toJson(s)
        assertTrue("\"decor_background\"" in text && "asset:bg_101.png" in text)
        assertEquals(s, SettingsBackup.fromJson(text))
        assertEquals("default", SettingsBackup.fromJson("""{"ship_name": "Belfast"}""").decorBackground, "bản sao lưu cũ không có khoá")
        assertEquals("default", SettingsBackup.fromJson("""{"decor_background": "asset:../x.png"}""").decorBackground)
        assertEquals("user", SettingsBackup.fromJson("""{"decor_background": "user"}""").decorBackground, "giữ giá trị; máy chưa có ảnh thì lúc nạp tự về mặc định")
    }
}
