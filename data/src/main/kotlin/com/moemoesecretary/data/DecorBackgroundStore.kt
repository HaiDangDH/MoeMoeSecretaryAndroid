package com.moemoesecretary.data

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Kết quả chép một ảnh nền người dùng chọn vào bộ nhớ riêng của app. */
enum class BackgroundSaveResult { OK, TOO_BIG, INVALID, FAILED }

/**
 * Ảnh nền decor do người dùng chọn từ thư viện: chép vào bộ nhớ riêng của app (`filesDir/decor/user_background.img`), nên không cần quyền
 * đọc bộ nhớ và ảnh còn dùng được khi ảnh gốc bị xoá. Ảnh này KHÔNG nằm trong file xuất cài đặt.
 * Chỉ có một ảnh: chọn ảnh mới thì thay ảnh cũ; ảnh hỏng / quá lớn thì giữ nguyên ảnh cũ.
 */
class DecorBackgroundStore(private val dir: File) {
    val userFile: File get() = File(dir, USER_FILE_NAME)

    fun exists(): Boolean = userFile.isFile && userFile.length() > 0

    /** Dấu nhận biết ảnh đã đổi (dùng làm khoá nạp lại ảnh); rỗng khi chưa có ảnh. */
    fun stamp(): String = if (exists()) "${userFile.lastModified()}-${userFile.length()}" else ""

    /**
     * Chép [input] vào tệp tạm; chỉ khi không vượt [maxBytes] và [validate] (kiểm tra tệp tạm có phải ảnh đọc được) chấp nhận
     * thì mới thay ảnh cũ, bằng cách đổi tên nguyên tử. Không bao giờ để lại ảnh dở dang.
     */
    fun save(input: InputStream, maxBytes: Long = MAX_BYTES, validate: (File) -> Boolean = { true }): BackgroundSaveResult {
        dir.mkdirs()
        val tmp = try {
            File.createTempFile("bg.", ".tmp", dir)
        } catch (e: IOException) {
            return BackgroundSaveResult.FAILED
        }
        try {
            var total = 0L
            tmp.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) return BackgroundSaveResult.TOO_BIG
                    out.write(buffer, 0, n)
                }
            }
            if (total == 0L || !validate(tmp)) return BackgroundSaveResult.INVALID
            AtomicFiles.move(tmp, userFile)
            return BackgroundSaveResult.OK
        } catch (e: IOException) {
            return BackgroundSaveResult.FAILED
        } finally {
            tmp.delete()
        }
    }

    /** Xoá ảnh người dùng (nếu có). */
    fun clear() {
        userFile.delete()
    }

    companion object {
        const val USER_FILE_NAME = "user_background.img"

        /** Trần dung lượng ảnh chép vào app (ảnh chụp điện thoại thường 2–10 MB). */
        const val MAX_BYTES = 40L * 1024 * 1024

        fun from(context: Context): DecorBackgroundStore = DecorBackgroundStore(File(context.filesDir, "decor"))
    }
}
