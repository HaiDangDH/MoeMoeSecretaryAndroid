package com.moemoesecretary.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

class LayoutAndParticlesTest {
    private val eps = 1e-9

    // ------------------------------------------------------------------------------------------ Layout
    @Test
    fun easingMatchesPython() {
        for (r in Golden.arr("layout", "ease_out_cubic")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").d(), LayoutMath.easeOutCubic(o.getValue("t").d()), eps, o.toString())
        }
        for (r in Golden.arr("layout", "lerp_point")) {
            val o = r.jsonObject
            val s = o.getValue("start").doubles(); val e = o.getValue("end").doubles(); val want = o.getValue("expected").doubles()
            val got = LayoutMath.lerpPoint(s[0] to s[1], e[0] to e[1], o.getValue("t").d())
            assertEquals(want[0], got.first, eps, o.toString()); assertEquals(want[1], got.second, eps, o.toString())
        }
        for (r in Golden.arr("layout", "clamp_point")) {
            val o = r.jsonObject
            val p = o.getValue("point").doubles(); val want = o.getValue("expected").doubles()
            val got = LayoutMath.clampPoint(p[0] to p[1], o.getValue("w").d(), o.getValue("h").d(), o.getValue("margin").d())
            assertEquals(want[0], got.first, eps, o.toString()); assertEquals(want[1], got.second, eps, o.toString())
        }
    }

    private fun zone(b: Box, bob: Double) = Box(b.x, b.y - bob, b.w, b.h + 2 * bob)

    @Test
    fun layoutInvariantsHoldForEveryCombination() {
        val c = LayoutConstants
        val sizes = listOf(60.0 to 120.0, 120.0 to 240.0, 300.0 to 600.0, 450.0 to 900.0, 900.0 to 1800.0, 170.0 to 5.0, 20.0 to 20.0)
        val combos = listOf(
            emptySet(), setOf(IconKind.GIFT), setOf(IconKind.RING), setOf(IconKind.CHAT),
            setOf(IconKind.RING, IconKind.GIFT), setOf(IconKind.RING, IconKind.GIFT, IconKind.CHAT),
        )
        for ((sw, sh) in sizes) for (icons in combos) for (countdown in listOf(false, true)) {
            val tag = "sprite=${sw}x$sh icons=$icons countdown=$countdown"
            val amp = LayoutMath.floatAmplitude(sh)
            val l = LayoutMath.computeLayout(sw, sh, amp, icons, countdown)

            // trong khung, không bị cắt (kể cả lúc nhấp nhô / lơ lửng ở biên độ lớn nhất)
            val envelope = Box(l.sprite.x, l.sprite.y - amp, l.sprite.w, l.sprite.h + 2 * amp)
            assertTrue(envelope.x >= -eps && envelope.right <= l.width + eps && envelope.y >= -eps && envelope.bottom <= l.height + eps, "cắt ảnh: $tag")
            val zones = l.icons.values.map { zone(it, c.ICON_BOB) }
            for (z in zones) assertTrue(z.x >= -eps && z.right <= l.width + eps && z.y >= -eps && z.bottom <= l.height + eps, "cắt biểu tượng: $tag")
            val cd = l.countdown?.let { Box(it.x, it.y, it.w, it.h + c.TAIL_H) }
            if (cd != null) assertTrue(cd.x >= -eps && cd.right <= l.width + eps && cd.y >= -eps && cd.bottom <= l.height + eps, "cắt đếm ngược: $tag")

            // không chồng lấn
            for (z in zones) assertFalse(z.intersects(envelope), "biểu tượng đè ảnh: $tag")
            for (i in zones.indices) for (j in i + 1 until zones.size) assertFalse(zones[i].intersects(zones[j]), "biểu tượng đè nhau: $tag")
            if (cd != null) {
                assertFalse(cd.intersects(envelope), "đếm ngược đè ảnh: $tag")
                for (z in zones) assertFalse(cd.intersects(z), "đếm ngược đè biểu tượng: $tag")
                assertEquals(cd.cx, l.tailTip!!.first, eps); assertEquals(cd.bottom, l.tailTip.second, eps)
            }
            assertEquals(l.countdown != null, countdown, tag)
            assertEquals(icons.size, l.icons.size, tag)

            // ảnh căn giữa ngang; đệm lơ lửng luôn = biên độ + 2dp; khoảng chân -> đáy cố định
            assertEquals(l.width / 2, l.sprite.cx, eps, tag)
            assertEquals(amp + c.FLOAT_MARGIN, l.floatPad, eps, tag)
            assertEquals(l.floatPad, l.height - l.sprite.bottom, eps, tag)
            assertTrue(l.width >= sw - eps, tag)
            assertTrue(l.usedTop >= -eps, tag)
        }
    }

    @Test
    fun footPointStaysPutWhenTheWindowGrowsUpwards() {
        val sw = 120.0; val sh = 240.0; val amp = LayoutMath.floatAmplitude(sh)
        val base = LayoutMath.computeLayout(sw, sh, amp)
        val (fx, fy) = 500.0 to 900.0
        val (bx, by) = base.windowOriginFor(fx, fy)
        for (icons in listOf(setOf(IconKind.RING), setOf(IconKind.RING, IconKind.GIFT, IconKind.CHAT))) for (countdown in listOf(false, true)) {
            val l = LayoutMath.computeLayout(sw, sh, amp, icons, countdown)
            val (x, y) = l.windowOriginFor(fx, fy)
            assertEquals(by + base.height, y + l.height, eps, "đáy cửa sổ phải đứng yên")
            assertEquals(bx + base.width / 2, x + l.width / 2, eps, "tâm ngang phải đứng yên")
            assertTrue(l.height >= base.height - eps)
        }
    }

    @Test
    fun iconOrderIsRingGiftChatLeftToRight() {
        val l = LayoutMath.computeLayout(300.0, 600.0, 6.0, setOf(IconKind.CHAT, IconKind.RING, IconKind.GIFT))
        val xs = IconKind.entries.map { l.icons.getValue(it).x }
        assertEquals(xs.sorted(), xs)
    }

    // ------------------------------------------------------------------------------------------ Particles
    @Test
    fun constantsMatchPython() {
        val c = Golden.obj("particles", "constants")
        val k = ParticleConstants
        assertEquals(c.getValue("MAX_PARTICLES").i(), k.MAX_PARTICLES)
        assertEquals(c.getValue("MAX_STEP").d(), k.MAX_STEP)
        assertEquals(c.getValue("CEREMONY_S").d(), k.CEREMONY_S)
        assertEquals(c.getValue("GLOW_S").d(), k.GLOW_S)
        assertEquals(c.getValue("AMBIENT_START_S").d(), k.AMBIENT_START_S)
        assertEquals(c.getValue("AMBIENT_BOOST").d(), k.AMBIENT_BOOST)
        assertEquals(c.getValue("AMBIENT_BOOST_END_S").d(), k.AMBIENT_BOOST_END_S)
        assertEquals(c.getValue("AMBIENT_FADE_S").d(), k.AMBIENT_FADE_S)
        assertEquals(c.getValue("PETAL_VARIANTS").i(), k.PETAL_VARIANTS)
        assertEquals(c.getValue("trail_life").doubles(), listOf(k.TRAIL_LIFE.first, k.TRAIL_LIFE.second))
        for ((kind, rate) in k.AMBIENT_RATE) assertEquals(c.getValue("ambient_rate").jsonObject.getValue(kind.name.lowercase()).d(), rate)
        assertEquals(c.getValue("petal_count").ints(), listOf(k.PETAL_COUNT.first, k.PETAL_COUNT.last))
        assertEquals(c.getValue("sparkle_count").ints(), listOf(k.SPARKLE_COUNT.first, k.SPARKLE_COUNT.last))
        assertEquals(c.getValue("heart_count").ints(), listOf(k.HEART_COUNT.first, k.HEART_COUNT.last))
        assertEquals(c.getValue("petal_size").doubles(), listOf(k.PETAL_SIZE.first, k.PETAL_SIZE.second))
        fun rgb(name: String, list: List<Rgb>) = assertEquals(c.getValue(name).jsonArray.map { it.ints() }, list.map { listOf(it.r, it.g, it.b) }, name)
        rgb("petal_colors", k.PETAL_COLORS); rgb("heart_colors", k.HEART_COLORS); rgb("spark_colors", k.SPARK_COLORS)
    }

    @Test
    fun deterministicCurvesMatchPython() {
        for (r in Golden.arr("particles", "glow_curve")) {
            val o = r.jsonObject; val want = o.getValue("expected").doubles(); val got = ParticleConstants.glowCurve(o.getValue("t").d())
            assertEquals(want[0], got.first, eps, o.toString()); assertEquals(want[1], got.second, eps, o.toString())
        }
        for (r in Golden.arr("particles", "glow_curve_custom")) {
            val o = r.jsonObject; val want = o.getValue("expected").doubles(); val got = ParticleConstants.glowCurve(o.getValue("t").d(), o.getValue("glow_s").d())
            assertEquals(want[0], got.first, eps, o.toString()); assertEquals(want[1], got.second, eps, o.toString())
        }
        for (r in Golden.arr("particles", "ambient_gain")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").d(), ParticleConstants.ambientGain(o.getValue("elapsed").d()), eps, o.toString())
        }
        for (r in Golden.arr("particles", "alpha")) {
            val o = r.jsonObject
            val p = Particle(
                ParticleKind.PETAL, 0.0, 0.0, 0.0, 0.0, life = o.getValue("life").d(), size = 10.0, color = Rgb(0, 0, 0), age = o.getValue("age").d(),
                delay = o.getValue("delay").d(), fadeInFrac = o.getValue("fade_in_frac").d(), fadeOutFrac = o.getValue("fade_out_frac").d(),
            )
            assertEquals(o.getValue("expected").d(), p.alpha, eps, o.toString())
        }
    }

    private fun runCeremony(seed: Int, holdUntil: Double? = null): Pair<Double, Int> {
        val ps = ParticleSystem(Random(seed))
        ps.burst(Box(24.0, 100.0, 300.0, 600.0), 170.0 to 400.0)
        if (holdUntil != null) ps.setHold(true)
        var t = 0.0; var peak = 0
        while (ps.alive && t < 6.0) {
            if (holdUntil != null && t >= holdUntil) ps.setHold(false)
            ps.step(1.0 / 60)
            t += 1.0 / 60
            peak = maxOf(peak, ps.items.count { it.delay <= 0 })
            assertTrue(ps.items.size <= ParticleConstants.MAX_PARTICLES)
        }
        return t to peak
    }

    @Test
    fun ceremonyLastsAboutFourSecondsAndFillsTheScreen() {
        for (seed in 1..40) {
            val (t, peak) = runCeremony(seed)
            assertTrue(t in 3.5..4.0, "seed $seed: dài $t s")
            assertTrue(peak > 60, "seed $seed: chỉ có $peak hạt cùng lúc")
        }
    }

    @Test
    fun holdingKeepsTheCeremonyAliveUntilReleased() {
        val ps = ParticleSystem(Random(7))
        ps.burst(Box(24.0, 100.0, 300.0, 600.0), 170.0 to 400.0)
        ps.setHold(true)
        repeat(60 * 6) { ps.step(1.0 / 60) }
        assertTrue(ps.alive, "giữ -> vẫn còn hạt duy trì sau 6 giây")
        ps.setHold(false)
        repeat(90) { ps.step(1.0 / 60) }
        assertFalse(ps.alive, "thả -> tàn hết trong ~1 giây")
        ps.setHold(true)
        assertFalse(ps.holding, "nghi thức đã tắt: giữ muộn không được hồi sinh")
    }

    @Test
    fun trailRespectsTheParticleCap() {
        val ps = ParticleSystem(Random(3))
        ps.trail(10.0, 10.0, count = 10_000)
        assertEquals(ParticleConstants.MAX_PARTICLES, ps.items.size)
    }

    @Test
    fun shiftingTheCeremonyEqualsStartingItAtTheNewPlace() {
        val dx = 120.0
        val dy = -45.0
        fun start(shifted: Boolean): ParticleSystem {
            val sys = ParticleSystem(Random(7))
            val area = if (shifted) Box(100.0 + dx, 200.0 + dy, 80.0, 160.0) else Box(100.0, 200.0, 80.0, 160.0)
            sys.burst(area, (if (shifted) 140.0 + dx else 140.0) to (if (shifted) 230.0 + dy else 230.0))
            sys.setHold(true) // giữ nghi thức để phát hạt duy trì quanh khung (khung cũng phải được dời)
            repeat(30) { sys.step(1.0 / 60) }
            return sys
        }
        val moved = start(shifted = false) // bắt đầu ở chỗ cũ, bị DỜI giữa chừng
        val reference = start(shifted = true) // bắt đầu thẳng ở chỗ mới
        moved.shift(dx, dy)
        val g1 = moved.glow!!
        val g2 = reference.glow!!
        assertEquals(g2.cx, g1.cx, 1e-9)
        assertEquals(g2.cy, g1.cy, 1e-9)
        repeat(240) { moved.step(1.0 / 60); reference.step(1.0 / 60) } // qua mốc 2,4 s: hạt duy trì sinh ra từ khung ĐÃ dời
        assertEquals(reference.items.size, moved.items.size)
        assertTrue(moved.items.any { it.ambient }, "đã có hạt duy trì để so sánh")
        for ((a, b) in reference.items.zip(moved.items)) {
            assertEquals(a.x, b.x, 1e-6)
            assertEquals(a.y, b.y, 1e-6)
        }
    }

    @Test
    fun shiftByZeroOrOnAnIdleSystemIsHarmless() {
        val sys = ParticleSystem(Random(1))
        sys.shift(10.0, 10.0)
        assertTrue(!sys.alive)
        sys.burst(Box(0.0, 0.0, 50.0, 50.0), 25.0 to 10.0)
        val before = sys.items.map { it.x to it.y }
        sys.shift(0.0, 0.0)
        assertEquals(before, sys.items.map { it.x to it.y })
    }
}
