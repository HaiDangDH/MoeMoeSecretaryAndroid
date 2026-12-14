package com.moemoesecretary.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import com.moemoesecretary.core.Box
import com.moemoesecretary.core.LayoutConstants
import com.moemoesecretary.core.LayoutMath
import com.moemoesecretary.core.ParticleConstants
import com.moemoesecretary.core.ParticleSystem
import kotlin.random.Random

/**
 * Cửa sổ hiệu ứng TOÀN MÀN HÌNH, không nhận chạm, chỉ tồn tại khi cần: kéo nhẫn (vẽ nhẫn + vệt sáng theo ngón tay, kể cả khi ra
 * ngoài khung nhân vật) và nghi thức trao nhẫn (hào quang + cánh hoa + tim + tia sáng). Mô phỏng hạt chạy theo dp (cùng đơn vị
 * với bản Python), vẽ bằng Choreographer và tự dừng khi hết việc.
 */
@SuppressLint("ViewConstructor")
class FxView(context: Context, private val density: Float, private val onIdle: () -> Unit) : View(context) {
    private val system = ParticleSystem(Random.Default)
    private val painter = FxPainter(density)
    private val ringBox = RectF()
    private var ring: Pair<Float, Float>? = null // tâm nhẫn (px màn hình)
    private var returning: ReturnAnim? = null
    private var running = false
    private var lastFrameNanos = 0L
    private var baseRadiusPx = 0f
    private val startMs = SystemClock.uptimeMillis()

    private class ReturnAnim(val from: Pair<Float, Float>, val to: Pair<Float, Float>, val startMs: Long, val onDone: () -> Unit)

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val dt = if (lastFrameNanos == 0L) 1.0 / 60 else (frameTimeNanos - lastFrameNanos) / 1e9
            lastFrameNanos = frameTimeNanos
            system.step(dt)
            advanceReturn()
            invalidate()
            if (system.alive || ring != null || returning != null) {
                Choreographer.getInstance().postFrameCallback(this)
            } else {
                running = false
                lastFrameNanos = 0L
                onIdle()
            }
        }
    }

    private fun ensureRunning() {
        if (running) return
        running = true
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(frame)
    }

    private fun advanceReturn() {
        val r = returning ?: return
        val t = (SystemClock.uptimeMillis() - r.startMs) / (LayoutConstants.RING_RETURN_S * 1000)
        if (t >= 1.0) {
            returning = null
            ring = null
            r.onDone()
        } else {
            val (x, y) = LayoutMath.lerpPoint(r.from.first.toDouble() to r.from.second.toDouble(), r.to.first.toDouble() to r.to.second.toDouble(), t)
            ring = x.toFloat() to y.toFloat()
        }
    }

    // ------------------------------------------------------------------------------------------ nhẫn
    fun grabRing(x: Float, y: Float) {
        returning = null
        ring = x to y
        ensureRunning()
    }

    fun moveRing(x: Float, y: Float, trail: Boolean) {
        ring = x to y
        if (trail) system.trail((x / density).toDouble(), (y / density).toDouble())
        invalidate()
    }

    /** Nhẫn bay về ô neo [to] trong ~0,28 s (nhanh dần rồi chậm lại); xong thì gọi [onDone]. */
    fun returnRing(from: Pair<Float, Float>, to: Pair<Float, Float>, onDone: () -> Unit) {
        returning = ReturnAnim(from, to, SystemClock.uptimeMillis(), onDone)
        ring = from
        ensureRunning()
    }

    fun dropRing() {
        ring = null
        returning = null
        invalidate()
    }

    // ------------------------------------------------------------------------------------------ nghi thức
    /** [areaPx] = khung nhân vật trên màn hình; hạt chạy theo dp nên đổi sang dp. */
    fun ceremony(areaPx: Bounds, originPx: Pair<Float, Float>) {
        val area = Box((areaPx.left / density).toDouble(), (areaPx.top / density).toDouble(), (areaPx.width / density).toDouble(), (areaPx.height / density).toDouble())
        baseRadiusPx = maxOf(areaPx.width, areaPx.height) * 0.9f
        system.burst(area, (originPx.first / density).toDouble() to (originPx.second / density).toDouble(), ParticleConstants.CEREMONY_S)
        ensureRunning()
    }

    fun hold(on: Boolean) {
        system.setHold(on)
        if (on) ensureRunning()
    }

    /** Nhân vật vừa dời ([dxPx], [dyPx]) trên màn hình: dời nghi thức đang chạy theo (xem [ParticleSystem.shift]). */
    fun shiftEffects(dxPx: Float, dyPx: Float) {
        if (dxPx == 0f && dyPx == 0f) return
        system.shift((dxPx / density).toDouble(), (dyPx / density).toDouble())
        invalidate()
    }

    /** Dọn sạch mọi thứ ngay (tắt hiệu ứng / thoát). */
    fun clear() {
        system.clear()
        ring = null
        returning = null
        Choreographer.getInstance().removeFrameCallback(frame)
        running = false
    }

    // ------------------------------------------------------------------------------------------ vẽ
    override fun onDraw(canvas: Canvas) {
        system.glow?.let { painter.drawGlow(canvas, it, baseRadiusPx) }
        painter.drawParticles(canvas, system)
        ring?.let { (x, y) ->
            val half = LayoutConstants.ICON.toFloat() * density * 0.6f
            ringBox.set(x - half, y - half, x + half, y + half)
            painter.drawRing(canvas, ringBox, (SystemClock.uptimeMillis() - startMs) / 1000.0)
        }
    }

    override fun onDetachedFromWindow() {
        Choreographer.getInstance().removeFrameCallback(frame)
        running = false
        super.onDetachedFromWindow()
    }
}
