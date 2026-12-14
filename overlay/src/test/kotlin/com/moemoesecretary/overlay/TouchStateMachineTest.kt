package com.moemoesecretary.overlay

import com.moemoesecretary.overlay.TouchOutput.ButtonClick
import com.moemoesecretary.overlay.TouchOutput.Cancelled
import com.moemoesecretary.overlay.TouchOutput.DragEnd
import com.moemoesecretary.overlay.TouchOutput.DragMove
import com.moemoesecretary.overlay.TouchOutput.GiftClick
import com.moemoesecretary.overlay.TouchOutput.Interacted
import com.moemoesecretary.overlay.TouchOutput.LongPress
import com.moemoesecretary.overlay.TouchOutput.RingDrop
import com.moemoesecretary.overlay.TouchOutput.RingGrab
import com.moemoesecretary.overlay.TouchOutput.RingMove
import com.moemoesecretary.overlay.TouchOutput.RingReturn
import com.moemoesecretary.overlay.TouchOutput.Tap
import com.moemoesecretary.overlay.TouchStateMachine.State
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TouchStateMachineTest {
    private class Targets : TouchTargets {
        var ring: Bounds? = null
        var gift: Bounds? = null
        var chat: Bounds? = null
        var dots: Bounds? = null
        var sprite: Bounds? = Bounds(100f, 200f, 300f, 600f)
        override fun ring() = ring
        override fun gift() = gift
        override fun chat() = chat
        override fun dots() = dots
        override fun sprite() = sprite
    }

    private val targets = Targets()
    private val m = TouchStateMachine(targets, slopPx = 10f)

    private fun down(x: Float = 200f, y: Float = 400f, now: Long = 0) = m.onDown(x, y, now, windowX = 100f, windowY = 200f)

    // ------------------------------------------------------------------------------------------ nhấp / nhấn giữ
    @Test
    fun aQuickTouchIsATap() {
        assertEquals(listOf(Interacted), down())
        assertEquals(State.PressSprite, m.state)
        assertEquals(listOf(Interacted, Tap), m.onUp(200f, 400f, 100))
        assertEquals(State.Idle, m.state)
        assertNull(m.nextDeadlineMs())
    }

    @Test
    fun fiveQuickTapsAreFiveTaps() {
        var taps = 0
        repeat(5) { i ->
            down(now = i * 100L)
            taps += m.onUp(200f, 400f, i * 100L + 50).count { it == Tap }
        }
        assertEquals(5, taps)
    }

    @Test
    fun holdingStillFiresExactlyOneLongPressAndNoTap() {
        down(now = 0)
        assertEquals(1500L, m.nextDeadlineMs())
        assertTrue(m.onTick(1499).isEmpty())
        assertEquals(listOf(LongPress), m.onTick(1500))
        assertEquals(State.HoldFired, m.state)
        assertNull(m.nextDeadlineMs())
        assertTrue(m.onTick(3000).isEmpty(), "chỉ một lần")
        assertEquals(listOf(Interacted), m.onUp(200f, 400f, 3100), "nhả sau khi nhấn giữ không phải là nhấp")
    }

    @Test
    fun smallJitterDoesNotCancelTheHold() {
        down(now = 0)
        assertTrue(m.onMove(205f, 403f, 50).isEmpty()) // |5| + |3| = 8 < 10
        assertEquals(listOf(LongPress), m.onTick(1500))
    }

    // ------------------------------------------------------------------------------------------ kéo cửa sổ
    @Test
    fun draggingMovesTheWindowByTheFingerDelta() {
        down(now = 0) // cửa sổ đang ở (100, 200)
        assertEquals(listOf(DragMove(115f, 200f)), m.onMove(215f, 400f, 10)) // 15 >= 10: bắt đầu kéo
        assertEquals(State.Dragging, m.state)
        assertTrue(m.onTick(1500).isEmpty(), "đang kéo: không được nhấn giữ")
        assertNull(m.nextDeadlineMs())
        assertEquals(listOf(DragMove(130f, 220f)), m.onMove(230f, 420f, 20))
        assertEquals(listOf(Interacted, DragEnd), m.onUp(230f, 420f, 30))
    }

    @Test
    fun draggingAfterALongPressStillMovesTheWindowButNeverTaps() {
        down(now = 0)
        m.onTick(1500)
        assertEquals(listOf(DragMove(150f, 200f)), m.onMove(250f, 400f, 1600))
        val up = m.onUp(250f, 400f, 1700)
        assertEquals(listOf(Interacted, DragEnd), up)
    }

    // ------------------------------------------------------------------------------------------ hộp quà, nút chat
    @Test
    fun theGiftBoxIsClickedOnlyWhenReleasedOnIt() {
        targets.gift = Bounds(10f, 10f, 60f, 60f)
        assertEquals(listOf(Interacted), down(20f, 20f))
        assertEquals(State.PressGift, m.state)
        assertNull(m.nextDeadlineMs(), "không đếm nhấn giữ trên hộp quà")
        assertTrue(m.onMove(400f, 400f, 10).isEmpty(), "không kéo cửa sổ khi cầm hộp quà")
        assertTrue(m.onTick(5000).isEmpty())
        assertEquals(listOf(Interacted, GiftClick), m.onUp(30f, 30f, 20))

        down(20f, 20f)
        assertEquals(listOf(Interacted), m.onUp(200f, 400f, 30), "nhả ra ngoài thì không mở quà")
    }

    @Test
    fun chatAndDotsButtonsClickLikeTheGiftBox() {
        targets.chat = Bounds(10f, 10f, 60f, 60f)
        targets.dots = Bounds(500f, 300f, 540f, 340f)
        down(20f, 20f)
        assertEquals(listOf(Interacted, ButtonClick(Button.CHAT)), m.onUp(25f, 25f, 10))
        down(510f, 310f)
        assertEquals(listOf(Interacted, ButtonClick(Button.DOTS)), m.onUp(515f, 315f, 10))
        down(510f, 310f)
        assertEquals(listOf(Interacted), m.onUp(20f, 20f, 10), "nhả sang nút khác thì không bấm")
    }

    @Test
    fun ringBeatsGiftBeatsButtonsWhenTheyOverlap() {
        val spot = Bounds(0f, 0f, 100f, 100f)
        targets.ring = spot; targets.gift = spot; targets.chat = spot; targets.dots = spot
        assertEquals(listOf(Interacted, RingGrab(50f, 50f)), down(50f, 50f))
        m.onUp(50f, 50f, 1)
        m.ringReturnFinished()
        targets.ring = null
        down(50f, 50f)
        assertEquals(State.PressGift, m.state)
        m.onUp(500f, 500f, 1)
        targets.gift = null
        down(50f, 50f)
        assertEquals(State.PressChat, m.state)
    }

    // ------------------------------------------------------------------------------------------ nhẫn
    @Test
    fun dragAndDropTheRingOnTheCharacter() {
        targets.ring = Bounds(300f, 100f, 340f, 140f)
        assertEquals(listOf(Interacted, RingGrab(320f, 120f)), down(320f, 120f, now = 0))
        assertEquals(State.RingDrag, m.state)
        assertNull(m.nextDeadlineMs(), "cầm nhẫn: không nhấn giữ")
        assertEquals(listOf(RingMove(200f, 300f, trail = false)), m.onMove(200f, 300f, 10))
        assertEquals(listOf(RingMove(210f, 310f, trail = true)), m.onMove(210f, 310f, 30), "vệt sáng thưa: tối đa mỗi 25 ms")
        assertEquals(listOf(RingMove(220f, 320f, trail = false)), m.onMove(220f, 320f, 40))
        assertEquals(listOf(Interacted, RingDrop(220f, 320f)), m.onUp(220f, 320f, 50))
        assertEquals(State.Idle, m.state)
    }

    @Test
    fun releasingTheRingOutsideSendsItBackAndItCanBeGrabbedAgainMidFlight() {
        targets.ring = Bounds(300f, 100f, 340f, 140f)
        down(320f, 120f)
        m.onMove(50f, 50f, 40)
        assertEquals(listOf(Interacted, RingReturn(50f, 50f)), m.onUp(50f, 50f, 60))
        assertEquals(State.RingReturning, m.state)

        // nhẫn đang bay về: chạm vào nó thì cầm lại ngay
        assertEquals(listOf(Interacted, RingGrab(320f, 120f)), down(320f, 120f, now = 100))
        assertEquals(State.RingDrag, m.state)
        m.onUp(0f, 0f, 120)
        m.ringReturnFinished()
        assertEquals(State.Idle, m.state)
    }

    @Test
    fun otherTouchesStillWorkWhileTheRingFliesBack() {
        targets.ring = Bounds(300f, 100f, 340f, 140f)
        down(320f, 120f)
        m.onUp(0f, 0f, 10)
        assertEquals(State.RingReturning, m.state)
        down(200f, 400f, now = 50)
        assertEquals(State.PressSprite, m.state)
        assertEquals(listOf(Interacted, Tap), m.onUp(200f, 400f, 60))
    }

    @Test
    fun theRingIsClampedToTheScreen() {
        m.screen = Bounds(0f, 0f, 1080f, 2400f)
        targets.ring = Bounds(300f, 100f, 340f, 140f)
        down(320f, 120f, now = 0)
        assertEquals(listOf(RingMove(0f, 2400f, trail = false)), m.onMove(-50f, 3000f, 10))
        assertEquals(listOf(Interacted, RingReturn(0f, 2400f)), m.onUp(-50f, 3000f, 20)) // ngoài khung nhân vật
    }

    @Test
    fun aRejectedDropCanSendTheRingHome() {
        targets.ring = Bounds(300f, 100f, 340f, 140f)
        down(320f, 120f)
        m.onUp(200f, 300f, 10) // thả trúng nhân vật
        assertEquals(listOf(RingReturn(200f, 300f)), m.beginRingReturn(200f, 300f))
        assertEquals(State.RingReturning, m.state)
    }

    @Test
    fun hidingTheRingEndsAnyRingGesture() {
        targets.ring = Bounds(300f, 100f, 340f, 140f)
        down(320f, 120f)
        m.ringHidden()
        assertEquals(State.Idle, m.state)
    }

    // ------------------------------------------------------------------------------------------ huỷ
    @Test
    fun aSecondFingerCancelsWithoutATap() {
        down()
        assertEquals(listOf(Cancelled), m.onSecondPointer())
        assertEquals(State.Idle, m.state)
        assertTrue(m.onUp(200f, 400f, 50).isEmpty(), "ngón còn lại nhả ra không phải là nhấp")
        assertTrue(m.onSecondPointer().isEmpty(), "đang rảnh thì không có gì để huỷ")
    }

    @Test
    fun cancellingWhileHoldingTheRingSendsItBack() {
        targets.ring = Bounds(300f, 100f, 340f, 140f)
        down(320f, 120f)
        m.onMove(250f, 250f, 10)
        assertEquals(listOf(RingReturn(250f, 250f), Cancelled), m.onCancel())
        assertEquals(State.RingReturning, m.state)
    }

    @Test
    fun hoverModeCancelsTheGestureAndIgnoresEverythingUntilItIsOff() {
        targets.ring = Bounds(300f, 100f, 340f, 140f)
        down(320f, 120f)
        assertEquals(listOf(RingReturn(320f, 120f), Cancelled), m.setHover(true))
        assertTrue(m.hover)
        assertTrue(down().isEmpty())
        assertTrue(m.onMove(1f, 1f, 5).isEmpty())
        assertTrue(m.onUp(1f, 1f, 6).isEmpty())
        assertTrue(m.onTick(10_000).isEmpty())
        assertTrue(m.setHover(true).isEmpty(), "bật lại lần nữa không đổi gì")
        assertTrue(m.setHover(false).isEmpty())
        assertEquals(listOf(Interacted), down(now = 100))
    }

    @Test
    fun hoverOnWhileIdleJustFlipsTheFlag() {
        assertTrue(m.setHover(true).isEmpty())
        assertTrue(m.hover)
    }

    // ------------------------------------------------------------------------------------------ sự kiện lạc
    @Test
    fun strayMoveAndUpWithoutADownAreIgnored() {
        assertTrue(m.onMove(1f, 1f, 0).isEmpty())
        assertTrue(m.onUp(1f, 1f, 1).isEmpty())
        assertTrue(m.onTick(5000).isEmpty())
    }

    @Test
    fun aNewDownAfterAMissedUpStartsCleanly() {
        down(now = 0) // mất sự kiện nhả
        targets.ring = Bounds(300f, 100f, 340f, 140f)
        val out = down(320f, 120f, now = 500)
        assertEquals(listOf(Interacted, RingGrab(320f, 120f)), out, "thao tác cũ bị bỏ êm, không phát Cancelled / Tap")
    }
}
