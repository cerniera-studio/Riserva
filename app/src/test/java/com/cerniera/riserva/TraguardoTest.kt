package com.cerniera.riserva

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TraguardoTest {
    private val min = 60_000L
    private val hour = 60 * min
    private val zone = ZoneId.of("Europe/London")
    private val today = LocalDate.of(2026, 12, 20)
    /** [d] days from today at [h]:[m]. */
    private fun at(d: Int, h: Int, m: Int = 0, from: LocalDate = today) = from.plusDays(d.toLong()).atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private val clock = { t: Long -> java.time.Instant.ofEpochMilli(t).atZone(zone).toLocalTime().toString().take(5) }
    private fun s(t: Long, seat: Seat, level: Int, plugged: Boolean = false) = Sample(t, seat, level, 0, 0, plugged)

    /** On battery from [from] to [to], falling evenly from [a] to [b]. */
    private fun spend(from: Long, to: Long, a: Int, b: Int, seat: Seat = Seat.MAIN) =
        (0..((to - from) / (5 * min)).toInt()).map { i -> val t = from + i * 5 * min; s(t, seat, Math.round(a - (a - b) * (t - from).toFloat() / (to - from))) }
    private fun charge(from: Long, mins: Int, a: Int, b: Int) = (0..mins step 5).map { s(from + it * min, Seat.OFF, a + (b - a) * it / mins, true) }

    /** Mechack's days: on the charger around noon and around midnight, 6 points an hour between. */
    private fun days(n: Int, from: LocalDate = today, jitter: List<Int> = listOf(0, 15, -20, 10, -5, 25, 0, 10)): List<Sample> =
        (-n..-1).flatMap { d ->
            val j = jitter[(d + n) % jitter.size]
            val noon = at(d, 12, 0, from) + j * min; val night = at(d + 1, 0, 0, from) + j * min
            spend(at(d, 8, 0, from), noon - 5 * min, 100, 76) + charge(noon, 60, 76, 100) +
                spend(noon + 65 * min, night - 5 * min, 100, 34) + charge(night, 90, 34, 100) + s(night + 6 * hour, Seat.OFF, 100, true)
        }

    private fun look(all: List<Sample>, t: Long, level: Int, heavy: Pace? = null) =
        Traguardo.of(all.filter { it.t < t }, s(t, Seat.MAIN, level), null, level.toFloat(), heavy, 14f, 4f, 0.5f, zone)

    @Test fun `two charges a day are two usual times, not their average`() {
        val f = look(days(7), at(0, 8, 30), 97)
        assertEquals(2, f.times.size)
        assertTrue(f.times.toString(), f.times[0] in 0..15 && f.times[1] in 12 * 60 - 5..12 * 60 + 15)
    }

    @Test fun `the next usual charge is the one ahead`() {
        val all = days(7)
        assertTrue(clock(look(all, at(0, 9), 94).next!!).startsWith("12:"))
        val evening = look(all, at(0, 18), 70)
        assertTrue(clock(evening.next!!).startsWith("00:"))
        // Six hours and a little at 6 an hour
        assertEquals(34f, evening.arrival!!.level, 2.5f)
        assertNull(evening.arrival!!.emptyAt)
        assertTrue(evening.words(clock)!!, Regex("3\\d% left by 00:\\d\\d · your usual charge").matches(evening.words(clock)!!))
    }

    @Test fun `running out first says when`() {
        val f = look(days(7), at(0, 18), 20)
        assertEquals(0f, f.arrival!!.level, 0f)
        assertEquals(at(0, 21, 20).toDouble(), f.arrival!!.emptyAt!!.toDouble(), 11.0 * min)
        assertTrue(f.words(clock)!!.startsWith("Empty by 21:"))
        // Every hour of those evenings was unfolded, at 14 against the cover's 4, so folding saves
        assertTrue(f.arrival!!.folded!! > 10f)
    }

    @Test fun `a heavy day's pace counts for ninety minutes`() {
        val usual = look(days(7), at(0, 18), 70).arrival!!.level
        val heavy = look(days(7), at(0, 18), 70, Pace(12f, 6f, 70f)).arrival!!.level
        assertEquals(9f, usual - heavy, 0.6f)
    }

    @Test fun `times either side of midnight are one time`() {
        val starts = (1..5).map { d -> at(-d, if (d % 2 == 0) 23 else 0, if (d % 2 == 0) 45 else 10) }
        val t = Traguardo.times(starts, at(0, 12), zone)
        assertEquals(1, t.size)
        assertTrue(t.toString(), t[0] == 0 || t[0] == 10 || t[0] == 5 || t[0] >= 23 * 60 + 45)
    }

    @Test fun `one odd night changes nothing`() {
        val regular = (1..6).map { at(-it, 0, 5) }
        assertEquals(Traguardo.times(regular, at(0, 12), zone), Traguardo.times((regular + at(-1, 4, 30)).sorted(), at(0, 12), zone))
    }

    @Test fun `two days or scattered times are not a usual time`() {
        val two = look(days(2), at(0, 18), 70)
        assertTrue(two.times.isEmpty()); assertTrue(two.learning)
        assertEquals("Learning when you usually charge", two.words(clock))
        val scattered = listOf(1, 4, 7, 10, 13, 16, 19).mapIndexed { i, h -> at(-i - 1, h) }.sorted()
        assertTrue(Traguardo.times(scattered, at(0, 23), zone).isEmpty())
    }

    @Test fun `top-ups are not charges`() {
        val all = (-6..-1).flatMap { d -> spend(at(d, 8), at(d, 15, 55), 95, 60) + charge(at(d, 16), 5, 60, 66) + spend(at(d, 16, 10), at(d, 20), 66, 50) }
        assertTrue(Traguardo.starts(all, null).isEmpty())
    }

    @Test fun `just past the time it says to charge, and an early charge counts as that one`() {
        val late = look(days(7) + spend(at(0, 8), at(0, 12, 25), 100, 74), at(0, 12, 30), 73)
        assertTrue(late.due); assertTrue(late.words(clock)!!.startsWith("Time to charge · usually 12:"))
        val early = days(7) + spend(at(0, 8), at(0, 11), 100, 80) + charge(at(0, 11, 5), 30, 80, 100)
        val f = look(early, at(0, 11, 45), 99)
        assertFalse(f.due); assertTrue(clock(f.next!!).startsWith("00:"))
    }

    @Test fun `the clocks going back keep the time of day`() {
        val changed = LocalDate.of(2026, 10, 27)   // two days after the change
        val f = look(days(7, changed), at(0, 18, 0, changed), 70)
        assertEquals(2, f.times.size); assertTrue(clock(f.next!!).startsWith("00:")); assertNotNull(f.arrival)
    }

    @Test fun `on the charger it keeps the usual times and says nothing`() {
        val f = Traguardo.of(days(7), s(at(0, 18), Seat.OFF, 50, true), null, 50f, null, 14f, 4f, 0.5f, zone)
        assertEquals(2, f.times.size); assertNull(f.arrival); assertNull(f.words(clock))
    }

    private fun est(level: Float, arrival: Arrival?, lit: Boolean = false, main: Float = 14f, due: Boolean = false, times: Boolean = true) = Estimate(level, false, Rate(main, 5f), Rate(4f, 5f), null, 5f, 5f, 2f, null,
        finish = if (times) Finish(listOf(0), at(1, 0), arrival, due, false) else null, wasLit = lit)

    @Test fun `the lamp means one thing`() {
        // 1 h 51 of main screen left, but the charger is near: dark. Plenty of hours, but it runs out first: lit
        assertFalse(est(26f, Arrival(22f, null, null)).reserve)
        assertTrue(est(45f, Arrival(0f, at(0, 22), null)).reserve)
        // Under 10% it lights whatever the forecast, and whatever the hour
        assertTrue(est(9f, Arrival(9f, null, null)).reserve)
        assertTrue(est(9f, null, due = true).reserve)
        assertFalse(est(20f, null, due = true).reserve)
        // It goes out a little above where it lit
        assertFalse(est(40f, Arrival(11f, null, null)).reserve)
        assertTrue(est(40f, Arrival(11f, null, null), lit = true).reserve)
        // No forecast: the chosen hours, as before
        assertTrue(est(26f, null).reserve); assertTrue(est(26f, null, times = false).reserve); assertFalse(est(45f, null).reserve)
    }
}
