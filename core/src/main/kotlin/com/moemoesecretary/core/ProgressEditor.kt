package com.moemoesecretary.core

/**
 * Chỉnh tay điểm tương tác của một nhân vật (khung "Chỉnh điểm Affinity" ở tab Nhân vật). Hàm THUẦN trên [Settings]: cho cùng một kết quả
 * dù dịch vụ đang chạy (engine gọi hàm này) hay đang tắt (:app gọi hàm này rồi ghi thẳng DataStore).
 *
 * Quy tắc thống nhất khi điểm đổi:
 * - Bậc thoại 50 / 100 / 150 và việc hiện nhẫn được SUY RA từ điểm ([Affinity.tierForPoints], [Affinity.ringVisible]): không có trạng thái riêng để sửa.
 * - Hộp quà (mỗi 1000 điểm): quà đã "đạt" = mọi mốc 1000, 2000... không vượt quá điểm mới.
 *   · mốc đã nhận mà vượt điểm mới -> bỏ dấu "đã nhận" (qua lại mốc đó sẽ được quà lại);
 *   · mốc đã đạt mà chưa nhận -> thành quà đang chờ (kể cả khi tăng điểm vượt nhiều mốc một lúc);
 *   · quà đang chờ mà vượt điểm mới -> bị xoá.
 * - Trạng thái tuyên thệ KHÔNG đổi theo điểm (đã kết hôn thì vẫn kết hôn). Muốn xoá thì dùng "Đặt lại điểm & quà".
 */
public object ProgressEditor {
    public const val MAX_POINTS: Int = 999_999

    public fun clampPoints(points: Int): Int = points.coerceIn(0, MAX_POINTS)

    /** Các mốc hộp quà đã đạt với [points] điểm: 1000, 2000... */
    public fun giftMilestonesUpTo(points: Int): List<Int> = (1..clampPoints(points) / Affinity.GIFT_STEP).map { it * Affinity.GIFT_STEP }

    public fun withPoints(settings: Settings, ship: String, points: Int): Settings {
        if (ship.isBlank()) return settings
        val p = clampPoints(points)
        val earned = giftMilestonesUpTo(p)
        val claimed = (settings.claimedGifts[ship] ?: emptyList()).filter { it in earned }
        val pending = earned.filter { it !in claimed }
        return settings.copy(
            interactionCounts = settings.interactionCounts.with(ship, p.takeIf { it > 0 }),
            pendingGifts = settings.pendingGifts.with(ship, pending.takeIf { it.isNotEmpty() }),
            claimedGifts = settings.claimedGifts.with(ship, claimed.takeIf { it.isNotEmpty() }),
        )
    }

    /**
     * NHẬP file JSON: với nhân vật mà file đổi ĐIỂM nhưng không đụng tới quà (pending_gifts / claimed_gifts giống bản hiện tại), quà được đối soát theo
     * quy tắc ở trên (người dùng chỉ sửa điểm trong file xuất thì quà tự theo). Nếu file có sửa cả quà thì giữ nguyên văn file. Tuyên thệ luôn lấy từ file.
     */
    public fun reconcileImport(current: Settings, imported: Settings): Settings {
        var result = imported
        for (ship in imported.interactionCounts.keys + current.interactionCounts.keys) {
            val before = current.interactionCounts[ship] ?: 0
            val after = imported.interactionCounts[ship] ?: 0
            if (before == after) continue
            val giftsUntouched = imported.pendingGifts[ship] == current.pendingGifts[ship] && imported.claimedGifts[ship] == current.claimedGifts[ship]
            if (giftsUntouched) result = withPoints(result, ship, after)
        }
        return result
    }

    private fun <V> Map<String, V>.with(key: String, value: V?): Map<String, V> =
        LinkedHashMap(this).also { if (value != null) it[key] = value else it.remove(key) }
}
