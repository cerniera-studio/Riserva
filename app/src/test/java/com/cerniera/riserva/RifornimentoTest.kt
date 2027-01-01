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

    private fun ahead(hours: Float, rate: Float) = Ahead(t0 + (hours * hour).toLong(), rate)
    private val utc = java.time.ZoneOffset.UTC

    @Test fun `enough is what lasts to the next usual charge`() {
        val r = listOf(s(t0 - min, Seat.MAIN, 30, false)) + (0..20 step 5).map { s(t0 + it * min, Seat.OFF, 30 + it, true) }
        fun at(a: Ahead?, top: List<Sample> = r) = Rifornimento.of(top, s(t0 + 20 * min, Seat.OFF, 50, true), null, 50f, 10f, a, null, null)!!
        // Ten hours at 5 an hour from about 00:35: 47 points and 10 to spare. A point a minute
        val f = at(ahead(10f, 5f))
        assertEquals("Enough by 30 · lasts to your 600 charge", f.enough(clock))
        assertEquals(57.7f, f.goal!!, 0.3f); assertFalse(f.done)
        assertTrue(at(ahead(5f, 5f)).done)
        assertEquals("Enough now · lasts to your 300 charge", at(ahead(5f, 5f)).enough(clock))
        // Twelve hours at 10 an hour is more than a tank
        val low = at(ahead(12f, 10f)); assertTrue(low.short); assertNull(low.enoughAt)
        assertTrue(low.enough(clock), low.enough(clock).endsWith("won't last to your 720 charge"))
        assertEquals("Full by 90 · about 5% left by 720", at(ahead(12f, 9f)).enough(clock))
        assertEquals("No usual charging time yet", at(null).enough(clock))
    }

    /** Mechack's week: on the charger around midnight and noon, mostly on the cover, 12 minutes unfolded between. */
    private fun often(d: Long): List<Sample> {
        val out = ArrayList<Sample>()
        for (half in listOf(0L, 12L)) {
            val t = t0 / day * day + d * day + half * hour
            out += s(t, Seat.OFF, 30, true); out += s(t + 30 * min, Seat.OFF, 60, true); out += s(t + 60 * min, Seat.OFF, 85, true)
            for (m in 65..77 step 4) out += s(t + m * min, Seat.MAIN, 85, false)
            for (m in 80..710 step 10) out += s(t + m * min, Seat.COVER, 85 - (m - 80) * 50 / 630, false)
        }
        return out
    }

    @Test fun `often charged and mostly on the cover, it still counts the hours ahead`() {
        val w = (-7L..-1L).flatMap { often(it) }
        val noon = t0 / day * day + 12 * hour
        val now = s(noon - 10 * min, Seat.COVER, 40, true)
        // Plugged in ten minutes before noon: that is the noon charge, so the one to last to is midnight
        val a = Traguardo.ahead(w + s(noon - 11 * min, Seat.COVER, 40, false), now, null, utc)!!
        assertEquals(noon + 12 * hour, a.line); assertTrue("${a.perHour}", a.perHour in 3.5f..6f)
        val f = Rifornimento.of(w, now, null, 40f, 10f, a, null, null)!!
        assertTrue("${f.goal}", f.goal!! in 55f..85f); assertFalse(f.done)
        // Topped up at nine: noon's is still to come
        assertEquals(noon, Traguardo.ahead(w, s(noon - 3 * hour, Seat.COVER, 50, true), null, utc)!!.line)
        assertNull(Traguardo.ahead(w.take(20), now, null, utc))
    }

    @Test fun `a knock doesn't start a new charge`() {
        val lifted = listOf(s(t0, Seat.OFF, 40, false), s(t0 + min, Seat.OFF, 40, true), s(t0 + 20 * min, Seat.OFF, 50, true),
            s(t0 + 21 * min, Seat.COVER, 50, false), s(t0 + 23 * min, Seat.COVER, 50, true))
        val f = Rifornimento.of(lifted, s(t0 + 31 * min, Seat.COVER, 55, true), null, 55f, 10f, null, 5f, null)!!
        assertEquals(t0 + min, f.since); assertEquals(1.5f, f.back!!, 0.01f)
    }

    @Test fun `hours put back and the time there is enough`() {
        val r = listOf(s(t0 - min, Seat.MAIN, 30, false)) + (0..20 step 5).map { s(t0 + it * min, Seat.OFF, 30 + it, true) }
        val f = Rifornimento.of(r, s(t0 + 20 * min, Seat.OFF, 50, true), null, 50f, 10f, null, 7f, null)!!
        assertEquals("+2 h 00", f.figure())
        assertEquals("added since 0 · 5 h 00 in total", f.put(clock))
        // A point a minute, steady to 75%: 70% in another twenty minutes
        assertEquals("Enough by 40 · the 7 h 00 you chose", f.enough(clock))
        assertEquals("Riserva · +2 h 00 · enough by 40", f.labels(clock).first())
        assertFalse(f.done); assertFalse(f.hadEnough)
    }

    @Test fun `the first minutes use Android's estimate`() {
        val f = Rifornimento.of(listOf(s(t0 - min, Seat.OFF, 30, false)), s(t0, Seat.OFF, 30, true), null, 30f, 10f, null, 7f, (Rifornimento.work(30f, 100f) * min).toLong())!!
        assertEquals("Enough by 40 · the 7 h 00 you chose", f.enough(clock))
        val none = Rifornimento.of(emptyList(), s(t0, Seat.OFF, 30, true), null, 30f, 10f, null, 7f, -1)!!
        assertEquals("Enough at 70% · the 7 h 00 you chose", none.enough(clock))
    }

    @Test fun `done, short and learning`() {
        val r = listOf(s(t0 - min, Seat.OFF, 60, false), s(t0, Seat.OFF, 60, true))
        fun at(l: Int, rate: Float?, chosen: Float?) = Rifornimento.of(r, s(t0 + 20 * min, Seat.OFF, l, true), null, l.toFloat(), rate, null, chosen, null)!!
        assertTrue(at(72, 10f, 7f).done); assertTrue(at(72, 10f, 5f).hadEnough)
        assertEquals("Enough now · the 4 h 00 you chose", at(72, 10f, 4f).enough(clock))
        assertTrue(at(72, 20f, 7f).short)
        assertEquals("Full · short of the 7 h 00 you chose", at(100, 20f, 7f).enough(clock))
        assertEquals("+12%", at(72, null, 7f).figure())
        assertEquals("Learning how much you use", at(72, null, 7f).enough(clock))
        assertNull(Rifornimento.of(r, s(t0 + 9 * min, Seat.OFF, 60, false), null, 60f, 10f, null, 7f, null))
    }

    @Test fun `the top is learned from three charges that rest at one level`() {
        val w = (-4..-1).flatMap { oneDay(t0 + it * day, 5, 80) } + s(t0, Seat.MAIN, 80, false)
        assertEquals(80f, Rifornimento.top(w, 50f), 0f)
        assertEquals(100f, Rifornimento.top(w, 85f), 0f)
        assertEquals(100f, Rifornimento.top(week + s(t0, Seat.MAIN, 90, false), 50f), 0f)
        val f = Rifornimento.of(w, s(t0 + hour, Seat.OFF, 80, true), null, 80f, 10f, null, 9f, null)!!
        assertTrue(f.short); assertTrue(f.full)
    }

    @Test fun `a charge begun unseen gives no time it began`() {
        val f = Rifornimento.of(listOf(s(t0 - 8 * hour, Seat.OFF, 40, false)), s(t0, Seat.COVER, 100, true), null, 100f, 10f, null, 7f, null)!!
        assertNull(f.since); assertEquals(6f, f.back!!, 0.01f)
        assertNotNull(f.enough(clock))
    }
}
