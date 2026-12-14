package com.moemoesecretary.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Gộp nhiều lần lưu liên tiếp thành MỘT lần ghi sau [delayMs] kể từ lần gọi cuối (mặc định 1,5 giây như bản Python).
 * - [submit]: hẹn ghi; giá trị mới thay thế giá trị đang chờ và dời hạn.
 * - [flush]: ghi NGAY giá trị đang chờ (gọi khi thoát / chuyển nền).
 * - [saveNowAsync]: như [saveNow] nhưng KHÔNG chặn người gọi (dùng được trên luồng chính, kể cả lúc thoát).
 * - Một lần ghi đã bắt đầu thì luôn chạy xong (không bị huỷ giữa chừng).
 * - Không bao giờ ghi lùi: mỗi lần ghi lấy giá trị MỚI NHẤT đang chờ, và các lần ghi đi tuần tự qua một mutex.
 */
class DebouncedSaver<T : Any>(
    private val scope: CoroutineScope,
    private val delayMs: Long = 1500,
    private val onError: (Exception) -> Unit = {},
    private val write: suspend (T) -> Unit,
) {
    private val mutex = Mutex()
    private val lock = Any()
    private var pending: T? = null
    private var timer: Job? = null

    fun submit(value: T) {
        synchronized(lock) {
            pending = value
            timer?.cancel()
            timer = scope.launch {
                delay(delayMs)
                try {
                    writePending()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onError(e) // ghi lỗi (đầy bộ nhớ...) không được làm sập ứng dụng; lần lưu sau sẽ thử lại
                }
            }
        }
    }

    suspend fun flush() {
        val current = currentCoroutineContext()[Job]
        synchronized(lock) { timer?.takeIf { it !== current }?.cancel() }
        writePending()
    }

    /** Ghi ngay [value] (sự kiện một lần như trao nhẫn), bỏ giá trị đang chờ cũ hơn. */
    suspend fun saveNow(value: T) {
        synchronized(lock) { pending = value }
        flush()
    }

    /**
     * Đặt giá trị chờ NGAY (đúng thứ tự gọi), huỷ hẹn giờ cũ rồi cho [scope] ghi, không chặn người gọi. Hai lệnh gọi liên tiếp có thể
     * chạy lệch thứ tự trên luồng nền, nhưng lần ghi nào chạy trước cũng lấy giá trị mới nhất nên kết quả cuối luôn là lần gọi cuối.
     */
    fun saveNowAsync(value: T): Job {
        synchronized(lock) {
            pending = value
            timer?.cancel()
            timer = null
        }
        return scope.launch {
            try {
                writePending()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e)
            }
        }
    }

    private suspend fun writePending() {
        mutex.withLock {
            val value = synchronized(lock) { pending.also { pending = null } } ?: return
            withContext(NonCancellable) { write(value) }
        }
    }
}
