package com.cerniera.riserva

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VegliaTest {
    private val min = 60_000L
    private val now = 1_798_000_200_000L
    private val cap = 5_000_000.0
    private val clock = { t: Long -> "%d".format((now - t) / min) }

    private fun at(ago: Int, seat: Seat, level: Double, charging: Boolean = false) = Sample(now - ago * min, seat, level.toInt(), (level * 50_000).toInt(), 0, charging)
    /** Off from [ago] minutes ago for [mins], losing [lost], between two looks at [side]. */
    private fun off(ago: Int, mins: Int, level: Double, lost: Double, side: Seat = Seat.COVER) =
        listOf(at(ago + 5, side, level), at(ago, Seat.OFF, level), at(ago - mins, side, level - lost), at(ago - mins - 5, side, level - lost))
    /** Four quiet nights, 2% an hour. Between them the phone was charged. */
    private val nights = (1..4).flatMap { d -> off(d * 1440, 240, 90.0, 8.0) + at(d * 1440 - 250, Seat.COVER, 85.0, true) + at(d * 1440 - 300, Seat.COVER, 95.0, true) }
    private fun look(s: List<Sample>, t: Sample = at(0, Seat.COVER, s.last().level.toDouble())) = Veglia.of(s.sortedBy { it.t }, t, cap)

    @Test fun `fourteen in two hours where four is usual`() {
        val l = look(nights + off(130, 125, 72.0, 14.0))!!
        assertEquals(14f, l.stretch.lost, 0.1f)
        assertEquals(4.2f, l.usual, 0.1f)
        assertEquals("Lost 14% while folded · 130 to 5, usually 4%", l.words(clock))
        assertEquals("Lost 14%", l.labels().last())
    }

    @Test fun `an ordinary stretch says nothing`() = assertNull(look(nights + off(130, 125, 72.0, 5.5)))
    @Test fun `too short, or too little, says nothing`() {
        assertNull(look(nights + off(85, 80, 72.0, 14.0)))
        assertNull(look(nights.map { it.copy(level = 90, charge = if (it.charging) it.charge else 4_500_000) } + off(130, 125, 72.0, 4.0)))
    }
    @Test fun `it needs three others to know the usual`() = assertNull(look(nights.filter { it.t > now - 2 * 1440 * min - 30 * min } + off(130, 125, 72.0, 14.0)))

    @Test fun `it is said for three hours, and a short pocket since doesn't hide it`() {
        val s = nights + off(190, 125, 72.0, 14.0) + off(40, 20, 57.0, 0.5)
        assertEquals(14f, look(s)!!.stretch.lost, 0.1f)
        assertNull(look(nights + off(320, 125, 72.0, 14.0)))
    }

    @Test fun `a glance at the clock doesn't end a stretch, nor count towards it`() {
        val s = nights + listOf(at(135, Seat.COVER, 72.0), at(130, Seat.OFF, 72.0), at(70, Seat.COVER, 65.0), at(69, Seat.OFF, 64.0), at(5, Seat.COVER, 57.0))
        val l = look(s)!!
        assertEquals(14f, l.stretch.lost, 0.1f); assertEquals(124 / 60f, l.stretch.hours, 0.01f)
        // Ten minutes of use is not a glance: two stretches, neither long enough
        assertNull(look(nights + listOf(at(135, Seat.COVER, 72.0), at(130, Seat.OFF, 72.0), at(70, Seat.COVER, 65.0), at(60, Seat.OFF, 64.0), at(5, Seat.COVER, 57.0))))
    }

    @Test fun `folded only where it is known`() {
        val l = look(nights + off(130, 125, 72.0, 14.0, Seat.MAIN))!!
        assertFalse(l.stretch.folded); assertEquals("Lost 14% with the screen off", l.head())
    }

    @Test fun `plugged in before a look, what it lost still stands`() {
        val l = look(nights + listOf(at(135, Seat.COVER, 72.0), at(130, Seat.OFF, 72.0), at(5, Seat.OFF, 58.0, true)), at(0, Seat.COVER, 60.0, true))
        assertEquals(14f, l!!.stretch.lost, 0.1f)
    }

    @Test fun `plugged in just after a look, it was still folded`() = assertTrue(look(nights + off(130, 125, 72.0, 14.0), at(0, Seat.COVER, 80.0))!!.stretch.folded)

    @Test fun `charged unseen in between is not a stretch`() = assertNull(look(nights + listOf(at(130, Seat.OFF, 50.0), at(5, Seat.COVER, 70.0))))

    private fun beat(ago: Int, app: String, k: Beat.Kind, s: String = "a") = Beat(now - ago * min, app, s, k)
    private val from = now - 130 * min; private val to = now - 5 * min

    @Test fun `running time, across its edges and two services`() {
        val b = listOf(beat(900, "bose", Beat.Kind.START), beat(120, "maps", Beat.Kind.START), beat(110, "maps", Beat.Kind.START, "b"), beat(100, "maps", Beat.Kind.STOP), beat(60, "maps", Beat.Kind.STOP, "b"))
        val r = Veglia.ran(b, from, to)
        assertEquals(125 * min, r["bose"]); assertEquals(60 * min, r["maps"])
    }

    @Test fun `running before the record begins, and a restart ends everything`() {
        assertEquals(30 * min, Veglia.ran(listOf(beat(500, "x", Beat.Kind.START), beat(100, "old", Beat.Kind.STOP)), from, to)["old"])
        assertEquals(30 * min, Veglia.ran(listOf(beat(500, "x", Beat.Kind.START), beat(100, "", Beat.Kind.RESTART)), from, to)["x"])
    }

    @Test fun `the app that doesn't usually run is named first, a brief one not at all`() {
        val all = (nights + off(130, 125, 72.0, 14.0)).sortedBy { it.t }
        val l = Veglia.stretches(all, cap)
        val b = listOf(beat(3 * 1440, "health", Beat.Kind.START), beat(100, "bose", Beat.Kind.START), beat(90, "brief", Beat.Kind.START), beat(85, "brief", Beat.Kind.STOP), beat(80, "hidden", Beat.Kind.START))
        val k = Veglia.kept(b, l.last(), l) { if (it == "hidden") null else it }
        assertEquals(listOf("bose", "health"), k.map { it.app })
        assertTrue(k[1].often); assertFalse(k[0].often)
    }

    @Test fun `nothing recorded names nothing`() { assertTrue(Veglia.kept(emptyList(), Stretch(from, to, 2f, 72f, 58f, 14f, true), emptyList()) { it }.isEmpty()); assertNotNull(Lost(Stretch(from, to, 2f, 72f, 58f, 14f, true), 0.2f).usually()) }
}
