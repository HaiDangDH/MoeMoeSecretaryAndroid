package com.moemoesecretary.overlay

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Cầu nối màn decor <-> controller: thứ tự bật không quan trọng, thao tác đi đúng chỗ, dịch vụ tắt thì trạng thái về rỗng. */
class DecorBridgeTest {
    private class FakeHost : DecorBridge.Host {
        val calls = ArrayList<String>()
        override fun decorSet(on: Boolean) { calls += "set:$on" }
        override fun decorTap() { calls += "tap" }
        override fun decorLongPress() { calls += "hold" }
        override fun decorNextSkin() { calls += "next" }
        override fun decorSelectSkin(index: Int) { calls += "select:$index" }
    }

    @BeforeTest
    fun reset() = DecorBridge.resetForTest()

    @AfterTest
    fun cleanup() = DecorBridge.resetForTest()

    @Test
    fun aRequestMadeBeforeTheServiceIsReadyIsDeliveredOnAttach() {
        val host = FakeHost()
        DecorBridge.request(true)
        assertTrue(host.calls.isEmpty(), "chưa có controller: chỉ nhớ lại")
        assertTrue(DecorBridge.isRequested)
        DecorBridge.attach(host)
        assertEquals(listOf("set:true"), host.calls)
    }

    @Test
    fun attachWithoutARequestDoesNotEnterDecor() {
        val host = FakeHost()
        DecorBridge.attach(host)
        assertTrue(host.calls.isEmpty())
        assertFalse(DecorBridge.isRequested)
    }

    @Test
    fun requestsAfterAttachGoStraightToTheHost() {
        val host = FakeHost()
        DecorBridge.attach(host)
        DecorBridge.request(true)
        DecorBridge.request(false)
        assertEquals(listOf("set:true", "set:false"), host.calls)
        assertFalse(DecorBridge.isRequested)
    }

    @Test
    fun touchAndSkinCommandsAreRoutedToTheHost() {
        val host = FakeHost()
        DecorBridge.attach(host)
        DecorBridge.tap()
        DecorBridge.longPress()
        DecorBridge.nextSkin()
        DecorBridge.selectSkin(2)
        assertEquals(listOf("tap", "hold", "next", "select:2"), host.calls)
    }

    @Test
    fun commandsWithoutAHostAreIgnored() {
        DecorBridge.tap()
        DecorBridge.longPress()
        DecorBridge.nextSkin()
        DecorBridge.selectSkin(0)
        DecorBridge.request(false) // không ném lỗi
        assertNull(DecorBridge.ui.value.subtitle)
    }

    @Test
    fun detachClearsTheUiButRemembersTheRequest() {
        val host = FakeHost()
        DecorBridge.attach(host)
        DecorBridge.request(true)
        DecorBridge.publish { it.copy(active = true, ship = "Nagato", subtitle = DecorBridge.Subtitle("hi", "", hasVoice = true, seq = 1)) }
        assertTrue(DecorBridge.ui.value.active)

        DecorBridge.detach(host)
        assertEquals(DecorBridge.Ui(), DecorBridge.ui.value)
        assertTrue(DecorBridge.isRequested, "màn decor tự quyết định: thoát, hoặc chờ dịch vụ bật lại")
        DecorBridge.tap()
        assertEquals(listOf("set:true"), host.calls, "sau detach không gửi gì tới controller cũ")
    }

    @Test
    fun detachOfAnOldControllerDoesNotTearDownTheNewOne() {
        val old = FakeHost()
        val fresh = FakeHost()
        DecorBridge.attach(old)
        DecorBridge.attach(fresh) // dịch vụ khởi động lại
        DecorBridge.publish { it.copy(active = true, ship = "Nagato") }
        DecorBridge.detach(old)
        assertEquals("Nagato", DecorBridge.ui.value.ship, "bản cũ đóng muộn không xoá trạng thái của bản mới")
        DecorBridge.tap()
        assertEquals(listOf("tap"), fresh.calls)
    }

    @Test
    fun publishKeepsTheOtherFields() {
        DecorBridge.publish { it.copy(active = true, ship = "Nagato", skinLabels = listOf("Default", "Wedding")) }
        DecorBridge.publish { it.copy(subtitle = DecorBridge.Subtitle("hello", "note", hasVoice = false, seq = 7)) }
        val ui = DecorBridge.ui.value
        assertEquals("Nagato", ui.ship)
        assertEquals(listOf("Default", "Wedding"), ui.skinLabels)
        assertEquals(DecorBridge.Subtitle("hello", "note", false, 7), ui.subtitle)
    }
}
