package com.moemoesecretary.overlay

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.moemoesecretary.core.ShipData
import com.moemoesecretary.core.Skin
import com.moemoesecretary.core.SkinMatch
import com.moemoesecretary.data.NoImageError
import com.moemoesecretary.data.ShipCache
import com.moemoesecretary.data.SkinImages
import com.moemoesecretary.data.WikiScraper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Nhân vật đã nạp: dữ liệu + nhóm thoại ghép cho TỪNG trang phục + tên hiển thị của từng trang phục. */
internal class LoadedShip(val ship: ShipData, val groups: List<String?>, val labels: List<String>)

/** Nạp nhân vật: cache trước, Wiki sau (chỉ MediaWiki API); tải + xử lý ảnh trang phục. Mọi hàm chạy ở luồng nền. */
internal class ShipLoader(private val cache: ShipCache, private val scraper: WikiScraper, private val images: SkinImages) {
    private companion object {
        const val TAG = "MoeShip"
    }

    /** @throws com.moemoesecretary.data.ShipNotFound / AccessBlocked / NetworkError / NoImageError */
    suspend fun load(query: String): LoadedShip = withContext(Dispatchers.IO) {
        val ship = cache.find(query) ?: scraper.fetchShip(query).also { cache.store(query, it) }
        if (ship.skins.isEmpty()) throw NoImageError(ship.name)
        val quoteGroups = SkinMatch.quoteGroups(ship.quotes)
        val groups = SkinMatch.matchSkins(ship.skins, quoteGroups)
        // Chẩn đoán "không có voice": Logcat, lọc theo thẻ MoeShip. Trang phục mặc định phải ghép được nhóm thoại (thường tên "Default").
        Log.i(TAG, "${ship.name}: trang phục=${ship.skins.map { it.name }} | nhóm thoại=$quoteGroups | ghép=$groups")
        LoadedShip(ship, groups, SkinMatch.skinLabels(ship.skins, groups))
    }

    /** Bitmap đã cắt viền + thu nhỏ của một trang phục (tải về nếu chưa có). */
    suspend fun bitmap(ship: ShipData, skin: Skin, density: Float): Bitmap = withContext(Dispatchers.IO) {
        val file = images.ensure(ship, skin, density)
        BitmapFactory.decodeFile(file.path) ?: throw NoImageError(skin.name)
    }
}
