package com.moemoesecretary.data

import com.moemoesecretary.core.ProgressEditor
import com.moemoesecretary.core.Settings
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
}
