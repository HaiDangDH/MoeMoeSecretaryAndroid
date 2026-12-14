package com.moemoesecretary.core

public enum class Tier(public val key: String, public val displayName: String, public val fromPoints: Int) {
    STRANGER("stranger", "Stranger", 0),
    FRIENDLY("friendly", "Friendly", 50),
    LIKE("like", "Like", 100),
    LOVE("love", "Love", 150);

    public companion object {
        public fun fromKey(key: String): Tier? = entries.firstOrNull { it.key == key }
    }
}

/** Ảnh chụp trạng thái tương tác của nhân vật đang hiển thị. */
public data class CharacterStatus(
    val shipName: String = "",
    val points: Int = 0,
    val tier: Tier = Tier.STRANGER,
    val oathSkin: Boolean = false,
    val nextGift: Int = Affinity.GIFT_STEP,
    val pending: List<Int> = emptyList(),
    val oathed: Boolean = false,
)

/** Port 1-1 của affinity.py: điểm tương tác, bậc thoại, mốc hộp quà. */
public object Affinity {
    public const val LOVE_POINTS: Int = 150
    public val MILESTONES: List<Int> = listOf(50, 100, 150)
    public const val GIFT_STEP: Int = 1000

    /** Tên mục thoại của từng bậc (đúng tên trên Wiki). */
    public val TIER_VOICES: Map<Tier, List<String>> = mapOf(
        Tier.STRANGER to VoiceNames.AFFINITY_STRANGER,
        Tier.FRIENDLY to VoiceNames.AFFINITY_FRIENDLY,
        Tier.LIKE to VoiceNames.AFFINITY_LIKE,
        Tier.LOVE to VoiceNames.LOVE,
    )

    public fun tierForPoints(points: Int): Tier = when {
        points >= LOVE_POINTS -> Tier.LOVE
        points >= 100 -> Tier.LIKE
        points >= 50 -> Tier.FRIENDLY
        else -> Tier.STRANGER
    }

    /** Trang phục cưới (Oath Skin) luôn dùng bậc cao nhất. */
    public fun effectiveTier(points: Int, oathSkin: Boolean): Tier = if (oathSkin) Tier.LOVE else tierForPoints(points)

    public fun tierLabel(points: Int, oathSkin: Boolean): String {
        val name = effectiveTier(points, oathSkin).displayName
        return if (oathSkin) "$name (Oath Skin)" else name
    }

    /** Vừa chạm đúng mốc thăng cấp 50/100/150? Trả về mốc hoặc null. */
    public fun milestoneReached(points: Int): Int? = if (points in MILESTONES) points else null

    public fun milestoneText(points: Int): String = "${tierForPoints(points).displayName} ($points)"

    /** Vừa chạm mốc hộp quà (1000, 2000...)? */
    public fun giftMilestone(points: Int): Int? = if (points >= GIFT_STEP && points % GIFT_STEP == 0) points else null

    public fun nextGiftMilestone(points: Int): Int = (maxOf(0, points) / GIFT_STEP + 1) * GIFT_STEP

    public fun oathStatusKey(oathed: Boolean, oathSkin: Boolean): String = when {
        oathed && oathSkin -> "settings.oath_done_skin"
        oathed -> "settings.oath_done"
        oathSkin -> "settings.oath_skin"
        else -> "settings.oath_none"
    }

    /** Nhẫn Tuyên Thệ hiện khi: đủ điểm Love, chưa kết hôn, và KHÔNG đang mặc Oath Skin. */
    public fun ringVisible(points: Int, oathed: Boolean, oathSkin: Boolean): Boolean =
        points >= LOVE_POINTS && !oathed && !oathSkin

    public fun buildStatus(
        shipName: String,
        points: Int,
        oathSkin: Boolean,
        pending: List<Int> = emptyList(),
        oathed: Boolean = false,
    ): CharacterStatus = CharacterStatus(
        shipName = shipName,
        points = points,
        tier = effectiveTier(points, oathSkin),
        oathSkin = oathSkin,
        nextGift = nextGiftMilestone(points),
        pending = pending.toList(),
        oathed = oathed,
    )
}
