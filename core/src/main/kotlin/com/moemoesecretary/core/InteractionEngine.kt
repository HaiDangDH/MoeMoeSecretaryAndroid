package com.moemoesecretary.core

import java.util.Locale
import kotlin.math.roundToLong
import kotlin.random.Random

/** Nhân vật đang hiển thị: dữ liệu tàu, chỉ số trang phục và nhóm thoại đã ghép cho TỪNG trang phục (cùng chỉ số với `ship.skins`). */
public class CharacterContext(
    public val ship: ShipData,
    public val skinIndex: Int,
    public val skinGroups: List<String?>,
) {
    public fun withSkin(index: Int): CharacterContext = CharacterContext(ship, index, skinGroups)
}

/**
 * Máy trạng thái tương tác THUẦN (không đồng hồ, không luồng, không Android): port của `Controller` trong controller.py.
 * Mọi sự kiện nhận thời điểm đơn điệu [now] (ms; trên Android: SystemClock.elapsedRealtime()) và trả về danh sách [Effect]
 * cho host thực thi. Hẹn giờ: host gọi [nextWakeupMs] để biết khi nào cần gọi [onTick].
 *
 * Mọi hàm công khai phải gọi từ MỘT luồng (luồng điều phối / main).
 */
public class InteractionEngine(
    initial: Settings,
    private val random: Random = Random.Default,
    private val clock: () -> Long = { System.currentTimeMillis() },
    /** Bản dịch của từng tàu: host giữ MỘT đối tượng cho mỗi tàu (đã nạp từ tệp). Không truyền thì engine tự giữ trong bộ nhớ (kiểm thử). */
    private val translationsFor: ((String) -> TranslationCache)? = null,
    private val sessionFor: (String) -> ChatSession, // đứng CUỐI để cú pháp lambda cuối của các nơi gọi hiện có vẫn đúng
) {
    public var settings: Settings = initial
        private set
    public var character: CharacterContext? = null
        private set
    public var focusActive: Boolean = false
        private set
    public var focusRemainingSeconds: Int = 0
        private set
    public var hover: Boolean = false
        private set

    /** Nhân vật đang bị nhấn giữ / kéo: thoại khi rảnh không được chen vào. */
    public var pressed: Boolean = false
    /** Đang mở hộp thoại (Cài đặt, Lịch sử...): thoại khi rảnh không được chen vào. */
    public var dialogOpen: Boolean = false

    /**
     * Chế độ decor (màn hình chờ trang trí): chạm / nhấn giữ vẫn phát lời thoại và âm thanh, nhưng KHÔNG cộng điểm, không sinh quà,
     * không hiện nhẫn, không phát thông báo mốc, không ghi cài đặt (xem [registerInteraction]); hộp quà và nhẫn đang chờ không bị đụng tới.
     * Chỉ tồn tại lúc chạy (không nằm trong [Settings]); do host bật / tắt trên luồng chính, như [pressed] và [dialogOpen].
     */
    public var decor: Boolean = false
    public var quitting: Boolean = false
        private set

    private var skinLabel: String = ""
    private var lastQuote: Quote? = null
    private var voiceToken = 0L

    // đa nhấp
    private var clickCount = 0
    private var clickDeadline: Long? = null

    // thoại khi rảnh
    private var idleDeadline: Long? = null
    private var idleIdx = 0

    // giữ bong bóng + hiệu ứng tới khi giọng nói hết
    private var holdToken = 0L
    private var holdDeadline: Long? = null

    // thoại riêng của trang phục (chỉ trang phục đổi cuối cùng được phát)
    private var skinVoiceToken = 0L
    private var skinVoiceDeadline: Long? = null

    // Focus Mode
    private var focusTotal = 0
    private var focusDeadline = 0L
    private var focusNextTick: Long? = null

    // Chatbot
    private class PendingChat(val session: ChatSession, val message: ChatMessage, val epoch: Int)

    private var chatReq = 0
    private var chatBusy = false
    private val pending = HashMap<Int, PendingChat>()

    // Bộ nhớ dài hạn: số hiệu yêu cầu tóm tắt đếm RIÊNG (chatReq quyết định câu trả lời chat nào còn "hiện hành")
    private class PendingSummary(val session: ChatSession, val chunk: List<ChatMessage>, val epoch: Int)

    private var summaryReq = 0
    private val summaries = HashMap<Int, PendingSummary>()

    // Dịch lời thoại: một lượt tại một thời điểm; requestId đếm RIÊNG; phản hồi của lượt đã huỷ bị bỏ qua
    private var translateReq = 0
    private var translateInFlight = 0
    private var translateJob: TranslationJob? = null
    private var translateSavedRevision = 0
    private val ownTranslations = HashMap<String, TranslationCache>()

    /** Trạng thái lượt dịch gần nhất (giao diện đọc để hiện tiến độ / lỗi / hỏi "Dịch lại?"). */
    public var translationStatus: TranslationStatus = TranslationStatus()
        private set

    /** Phạm vi của lượt dịch gần nhất (tự động hay do người dùng bấm): giao diện bấm "Dịch lại?" (REDO_STALE) thì dùng lại đúng phạm vi này. */
    public var translateScope: TranslateScope = TranslateScope.CURRENT_SKIN
        private set

    // Dịch lười: đổi trang phục / tải chữ Nhật xong trong lúc một lượt trang phục đang chạy thì làm lại một lần sau khi lượt đó xong
    private var autoAgain = false

    // Bảng tra bản dịch cho chữ đang hiện: dựng lại khi đổi danh sách câu thoại hoặc đối tượng cache của tàu
    private var lookup: TranslationLookup? = null
    private var lookupQuotes: List<Quote>? = null
    private var lookupCache: TranslationCache? = null

    // ============================================================================================ tiện ích
    private fun update(out: MutableList<Effect>, immediate: Boolean, change: (Settings) -> Settings) {
        settings = change(settings)
        out.add(Effect.Save(settings, immediate))
    }

    private fun shipName(): String = character?.ship?.name ?: ""
    private fun currentPoints(): Int = settings.interactionCounts[shipName()] ?: 0
    private fun pendingGifts(): List<Int> = settings.pendingGifts[shipName()] ?: emptyList()

    private fun isOathed(name: String = shipName()): Boolean =
        name.isNotEmpty() && settings.oathedCharacters.any { norm(it) == norm(name) }

    private fun currentSkin(): Skin? = character?.let { c -> c.ship.skins.getOrNull(c.skinIndex) }

    public fun isOathSkin(): Boolean {
        val c = character ?: return false
        val skin = c.ship.skins.getOrNull(c.skinIndex) ?: return false
        return VoiceRules.isOathSkin(skin.name, skin.aliases, c.skinGroups.getOrNull(c.skinIndex))
    }

    /** Nhẫn chỉ hiện khi: đạt Love (>= 150 điểm), chưa được trao nhẫn, và KHÔNG đang mặc Oath Skin. */
    public fun shouldShowOathRing(): Boolean =
        character != null && currentPoints() >= Affinity.LOVE_POINTS && !isOathed() && !isOathSkin()

    private fun syncIcons(out: MutableList<Effect>) {
        out.add(Effect.SetIcons(gift = pendingGifts().isNotEmpty(), ring = shouldShowOathRing(), chat = settings.chatbotEnabled && !hover))
    }

    private fun sayNotices(out: MutableList<Effect>, notices: List<Notice>, persist: Boolean = false) {
        out.add(Effect.Say(null, notices, persist))
    }

    private fun withCount(map: Map<String, Int>, name: String, value: Int): Map<String, Int> =
        LinkedHashMap(map).also { if (value > 0) it[name] = value else it.remove(name) }

    private fun withList(map: Map<String, List<Int>>, name: String, value: List<Int>): Map<String, List<Int>> =
        LinkedHashMap(map).also { if (value.isNotEmpty()) it[name] = value else it.remove(name) }

    // ============================================================================================ hẹn giờ
    private fun resetIdle(now: Long) {
        if (quitting) return
        val seconds = settings.idleVoiceInterval
        idleDeadline = if (seconds <= 0 || focusActive) null else now + seconds * 1000L
    }

    /** Thời điểm sớm nhất cần gọi [onTick] (null = không có gì chờ). */
    public fun nextWakeupMs(): Long? =
        listOfNotNull(clickDeadline, idleDeadline, holdDeadline, skinVoiceDeadline, if (focusActive) focusNextTick else null).minOrNull()

    public fun onTick(now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        if (quitting) return out
        skinVoiceDeadline?.let { if (now >= it) { skinVoiceDeadline = null; speakForSkin(skinVoiceToken, now, out) } }
        clickDeadline?.let { if (now >= it) resolveClicks(now, out) }
        holdDeadline?.let { if (now >= it) endVoiceHold(holdToken, InteractionConstants.HOLD_TAIL_MS, out) }
        if (focusActive) focusNextTick?.let { if (now >= it) focusTick(now, out) }
        idleDeadline?.let { if (now >= it) onIdle(now, out) }
        return out
    }

    // ============================================================================================ chọn câu thoại
    private fun groupQuotes(group: String?): List<Quote> {
        val c = character ?: return emptyList()
        return if (group == null) emptyList() else c.ship.quotes.filter { it.skin == group }
    }

    private fun oathUnlocked(): Boolean = isOathed() || isOathSkin()

    /** Bỏ mục thoại "sau kết hôn" khi nhân vật CHƯA kết hôn (chỉ lọc thứ sẽ PHÁT). */
    private fun playable(quotes: List<Quote>): List<Quote> =
        if (oathUnlocked()) quotes else quotes.filter { !VoiceRules.isPostOathEvent(it.event) }

    private fun quotesForCurrentSkin(): List<Quote> {
        val c = character ?: return emptyList()
        if (c.skinIndex < 0 || c.skinIndex >= c.skinGroups.size) return emptyList()
        return playable(groupQuotes(c.skinGroups[c.skinIndex]))
    }

    private fun defaultQuotes(): List<Quote> {
        val c = character ?: return emptyList()
        for ((skin, group) in c.ship.skins.zip(c.skinGroups)) {
            if (SkinMatch.isDefault(skin.name)) return playable(groupQuotes(group))
        }
        return emptyList()
    }

    private fun eventMatches(event: String, pattern: String): Boolean = PyText.strip(event).lowercase(Locale.ROOT).startsWith(pattern)

    private fun filterKind(quotes: List<Quote>, kind: String): List<Quote> {
        val patterns = EVENT_PATTERNS.getValue(kind)
        if (kind in PRIORITY_KINDS) {
            for (pattern in patterns) {
                val hits = quotes.filter { eventMatches(it.event, pattern) }
                if (hits.isNotEmpty()) return hits
            }
            return emptyList()
        }
        return quotes.filter { q -> patterns.any { eventMatches(q.event, it) } }
    }

    private fun choose(pool: List<Quote>): Quote {
        val candidates = pool.filter { it != lastQuote }.ifEmpty { pool }
        return candidates[random.nextInt(candidates.size)]
    }

    /** Chọn câu theo ngữ cảnh, ưu tiên thoại RIÊNG của trang phục đang mặc (xem `_pick_quote`). */
    private fun pickQuote(kind: String): Quote? {
        if (character == null) return null
        val own = quotesForCurrentSkin()
        var pool: List<Quote>
        if (own.isNotEmpty()) {
            pool = filterKind(own, kind)
            if (pool.isEmpty() && kind in PRIORITY_KINDS) pool = filterKind(own, "touch")
            if (pool.isEmpty() && kind != "skin") pool = filterKind(defaultQuotes(), kind)
        } else if (kind == "skin") {
            return null // trang phục không có thoại riêng: im lặng khi đổi đồ
        } else {
            pool = filterKind(defaultQuotes(), kind)
        }
        return if (pool.isEmpty()) null else choose(pool)
    }

    private fun pickVoice(names: List<String>, fallbackToDefault: Boolean, forceDefault: Boolean): Quote? {
        if (character == null || names.isEmpty()) return null
        val defaultHits = defaultQuotes().filter { VoiceRules.voiceMatches(it.event, names) }
        val tiers: List<List<Quote>> = if (forceDefault) {
            listOf(defaultHits)
        } else {
            val ownHits = quotesForCurrentSkin().filter { VoiceRules.voiceMatches(it.event, names) }
            if (fallbackToDefault) listOf(ownHits, defaultHits) else listOf(ownHits)
        }
        // Còn tiếng: ưu tiên câu CÓ file giọng (trang phục này -> bản mặc định); chỉ khi không đâu có mới hiện chữ không tiếng
        val pools = if (settings.audioVolume > 0) tiers.map { t -> t.filter { !it.audioUrl.isNullOrEmpty() } } + tiers else tiers
        for (pool in pools) if (pool.isNotEmpty()) return choose(pool)
        return null
    }

    /** Phát một câu thuộc mục [names] (bong bóng + giọng). False nếu không tìm thấy gì (người gọi tự xử lý). */
    private fun playVoiceCategory(
        names: List<String>,
        now: Long,
        out: MutableList<Effect>,
        notices: List<Notice> = emptyList(),
        fallbackToDefault: Boolean = true,
        forceDefault: Boolean = false,
        hold: Boolean = false,
    ): Boolean {
        val quote = pickVoice(names, fallbackToDefault, forceDefault) ?: return false
        sayQuote(quote, now, out, notices, hold)
        return true
    }

    private fun sayQuote(quote: Quote, now: Long, out: MutableList<Effect>, notices: List<Notice> = emptyList(), hold: Boolean = false) {
        lastQuote = quote
        voiceToken++
        val token = voiceToken
        out.add(Effect.StopAudio)
        releaseVoiceHold(out) // câu mới thay thế câu đang được giữ (nếu có)
        val volume = settings.audioVolume
        val canSpeak = character != null && !quote.audioUrl.isNullOrEmpty() && volume > 0
        val holding = hold && canSpeak
        out.add(Effect.Say(quote, notices, persist = holding, token = token))
        if (holding) beginVoiceHold(token, now, out)
        if (canSpeak) out.add(Effect.PlayAudio(quote, token, volume))
    }

    // ---- giữ bong bóng + hiệu ứng tới khi giọng nói hết ---------------------------------------
    private fun beginVoiceHold(token: Long, now: Long, out: MutableList<Effect>) {
        holdToken = token
        holdDeadline = now + (InteractionConstants.VOICE_HOLD_MAX_S * 1000).roundToLong() // chốt chặn; hẹn lại theo độ dài giọng thật
        out.add(Effect.HoldCeremony(true))
    }

    /** Host báo việc tải + phát giọng của [token] đã xong: [durationSeconds] nếu đã phát, null nếu không phát được. */
    public fun onVoiceStarted(token: Long, durationSeconds: Double?, now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        if (token != holdToken) return out // câu thường (không giữ) hoặc đã bị câu mới hơn thay thế
        if (durationSeconds == null) {
            endVoiceHold(token, InteractionConstants.HOLD_FAIL_TAIL_MS, out)
        } else {
            holdDeadline = now + ((durationSeconds + InteractionConstants.TAIL_S) * 1000).roundToLong()
        }
        return out
    }

    private fun releaseVoiceHold(out: MutableList<Effect>) {
        if (holdToken != 0L) {
            holdToken = 0L
            holdDeadline = null
            out.add(Effect.HoldCeremony(false))
        }
    }

    private fun endVoiceHold(token: Long, tailMs: Long, out: MutableList<Effect>) {
        if (token == 0L || token != holdToken) return
        releaseVoiceHold(out)
        out.add(Effect.HideBubbleAfter(tailMs, token))
    }

    // ============================================================================================ nhấp, giữ
    /** Một lần chạm hợp lệ (không phải kéo / nhấn giữ / hộp quà / nhẫn / nút chat). */
    public fun onTap(now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        resetIdle(now)
        if (character == null) return out
        clickCount++
        if (clickCount >= InteractionConstants.MAX_CLICKS) resolveClicks(now, out)
        else clickDeadline = now + InteractionConstants.CLICK_DEBOUNCE_MS // chạm tiếp thì dời hạn
        return out
    }

    private fun resolveClicks(now: Long, out: MutableList<Effect>) {
        clickDeadline = null
        val count = clickCount
        clickCount = 0
        if (count <= 0 || character == null || quitting) return
        val (points, notices) = registerInteraction(out) // +1 điểm cho CẢ cú nhấp (không phải +N)
        val names: List<String>? = if (count >= InteractionConstants.MAX_CLICKS) {
            Affinity.TIER_VOICES.getValue(Affinity.effectiveTier(points, isOathSkin())) // bậc theo điểm; Oath Skin luôn Love
        } else CLICK_VOICES[count] // 1 chạm: ngẫu nhiên (null)
        if (names != null && playVoiceCategory(names, now, out, notices)) return
        val quote = pickQuote("touch")
        if (quote == null) {
            sayNotices(out, notices.ifEmpty { listOf(Notice.NoQuotes) })
            return
        }
        sayQuote(quote, now, out, notices)
    }

    /** Nhấn giữ >= 1,5 s -> thoại Pledge của trang phục MẶC ĐỊNH (bất kể đang mặc bộ nào). */
    public fun onLongPress(now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        resetIdle(now)
        clickDeadline = null // nhấn giữ ngắt chuỗi nhấp
        clickCount = 0
        if (character == null) return out
        val (_, notices) = registerInteraction(out)
        if (!playVoiceCategory(VoiceNames.PLEDGE, now, out, notices, forceDefault = true)) {
            sayNotices(out, notices.ifEmpty { listOf(Notice.NoQuotes) })
        }
        return out
    }

    /** +1 điểm cho nhân vật hiện tại. Trả về (điểm mới, thông báo thăng cấp / quà mới / nhẫn xuất hiện). */
    private fun registerInteraction(out: MutableList<Effect>): Pair<Int, List<Notice>> {
        // Decor: chỉ ĐỌC điểm đang lưu (giọng theo bậc thân mật dùng đúng điểm thật); không +1, không ghi, không Effect, không thông báo
        if (decor) return currentPoints() to emptyList()
        val name = shipName()
        val points = currentPoints() + 1
        val notices = ArrayList<Notice>()
        Affinity.milestoneReached(points)?.let { notices.add(Notice.AffinityUp(name, Affinity.milestoneText(it))) }
        var pendingMap = settings.pendingGifts
        val gift = Affinity.giftMilestone(points)
        val pendingNow = pendingGifts()
        if (gift != null && gift !in pendingNow && gift !in (settings.claimedGifts[name] ?: emptyList())) {
            pendingMap = withList(settings.pendingGifts, name, (pendingNow + gift).sorted())
            notices.add(Notice.GiftNew(name))
        }
        update(out, immediate = false) { it.copy(interactionCounts = withCount(it.interactionCounts, name, points), pendingGifts = pendingMap) }
        syncIcons(out)
        if (points == Affinity.LOVE_POINTS && shouldShowOathRing()) notices.add(Notice.RingAvailable(name)) // vừa đạt Love
        out.add(Effect.RefreshUi)
        return points to notices
    }

    // ============================================================================================ hộp quà, nhẫn
    /** Mở một hộp quà (mốc nhỏ nhất đang chờ), phát thoại Present. */
    public fun onGiftClicked(now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        resetIdle(now)
        if (character == null || decor) return out // decor: quà đã đủ điều kiện từ trước vẫn nằm đó, chờ nhận ở màn chính
        val name = shipName()
        val pendingNow = pendingGifts()
        if (pendingNow.isEmpty()) { syncIcons(out); return out }
        val milestone = pendingNow.first()
        val rest = pendingNow.drop(1)
        val claimed = ((settings.claimedGifts[name] ?: emptyList()) + milestone).toSortedSet().toList()
        update(out, immediate = false) {
            it.copy(pendingGifts = withList(it.pendingGifts, name, rest), claimedGifts = withList(it.claimedGifts, name, claimed))
        }
        syncIcons(out) // còn hộp khác thì biểu tượng vẫn hiện
        out.add(Effect.RefreshUi)
        val notices = listOf<Notice>(Notice.GiftOpened(name, milestone))
        // Không có thoại Present ở cả trang phục lẫn bản mặc định -> dự phòng bằng Affinity (Love)
        if (!playVoiceCategory(VoiceNames.PRESENT, now, out, notices) &&
            !playVoiceCategory(Affinity.TIER_VOICES.getValue(Tier.LOVE), now, out, notices)
        ) sayNotices(out, notices)
        return out
    }

    /** Thả nhẫn trúng nhân vật: nghi thức trao nhẫn (chỉ một lần cho mỗi nhân vật). */
    public fun onRingDropped(now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        resetIdle(now)
        // Phòng thủ: điều kiện có thể đã đổi trong lúc kéo; từ chối thì host tự đưa nhẫn về ô neo
        if (character == null || quitting || decor || !shouldShowOathRing()) return out
        val name = shipName()
        update(out, immediate = true) { it.copy(oathedCharacters = it.oathedCharacters + name) } // lưu NGAY: sự kiện một lần
        out.add(Effect.SetIcons(gift = pendingGifts().isNotEmpty(), ring = false, chat = settings.chatbotEnabled && !hover))
        out.add(Effect.StartCeremony)
        out.add(Effect.RefreshUi)
        val notices = listOf<Notice>(Notice.OathDone(name))
        // Pledge của trang phục mặc định, giữ bong bóng + hiệu ứng tới khi giọng hết; thiếu thì chỉ còn thông báo chúc mừng
        if (!playVoiceCategory(VoiceNames.PLEDGE, now, out, notices, forceDefault = true, hold = true)) sayNotices(out, notices)
        return out
    }

    /** Đặt lại điểm, quà và trạng thái tuyên thệ của nhân vật hiện tại (người dùng đã xác nhận). */
    public fun resetCharacterProgress(): List<Effect> {
        val out = ArrayList<Effect>()
        if (character == null) return out
        val name = shipName()
        update(out, immediate = true) {
            it.copy(
                interactionCounts = withCount(it.interactionCounts, name, 0),
                pendingGifts = withList(it.pendingGifts, name, emptyList()),
                claimedGifts = withList(it.claimedGifts, name, emptyList()),
                oathedCharacters = it.oathedCharacters.filter { n -> norm(n) != norm(name) }, // nhẫn hiện lại khi đủ 150 điểm
            )
        }
        syncIcons(out)
        out.add(Effect.RefreshUi)
        sayNotices(out, listOf(Notice.ResetDone(name)))
        return out
    }

    // ============================================================================================ nhân vật & trang phục
    /** Một tàu vừa tải xong (hoặc null khi không còn). [label] = tên hiển thị của trang phục đang mặc. */
    public fun setCharacter(ctx: CharacterContext?, label: String, now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        cancelTranslationJob(out)
        translationStatus = TranslationStatus()
        character = ctx
        skinLabel = label
        clickDeadline = null
        clickCount = 0
        lastQuote = null
        resetChatSession(out)
        if (ctx != null) persistSkin(out)
        syncIcons(out)
        out.add(Effect.RefreshUi)
        resetIdle(now)
        autoTranslate(out)
        return out
    }

    /**
     * Chào khi nhân vật vừa nạp xong (`_on_ship_loaded` trong controller.py): phát câu Login > Self Introduction > Acquisition của
     * trang phục đang mặc (thiếu thì lấy ở trang phục mặc định), có giọng thì phát giọng. Không có câu nào thì chỉ hiện thông báo
     * "đã sẵn sàng". Host gọi SAU [setCharacter], khi ảnh đã hiện.
     */
    public fun greet(now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        val c = character ?: return out
        if (quitting) return out
        val quote = pickQuote("greeting")
        if (quote != null) sayQuote(quote, now, out) else sayNotices(out, listOf(Notice.ShipReady(c.ship.name)))
        return out
    }

    /** Đã áp dụng trang phục [index]: thông báo đổi đồ; sau SKIN_VOICE_DELAY_MS phát thoại riêng (chỉ bộ đổi cuối cùng). */
    public fun onSkinApplied(index: Int, label: String, now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        val c = character ?: return out
        character = c.withSkin(index)
        skinLabel = label
        persistSkin(out)
        syncIcons(out) // sang Oath Skin: ẩn nhẫn; về trang phục thường (chưa trao): nhẫn hiện lại
        out.add(Effect.RefreshUi)
        sayNotices(out, listOf(Notice.SkinChanged(label)))
        if (settings.skinVoice) {
            skinVoiceToken++
            skinVoiceDeadline = now + InteractionConstants.SKIN_VOICE_DELAY_MS
        }
        autoTranslate(out)
        return out
    }

    private fun persistSkin(out: MutableList<Effect>) {
        val c = character ?: return
        val skin = currentSkin() ?: return
        // config đang trỏ sang tàu khác (đang tải): không ghi nhầm trang phục của tàu cũ
        val changeShip = norm(settings.shipName) != norm(c.ship.name)
        if (!changeShip && skin.name == settings.skinName) return
        update(out, immediate = true) { it.copy(shipName = c.ship.name, skinName = skin.name) }
    }

    private fun speakForSkin(token: Long, now: Long, out: MutableList<Effect>) {
        if (quitting || token != skinVoiceToken || character == null) return
        pickQuote("skin")?.let { sayQuote(it, now, out) }
    }

    // ============================================================================================ vị trí cửa sổ
    /** Người dùng vừa thả nhân vật ở vị trí mới (điểm chân tính theo tỉ lệ màn hình): lưu có gộp 1,5 s. */
    public fun setOverlayPosition(position: OverlayPosition, now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        if (settings.overlayPosition == position) return out
        update(out, immediate = false) { it.copy(overlayPosition = position) }
        resetIdle(now)
        return out
    }

    // ============================================================================================ rảnh, Hover, cài đặt
    private fun onIdle(now: Long, out: MutableList<Effect>) {
        if (quitting || focusActive) return
        if (character != null && !dialogOpen && !pressed) {
            val count = IDLE_CYCLE.size
            for (step in 0 until count) { // mục nào cả hai bản đều thiếu thì bỏ qua, thử mục kế tiếp
                val idx = (idleIdx + step) % count
                if (playVoiceCategory(IDLE_CYCLE[idx], now, out)) {
                    idleIdx = (idx + 1) % count
                    break
                }
            }
        }
        resetIdle(now)
    }

    /** Hover Mode: chạm xuyên qua nhân vật. Đang Focus thì khoá (chỉ nháy khung đếm ngược). */
    public fun setHover(on: Boolean, notify: Boolean, now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        if (focusActive) {
            out.add(Effect.FlashCountdown)
            out.add(Effect.RefreshUi)
            return out
        }
        applyHover(on, out)
        resetIdle(now)
        if (!notify) return out
        val notices = listOf<Notice>(if (on) Notice.HoverOn else Notice.HoverOff)
        if (!playVoiceCategory(if (on) VoiceNames.START_MISSION else VoiceNames.RETURN_MISSION, now, out, notices)) sayNotices(out, notices)
        return out
    }

    private fun applyHover(on: Boolean, out: MutableList<Effect>) {
        hover = on
        out.add(Effect.SetHover(on))
        syncIcons(out) // Hover / Focus: chạm xuyên qua nhân vật -> nút chat tạm ẩn
        out.add(Effect.RefreshUi)
    }

    /** Cài đặt đổi từ giao diện Cài đặt / nhập JSON: thay thế nguyên khối (đã sanitize) rồi đồng bộ biểu tượng + hẹn giờ rảnh. */
    public fun applySettings(newSettings: Settings, now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        val old = settings
        val wasEnabled = old.chatbotEnabled
        settings = newSettings
        if (wasEnabled && !newSettings.chatbotEnabled) resetChatSession(out)
        syncIcons(out)
        resetIdle(now)
        out.add(Effect.RefreshUi)
        // Dịch lười: vừa bật "Việt" (hoặc vừa có API Key khi đang ở "Việt"); KHÔNG dịch lại khi chỉ đổi cặp xưng hô (chỉ hỏi, xem startTranslation)
        val vi = newSettings.quoteLanguage == "vi"
        if (vi && (old.quoteLanguage != "vi" || (old.chatApiKey.isBlank() && newSettings.chatApiKey.isNotBlank()))) autoTranslate(out)
        return out
    }

    /**
     * NHẬP file JSON (đã sanitize): thay thế TOÀN BỘ, kể cả điểm / quà / nhẫn / vị trí. Đây là đường duy nhất để :app ghi đè tiến trình của engine;
     * các lần ghi cài đặt thường (onExternalSettings) vẫn không đụng tới chúng. Ghi xuống ngay để lần khởi động sau và các lần ghi của engine thấy bản mới.
     */
    public fun importSettings(imported: Settings, now: Long): List<Effect> =
        applySettings(imported, now) + Effect.Save(settings, immediate = true)

    /** Đặt điểm tương tác của nhân vật HIỆN TẠI (khung chỉnh điểm). Quy tắc quà / nhẫn: xem [ProgressEditor]. */
    public fun setPoints(points: Int): List<Effect> {
        val out = ArrayList<Effect>()
        if (character == null) return out
        val name = shipName()
        val pendingBefore = pendingGifts()
        val ringBefore = shouldShowOathRing()
        update(out, immediate = true) { ProgressEditor.withPoints(it, name, points) }
        val notices = ArrayList<Notice>()
        if (pendingGifts().any { it !in pendingBefore }) notices.add(Notice.GiftNew(name))
        if (!ringBefore && shouldShowOathRing()) notices.add(Notice.RingAvailable(name))
        syncIcons(out)
        out.add(Effect.RefreshUi)
        if (notices.isNotEmpty()) sayNotices(out, notices)
        return out
    }

    /** Khoảng rảnh tính bằng GIÂY (0 = tắt); [unit] chỉ là đơn vị HIỂN THỊ trong Cài đặt. */
    public fun setIdleInterval(seconds: Int, unit: String?, notify: Boolean, now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        val clamped = if (seconds <= 0) 0 else seconds.coerceIn(Settings.IDLE_VOICE_MIN, Settings.IDLE_VOICE_MAX)
        update(out, immediate = true) {
            it.copy(idleVoiceInterval = clamped, idleVoiceUnit = if (unit in Settings.IDLE_UNITS) unit!! else it.idleVoiceUnit)
        }
        resetIdle(now)
        if (notify) sayNotices(out, listOf(Notice.IdleChanged(clamped)))
        return out
    }

    // ============================================================================================ Focus Mode
    public fun startFocus(seconds: Int, now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        if (focusActive || quitting) return out
        val secs = seconds.coerceIn(Settings.FOCUS_MIN, Settings.FOCUS_MAX)
        update(out, immediate = true) { it.copy(focusLastSeconds = secs) }
        focusActive = true
        focusTotal = secs
        focusRemainingSeconds = secs
        focusDeadline = now + secs * 1000L
        focusNextTick = now + InteractionConstants.FOCUS_TICK_MS
        idleDeadline = null // không nói chen vào khi đang tập trung
        clickDeadline = null
        clickCount = 0
        applyHover(true, out) // Hover bị khoá suốt phiên
        out.add(Effect.SetCountdown(TimeUtil.formatHms(secs.toLong())))
        val notices = listOf<Notice>(Notice.FocusStarted(TimeUtil.formatHms(secs.toLong())))
        if (!playVoiceCategory(VoiceNames.START_MISSION, now, out, notices)) sayNotices(out, notices)
        return out
    }

    private fun focusTick(now: Long, out: MutableList<Effect>) {
        if (!focusActive || quitting) return
        focusRemainingSeconds = TimeUtil.remainingSecondsMs(focusDeadline, now)
        if (focusRemainingSeconds <= 0) {
            finishFocus(completed = true, now, out)
        } else {
            focusNextTick = now + InteractionConstants.FOCUS_TICK_MS
            out.add(Effect.SetCountdown(TimeUtil.formatHms(focusRemainingSeconds.toLong())))
        }
    }

    private fun finishFocus(completed: Boolean, now: Long, out: MutableList<Effect>) {
        if (!focusActive) return
        focusActive = false
        focusRemainingSeconds = 0
        focusNextTick = null
        out.add(Effect.SetCountdown(null))
        applyHover(false, out)
        resetIdle(now)
        if (completed) {
            val notices = listOf<Notice>(Notice.FocusDone(TimeUtil.formatHms(focusTotal.toLong())))
            if (!playVoiceCategory(VoiceNames.RETURN_MISSION, now, out, notices)) sayNotices(out, notices)
        } else {
            sayNotices(out, listOf(Notice.FocusCancelled))
        }
    }

    /** Người dùng đã XÁC NHẬN huỷ Focus Mode. */
    public fun cancelFocus(now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        finishFocus(completed = false, now, out)
        return out
    }

    // ============================================================================================ Chatbot
    private fun isChatCurrent(req: Int, session: ChatSession): Boolean {
        val c = character ?: return false
        return req == chatReq && sessionFor(c.ship.name) === session
    }

    /** Bỏ mọi việc chờ câu trả lời (đổi nhân vật / tắt Chatbot / xoá lịch sử): câu về muộn vẫn được lưu nhưng không hiện lên bong bóng. */
    private fun resetChatSession(out: MutableList<Effect>) {
        chatReq++
        if (chatBusy) out.add(Effect.ChatBusy(false))
        chatBusy = false
    }

    public fun setChatbotEnabled(on: Boolean, notify: Boolean, now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        update(out, immediate = true) { it.copy(chatbotEnabled = on) }
        if (!on) resetChatSession(out)
        syncIcons(out)
        out.add(Effect.RefreshUi)
        if (notify) {
            if (on && settings.chatApiKey.isEmpty()) sayNotices(out, listOf(Notice.ChatError("no_key"))) // bật rồi mới biết thiếu Key: chỉ đường luôn
            else sayNotices(out, listOf(Notice.ChatToggled(on)))
        }
        resetIdle(now)
        return out
    }

    /** Lịch sử của tàu hiện tại vừa bị xoá từ màn hình Lịch sử: bỏ việc chờ trả lời đang dở. */
    public fun onChatHistoryCleared(): List<Effect> {
        val out = ArrayList<Effect>()
        resetChatSession(out)
        return out
    }

    /** Persona (tính cách + quan hệ HIỆN TẠI) + xưng hô + ký ức dài hạn của [session] ghim ngay sau: gửi lại ĐẦY ĐỦ mỗi lượt nên tính cách không trôi. */
    private fun buildSystemPrompt(session: ChatSession): String {
        val c = character!!
        val quotes = defaultQuotes().ifEmpty { playable(c.ship.quotes) }
        val oathSkin = isOathSkin()
        val persona = ChatbotEngine.buildPersona(
            c.ship.name, quotes, settings.chatUserName, Affinity.effectiveTier(currentPoints(), oathSkin).key, isOathed(), oathSkin,
            settings.language, skinLabel, settings.chatSystemPrompt,
        )
        // Cặp xưng hô hiệu lực (cùng cặp với bản dịch lời thoại) chỉ có nghĩa khi chat trả lời bằng tiếng Việt
        val pronouns = if (settings.language == "en") null else Pronouns.resolve(settings, c.ship.name)
        return ChatbotEngine.systemPrompt(persona, session.longTerm, settings.chatUserName, pronouns)
    }

    /** Đủ tin cũ nằm ngoài cửa sổ ngữ cảnh thì nhờ host tóm tắt nền vào ký ức dài hạn (chatbot.py: _maybe_summarize). */
    private fun maybeSummarize(session: ChatSession, out: MutableList<Effect>) {
        if (quitting || settings.chatApiKey.isEmpty()) return
        val chunk = session.summaryChunk(settings.chatHistoryLimit)
        if (chunk.isEmpty()) return
        session.summarizing = true
        val req = ++summaryReq
        summaries[req] = PendingSummary(session, chunk, session.epoch)
        val (system, user) = ChatbotEngine.summaryPrompt(session.shipName, settings.chatUserName, session.longTerm, chunk)
        out.add(Effect.CallSummary(SummaryCall(req, session.shipName, ApiSettings.from(settings), system, listOf(ROLE_USER to user))))
    }

    /** Bản tóm tắt về: gộp vào ký ức và bỏ [chunk] khỏi phần "cần tóm tắt"; còn dư tin cũ thì tóm tiếp. Lịch sử đã bị xoá trong lúc chờ -> bỏ. */
    public fun onSummaryReply(requestId: Int, rawText: String): List<Effect> {
        val out = ArrayList<Effect>()
        val p = summaries.remove(requestId) ?: return out
        if (quitting || p.epoch != p.session.epoch) return out
        if (p.session.applySummary(p.chunk, rawText)) {
            out.add(Effect.SaveChat(p.session.shipName))
            maybeSummarize(p.session, out)
        }
        return out
    }

    /** Tóm tắt lỗi: giữ nguyên tin cũ, thử lại sau vài tin nữa (không gọi API dồn dập); lỗi không hiện lên cho người dùng. */
    public fun onSummaryError(requestId: Int): List<Effect> {
        val p = summaries.remove(requestId) ?: return emptyList()
        if (p.epoch == p.session.epoch) p.session.summaryFailed()
        return emptyList()
    }

    // ============================================================================================ dịch lời thoại
    private fun cacheFor(shipName: String): TranslationCache =
        translationsFor?.invoke(shipName) ?: ownTranslations.getOrPut(shipName) { TranslationCache() }

    /** Bản dịch của tàu đang hiển thị (đối tượng host đã nạp từ tệp); null khi chưa có nhân vật. */
    public fun translations(): TranslationCache? = character?.let { cacheFor(it.ship.name) }

    /**
     * Chữ của [quote] theo `quote_language` hiện hành (xem [QuoteDisplay.displayText]); host dùng ở MỌI nơi hiện chữ lời thoại và tính thời gian hiện theo chữ này.
     * Bản dịch tra theo ĐỊNH DANH đối tượng của `ship.quotes`, nên [quote] phải là câu do engine chọn (đúng các đối tượng của tàu đang nạp).
     */
    public fun displayText(quote: Quote): String {
        val language = settings.quoteLanguage
        if (language != "vi") return QuoteDisplay.displayText(quote, language, null)
        val c = character ?: return quote.text
        val cache = cacheFor(c.ship.name)
        var l = lookup
        if (l == null || lookupQuotes !== c.ship.quotes || lookupCache !== cache) {
            l = TranslationLookup(c.ship.quotes, cache)
            lookup = l; lookupQuotes = c.ship.quotes; lookupCache = cache
        }
        return QuoteDisplay.displayText(quote, "vi", l.viFor(quote))
    }

    /** Đang chọn "Việt" / "Nhật" mà ship.json của tàu chưa có chữ Nhật (lược đồ cũ): host tải lại trang Quotes một lần rồi gọi [updateShip]. */
    public fun needsJapanese(): Boolean = settings.quoteLanguage != "en" && character?.ship?.needsJapaneseRefresh() == true

    /**
     * Thay dữ liệu của tàu ĐANG HIỂN THỊ bằng bản mới cùng tên (vừa ghép thêm chữ Nhật): giữ nguyên trang phục, nhóm thoại và mọi trạng thái khác.
     * Đang chọn "Việt" thì tiếp tục dịch lười cho trang phục hiện tại.
     */
    public fun updateShip(ship: ShipData): List<Effect> {
        val out = ArrayList<Effect>()
        val c = character ?: return out
        if (ship.name != c.ship.name) return out
        character = CharacterContext(ship, c.skinIndex, c.skinGroups)
        autoTranslate(out)
        return out
    }

    /**
     * Dịch lười trang phục hiện tại (chế độ NORMAL: chỉ dòng chưa dịch; cặp xưng hô đổi thì chỉ báo STALE) khi đang chọn "Việt".
     * Im lặng (không đổi trạng thái) khi chưa có API Key hoặc đang chờ tải chữ Nhật. Đang có lượt dịch trang phục khác chạy thì hẹn làm lại sau khi nó xong.
     */
    private fun autoTranslate(out: MutableList<Effect>) {
        if (quitting || settings.quoteLanguage != "vi") return
        val c = character ?: return
        if (c.ship.needsJapaneseRefresh() || PyText.strip(settings.chatApiKey).isEmpty()) return
        if (translateJob != null) {
            if (translateScope == TranslateScope.CURRENT_SKIN) autoAgain = true // lượt cả tàu đã bao trùm mọi trang phục
            return
        }
        val pair = Pronouns.resolve(settings, c.ship.name)
        out.addAll(startTranslation(TranslateScope.CURRENT_SKIN, pair.self, pair.user, TranslateMode.NORMAL))
    }

    private fun defaultGroupName(): String? {
        val c = character ?: return null
        for ((skin, group) in c.ship.skins.zip(c.skinGroups)) if (SkinMatch.isDefault(skin.name)) return group
        return null
    }

    private fun isPlayable(q: Quote): Boolean = oathUnlocked() || !VoiceRules.isPostOathEvent(q.event)

    private fun setTranslateStatus(out: MutableList<Effect>, status: TranslationStatus) {
        translationStatus = status
        out.add(Effect.TranslateProgress(status))
        out.add(Effect.RefreshUi)
    }

    /**
     * Bắt đầu dịch lời thoại sang tiếng Việt (nguồn: chữ Nhật; xem [TranslationJob]). [selfPronoun] / [userPronoun] là cặp xưng hô HIỆU LỰC (chuỗi rỗng ->
     * "em" / tên người dùng). Ở chế độ NORMAL, nếu có dòng đã dịch bằng cặp xưng hô khác thì KHÔNG gọi API mà báo [TranslateState.STALE] để giao diện hỏi "Dịch lại?".
     * Đang có một lượt dịch thì bỏ qua.
     */
    public fun startTranslation(scope: TranslateScope, selfPronoun: String, userPronoun: String, mode: TranslateMode = TranslateMode.NORMAL): List<Effect> {
        val out = ArrayList<Effect>()
        if (quitting || translateJob != null) return out
        translateScope = scope
        val c = character
        if (c == null) {
            setTranslateStatus(out, TranslationStatus(TranslateState.FAILED, errorKind = "no_ship"))
            return out
        }
        val name = c.ship.name
        if (PyText.strip(settings.chatApiKey).isEmpty()) {
            setTranslateStatus(out, TranslationStatus(TranslateState.FAILED, shipName = name, errorKind = "no_key"))
            return out
        }
        val pair = PronounPair(PyText.strip(selfPronoun).ifEmpty { DEFAULT_SELF_PRONOUN }, PyText.strip(userPronoun).ifEmpty { settings.chatUserName })
        val quotes = c.ship.quotes
        val scopeIndexes = when (scope) {
            TranslateScope.WHOLE_SHIP -> quotes.indices.toList()
            TranslateScope.CURRENT_SKIN -> {
                val groups = setOfNotNull(c.skinGroups.getOrNull(c.skinIndex), defaultGroupName())
                quotes.indices.filter { quotes[it].skin in groups && isPlayable(quotes[it]) }
            }
        }
        val cache = cacheFor(name)
        val plan = TranslationPlanner.plan(quotes, TranslationKeys.of(quotes), scopeIndexes, cache, pair, mode)
        if (mode == TranslateMode.NORMAL && plan.stale > 0) {
            setTranslateStatus(out, TranslationStatus(TranslateState.STALE, shipName = name, oldPair = cache.pair, newPair = pair.id))
            return out
        }
        if (plan.lines.isEmpty()) {
            setTranslateStatus(out, TranslationStatus(TranslateState.NOTHING, shipName = name))
            return out
        }
        cache.usePair(pair.id)
        translateSavedRevision = cache.revision - 1 // buộc ghi một lần ngay bước đầu để lưu cặp xưng hô mới
        val job = TranslationJob(name, plan.lines, pair, cache)
        translateJob = job
        advanceTranslation(job.start(), out, null)
        return out
    }

    private fun advanceTranslation(step: JobStep, out: MutableList<Effect>, error: ChatApiError?) {
        val job = translateJob ?: return
        val cache = cacheFor(job.shipName)
        if (cache.revision != translateSavedRevision) {
            translateSavedRevision = cache.revision
            out.add(Effect.SaveTranslations(job.shipName))
        }
        when (step) {
            is JobStep.Call -> {
                val req = ++translateReq
                translateInFlight = req
                val p = step.call
                val call = TranslateCall(
                    req, job.shipName, ApiSettings.from(settings), p.systemPrompt, listOf(ROLE_USER to p.userContent),
                    p.maxTokens, TranslateLimits.TEMPERATURE, p.delayMs,
                )
                out.add(Effect.CallTranslate(call))
                setTranslateStatus(out, TranslationStatus(TranslateState.RUNNING, job.shipName, job.done, job.total, job.skipped))
            }
            JobStep.Finished -> {
                translateJob = null
                translateInFlight = 0
                setTranslateStatus(out, TranslationStatus(TranslateState.DONE, job.shipName, job.done, job.total, job.skipped))
                if (autoAgain) { // trong lúc dịch trang phục cũ người dùng đã đổi trang phục: dịch nốt trang phục mới
                    autoAgain = false
                    autoTranslate(out)
                }
            }
            is JobStep.Failed -> {
                translateJob = null
                translateInFlight = 0
                autoAgain = false // lỗi (hết hạn mức, sai khoá...): không tự gọi API lại
                setTranslateStatus(
                    out,
                    TranslationStatus(
                        TranslateState.FAILED, job.shipName, job.done, job.total, job.skipped,
                        errorKind = step.kind, errorStatus = error?.status ?: 0, errorModel = error?.model ?: "",
                    ),
                )
            }
        }
    }

    /** Một lô dịch về. Phản hồi của lượt đã huỷ / đã đổi tàu bị bỏ qua. */
    public fun onTranslateReply(requestId: Int, rawText: String): List<Effect> {
        val out = ArrayList<Effect>()
        val job = translateJob ?: return out
        if (requestId != translateInFlight) return out
        translateInFlight = 0
        advanceTranslation(job.onReply(rawText), out, null)
        return out
    }

    public fun onTranslateError(requestId: Int, error: ChatApiError): List<Effect> {
        val out = ArrayList<Effect>()
        val job = translateJob ?: return out
        if (requestId != translateInFlight) return out
        translateInFlight = 0
        advanceTranslation(job.onError(error.kind), out, error)
        return out
    }

    /** Người dùng bấm huỷ: giữ phần đã dịch (đã ghi), bỏ lô đang chờ. */
    public fun cancelTranslation(): List<Effect> {
        val out = ArrayList<Effect>()
        val job = translateJob ?: return out
        cancelTranslationJob(out)
        setTranslateStatus(out, TranslationStatus(TranslateState.CANCELLED, job.shipName, job.done, job.total, job.skipped))
        return out
    }

    /** Dừng lượt dịch đang chạy (nếu có): ghi phần đã dịch, báo host huỷ lệnh gọi đang chờ. Không đổi [translationStatus]. */
    private fun cancelTranslationJob(out: MutableList<Effect>) {
        val job = translateJob ?: return
        translateJob = null
        translateInFlight = 0
        autoAgain = false
        val cache = cacheFor(job.shipName)
        if (cache.revision != translateSavedRevision) {
            translateSavedRevision = cache.revision
            out.add(Effect.SaveTranslations(job.shipName))
        }
        out.add(Effect.CancelTranslate)
    }

    /** Người dùng gửi tin. Trả về [Effect.CallChat] để host gọi API ở luồng nền (không bao giờ gọi mạng trên luồng chính). */
    public fun onChatSubmit(text: String, now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        val clean = normalizeInput(text)
        if (clean.isEmpty() || quitting || chatBusy) return out
        resetIdle(now)
        val c = character
        if (c == null) { sayNotices(out, listOf(Notice.ChatNeedShip)); return out }
        if (settings.chatApiKey.isEmpty()) { sayNotices(out, listOf(Notice.ChatError("no_key"))); return out } // giữ chữ trong ô nhập
        val session = sessionFor(c.ship.name)
        val message = session.addUser(clean, clock(), skinLabel)
        out.add(Effect.SaveChat(c.ship.name))
        chatReq++
        val req = chatReq
        chatBusy = true
        pending[req] = PendingChat(session, message, session.epoch)
        out.add(Effect.ChatBusy(true))
        sayNotices(out, listOf(Notice.ChatThinking), persist = true)
        out.add(
            Effect.CallChat(ChatCall(req, c.ship.name, ApiSettings.from(settings), buildSystemPrompt(session), session.contextTurns(settings.chatHistoryLimit))),
        )
        return out
    }

    public fun onChatReply(requestId: Int, rawText: String, now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        if (quitting) return out
        val p = pending[requestId] ?: return out
        val text = normalizeOutput(rawText)
        if (text.isEmpty() && p.epoch == p.session.epoch) return failChat(requestId, ChatApiError("empty"), out)
        pending.remove(requestId)
        val current = isChatCurrent(requestId, p.session)
        if (p.epoch != p.session.epoch) { // lịch sử vừa bị xoá trong lúc chờ: bỏ câu trả lời mồ côi
            if (current) resetChatSession(out)
            return out
        }
        p.session.addAssistant(text, clock(), skinLabel)
        out.add(Effect.SaveChat(p.session.shipName))
        maybeSummarize(p.session, out)
        if (!current) return out // đã đổi nhân vật / tắt Chatbot: đã lưu, không hiện lên bong bóng của người khác
        chatBusy = false
        out.add(Effect.ChatBusy(false))
        if (settings.chatbotEnabled) {
            voiceToken++ // câu mới thay thế mọi lời thoại / việc tải giọng đang chờ
            out.add(Effect.StopAudio)
            releaseVoiceHold(out)
            out.add(Effect.ShowReply(text, displaySeconds(text)))
        } else {
            out.add(Effect.HideBubble)
        }
        return out
    }

    public fun onChatError(requestId: Int, error: ChatApiError, now: Long): List<Effect> {
        val out = ArrayList<Effect>()
        if (quitting) return out
        return failChat(requestId, error, out)
    }

    private fun failChat(requestId: Int, error: ChatApiError, out: MutableList<Effect>): List<Effect> {
        val p = pending.remove(requestId) ?: return out
        val current = isChatCurrent(requestId, p.session)
        if (p.epoch == p.session.epoch && p.session.dropLast(p.message)) out.add(Effect.SaveChat(p.session.shipName)) // tin chưa có hồi đáp: gỡ đi
        if (!current) return out
        chatBusy = false
        out.add(Effect.ChatBusy(false))
        out.add(Effect.RestoreChatInput(p.message.content))
        sayNotices(out, listOf(Notice.ChatError(error.kind, error.status, error.model.ifEmpty { settings.chatModel })))
        return out
    }

    // ============================================================================================ thoát
    /** Dừng mọi hẹn giờ và xả cài đặt ngay (OverlayService.onDestroy). */
    public fun shutdown(): List<Effect> {
        val out = ArrayList<Effect>()
        if (quitting) return out
        quitting = true
        cancelTranslationJob(out)
        clickDeadline = null; idleDeadline = null; holdDeadline = null; skinVoiceDeadline = null; focusNextTick = null
        out.add(Effect.StopAudio)
        out.add(Effect.Save(settings, immediate = true))
        return out
    }

    private companion object {
        val CLICK_VOICES: Map<Int, List<String>> = mapOf(2 to VoiceNames.DETAILS, 3 to VoiceNames.TOUCH, 4 to VoiceNames.SPECIAL_TOUCH)
        val IDLE_CYCLE: List<List<String>> = listOf(VoiceNames.TASK, VoiceNames.MAIL, VoiceNames.COMMISSION, VoiceNames.TASK_COMPLETE)
        val EVENT_PATTERNS: Map<String, List<String>> = mapOf(
            "touch" to listOf("secretary (idle)", "secretary (touch)", "details"),
            "greeting" to listOf("login", "self introduction", "acquisition"),
            // Khi đổi trang phục: ưu tiên câu giới thiệu bộ đồ ("Acquisition" / "Ship Description")
            "skin" to listOf("acquisition", "login", "self introduction", "ship description"),
        )
        val PRIORITY_KINDS: Set<String> = setOf("greeting", "skin")
    }
}
