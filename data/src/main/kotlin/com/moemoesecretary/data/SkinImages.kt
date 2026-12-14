package com.moemoesecretary.data

import com.moemoesecretary.core.ShipData
import com.moemoesecretary.core.Skin
import java.io.File

/** Bảo đảm ảnh trang phục đã được tải + xử lý trong cache; trả về tệp WebP sẵn dùng. Chạy ở luồng nền. */
class SkinImages(private val cache: ShipCache, private val source: AssetSource, private val tempDir: File) {
    /** @throws AccessBlocked / NetworkError / ScraperError khi không tải được; [NoImageError] nếu ảnh trong suốt hoàn toàn. */
    fun ensure(ship: ShipData, skin: Skin, density: Float): File {
        val dest = cache.skinPath(ship, skin)
        if (dest.isFile && dest.length() > 0) return dest
        val raw = cache.rawPath(ship, skin)
        try {
            source.download(skin.imageUrl, raw)
            if (!SkinImageProcessor.process(raw, dest, density, tempDir)) throw NoImageError("Ảnh ${skin.name} trong suốt hoàn toàn")
        } finally {
            raw.delete() // chỉ giữ bản đã xử lý
        }
        return dest
    }
}
