package com.moemoesecretary.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextUtils
import android.text.TextPaint
import android.view.View
import android.view.WindowManager
import kotlin.math.ceil

/** Bong bóng thoại: chữ lời thoại + dòng thông báo (màu hồng) phía trên, nền trắng bo góc, đuôi chỉ xuống nhân vật. */
@SuppressLint("ViewConstructor")
internal class BubbleView(context: Context, private val density: Float) : View(context) {
    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3D2C3E.toInt(); textSize = BODY_SP * density }
    private val noticePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE75480.toInt(); textSize = NOTICE_SP * density; isFakeBoldText = true }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF5FFFFFF.toInt() }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFFB6C9.toInt(); strokeWidth = BubbleMath.BORDER_DP * density }
    private val path = Path()
    private val body = RectF()

    private var bodyLayout: StaticLayout? = null
    private var noticeLayout: StaticLayout? = null
    var tailX = 0
        set(value) { field = value; invalidate() }

    private fun px(dp: Int): Int = (dp * density).toInt()

    /**
     * Dựng bố cục chữ và trả về kích thước bong bóng (px), luôn nằm trong [maxTextWidth] (bề rộng chữ) và [maxHeight] (cả bong bóng):
     * quá cao thì co chữ dần (tới [BubbleMath.MIN_TEXT_SCALE]), vẫn quá cao thì cắt bớt dòng cuối của lời thoại và thêm "…".
     */
    fun setContent(text: String, notice: String, maxTextWidth: Int, maxHeight: Int): Pair<Int, Int> {
        val budget = maxOf(1, maxHeight - 2 * px(BubbleMath.PAD_DP) - px(BubbleMath.TAIL_H_DP))
        fun build(scale: Float, bodyMaxLines: Int) {
            bodyPaint.textSize = BODY_SP * density * scale
            noticePaint.textSize = NOTICE_SP * density * scale
            bodyLayout = if (text.isNotEmpty()) makeLayout(text, bodyPaint, maxTextWidth, bodyMaxLines) else null
            noticeLayout = if (notice.isNotEmpty()) makeLayout(notice, noticePaint, maxTextWidth, Int.MAX_VALUE) else null
        }
        fun textHeight(): Int {
            var h = (bodyLayout?.height ?: 0) + (noticeLayout?.height ?: 0)
            if (bodyLayout != null && noticeLayout != null) h += px(BubbleMath.NOTICE_GAP_DP)
            return h
        }
        val scale = BubbleMath.fitScale(budget) { s -> build(s, Int.MAX_VALUE); textHeight() }
        build(scale, Int.MAX_VALUE)
        bodyLayout?.let { body ->
            if (textHeight() > budget) { // co hết cỡ vẫn quá cao: chỉ giữ số dòng còn vừa
                val lineHeight = body.height / maxOf(1, body.lineCount)
                build(scale, BubbleMath.maxLinesFor(budget, textHeight() - body.height, lineHeight))
            }
        }
        val textW = maxOf(bodyLayout?.let { widest(it) } ?: 0, noticeLayout?.let { widest(it) } ?: 0)
        val w = textW + 2 * px(BubbleMath.PAD_DP)
        val h = textHeight() + 2 * px(BubbleMath.PAD_DP) + px(BubbleMath.TAIL_H_DP)
        return maxOf(w, px(2 * (BubbleMath.RADIUS_DP + BubbleMath.TAIL_HALF_W_DP + BubbleMath.BORDER_DP))) to h
    }

    private fun widest(l: StaticLayout): Int {
        var m = 0f
        for (i in 0 until l.lineCount) m = maxOf(m, l.getLineWidth(i))
        return ceil(m).toInt()
    }

    private fun makeLayout(text: String, paint: TextPaint, width: Int, maxLines: Int): StaticLayout {
        val b = StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.05f)
        if (maxLines != Int.MAX_VALUE) b.setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END) // bị cắt thì dòng cuối kết thúc bằng "…"
        return b.build()
    }

    private companion object {
        const val BODY_SP = 15f
        const val NOTICE_SP = 13f
    }

    override fun onDraw(canvas: Canvas) {
        val tail = px(BubbleMath.TAIL_H_DP).toFloat()
        body.set(stroke.strokeWidth / 2, stroke.strokeWidth / 2, width - stroke.strokeWidth / 2, height - tail)
        val r = BubbleMath.RADIUS_DP * density
        canvas.drawRoundRect(body, r, r, fill)
        val half = BubbleMath.TAIL_HALF_W_DP * density
        path.reset()
        path.moveTo(tailX - half, body.bottom - 1f); path.lineTo(tailX.toFloat(), height - stroke.strokeWidth / 2); path.lineTo(tailX + half, body.bottom - 1f); path.close()
        canvas.drawPath(path, fill)
        canvas.drawRoundRect(body, r, r, stroke)
        var y = px(BubbleMath.PAD_DP).toFloat()
        val x = px(BubbleMath.PAD_DP).toFloat()
        noticeLayout?.let { canvas.save(); canvas.translate(x, y); it.draw(canvas); canvas.restore(); y += it.height + px(BubbleMath.NOTICE_GAP_DP) }
        bodyLayout?.let { canvas.save(); canvas.translate(x, y); it.draw(canvas); canvas.restore() }
    }
}

/**
 * Cửa sổ bong bóng thoại. Không nhận chạm, alpha cửa sổ tối đa 0,8 (Android 12+ chỉ cho chạm xuyên qua cửa sổ nổi khi alpha ≤ 0,8).
 * Mỗi lần hiện có một "token" của câu thoại: chỉ yêu cầu tắt mang ĐÚNG token đó mới có hiệu lực (câu mới đã thay thế thì bỏ qua).
 */
internal class SubtitleBubble(
    private val context: Context,
    private val wm: WindowManager,
    private val density: Float,
    private val anchor: () -> Bounds?,
    private val area: () -> Bounds,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var view: BubbleView? = null
    private var params: WindowManager.LayoutParams? = null
    private var token = 0L
    private var lastText = ""
    private var lastNotice = ""
    private var lastLimits: Pair<Int, Int>? = null // (bề rộng chữ, chiều cao tối đa) đã dùng để dựng bố cục gần nhất
    private val hideRunnable = Runnable { hide() }

    val isShowing: Boolean get() = view != null

    fun show(text: String, notice: String, persist: Boolean, token: Long, seconds: Double?) {
        if (text.isEmpty() && notice.isEmpty()) { hide(); return }
        handler.removeCallbacks(hideRunnable)
        this.token = token
        val v = view ?: BubbleView(context, density).also { view = it }
        lastText = text
        lastNotice = notice
        val (w, h) = fit(v, text, notice)
        val p = params ?: overlayParams(w, h, touchable = false).apply { alpha = PASS_THROUGH_ALPHA }.also { params = it }
        p.width = w
        p.height = h
        place(v, p, w, h)
        if (v.parent == null) {
            v.alpha = 0f
            wm.addView(v, p)
            v.animate().alpha(1f).setDuration(160).start()
        } else {
            wm.updateViewLayout(v, p)
        }
        v.invalidate()
        BubbleMath.displayMillis(BubbleMath.readLength(text), notice.length, seconds, persist)?.let { handler.postDelayed(hideRunnable, it) }
    }

    /** Dựng bố cục vừa màn hình và vừa chỗ trống phía trên nhân vật hiện tại (to / nhỏ, ở đâu). */
    private fun fit(v: BubbleView, text: String, notice: String): Pair<Int, Int> {
        val a = area()
        val limits = BubbleMath.fitTextWidthPx(text.length, a.width, density) to BubbleMath.maxBubbleHeightPx(anchor(), a, density)
        lastLimits = limits
        return v.setContent(text, notice, limits.first, limits.second)
    }

    private fun place(v: BubbleView, p: WindowManager.LayoutParams, w: Int, h: Int) {
        val a = anchor() ?: return
        val placement = BubbleMath.place(a, w, h, area(), density)
        p.x = placement.x
        p.y = placement.y
        v.tailX = placement.tailX
    }

    /** Nhân vật vừa đổi vị trí / kích thước: kéo bong bóng theo. */
    fun reposition() {
        val v = view ?: return
        val p = params ?: return
        if (v.parent == null) return
        val a = area()
        val limits = BubbleMath.fitTextWidthPx(lastText.length, a.width, density) to BubbleMath.maxBubbleHeightPx(anchor(), a, density)
        if (limits != lastLimits) { // đổi cỡ nhân vật / xoay màn hình / nhân vật lên sát đỉnh: dựng lại cho vừa; kéo ngang thì chỉ cần dời
            val (w, h) = fit(v, lastText, lastNotice)
            p.width = w
            p.height = h
            v.invalidate()
        }
        place(v, p, p.width, p.height)
        wm.updateViewLayout(v, p)
    }

    fun hide() {
        handler.removeCallbacks(hideRunnable)
        view?.let { if (it.parent != null) wm.removeView(it) }
        view = null
        params = null
    }

    /** Hẹn tắt sau [delayMs] nếu bong bóng vẫn đang hiện đúng câu [forToken]. */
    fun hideAfter(delayMs: Long, forToken: Long) {
        if (forToken != token || view == null) return
        handler.removeCallbacks(hideRunnable)
        handler.postDelayed(hideRunnable, delayMs)
    }

    companion object {
        /** Android 12+: cửa sổ nổi có alpha > 0,8 sẽ CHẶN chạm đi xuống ứng dụng phía dưới. */
        const val PASS_THROUGH_ALPHA = 0.8f
    }
}
