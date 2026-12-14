package com.moemoesecretary.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import com.moemoesecretary.core.Settings
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Trọng tâm: lỗi treo khi bấm "Tắt nhân vật" — việc ghi cài đặt KHÔNG được phụ thuộc vào luồng của người gọi (luồng chính có thể
 * đang bị chặn).
 *
 * Phép thử "treo" dùng DataStore THẬT (tệp tạm) nhưng chỉ ghi MỘT lần. Phép thử thứ tự nhiều lần ghi dùng DataStore giả trong bộ nhớ:
 * bản thật ghi qua tệp `.tmp` rồi `File.renameTo`, mà trên JVM Windows `renameTo` không ghi đè được tệp đã có (nghi vấn khiến lần ghi
 * thứ hai thất bại âm thầm trong test) — trên Android (Linux) không bị.
 */
class SettingsStoreTest {
    private val dir: File = Files.createTempDirectory("moe-settings").toFile()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainExecutor = Executors.newSingleThreadExecutor { Thread(it, "fake-main") }
    private val errors = CopyOnWriteArrayList<Exception>()

    @AfterTest
    fun cleanup() {
        io.cancel()
        mainExecutor.shutdownNow()
        dir.deleteRecursively()
    }

    private fun storeOver(dataStore: DataStore<Preferences>) = SettingsStore(dataStore, io, debounceMs = 60_000, onError = { errors.add(it) })

    private fun realStore(): SettingsStore =
        storeOver(PreferenceDataStoreFactory.create(scope = io) { File(dir, "settings.preferences_pb") })

    /** DataStore giả trong bộ nhớ: ghi tuần tự, không đụng tệp. */
    private class InMemoryDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow<Preferences>(emptyPreferences())
        private val gate = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            gate.withLock { transform(state.value).also { state.value = it } }
    }

    @Test
    fun writeCompletesEvenWhileTheCallerThreadIsBlocked() {
        val store = realStore()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        mainExecutor.execute {
            // Giống host.save(immediate = true) trên Dispatchers.Main.immediate: chạy tới điểm treo đầu tiên NGAY trên luồng này...
            CoroutineScope(mainExecutor.asCoroutineDispatcher()).launch(start = CoroutineStart.UNDISPATCHED) {
                store.saveNow(Settings(shipName = "Nagato"))
            }
            started.countDown()
            // ...rồi luồng "chính" bị chặn (như runBlocking trong destroy()) cho tới khi test xong.
            release.await(15, TimeUnit.SECONDS)
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        try {
            val saved = runBlocking(Dispatchers.IO) { withTimeoutOrNull(5_000) { store.settings.first { it.shipName == "Nagato" } } }
            assertNotNull(saved, "lần ghi phải xong mà không cần luồng của người gọi (bản cũ: treo vĩnh viễn). Lỗi ghi: $errors")
        } finally {
            release.countDown()
        }
    }

    @Test
    fun saveNowAsyncDoesNotBlockTheCallerAndNeverWritesBackwards() = runBlocking {
        val store = storeOver(InMemoryDataStore())
        repeat(50) { store.saveNowAsync(Settings(shipName = "v$it")) } // nhiều lệnh liên tiếp, chạy lệch thứ tự trên luồng IO
        val reached = withTimeoutOrNull(5_000) { store.settings.first { it.shipName == "v49" } }
        assertNotNull(reached, "giá trị cuối phải được ghi. Lỗi ghi: $errors")
        delay(300) // các lần ghi còn lại (nếu có) không được kéo giá trị lùi về bản cũ
        assertEquals("v49", store.load().shipName)
        assertTrue(errors.isEmpty(), "không được có lỗi ghi: $errors")
    }

    @Test
    fun aDebouncedValueIsReplacedByTheLaterImmediateOne() = runBlocking {
        val store = realStore() // hẹn giờ 60 giây: nếu hẹn giờ cũ còn sống thì ghi muộn và ghi đè
        store.save(Settings(shipName = "Old"))
        store.saveNowAsync(Settings(shipName = "Final")).join()
        assertEquals("Final", store.load().shipName, "Lỗi ghi: $errors")
    }
}
