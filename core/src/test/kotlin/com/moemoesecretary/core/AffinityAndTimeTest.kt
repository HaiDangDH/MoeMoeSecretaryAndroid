package com.moemoesecretary.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

private fun kotlinx.serialization.json.JsonElement.asLong(): Long = jsonPrimitive.long

class AffinityAndTimeTest {
    @Test
    fun constants() {
        val c = Golden.obj("affinity", "constants")
        assertEquals(c.getValue("love_points").i(), Affinity.LOVE_POINTS)
        assertEquals(c.getValue("milestones").ints(), Affinity.MILESTONES)
        assertEquals(c.getValue("gift_step").i(), Affinity.GIFT_STEP)
        for (t in Tier.entries) {
            assertEquals(c.getValue("tier_from_points").jsonObject.getValue(t.key).i(), t.fromPoints)
            assertEquals(c.getValue("tier_names").jsonObject.getValue(t.key).s(), t.displayName)
        }
        val voices = Golden.obj("affinity", "tier_voices")
        for (t in Tier.entries) assertEquals(voices.getValue(t.key).strings(), Affinity.TIER_VOICES.getValue(t))
    }

    @Test
    fun tiersAndLabels() {
        for (row in Golden.arr("affinity", "tiers")) {
            val o = row.jsonObject
            val p = o.getValue("points").i()
            assertEquals(o.getValue("tier").s(), Affinity.tierForPoints(p).key, "tier($p)")
            assertEquals(o.getValue("effective_oath").s(), Affinity.effectiveTier(p, true).key)
            assertEquals(o.getValue("label").s(), Affinity.tierLabel(p, false))
            assertEquals(o.getValue("label_oath").s(), Affinity.tierLabel(p, true))
        }
    }

    @Test
    fun milestonesAndGifts() {
        val d = Golden.obj("affinity")
        assertEquals(d.getValue("milestone_reached_nonnull").ints(), (0 until 400).filter { Affinity.milestoneReached(it) != null })
        assertEquals(d.getValue("gift_milestone_nonnull").ints(), (0..5000).filter { Affinity.giftMilestone(it) != null })
        for (p in d.getValue("gift_milestone_null").ints()) assertNull(Affinity.giftMilestone(p))
        for (row in Golden.arr("affinity", "milestone_text")) {
            val o = row.jsonObject
            assertEquals(o.getValue("expected").s(), Affinity.milestoneText(o.getValue("points").i()))
        }
        for (row in Golden.arr("affinity", "next_gift")) {
            val o = row.jsonObject
            assertEquals(o.getValue("expected").i(), Affinity.nextGiftMilestone(o.getValue("points").i()), o.toString())
        }
    }

    @Test
    fun status() {
        for (row in Golden.arr("affinity", "status")) {
            val o = row.jsonObject
            val st = Affinity.buildStatus(o.getValue("ship").s(), o.getValue("points").i(), o.getValue("oath_skin").b(), o.getValue("pending").ints(), o.getValue("oathed").b())
            val e = o.getValue("expected").jsonObject
            assertEquals(e.getValue("ship_name").s(), st.shipName)
            assertEquals(e.getValue("points").i(), st.points)
            assertEquals(e.getValue("tier").s(), st.tier.key)
            assertEquals(e.getValue("oath_skin").b(), st.oathSkin)
            assertEquals(e.getValue("next_gift").i(), st.nextGift)
            assertEquals(e.getValue("pending").ints(), st.pending)
            assertEquals(e.getValue("oathed").b(), st.oathed)
        }
    }

    @Test
    fun focusTime() {
        for (r in Golden.arr("time", "format_hms")) assertEquals(r.jsonObject.getValue("expected").s(), TimeUtil.formatHms(r.jsonObject.getValue("total").asLong()), r.toString())
        for (r in Golden.arr("time", "split_hms")) {
            val (h, m, s) = TimeUtil.splitHms(r.jsonObject.getValue("total").asLong())
            assertEquals(r.jsonObject.getValue("expected").ints(), listOf(h, m, s), r.toString())
        }
        for (r in Golden.arr("time", "join_hms")) {
            val a = r.jsonObject.getValue("args").ints()
            assertEquals(r.jsonObject.getValue("expected").i(), TimeUtil.joinHms(a[0], a[1], a[2]))
        }
        for (r in Golden.arr("time", "remaining_seconds")) {
            val o = r.jsonObject
            assertEquals(o.getValue("expected").i(), TimeUtil.remainingSeconds(o.getValue("deadline").d(), o.getValue("now").d()), o.toString())
        }
        assertEquals(6, TimeUtil.remainingSecondsMs(105_200L, 100_000L))
        assertEquals(0, TimeUtil.remainingSecondsMs(100_000L, 100_000L))
        assertEquals(1, TimeUtil.remainingSecondsMs(100_001L, 100_000L))
    }
}
