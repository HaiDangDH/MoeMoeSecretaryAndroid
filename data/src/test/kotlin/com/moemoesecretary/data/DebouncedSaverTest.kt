package com.moemoesecretary.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class DebouncedSaverTest {
    @Test
    fun onlyTheLatestValueIsWrittenAfterTheDelay() = runTest {
        val written = ArrayList<Int>()
        val saver = DebouncedSaver<Int>(backgroundScope, 1500) { written.add(it) }
        saver.submit(1)
        saver.submit(2)
        advanceTimeBy(1499); runCurrent()
        assertTrue(written.isEmpty())
        advanceTimeBy(1); runCurrent()
        assertEquals(listOf(2), written)
        advanceUntilIdle()
        assertEquals(listOf(2), written, "không ghi lặp")
    }

    @Test
    fun everySubmitPushesTheDeadlineBack() = runTest {
        val written = ArrayList<Int>()
        val saver = DebouncedSaver<Int>(backgroundScope, 1500) { written.add(it) }
        saver.submit(1)
        advanceTimeBy(1000); runCurrent()
        saver.submit(2)
        advanceTimeBy(1499); runCurrent()
        assertTrue(written.isEmpty())
        advanceTimeBy(1); runCurrent()
        assertEquals(listOf(2), written)
    }

    @Test
    fun flushWritesNowAndCancelsTheTimer() = runTest {
        val written = ArrayList<Int>()
        val saver = DebouncedSaver<Int>(backgroundScope, 1500) { written.add(it) }
        saver.submit(7)
        saver.flush()
        assertEquals(listOf(7), written)
        advanceUntilIdle()
        assertEquals(listOf(7), written)
        saver.flush() // không còn gì chờ
        assertEquals(listOf(7), written)
    }

    @Test
    fun saveNowReplacesWhatWasPending() = runTest {
        val written = ArrayList<Int>()
        val saver = DebouncedSaver<Int>(backgroundScope, 1500) { written.add(it) }
        saver.submit(1)
        saver.saveNow(2)
        advanceUntilIdle()
        assertEquals(listOf(2), written)
    }

    @Test
    fun aFailedWriteIsReportedAndTheNextOneStillWorks() = runTest {
        val errors = ArrayList<String>()
        val written = ArrayList<Int>()
        var fail = true
        val saver = DebouncedSaver<Int>(backgroundScope, 100, onError = { errors.add(it.message.orEmpty()) }) {
            if (fail) throw IllegalStateException("đầy bộ nhớ")
            written.add(it)
        }
        saver.submit(1)
        advanceTimeBy(100); runCurrent()
        assertEquals(listOf("đầy bộ nhớ"), errors)
        assertTrue(written.isEmpty())
        fail = false
        saver.submit(2)
        advanceTimeBy(100); runCurrent()
        assertEquals(listOf(2), written)
    }

    @Test
    fun saveNowAsyncDoesNotSuspendTheCallerAndWritesTheLatestOnce() = runTest {
        val written = ArrayList<Int>()
        val saver = DebouncedSaver<Int>(backgroundScope, 1500) { written.add(it) }
        saver.submit(1) // hẹn giờ cũ phải bị huỷ
        saver.saveNowAsync(2)
        val last = saver.saveNowAsync(3)
        assertTrue(written.isEmpty(), "không ghi đồng bộ trong lời gọi")
        last.join()
        advanceUntilIdle()
        assertEquals(listOf(3), written, "chỉ ghi giá trị mới nhất, đúng một lần, và hẹn giờ cũ không ghi thêm")
    }
}
