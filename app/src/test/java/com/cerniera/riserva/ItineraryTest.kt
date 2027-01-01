package com.cerniera.riserva

import com.cerniera.kit.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ItineraryTest {
    private val min = 60_000L
    private fun at(h: Int, m: Int) = (h * 60 + m) * min
    private val clock = { t: Long -> "%02d:%02d".format(t / min / 60, t / min % 60) }
    /** Mechack's own: Sheffield 13:40 to 14:40, out 12:32, home 15:27. */
    private val t = Trip("Test", at(13, 40), at(14, 40), "Sheffield", at(12, 32), 47 * 60, at(12, 0))
    private val a = Away(t, 70f, null, false, false, course = listOf(at(12, 8) to 91f, at(12, 32) to 89f, at(13, 19) to 82f, at(14, 40) to 77f, at(15, 27) to 70f))

    @Test fun `the trip in order, each time explained`() {
        val s = Itinerary.steps(t, a)
        assertEquals(listOf("12:32", "13:40", "14:40", "15:27"), s.map { clock(it.t) })
        assertEquals(listOf("Leave", "Test starts", "Test ends", "Home"), s.map { it.what })
        assertEquals("47 min drive, to arrive about 20 min early", s[0].then)
        assertEquals("47 min drive, straight home", s[2].then)
        assertEquals(listOf(89, 80, 77, 70), s.map { it.level })
    }

    @Test fun `a time gone by has no charge, nor has a trip not worked out`() {
        assertNull(Itinerary.level(a.course, at(12, 0)))
        assertTrue(Itinerary.steps(t, null).all { it.level == null })
    }

    @Test fun `what it comes to`() {
        fun v(x: Away?, now: Long = at(12, 8), plugged: Boolean = false) = Itinerary.verdict(t, x, now, plugged, clock)
        assertEquals("You have enough charge", v(a).head)
        val low0 = a.copy(left = 6f, short = true, top = TopUp(95, 20, false, false)); val low = v(low0)
        assertEquals("You'd get home with only 6%", low.head); assertEquals("Charge for 20 min before you go.", low.words); assertTrue(low.short)
        assertEquals("Enough for your trip by 12:25 · back 15:27.", v(low0.copy(enoughAt = at(12, 25)), plugged = true).words)
        assertEquals("You'd run out at about 14:05", v(a.copy(left = 0f, emptyAt = at(14, 5), short = true)).head)
        assertEquals("Too early to say", v(null, at(0, 10)).head)
        assertEquals("You usually charge before this", v(null).head)
        assertEquals("Still learning", v(a.copy(left = null)).head)
    }
}
