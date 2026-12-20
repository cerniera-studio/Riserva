package com.cerniera.riserva

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RifornimentoTest {
    private val min = 60_000L
    private val hour = 60 * min
    private val day = 24 * hour
    private val t0 = 1_800_000_000_000L / (5 * min) * (5 * min)
    private fun s(t: Long, seat: Seat, level: Int, plugged: Boolean) = Sample(t, seat, level, 0, 0, plugged)
    private val clock = { t: Long -> "${(t - t0) / min}" }

    /** A day: [main] hours unfolded from 08:00, then charged from [plug] hours, resting at [rest]. */
    private fun oneDay(start: Long, main: Int, rest: Int = 100): List<Sample> {
        val out = ArrayList<Sample>()
        for (m in 0..main * 60 step 5) out += s(start + 8 * hour + m * min, Seat.MAIN, 95 - m / 10, false)
        out += s(start + 8 * hour + main * hour + min, Seat.OFF, 95 - main * 6, false)
        val plug = start + 20 * hour
        out += s(plug, Seat.OFF, 94 - main * 6, true)
        for (m in listOf(60, 120, 180)) out += s(plug + m * min, Seat.OFF, rest, true)
        return out
    }
    private val week = (-6..-1).flatMap { oneDay(t0 + it * day, listOf(5, 4, 6, 5, 5, 2)[it + 6]) }

    @Test fun `usual day is the median between charges`() {
        // The first stretch has no unplugging before it, so five count: 4, 6, 5, 5, 2
        assertEquals(5f, Rifornimento.usualDay(week, t0, null)!!, 0.05f)
        assertNull(Rifornimento.usualDay(week.take(60), t0, null))
    }

    @Test fun `a knock neither ends a day nor starts a charge`() {
        val knocked = week.toMutableList()
        val i = knocked.indexOfFirst { it.t > t0 - 2 * day + 9 * hour }
        knocked.add(i, knocked[i].copy(t = knocked[i].t - 2 * min, charging = true))
        assertEquals(5f, Rifornimento.usualDay(knocked, t0, null)!!, 0.05f)
        val lifted = listOf(s(t0, Seat.OFF, 40, false), s(t0 + min, Seat.OFF, 40, true), s(t0 + 20 * min, Seat.OFF, 50, true),
            s(t0 + 21 * min, Seat.COVER, 50, false), s(t0 + 23 * min, Seat.COVER, 50, true))
        val f = Rifornimento.of(lifted, s(t0 + 31 * min, Seat.COVER, 55, true), null, 55f, 10f, 5f, null, null)!!
        assertEquals(t0 + min, f.since); assertEquals(1.5f, f.back!!, 0.01f)
    }

    @Test fun `hours put back and the time there is enough`() {
        val r = listOf(s(t0 - min, Seat.MAIN, 30, false)) + (0..20 step 5).map { s(t0 + it * min, Seat.OFF, 30 + it, true) }
        val f = Rifornimento.of(r, s(t0 + 20 * min, Seat.OFF, 50, true), null, 50f, 10f, 7f, null, null)!!
        assertEquals("+2 h 00", f.figure())
        assertEquals("added since 0 · 5 h 00 in total", f.put(clock))
        // A point a minute, steady to 75%: 70% in another twenty minutes
        assertEquals("Enough by 40 · your usual 7 h 00", f.enough(clock))
        assertEquals("Riserva · +2 h 00 · enough by 40", f.labels(clock).first())
        assertFalse(f.done); assertFalse(f.hadEnough)
    }

    @Test fun `the first minutes use Android's estimate`() {
        val f = Rifornimento.of(listOf(s(t0 - min, Seat.OFF, 30, false)), s(t0, Seat.OFF, 30, true), null, 30f, 10f, 7f, null, (Rifornimento.work(30f, 100f) * min).toLong())!!
        assertEquals("Enough by 40 · your usual 7 h 00", f.enough(clock))
        val none = Rifornimento.of(emptyList(), s(t0, Seat.OFF, 30, true), null, 30f, 10f, 7f, null, -1)!!
        assertEquals("Enough at 70% · your usual 7 h 00", none.enough(clock))
    }

    @Test fun `done, short and learning`() {
        val r = listOf(s(t0 - min, Seat.OFF, 60, false), s(t0, Seat.OFF, 60, true))
        fun at(l: Int, rate: Float?, need: Float?, chosen: Float? = null) = Rifornimento.of(r, s(t0 + 20 * min, Seat.OFF, l, true), null, l.toFloat(), rate, need, chosen, null)!!
        assertTrue(at(72, 10f, 7f).done); assertTrue(at(72, 10f, 5f).hadEnough)
        assertEquals("Enough now · the 4 h 00 you chose", at(72, 10f, 7f, 4f).enough(clock))
        assertTrue(at(72, 20f, 7f).short)
        assertEquals("Full · short of your usual 7 h 00", at(100, 20f, 7f).enough(clock))
        assertEquals("+12%", at(72, null, 7f).figure())
        assertEquals("Learning how much you use", at(72, 10f, null).enough(clock))
        assertNull(Rifornimento.of(r, s(t0 + 9 * min, Seat.OFF, 60, false), null, 60f, 10f, 7f, null, null))
    }

    @Test fun `the top is learned from three charges that rest at one level`() {
        val w = (-4..-1).flatMap { oneDay(t0 + it * day, 5, 80) } + s(t0, Seat.MAIN, 80, false)
        assertEquals(80f, Rifornimento.top(w, 50f), 0f)
        assertEquals(100f, Rifornimento.top(w, 85f), 0f)
        assertEquals(100f, Rifornimento.top(week + s(t0, Seat.MAIN, 90, false), 50f), 0f)
        val f = Rifornimento.of(w, s(t0 + hour, Seat.OFF, 80, true), null, 80f, 10f, 9f, null, null)!!
        assertTrue(f.short); assertTrue(f.full)
    }

    @Test fun `a charge begun unseen gives no time it began`() {
        val f = Rifornimento.of(listOf(s(t0 - 8 * hour, Seat.OFF, 40, false)), s(t0, Seat.COVER, 100, true), null, 100f, 10f, 7f, null, null)!!
        assertNull(f.since); assertEquals(6f, f.back!!, 0.01f)
        assertNotNull(f.enough(clock))
    }
}
