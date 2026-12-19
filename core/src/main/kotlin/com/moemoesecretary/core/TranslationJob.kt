package com.moemoesecretary.core

/** Phạm vi dịch: trang phục đang mặc + nhóm Default, hoặc cả tàu. */
public enum class TranslateScope { CURRENT_SKIN, WHOLE_SHIP }

/**
 * NORMAL: chỉ dịch dòng chưa có bản dịch (cặp xưng hô đã đổi thì báo [TranslateState.STALE] thay vì tự dịch);
 * REDO_STALE: dịch lại các dòng đã dịch bằng cặp xưng hô KHÁC + các dòng bị bỏ cuộc; REDO_ALL: dịch lại mọi dòng trong phạm vi.
 */
public enum class TranslateMode { NORMAL, REDO_STALE, REDO_ALL }

public enum class TranslateState { IDLE, RUNNING, DONE, CANCELLED, FAILED, STALE, NOTHING }

/**
 * Trạng thái lượt dịch để giao diện hiện ("đã dịch [done]/[total]"). [skipped] = số dòng bị bỏ cuộc (giữ tiếng Anh).
 * [errorKind] (xem [ChatErrorKinds], thêm `no_ship`) chỉ có khi FAILED; [oldPair] / [newPair] chỉ có khi STALE.
 */
public data class TranslationStatus(
    val state: TranslateState = TranslateState.IDLE,
    val shipName: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val skipped: Int = 0,
    val errorKind: String = "",
    val errorStatus: Int = 0,
    val errorModel: String = "",
    val oldPair: String = "",
    val newPair: String = "",
)

public object TranslationPlanner {
    /** Sự kiện mà ứng dụng không bao giờ dùng tới nên không dịch (tốn hạn mức API vô ích): quà Valentine. Khớp theo tên sự kiện đã chuẩn hoá. */
    private val UNUSED_EVENT_WORDS = listOf("valentine")

    public fun isUnusedEvent(event: String): Boolean {
        val n = norm(event)
        return UNUSED_EVENT_WORDS.any { it in n }
    }

    /** [lines] = các dòng cần dịch; [stale] = số dòng ĐÃ dịch nhưng bằng cặp xưng hô khác (chưa tính vào [lines] ở chế độ NORMAL). */
    public class Plan(public val lines: List<TranslateLine>, public val stale: Int)

    /** [scopeIndexes] = chỉ số trong [quotes] thuộc phạm vi; [keys] = [TranslationKeys.of] của [quotes]. Dòng không có chữ Nhật bị bỏ (giữ tiếng Anh). */
    public fun plan(
        quotes: List<Quote>,
        keys: List<String>,
        scopeIndexes: List<Int>,
        cache: TranslationCache,
        pair: PronounPair,
        mode: TranslateMode,
    ): Plan {
        val lines = ArrayList<TranslateLine>()
        var stale = 0
        for (i in scopeIndexes) {
            val q = quotes.getOrNull(i) ?: continue
            val ja = q.textJa?.trim().orEmpty()
            if (ja.isEmpty() || isUnusedEvent(q.event)) continue
            val key = keys[i]
            val e = cache.entry(key)?.takeIf { it.hash == TextHash.of(ja) } // null = chưa có, hoặc chữ Nhật đã đổi
            val needs = when {
                mode == TranslateMode.REDO_ALL -> true
                e == null -> true
                e.vi == null -> mode == TranslateMode.REDO_STALE || e.tries < TranslationCache.MAX_TRIES // đã bỏ cuộc
                e.pair != pair.id -> { stale++; mode == TranslateMode.REDO_STALE }
                else -> false
            }
            if (needs) lines.add(TranslateLine(key, ja, q.text))
        }
        return Plan(lines, stale)
    }
}

/** Một yêu cầu API đã dựng sẵn (engine gắn thêm [ApiSettings] khi đóng thành [TranslateCall]). */
public class PlannedCall(
    public val systemPrompt: String,
    public val userContent: String,
    public val delayMs: Long,
    public val maxTokens: Int,
    public val lineCount: Int,
)

public sealed interface JobStep {
    public class Call(public val call: PlannedCall) : JobStep
    public data object Finished : JobStep
    public class Failed(public val kind: String) : JobStep
}

/**
 * Máy trạng thái THUẦN của một lượt dịch: chia lô, đọc phản hồi, thử lại các dòng thiếu, tách đôi lô bị chặn để cô lập dòng gây chặn,
 * lùi nhịp khi 429 / lỗi mạng. Không gọi mạng, không hẹn giờ: mỗi bước trả [JobStep]; thời gian chờ nằm trong [PlannedCall.delayMs] cho host thực hiện.
 * Bản dịch ghi thẳng vào [cache]; [done] / [skipped] / [total] cho tiến độ.
 */
public class TranslationJob(
    public val shipName: String,
    lines: List<TranslateLine>,
    private val pair: PronounPair,
    private val cache: TranslationCache,
) {
    private class Batch(val lines: List<TranslateLine>, val round: Int, val attempt: Int, val delayMs: Long)

    private val queue = ArrayDeque<Batch>()
    private var current: Batch? = null
    private var calls = 0
    private val maxCalls: Int
    private val system: String = TranslationPrompts.systemPrompt(shipName, pair)

    public val total: Int = lines.size
    public var done: Int = 0
        private set
    public var skipped: Int = 0
        private set

    init {
        val batches = TranslationBatches.split(lines)
        for (b in batches) queue.addLast(Batch(b, 0, 0, 0L))
        maxCalls = batches.size * 6 + 20
    }

    /** Lô đầu tiên (hoặc [JobStep.Finished] nếu không có gì để dịch). */
    public fun start(): JobStep = next()

    private fun giveUp(line: TranslateLine) {
        cache.markGivenUp(line.key, line.ja, pair.id)
        skipped++
    }

    private fun next(): JobStep {
        if (calls >= maxCalls) { // hết ngân sách gọi API: bỏ cuộc các dòng còn lại để không quay vòng mãi
            for (b in queue) b.lines.forEach { giveUp(it) }
            queue.clear()
            return JobStep.Finished
        }
        val b = queue.removeFirstOrNull() ?: return JobStep.Finished
        current = b
        calls++
        return JobStep.Call(PlannedCall(system, TranslationPrompts.userContent(b.lines), b.delayMs, TranslateLimits.MAX_TOKENS, b.lines.size))
    }

    /** Phản hồi của lô vừa gửi. */
    public fun onReply(raw: String): JobStep {
        val b = current ?: return next()
        current = null
        val parsed = TranslationParser.parse(raw)
        val missing = ArrayList<TranslateLine>()
        b.lines.forEachIndexed { i, line ->
            val vi = parsed[i]
            if (vi != null) {
                cache.putTranslation(line.key, line.ja, vi, pair.id)
                done++
            } else {
                missing.add(line)
            }
        }
        if (missing.isNotEmpty()) {
            // Thử lại RIÊNG các dòng thiếu một lần; vẫn thiếu thì bỏ cuộc (giữ tiếng Anh)
            if (b.round == 0) queue.addFirst(Batch(missing, 1, 0, 0L)) else missing.forEach { giveUp(it) }
        }
        return next()
    }

    /** Lỗi của lô vừa gửi ([kind] xem [ChatErrorKinds]). */
    public fun onError(kind: String): JobStep {
        val b = current ?: return next()
        current = null
        when (kind) {
            "blocked", "empty" -> {
                if (b.lines.size > 1) { // tách đôi để cô lập dòng bị chặn
                    val mid = b.lines.size / 2
                    queue.addFirst(Batch(b.lines.subList(mid, b.lines.size), b.round, 0, 0L))
                    queue.addFirst(Batch(b.lines.subList(0, mid), b.round, 0, 0L))
                } else {
                    b.lines.forEach { giveUp(it) }
                }
            }
            "quota" -> return retry(b, TranslateLimits.QUOTA_BACKOFF_MS, kind)
            "timeout", "network", "server" -> return retry(b, TranslateLimits.NETWORK_BACKOFF_MS, kind)
            else -> return JobStep.Failed(kind) // no_key, bad_key, quota_day, region, model, endpoint, generic: dừng, không thử lại
        }
        return next()
    }

    private fun retry(b: Batch, delays: List<Long>, kind: String): JobStep {
        if (b.attempt >= delays.size) return JobStep.Failed(kind)
        queue.addFirst(Batch(b.lines, b.round, b.attempt + 1, delays[b.attempt]))
        return next()
    }
}
