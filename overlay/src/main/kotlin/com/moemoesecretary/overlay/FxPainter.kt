package com.moemoesecretary.overlay

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.moemoesecretary.core.Glow
import com.moemoesecretary.core.Particle
import com.moemoesecretary.core.ParticleKind
import com.moemoesecretary.core.ParticleSystem
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Vẽ các biểu tượng nhỏ (hộp quà, nhẫn, nút chat, khung đếm ngược) và hạt (cánh hoa, tim, tia sáng) bằng Canvas. Không giữ trạng thái giữa các khung hình. */
internal class FxPainter(private val density: Float) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val rect = RectF()

    private fun argb(alpha: Int, rgb: Int): Int = (alpha.coerceIn(0, 255) shl 24) or (rgb and 0xFFFFFF)

    private fun star(c: Canvas, cx: Float, cy: Float, r: Float, alpha: Int, rgb: Int) {
        path.reset()
        path.moveTo(cx, cy - r); path.lineTo(cx + r * 0.22f, cy - r * 0.22f); path.lineTo(cx + r, cy); path.lineTo(cx + r * 0.22f, cy + r * 0.22f)
        path.lineTo(cx, cy + r); path.lineTo(cx - r * 0.22f, cy + r * 0.22f); path.lineTo(cx - r, cy); path.lineTo(cx - r * 0.22f, cy - r * 0.22f)
        path.close()
        fill.color = argb(alpha, rgb)
        c.drawPath(path, fill)
    }

    // ------------------------------------------------------------------------------------------ biểu tượng
    fun drawGift(c: Canvas, box: RectF, t: Double, alpha: Int = 255) {
        val w = box.width()
        val h = box.height()
        fill.color = argb(alpha, 0xFF7FA8)
        rect.set(box.left + w * 0.12f, box.top + h * 0.40f, box.right - w * 0.12f, box.bottom - h * 0.06f)
        c.drawRoundRect(rect, w * 0.08f, w * 0.08f, fill)
        fill.color = argb(alpha, 0xFF5C93)
        rect.set(box.left + w * 0.06f, box.top + h * 0.28f, box.right - w * 0.06f, box.top + h * 0.46f)
        c.drawRoundRect(rect, w * 0.08f, w * 0.08f, fill)
        fill.color = argb(alpha, 0xFFE08A)
        c.drawRect(box.centerX() - w * 0.07f, box.top + h * 0.28f, box.centerX() + w * 0.07f, box.bottom - h * 0.06f, fill)
        stroke.color = argb(alpha, 0xFFE08A)
        stroke.strokeWidth = w * 0.07f
        c.drawOval(box.centerX() - w * 0.22f, box.top + h * 0.10f, box.centerX(), box.top + h * 0.30f, stroke)
        c.drawOval(box.centerX(), box.top + h * 0.10f, box.centerX() + w * 0.22f, box.top + h * 0.30f, stroke)
        star(c, box.right - w * 0.08f, box.top + h * 0.14f, w * 0.14f, FxMath.giftSparkAlpha(t) * alpha / 255, 0xFFFFFF)
    }

    fun drawRing(c: Canvas, box: RectF, t: Double, alpha: Int = 255) {
        val w = box.width()
        val cx = box.centerX()
        val cy = box.centerY() + w * 0.08f
        val r = w * 0.30f
        stroke.color = argb(alpha, 0xFFD54F)
        stroke.strokeWidth = w * 0.10f
        c.drawCircle(cx, cy, r, stroke)
        path.reset()
        path.moveTo(cx, cy - r - w * 0.20f); path.lineTo(cx + w * 0.13f, cy - r - w * 0.06f)
        path.lineTo(cx, cy - r + w * 0.06f); path.lineTo(cx - w * 0.13f, cy - r - w * 0.06f); path.close()
        fill.color = argb(alpha, 0x8FE3FF)
        c.drawPath(path, fill)
        star(c, cx + w * 0.34f, cy - r - w * 0.14f, w * 0.12f, FxMath.ringSparkAlpha(t, FxMath.RING_PERIOD_S, 0.0) * alpha / 255, 0xFFFFFF)
        star(c, cx - w * 0.36f, cy + w * 0.02f, w * 0.09f, FxMath.ringSparkAlpha(t, FxMath.RING_PERIOD_S, 0.5) * alpha / 255, 0xFFFFFF)
    }

    /** Nút chat: bóng thoại trắng viền hồng có ba chấm; [busy] = làm mờ (đang chờ trả lời). */
    fun drawChat(c: Canvas, box: RectF, busy: Boolean) {
        val alpha = if (busy) 120 else 255
        val w = box.width()
        rect.set(box.left + w * 0.06f, box.top + w * 0.10f, box.right - w * 0.06f, box.bottom - w * 0.22f)
        fill.color = argb(alpha, 0xFFFFFF)
        c.drawRoundRect(rect, w * 0.22f, w * 0.22f, fill)
        stroke.color = argb(alpha, 0xFF8FB1)
        stroke.strokeWidth = max(1f, w * 0.05f)
        c.drawRoundRect(rect, w * 0.22f, w * 0.22f, stroke)
        path.reset()
        path.moveTo(box.centerX() - w * 0.14f, rect.bottom - 1f); path.lineTo(box.centerX() - w * 0.22f, box.bottom - w * 0.04f); path.lineTo(box.centerX() + w * 0.04f, rect.bottom - 1f); path.close()
        fill.color = argb(alpha, 0xFFFFFF)
        c.drawPath(path, fill)
        fill.color = argb(alpha, 0xE75480)
        for (i in -1..1) c.drawCircle(box.centerX() + i * w * 0.18f, rect.centerY(), w * 0.055f, fill)
    }

    /** Nút "⋯" (hiện ngắn sau mỗi lần chạm). */
    fun drawDots(c: Canvas, box: RectF) {
        fill.color = argb(220, 0xFFFFFF)
        c.drawCircle(box.centerX(), box.centerY(), box.width() / 2, fill)
        fill.color = argb(255, 0x7A6A80)
        for (i in -1..1) c.drawCircle(box.centerX() + i * box.width() * 0.24f, box.centerY(), box.width() * 0.07f, fill)
    }

    /** Khung đếm ngược: thân bo góc + mũi nhọn chỉ xuống nhân vật. [flash] 0..1 = nháy viền khi bị từ chối bật Hover. */
    fun drawCountdown(c: Canvas, body: RectF, tipX: Float, tipY: Float, label: String, flash: Float) {
        fill.color = argb(235, 0x2B2140)
        c.drawRoundRect(body, body.height() / 2, body.height() / 2, fill)
        path.reset()
        path.moveTo(tipX - 8f * density, body.bottom - 1f); path.lineTo(tipX, tipY); path.lineTo(tipX + 8f * density, body.bottom - 1f); path.close()
        c.drawPath(path, fill)
        stroke.color = argb((90 + 165 * flash).toInt(), if (flash > 0f) 0xFF5C93 else 0xFFB6C9)
        stroke.strokeWidth = (1.5f + 2f * flash) * density
        c.drawRoundRect(body, body.height() / 2, body.height() / 2, stroke)
        text.color = Color.WHITE
        text.textSize = body.height() * 0.5f
        c.drawText(label, body.centerX(), body.centerY() - (text.ascent() + text.descent()) / 2, text)
    }

    // ------------------------------------------------------------------------------------------ nghi thức (toạ độ px)
    fun drawGlow(c: Canvas, glow: Glow, baseRadiusPx: Float) {
        val r = (glow.radius * baseRadiusPx).toFloat()
        if (r <= 1f || glow.strength <= 0.01) return
        val cx = glow.cx.toFloat() * density
        val cy = glow.cy.toFloat() * density
        val a = (glow.strength * 200).toInt()
        fill.shader = RadialGradient(cx, cy, r, intArrayOf(argb(a, 0xFFFFFF), argb(a / 2, 0xFFC1D6), argb(0, 0xFFC1D6)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill)
        fill.shader = null
    }

    /** Hạt tính bằng dp (hệ toạ độ của [ParticleSystem]); vẽ dưới phép co giãn theo mật độ. */
    fun drawParticles(c: Canvas, system: ParticleSystem) {
        c.save()
        c.scale(density, density)
        for (p in system.items) {
            if (p.delay > 0) continue
            val alpha = p.alpha
            if (alpha < 0.01) continue
            when (p.kind) {
                ParticleKind.PETAL -> drawPetal(c, p, alpha)
                ParticleKind.HEART -> drawHeart(c, p, alpha)
                ParticleKind.SPARKLE -> drawSpark(c, p, alpha)
            }
        }
        c.restore()
    }

    private fun drawPetal(c: Canvas, p: Particle, alpha: Double) {
        c.save()
        c.translate(p.x.toFloat(), p.y.toFloat())
        c.rotate(Math.toDegrees(p.rot).toFloat())
        c.scale(cos(p.tilt).toFloat().let { if (kotlin.math.abs(it) < 0.15f) 0.15f else it }, 1f) // lật cánh hoa khi rơi
        val s = p.size.toFloat()
        val ratio = when (p.variant) { 0 -> 0.55f; 1 -> 0.42f; else -> 0.62f }
        fill.color = argb((alpha * 255).toInt(), (p.color.r shl 16) or (p.color.g shl 8) or p.color.b)
        rect.set(-s / 2, -s * ratio / 2, s / 2, s * ratio / 2)
        c.drawOval(rect, fill)
        c.restore()
    }

    private fun drawHeart(c: Canvas, p: Particle, alpha: Double) {
        c.save()
        c.translate(p.x.toFloat(), p.y.toFloat())
        c.rotate(Math.toDegrees(p.rot).toFloat())
        val s = p.size.toFloat()
        path.reset()
        path.moveTo(0f, 0.35f * s)
        path.cubicTo(-1.0f * s, -0.2f * s, -0.55f * s, -0.85f * s, 0f, -0.35f * s)
        path.cubicTo(0.55f * s, -0.85f * s, 1.0f * s, -0.2f * s, 0f, 0.35f * s)
        fill.color = argb((alpha * 255).toInt(), (p.color.r shl 16) or (p.color.g shl 8) or p.color.b)
        c.drawPath(path, fill)
        c.restore()
    }

    private fun drawSpark(c: Canvas, p: Particle, alpha: Double) {
        val k = FxMath.twinkle(p.age, p.phase)
        c.save()
        c.translate(p.x.toFloat(), p.y.toFloat())
        c.rotate(Math.toDegrees(p.rot).toFloat())
        star(c, 0f, 0f, p.size.toFloat() * k.toFloat(), (alpha * 255 * k).toInt(), (p.color.r shl 16) or (p.color.g shl 8) or p.color.b)
        c.restore()
    }
}
