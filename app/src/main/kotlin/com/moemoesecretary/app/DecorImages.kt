package com.moemoesecretary.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import com.moemoesecretary.core.DecorBackgrounds
import com.moemoesecretary.data.DecorBackgroundStore
import java.io.File

/**
 * Nạp ảnh nền màn hình decor từ ba nguồn: ảnh có sẵn trong app (`assets/decor_bg`), ảnh người dùng chọn ([DecorBackgroundStore]) hoặc ảnh
 * mặc định. Việc chọn nguồn nằm ở [DecorBackgrounds] (thuần, có test); đây chỉ là phần giải mã. Mọi hàm giải mã chạy ở luồng nền.
 * [ImageDecoder] (Android 9+) tự xoay ảnh theo EXIF và cho thu nhỏ ngay lúc giải mã, nên ảnh chụp lớn không làm tràn bộ nhớ.
 */
internal object DecorImages {
    const val ASSET_DIR = "decor_bg"

    /** Trang tải thêm hình nền (lấy từ `link tải BG.txt` trong bộ nền). */
    const val MORE_BACKGROUNDS_URL = "https://azurlane.koumakan.jp/w/index.php?title=Category:Skin_Backgrounds&fileuntil=Skin+BG+552.png#mw-category-media"

    /** Cạnh dài tối đa khi giải mã ảnh nền đầy đủ / ảnh nhỏ xem trước. */
    const val FULL_MAX_SIDE = 2560
    const val THUMB_MAX_SIDE = 360

    /** Ảnh có sẵn trong app, đã sắp xếp (mặc định đứng đầu). */
    fun listAssets(context: Context): List<String> =
        DecorBackgrounds.sortedAssets(runCatching { context.assets.list(ASSET_DIR)?.toList() }.getOrNull().orEmpty())

    /** Nạp nền theo lựa chọn trong cài đặt; nguồn đã chọn đọc không được thì lùi về ảnh mặc định. Null chỉ khi cả ảnh mặc định cũng hỏng. */
    fun loadChoice(context: Context, choice: String, maxSide: Int = FULL_MAX_SIDE): Bitmap? {
        val store = DecorBackgroundStore.from(context)
        val source = DecorBackgrounds.resolve(choice, listAssets(context), store.exists())
        val bitmap = load(context, source, store, maxSide)
        if (bitmap != null || source == DecorBackgrounds.Source.Default) return bitmap
        return load(context, DecorBackgrounds.Source.Default, store, maxSide)
    }

    fun load(context: Context, source: DecorBackgrounds.Source, store: DecorBackgroundStore, maxSide: Int): Bitmap? {
        val imageSource = when (source) {
            DecorBackgrounds.Source.Default -> ImageDecoder.createSource(context.assets, "$ASSET_DIR/${DecorBackgrounds.DEFAULT_ASSET}")
            is DecorBackgrounds.Source.Asset -> ImageDecoder.createSource(context.assets, "$ASSET_DIR/${source.name}")
            DecorBackgrounds.Source.User -> ImageDecoder.createSource(store.userFile)
        }
        return decode(imageSource, maxSide)
    }

    private fun decode(source: ImageDecoder.Source, maxSide: Int): Bitmap? = try {
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > maxSide) {
                val scale = maxSide.toFloat() / longest
                decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
            }
        }
    } catch (e: Exception) {
        null // tệp hỏng / không phải ảnh / định dạng không hỗ trợ
    } catch (e: OutOfMemoryError) {
        null
    }

    /** Tệp có phải ảnh đọc được không (chỉ đọc phần đầu tệp, chưa giải mã cả ảnh); từ chối ảnh lớn bất thường. */
    fun isReadableImage(file: File): Boolean {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        return options.outWidth in 1..MAX_PIXELS_PER_SIDE && options.outHeight in 1..MAX_PIXELS_PER_SIDE
    }

    private const val MAX_PIXELS_PER_SIDE = 20_000
}
