package com.moemoesecretary.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UiLogicTest {
    @Test
    fun focusTimeFromThreeFields() {
        assertEquals(3725, UiLogic.focusSeconds("1", "2", "5"))
        assertEquals(1500, UiLogic.focusSeconds("", "25", ""))
        assertEquals(90, UiLogic.focusSeconds("0", "0", "90"))
        assertEquals(86399, UiLogic.focusSeconds("99", "99", "99"), "kẹp ở 23:59:59")
    }

    @Test
    fun invalidFocusInputMeansZero() {
        assertEquals(0, UiLogic.focusSeconds("", "", ""))
        assertEquals(0, UiLogic.focusSeconds("0", "0", "0"))
        assertEquals(0, UiLogic.focusSeconds("a", "5", "0"))
        assertEquals(0, UiLogic.focusSeconds("1", "-5", "0"))
        assertEquals(0, UiLogic.focusSeconds("1.5", "0", "0"))
    }

    @Test
    fun hmsFieldsRoundTrip() {
        assertEquals(Triple("1", "2", "5"), UiLogic.hmsFields(3725))
        assertEquals(Triple("0", "25", "0"), UiLogic.hmsFields(1500))
        val (h, m, s) = UiLogic.hmsFields(3725)
        assertEquals(3725, UiLogic.focusSeconds(h, m, s))
    }

    @Test
    fun idleIntervalConversion() {
        assertEquals(300, UiLogic.idleSeconds("5", "min"))
        assertEquals(0, UiLogic.idleSeconds("0", "sec"))
        assertEquals(0, UiLogic.idleSeconds("0", "min"))
        assertEquals(10, UiLogic.idleSeconds("5", "sec"), "kẹp tối thiểu 10 giây")
        assertEquals(86400, UiLogic.idleSeconds("9999", "min"), "kẹp tối đa 24 giờ")
        assertEquals(90, UiLogic.idleSeconds(" 90 ", "sec"))
        assertNull(UiLogic.idleSeconds("abc", "min"))
        assertNull(UiLogic.idleSeconds("", "min"))
        assertNull(UiLogic.idleSeconds("-3", "sec"))
    }

    @Test
    fun idleDisplayFollowsTheChosenUnit() {
        assertEquals("5" to "min", UiLogic.idleDisplay(300, "min"))
        assertEquals("300" to "sec", UiLogic.idleDisplay(300, "sec"))
        assertEquals("90" to "sec", UiLogic.idleDisplay(90, "min"), "không chia hết cho 60 thì hiện bằng giây")
        assertEquals("0" to "min", UiLogic.idleDisplay(0, "min"))
    }

    @Test
    fun apiKeyIsMasked() {
        assertEquals("", UiLogic.maskedKey(""))
        assertEquals("•••••", UiLogic.maskedKey("abcde"))
        assertEquals("sk-•••XYZ", UiLogic.maskedKey("sk-abcdefghijXYZ"))
    }

    @Test
    fun affinityPointsField() {
        assertEquals(0, UiLogic.parsePoints("0"))
        assertEquals(150, UiLogic.parsePoints(" 150 "))
        assertEquals(999_999, UiLogic.parsePoints("999999"))
        assertEquals(999_999, UiLogic.parsePoints("99999999999999999999"), "quá lớn thì kẹp")
        assertNull(UiLogic.parsePoints(""))
        assertNull(UiLogic.parsePoints("-5"))
        assertNull(UiLogic.parsePoints("1.5"))
        assertNull(UiLogic.parsePoints("12a"))
        assertNull(UiLogic.parsePoints("١٢"), "chữ số không phải 0-9")
    }

    @Test
    fun affinityKeyDependsOnWhetherTheServiceRuns() {
        assertEquals("Nagato", UiLogic.affinityKey(true, "Nagato", "Other"))
        assertNull(UiLogic.affinityKey(true, "", "Nagato"), "đang nạp tàu: chưa chỉnh được")
        assertEquals("Nagato", UiLogic.affinityKey(false, "", "Nagato"))
        assertNull(UiLogic.affinityKey(false, "", null))
        assertNull(UiLogic.affinityKey(false, "", " "))
    }

    @Test
    fun themeModeFollowsTheUserChoiceOrTheSystem() {
        for (system in listOf(true, false)) {
            assertEquals(true, UiLogic.isDark("dark", system))
            assertEquals(false, UiLogic.isDark("light", system))
            assertEquals(system, UiLogic.isDark("system", system))
            assertEquals(system, UiLogic.isDark(null, system), "chưa đọc xong cài đặt: theo hệ thống")
            assertEquals(system, UiLogic.isDark("sepia", system), "giá trị lạ: theo hệ thống")
        }
    }
}
