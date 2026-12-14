package com.moemoesecretary.data

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Ghi / di chuyển tệp theo kiểu "ghi tạm rồi đổi tên": không bao giờ để lại tệp dở dang ở đích. */
object AtomicFiles {
    fun move(src: File, dest: File) {
        dest.parentFile?.mkdirs()
        try {
            Files.move(src.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: AtomicMoveNotSupportedException) {
            fallbackMove(src, dest)
        } catch (e: IOException) { // khác ổ đĩa / hệ tệp: sao chép sang tệp tạm cạnh đích rồi đổi tên
            fallbackMove(src, dest)
        }
    }

    private fun fallbackMove(src: File, dest: File) {
        val sibling = File(dest.parentFile, dest.name + ".moving")
        try {
            Files.copy(src.toPath(), sibling.toPath(), StandardCopyOption.REPLACE_EXISTING)
            Files.move(sibling.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
            src.delete()
        } finally {
            sibling.delete()
        }
    }

    /** Ghi [text] (UTF-8) vào [dest] bằng tệp tạm trong [tempDir] (mặc định: cạnh đích). */
    fun writeText(dest: File, text: String, tempDir: File? = null) {
        val dir = tempDir ?: dest.parentFile ?: File(".")
        dir.mkdirs()
        val tmp = File.createTempFile(dest.name + ".", ".tmp", dir)
        try {
            tmp.writeText(text, Charsets.UTF_8)
            move(tmp, dest)
        } finally {
            tmp.delete()
        }
    }
}
