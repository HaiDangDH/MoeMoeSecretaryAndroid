package com.moemoesecretary.data

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Build
import java.io.File
import java.io.FileOutputStream

/**
 * Xử lý ảnh trang phục: cắt viền trong suốt, làm sạch alpha gần-trong-suốt, thu nhỏ rồi lưu WebP.
 * Chỉ chạy ở luồng nền. Ảnh gốc ở Wiki thường rất lớn (2000x2000+) nên LUÔN thu nhỏ trước khi đưa lên giao diện / RAM.
 */
object SkinImageProcessor {
    /** @return false nếu ảnh trong suốt hoàn toàn (không có gì để hiển thị). */
    fun process(src: File, dest: File, density: Float, tempDir: File): Boolean {
        val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(src)) { decoder, _, _ ->
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE)
            decoder.setMutableRequired(true)
        }
        val bitmap = if (decoded.config == Bitmap.Config.ARGB_8888) decoded else decoded.copy(Bitmap.Config.ARGB_8888, true)
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        ImageMath.applyAlphaCutoff(pixels)
        val bounds = ImageMath.opaqueBounds(pixels, w, h) ?: return false.also { bitmap.recycle() }

        val cropped = Bitmap.createBitmap(bounds.width, bounds.height, Bitmap.Config.ARGB_8888)
        cropped.setPixels(pixels, bounds.top * w + bounds.left, w, 0, 0, bounds.width, bounds.height)
        bitmap.recycle()

        val (tw, th) = ImageMath.targetSize(cropped.width, cropped.height, ImageMath.maxCachedHeightPx(density))
        val result = if (tw != cropped.width || th != cropped.height) Bitmap.createScaledBitmap(cropped, tw, th, true) else cropped

        tempDir.mkdirs()
        val tmp = File.createTempFile("skin.", ".webp", tempDir)
        try {
            FileOutputStream(tmp).use { out ->
                val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP
                result.compress(format, 100, out)
            }
            AtomicFiles.move(tmp, dest)
        } finally {
            tmp.delete()
            if (result !== cropped) result.recycle()
            cropped.recycle()
        }
        return true
    }
}
