package com.moemoesecretary.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.random.Random

public data class Rgb(val r: Int, val g: Int, val b: Int)

public enum class ParticleKind { PETAL, HEART, SPARKLE }

public class Particle(
    public val kind: ParticleKind,
    public var x: Double,
    public var y: Double,
    public var vx: Double,
    public var vy: Double,
    public var life: Double, // giây (tính từ lúc hết delay)
    public val size: Double, // dp
    public val color: Rgb,
    public var rot: Double = 0.0,
    public val spin: Double = 0.0,
    public val drag: Double = 0.0,
    public val sway: Double = 0.0,
    public val phase: Double = 0.0,
    public var age: Double = 0.0,
    public var delay: Double = 0.0,
    public val fall: Double = 0.0,
    public val swayW: Double = 4.0,
    public var tilt: Double = 0.0,
    public val flip: Double = 0.0,
    public val variant: Int = 0,
    public val ambient: Boolean = false,
    public val fadeInFrac: Double = 0.12,
    public val fadeOutFrac: Double = 0.45,
) {
    /** 0..1: hiện dần ở đầu đời, tàn dần ở cuối đời; 0 trong lúc còn [delay]. */
    public val alpha: Double
        get() {
            if (life <= 0 || delay > 0) return 0.0
            val fadeIn = if (fadeInFrac > 0) min(1.0, age / (fadeInFrac * life)) else 1.0
            val fadeOut = if (fadeOutFrac > 0) min(1.0, max(0.0, (life - age) / (fadeOutFrac * life))) else 1.0
            return max(0.0, fadeIn * fadeOut)
        }

    public val dead: Boolean get() = age >= life
}

/** Hằng số và hàm xác định của hệ hạt (khớp particles.py; hằng ở đây lấy từ bản Python MỚI, không phải mô tả cũ 180 hạt / 2.8s). */
public object ParticleConstants {
    public const val MAX_PARTICLES: Int = 260
    public const val MAX_STEP: Double = 0.1
    public val TRAIL_LIFE: Pair<Double, Double> = 0.35 to 0.7
    public const val CEREMONY_S: Double = 3.8
    public const val GLOW_S: Double = 0.8
    public const val AMBIENT_START_S: Double = 2.4
    public const val AMBIENT_BOOST: Double = 1.8
    public const val AMBIENT_BOOST_END_S: Double = 4.6
    public const val AMBIENT_FADE_S: Double = 0.9
    public val AMBIENT_RATE: Map<ParticleKind, Double> = linkedMapOf(
        ParticleKind.PETAL to 9.0, ParticleKind.SPARKLE to 6.0, ParticleKind.HEART to 0.7,
    )
    public val PETAL_COUNT: IntRange = 55..75
    public val SPARKLE_COUNT: IntRange = 30..40
    public val HEART_COUNT: IntRange = 8..12
    public val PETAL_SIZE: Pair<Double, Double> = 12.0 to 24.0
    public val PETAL_COLORS: List<Rgb> = listOf(Rgb(255, 183, 197), Rgb(255, 160, 190), Rgb(255, 204, 217))
    public val HEART_COLORS: List<Rgb> = listOf(Rgb(255, 105, 150), Rgb(255, 140, 170), Rgb(255, 90, 130))
    public val SPARK_COLORS: List<Rgb> = listOf(Rgb(255, 244, 200), Rgb(255, 224, 130), Rgb(255, 255, 255))
    public const val PETAL_VARIANTS: Int = 3

    /** Hào quang bùng sáng: (bán kính tương đối 0..1, độ đậm 0..1) tại [t] giây kể từ lúc chạm nhẫn. */
    public fun glowCurve(t: Double, glowS: Double = GLOW_S): Pair<Double, Double> {
        if (t <= 0 || t >= glowS) return (if (t <= 0) 0.22 else 1.0) to 0.0
        val radius = 0.22 + 0.78 * LayoutMath.easeOutCubic(t / glowS)
        val attack = LayoutMath.easeOutCubic(t / 0.12)
        val k = min(1.0, max(0.0, (t - 0.3 * glowS) / (0.7 * glowS)))
        val decay = 1.0 - k * k * (3.0 - 2.0 * k)
        return radius to attack * decay
    }

    /** Hệ số nhân tốc độ phát hạt duy trì tại [elapsed] giây (1.0 = tốc độ đều). */
    public fun ambientGain(elapsed: Double): Double {
        val k = (AMBIENT_BOOST_END_S - elapsed) / (AMBIENT_BOOST_END_S - AMBIENT_START_S)
        return 1.0 + AMBIENT_BOOST * min(1.0, max(0.0, k))
    }
}

public data class Glow(val cx: Double, val cy: Double, val radius: Double, val strength: Double)

/**
 * Mô phỏng hạt (cánh hoa, trái tim, tia sáng) cho nghi thức trao nhẫn: thuần Kotlin, không phụ thuộc Android.
 * Chỉ gọi [step] khi còn hạt ([alive]); bộ nhớ bị chặn bởi [ParticleConstants.MAX_PARTICLES].
 */
public class ParticleSystem(private val rng: Random = Random.Default) {
    public val items: MutableList<Particle> = ArrayList()
    private var elapsed = 0.0
    private var glowOn = false
    private var glowCenter = 0.0 to 0.0
    private var area: Box? = null
    public var holding: Boolean = false
        private set
    private val credit = linkedMapOf(ParticleKind.PETAL to 0.0, ParticleKind.SPARKLE to 0.0, ParticleKind.HEART to 0.0)

    private fun uniform(a: Double, b: Double): Double = a + (b - a) * rng.nextDouble()
    private fun randint(r: IntRange): Int = rng.nextInt(r.first, r.last + 1)

    public val alive: Boolean get() = items.isNotEmpty() || glow != null || holding

    public val glow: Glow?
        get() {
            if (!glowOn || elapsed >= ParticleConstants.GLOW_S) return null
            val (radius, strength) = ParticleConstants.glowCurve(elapsed)
            return Glow(glowCenter.first, glowCenter.second, radius, strength)
        }

    /** Giữ ([on] = true) / thả nghi thức theo giọng nói. Chỉ giữ được khi đang có nghi thức. */
    public fun setHold(on: Boolean) {
        if (on) { holding = area != null; return }
        if (!holding) return
        holding = false
        for (p in items) if (p.ambient && p.delay <= 0) p.life = min(p.life, p.age + ParticleConstants.AMBIENT_FADE_S)
    }

    /**
     * Dời cả nghi thức (hạt, tâm hào quang, khung phát hạt duy trì) đi ([dx], [dy]) dp. Trên Android hiệu ứng nằm ở cửa sổ toàn màn hình với toạ độ
     * TUYỆT ĐỐI (bản Windows vẽ trong chính cửa sổ nhân vật nên tự đi theo), vì vậy khi nhân vật bị kéo phải dời tay. Mô phỏng bất biến theo phép tịnh tiến
     * nên dời lúc nào cũng cho cùng kết quả với việc bắt đầu nghi thức ở chỗ mới.
     */
    public fun shift(dx: Double, dy: Double) {
        if (dx == 0.0 && dy == 0.0) return
        for (p in items) { p.x += dx; p.y += dy }
        glowCenter = (glowCenter.first + dx) to (glowCenter.second + dy)
        area = area?.let { Box(it.x + dx, it.y + dy, it.w, it.h) }
    }

    public fun clear() {
        items.clear(); glowOn = false; elapsed = 0.0; area = null; holding = false
    }

    private fun room(count: Int): Int = max(0, min(count, ParticleConstants.MAX_PARTICLES - items.size))

    private fun add(p: Particle) {
        if (room(1) > 0) items.add(p)
    }

    private fun <T> choice(list: List<T>): T = list[rng.nextInt(list.size)]

    public fun burst(
        area: Box,
        origin: Pair<Double, Double>,
        duration: Double = ParticleConstants.CEREMONY_S,
        glowCenterOverride: Pair<Double, Double>? = null,
    ) {
        val k = ParticleConstants
        items.clear()
        val dur = max(1.0, duration)
        elapsed = 0.0
        this.area = area
        holding = false
        for (key in credit.keys) credit[key] = 0.0
        glowOn = true
        glowCenter = glowCenterOverride ?: ((area.x + area.w / 2) to (area.y + area.h * 0.45))
        val (ox, oy) = origin

        // ---- cánh hoa
        val total = randint(k.PETAL_COUNT)
        val launched = round(total * 0.6).toInt()
        val falling = ArrayList<Particle>()
        for (i in 0 until total) {
            val variant = rng.nextInt(k.PETAL_VARIANTS)
            val size = uniform(k.PETAL_SIZE.first, k.PETAL_SIZE.second)
            val rot = uniform(0.0, 2 * PI)
            val spin = uniform(-2.6, 2.6)
            val fall = uniform(38.0, 80.0)
            val sway = uniform(25.0, 70.0)
            val swayW = uniform(2.2, 3.6)
            val phase = uniform(0.0, 2 * PI)
            val tilt = uniform(0.0, 2 * PI)
            val flip = uniform(2.5, 5.5)
            val end = uniform(0.76 * dur, dur)
            val particle: Particle
            if (i < launched) {
                val angle = uniform(-PI * 0.92, -PI * 0.08)
                val speed = uniform(170.0, 400.0)
                val delay = uniform(0.0, 0.18)
                particle = Particle(
                    ParticleKind.PETAL, ox, oy, cos(angle) * speed, sin(angle) * speed,
                    life = max(1.0, end - delay), size = size, color = k.PETAL_COLORS[variant], rot = rot, spin = spin,
                    drag = uniform(1.5, 2.3), sway = sway, phase = phase, delay = delay, fall = fall, swayW = swayW,
                    tilt = tilt, flip = flip, variant = variant, fadeInFrac = 0.06, fadeOutFrac = 0.28,
                )
            } else {
                val delay = uniform(0.3, 1.5)
                particle = Particle(
                    ParticleKind.PETAL, uniform(area.x - 16, area.right + 16), area.y - uniform(0.0, 50.0),
                    uniform(-25.0, 25.0), uniform(15.0, 60.0),
                    life = max(1.0, end - delay), size = size, color = k.PETAL_COLORS[variant], rot = rot, spin = spin,
                    drag = 1.2, sway = sway, phase = phase, delay = delay, fall = fall, swayW = swayW,
                    tilt = tilt, flip = flip, variant = variant, fadeInFrac = 0.06, fadeOutFrac = 0.28,
                )
                falling.add(particle)
            }
            particle.life = min(particle.life, dur - particle.delay)
            add(particle)
        }
        for (p in falling.takeLast(3)) p.life = dur - p.delay // vài cánh rơi tới đúng cuối nghi thức

        // ---- hạt sáng lấp lánh
        val sparkles = randint(k.SPARKLE_COUNT)
        val burstN = round(sparkles * 0.6).toInt()
        for (i in 0 until sparkles) {
            if (i < burstN) {
                val angle = uniform(0.0, 2 * PI)
                val speed = uniform(90.0, 300.0)
                add(Particle(
                    ParticleKind.SPARKLE, ox, oy, cos(angle) * speed, sin(angle) * speed,
                    life = min(uniform(0.7, 1.5), dur), size = uniform(5.0, 10.0), color = choice(k.SPARK_COLORS),
                    spin = uniform(-3.0, 3.0), drag = 2.2, phase = uniform(0.0, 2 * PI), delay = uniform(0.0, 0.08),
                ))
            } else {
                val delay = uniform(0.25, max(0.3, dur - 1.3))
                add(Particle(
                    ParticleKind.SPARKLE, uniform(area.x - 20, area.right + 20), area.y + uniform(0.0, area.h),
                    uniform(-12.0, 12.0), uniform(-30.0, 10.0), life = min(uniform(0.7, 1.3), dur - delay),
                    size = uniform(4.0, 9.0), color = choice(k.SPARK_COLORS), spin = uniform(-3.0, 3.0),
                    phase = uniform(0.0, 2 * PI), delay = delay,
                ))
            }
        }

        // ---- trái tim bay lên từ thân
        repeat(randint(k.HEART_COUNT)) {
            val delay = uniform(0.2, 1.8)
            add(Particle(
                ParticleKind.HEART, uniform(area.x - 12, area.right + 12), area.y + uniform(area.h * 0.35, area.h * 0.9),
                uniform(-15.0, 15.0), -uniform(45.0, 100.0), life = min(uniform(1.2, 1.9), dur - delay),
                size = uniform(8.0, 14.0), color = choice(k.HEART_COLORS), rot = uniform(-0.4, 0.4),
                spin = uniform(-1.0, 1.0), sway = uniform(8.0, 25.0), phase = uniform(0.0, 2 * PI), delay = delay,
            ))
        }
    }

    /** Vài hạt sáng nhỏ bay theo đuôi nhẫn khi đang kéo. */
    public fun trail(x: Double, y: Double, count: Int = 1) {
        val k = ParticleConstants
        repeat(room(count)) {
            items.add(Particle(
                ParticleKind.SPARKLE, x + uniform(-5.0, 5.0), y + uniform(-5.0, 5.0), uniform(-25.0, 25.0), uniform(-10.0, 35.0),
                life = uniform(k.TRAIL_LIFE.first, k.TRAIL_LIFE.second), size = uniform(2.5, 5.0), color = choice(k.SPARK_COLORS),
                spin = uniform(-4.0, 4.0), drag = 1.5, phase = uniform(0.0, 6.28),
            ))
        }
    }

    /** Tiến mô phỏng [dtIn] giây (kẹp [ParticleConstants.MAX_STEP]). */
    public fun step(dtIn: Double) {
        val dt = min(max(dtIn, 0.0), ParticleConstants.MAX_STEP)
        if (dt <= 0) return
        elapsed += dt
        if (glowOn && elapsed >= ParticleConstants.GLOW_S) glowOn = false
        if (holding && elapsed >= ParticleConstants.AMBIENT_START_S) emitAmbient(dt)
        for (p in items) {
            var use = dt
            if (p.delay > 0) {
                if (p.delay > dt) { p.delay -= dt; continue }
                use = dt - p.delay
                p.delay = 0.0
            }
            advance(p, use)
        }
        items.removeAll { it.dead }
        if (items.isEmpty() && !holding && !glowOn) area = null
    }

    private fun emitAmbient(dtIn: Double) {
        val a = area ?: return
        val k = ParticleConstants
        val dt = dtIn * k.ambientGain(elapsed)
        for ((kind, rate) in k.AMBIENT_RATE) {
            credit[kind] = (credit[kind] ?: 0.0) + rate * dt
            while ((credit[kind] ?: 0.0) >= 1.0) {
                credit[kind] = (credit[kind] ?: 0.0) - 1.0
                when (kind) {
                    ParticleKind.PETAL -> {
                        val variant = rng.nextInt(k.PETAL_VARIANTS)
                        add(Particle(
                            ParticleKind.PETAL, uniform(a.x - 16, a.right + 16), a.y - uniform(0.0, 50.0),
                            uniform(-25.0, 25.0), uniform(15.0, 60.0), life = uniform(2.4, 3.4),
                            size = uniform(k.PETAL_SIZE.first, k.PETAL_SIZE.second), color = k.PETAL_COLORS[variant], variant = variant,
                            rot = uniform(0.0, 2 * PI), spin = uniform(-2.6, 2.6), drag = 1.2, fall = uniform(38.0, 80.0),
                            sway = uniform(25.0, 70.0), swayW = uniform(2.2, 3.6), phase = uniform(0.0, 2 * PI),
                            tilt = uniform(0.0, 2 * PI), flip = uniform(2.5, 5.5), ambient = true, fadeInFrac = 0.06, fadeOutFrac = 0.28,
                        ))
                    }
                    ParticleKind.SPARKLE -> add(Particle(
                        ParticleKind.SPARKLE, uniform(a.x - 20, a.right + 20), a.y + uniform(0.0, a.h),
                        uniform(-12.0, 12.0), uniform(-30.0, 10.0), life = uniform(0.8, 1.4),
                        size = uniform(4.0, 9.0), color = choice(k.SPARK_COLORS), spin = uniform(-3.0, 3.0),
                        phase = uniform(0.0, 2 * PI), ambient = true,
                    ))
                    ParticleKind.HEART -> add(Particle(
                        ParticleKind.HEART, uniform(a.x - 12, a.right + 12), a.y + uniform(a.h * 0.35, a.h * 0.9),
                        uniform(-15.0, 15.0), -uniform(45.0, 100.0), life = uniform(1.3, 1.9), size = uniform(8.0, 14.0),
                        color = choice(k.HEART_COLORS), rot = uniform(-0.4, 0.4), spin = uniform(-1.0, 1.0),
                        sway = uniform(8.0, 25.0), phase = uniform(0.0, 2 * PI), ambient = true,
                    ))
                }
            }
        }
    }

    private fun advance(p: Particle, dt: Double) {
        p.age += dt
        if (p.fall != 0.0) {
            val k = exp(-p.drag * dt)
            p.vx *= k
            p.vy = p.fall + (p.vy - p.fall) * k
        } else if (p.drag != 0.0) {
            val k = max(0.0, 1.0 - p.drag * dt)
            p.vx *= k
            p.vy *= k
        }
        p.x += (p.vx + (if (p.sway != 0.0) p.sway * sin(p.age * p.swayW + p.phase) else 0.0)) * dt
        p.y += p.vy * dt
        p.rot += p.spin * dt
        p.tilt += p.flip * dt
    }
}
