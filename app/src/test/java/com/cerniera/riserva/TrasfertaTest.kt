package com.cerniera.riserva

import com.cerniera.kit.Trip
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrasfertaTest {
    private val min = 60_000L
    private val hour = 60 * min
    private val zone = ZoneId.of("Europe/London")
    private val today = LocalDate.of(2026, 12, 29)
    private fun at(d: Int, h: Int, m: Int = 0) = today.plusDays(d.toLong()).atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private val clock = { t: Long -> java.time.Instant.ofEpochMilli(t).atZone(zone).toLocalTime().toString().take(5) }
    private fun s(t: Long, seat: Seat, level: Int, plugged: Boolean = false, app: String? = null) = Sample(t, seat, level, 0, 0, plugged, app)
    private fun spend(from: Long, to: Long, a: Int, b: Int) =
        (0..((to - from) / (5 * min)).toInt()).map { i -> val t = from + i * 5 * min; s(t, Seat.MAIN, Math.round(a - (a - b) * (t - from).toFloat() / (to - from))) }
    private fun charge(from: Long, mins: Int, a: Int, b: Int) = (0..mins step 5).map { s(from + it * min, Seat.OFF, a + (b - a) * it / mins, true) }

    /** Mechack's days: on the charger around noon and around midnight, 6 points an hour between. */
    private val week = (-7..-1).flatMap { d ->
        spend(at(d, 8), at(d, 11, 55), 100, 76) + charge(at(d, 12), 30, 76, 100) +
            spend(at(d, 12, 35), at(d, 23, 55), 100, 32) + charge(at(d + 1, 0), 90, 32, 100) + s(at(d + 1, 6), Seat.OFF, 100, true)
    }
    /** Today: charged around noon, off the plug at 12:35. */
    private val day = week + spend(at(0, 8), at(0, 11, 55), 100, 76) + charge(at(0, 12), 30, 76, 100)

    private fun trip(start: Long = at(0, 19), end: Long = at(0, 22), driveMin: Int = 100) =
        Trip("Dinner", start, end, "Deansgate, Manchester", start - (driveMin + 10) * min, driveMin * 60, at(0, 8))

    private fun look(t: Long, level: Int, trip: Trip? = trip(), all: List<Sample> = day, plugged: Boolean = false, told: Boolean = false,
                     way: Float? = 12f, speed: Float? = 1f / min, top: Float = 100f, apps: List<AppUse> = emptyList()): Away? {
        val seen = all.filter { it.t < t }; val now = s(t, Seat.MAIN, level, plugged)
        val finish = Traguardo.of(seen, now, null, level.toFloat(), null, 14f, 4f, 0.5f, zone)
        return Trasferta.of(seen, now, null, level.toFloat(), trip, finish, way, apps, null, speed, top, told, zone)
    }

    @Test fun `enough for the evening is a quiet line`() {
        // 15:05 to 17:10 at 6, the drive at 12, 18:50 to 22:00 at 6, the drive back at 12: 12.5 + 20 + 19 + 20
        val a = look(at(0, 15, 5), 98)!!
        assertEquals(26.5f, a.left!!, 1.2f)
        assertFalse(a.short); assertNull(a.top); assertFalse(a.past)
        assertTrue(a.words(clock), a.words(clock).matches(Regex("Back 23:40 with about 2[5-7]%")))
        assertTrue(a.labels(clock).isEmpty())
    }

    @Test fun `home before the usual charge but nearly empty is warned about, with the top-up`() {
        val a = look(at(0, 15, 5), 78)!!
        assertEquals(6.5f, a.left!!, 1.2f); assertTrue(a.short); assertFalse(a.past)
        // Up to 20% on return: about 14 more, 92%. Past three quarters it goes in more slowly
        assertTrue(a.top.toString(), a.top!!.to in 90..93)
        assertEquals(20, a.top!!.minutes!!)
        assertTrue(a.words(clock), a.words(clock).endsWith("· charge for 20 min before you go"))
        assertTrue(a.text(clock), a.text(clock).endsWith("Charge for 20 min before you go, at 17:10."))
    }

    @Test fun `past the usual charge the limit is fifteen`() {
        val late = trip(end = at(0, 22, 40))
        val a = look(at(0, 15, 5), 88, late)!!
        assertEquals("00:20", clock(a.back)); assertTrue(a.past)
        assertTrue("${a.left}", a.left!! in 10f..14.9f); assertTrue(a.short)
        // The same charge with time to be home before midnight would say nothing
        assertFalse(look(at(0, 15, 5), 84)!!.short)
    }

    @Test fun `it speaks hours ahead`() {
        val a = look(at(0, 13, 30), 86)!!
        assertTrue(a.short); assertTrue(a.trip.leaveBy - at(0, 13, 30) > 3 * hour)
    }

    @Test fun `a usual charge before leaving comes first`() {
        assertNull(look(at(0, 9), 94))
        // Noon has gone by and he hasn't plugged in: now it counts
        assertNotNull(look(at(0, 12, 20), 74, all = week + spend(at(0, 8), at(0, 11, 55), 100, 76)))
    }

    @Test fun `nothing without a trip, after it, or half a day ahead`() {
        assertNull(look(at(0, 15), 60, null)); assertNull(look(at(0, 23, 41), 60)); assertNull(look(at(0, 0, 30), 100))
    }

    @Test fun `running out on the way names the time`() {
        val a = look(at(0, 15, 5), 55)!!
        assertEquals(0f, a.left!!, 0f); assertNotNull(a.emptyAt)
        assertTrue(a.words(clock), a.words(clock).startsWith("Empty by 2"))
        assertTrue(a.emptyAt!! < a.back)
    }

    @Test fun `while out it follows the charge and offers no plug`() {
        val a = look(at(0, 20), 30)!!
        assertTrue(a.out); assertTrue(a.short); assertNull(a.top)
        assertFalse(a.words(clock).contains("charge for"))
    }

    @Test fun `on the charger it says when there is enough for the trip`() {
        val plugged = day + s(at(0, 15), Seat.MAIN, 60)
        val a = look(at(0, 15, 5), 60, all = plugged, plugged = true, told = true)!!
        assertTrue(a.short)
        assertTrue(a.filling(clock), a.filling(clock)!!.startsWith("Enough for your trip by 15:"))
        // Told once, it is kept until the top-up is really done, then goes
        assertNull(look(at(0, 16), 82, all = plugged, plugged = true, told = true)!!.filling(clock))
    }

    @Test fun `too little time, and too little even when full`() {
        assertEquals("charge from now until you go", look(at(0, 17), 40)!!.top!!.words())
        val far = trip(driveMin = 200, start = at(0, 19), end = at(0, 22))
        val a = look(at(0, 13), 60, far)!!
        assertTrue(a.top!!.stillShort); assertEquals("charge to 100% and take a charger", a.top!!.words())
        assertEquals("charge to ${look(at(0, 15, 5), 78, speed = null)!!.top!!.to}% before you go", look(at(0, 15, 5), 78, speed = null)!!.top!!.words())
    }

    @Test fun `the drive takes the navigation app's own rate`() {
        val maps = AppUse("com.google.android.apps.maps", "Maps", Seat.MAIN, 2f, 18f)
        assertEquals(look(at(0, 15, 5), 98)!!.left!! - 20f, look(at(0, 15, 5), 98, apps = listOf(maps))!!.left!!, 0.5f)
    }

    @Test fun `the usual charge is seen through the trip`() {
        val a = look(at(0, 15, 5), 78)!!
        // Twenty minutes at home after it: a little less again, and never more than when he got in
        assertTrue(a.arrival!!.level < a.left!! && a.arrival!!.level > a.left!! - 4f)
    }

    @Test fun `learning says so rather than guess`() {
        val a = look(at(0, 15, 5), 60, all = day.filter { it.t > at(-2, 0) })!!
        assertNull(a.left); assertFalse(a.short)
        assertEquals("Back about 23:40 · learning your usual use", a.words(clock))
    }

    @Test fun `usual speed is the first hour's, not a paused night's`() {
        val nights = (0..3).flatMap { d -> listOf(s(at(d, 0) - min, Seat.OFF, 30)) + charge(at(d, 0), 30, 30, 60) + s(at(d, 6), Seat.OFF, 100, true) + s(at(d, 8), Seat.MAIN, 95) }
        assertEquals(1f / min, Rifornimento.usualSpeed(nights, null)!!, 0.05f / min)
        assertNull(Rifornimento.usualSpeed(nights.take(9), null))
    }
}
