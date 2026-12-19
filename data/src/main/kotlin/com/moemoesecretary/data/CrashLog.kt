package com.moemoesecretary.data

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Nhật ký lỗi nhỏ ngay trong ứng dụng, để lấy được stack trace khi ứng dụng sập mà KHÔNG cần adb / Logcat: ứng dụng ghi lỗi chưa bắt (sập) và lỗi đã bắt
 * nhưng đáng ngờ vào `filesDir/last_crash.txt`; tab Công cụ hiển thị và cho sao chép. Chỉ giữ một mục mới nhất, tối đa [MAX_CHARS] ký tự.
 */
object CrashLog {
    const val FILE_NAME = "last_crash.txt"
    const val MAX_CHARS = 20_000

    fun fileIn(dir: File): File = File(dir, FILE_NAME)

    /** Ghi một mục: [where] cho biết nơi bắt được (ví dụ "sập", "chat", "lưu lịch sử"). Không bao giờ ném lỗi. */
    fun record(dir: File, where: String, error: Throwable, thread: String = Thread.currentThread().name, nowMs: Long = System.currentTimeMillis()) {
        runCatching {
            val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(nowMs))
            val text = "$stamp [$where] thread=$thread\n$trace"
            fileIn(dir).writeText(text.take(MAX_CHARS), Charsets.UTF_8)
        }
    }

    fun read(dir: File): String? = runCatching { fileIn(dir).takeIf { it.isFile }?.readText(Charsets.UTF_8)?.takeIf { it.isNotBlank() } }.getOrNull()

    fun clear(dir: File) {
        runCatching { fileIn(dir).delete() }
    }

    /** Cài bộ bắt lỗi chưa xử lý của tiến trình (cả giao diện lẫn dịch vụ nổi): ghi nhật ký rồi chuyển tiếp cho bộ xử lý mặc định của hệ thống. */
    fun install(context: Context) {
        val dir = context.applicationContext.filesDir
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            record(dir, "sập", error, thread.name)
            previous?.uncaughtException(thread, error)
        }
    }
}
