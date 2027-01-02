package com.cerniera.riserva

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsumoTest {
    private val min = 60_000L
    private val now = 1_798_000_200_000L
    private val names = mapOf("sky" to "Sky Go", "dorso" to "Dorso", "tube" to "YouTube", "maps" to "Maps", "news" to "News")
    private val clock = { t: Long -> "%02d:%02d".format((t - now) / (60 * min), (t - now) / min % 60) }

    /** [mins] of [app] from [ago] minutes ago, falling at [rate] an hour from [level]; the counter in µAh at 50 per point. */
    private fun stay(app: String?, ago: Int, mins: Int, rate: Double, level: Double, seat: Seat = Seat.MAIN, step: Int = 5) =
        (0..mins step step).map { m -> val l = level - rate * m / 60; Sample(now - (ago - m) * min, seat, l.toInt(), (l * 50_000).toInt(), 0, false, app) }
    private val cap = 5_000_000.0
    private fun learn(s: List<Sample>) = Consumo.learn(s.sortedBy { it.t }, now, cap) { names[it] }
    private fun List<AppUse>.of(app: String, seat: Seat = Seat.MAIN) = firstOrNull { it.app == app && it.seat == seat }

    @Test fun `each app has its own rate on each screen`() {
        val a = learn(stay("sky", 300, 60, 24.0, 90.0) + stay("dorso", 200, 60, 9.0, 60.0) + stay("dorso", 100, 60, 3.0, 50.0, Seat.COVER))
        assertEquals(24f, a.of("sky")!!.perHour!!, 0.1f)
        assertEquals(9f, a.of("dorso")!!.perHour!!, 0.1f)
        assertEquals(3f, a.of("dorso", Seat.COVER)!!.perHour!!, 0.1f)
    }

    @Test fun `under twenty minutes it is still learning`() {
        val a = learn(stay("sky", 300, 15, 24.0, 90.0))
        assertNull(a.of("sky")!!.perHour)
        assertEquals(0.25f, a.of("sky")!!.hours, 0.01f)
        assertNotNull(learn(stay("sky", 300, 15, 24.0, 90.0) + stay("sky", 200, 10, 24.0, 80.0)).of("sky")!!.perHour)
    }

    @Test fun `passing through an app isn't counted`() = assertTrue(learn((0 until 30).flatMap { stay("maps", 400 - it * 10, 1, 60.0, 90.0 - it, step = 1) + stay(null, 399 - it * 10, 5, 6.0, 89.0 - it) }).isEmpty())

    @Test fun `the change of app splits the charge where it happened`() {
        // Seven minutes of Sky Go then twenty five of Dorso, the reading taken as Dorso arrives
        val one = stay("sky", 60, 25, 24.0, 80.0); val two = stay("dorso", 35, 25, 6.0, 70.0)
        val a = learn(one + two)
        assertEquals(24f, a.of("sky")!!.perHour!!, 0.2f); assertEquals(6f, a.of("dorso")!!.perHour!!, 0.2f)
    }

    @Test fun `old readings, charging and removed apps are left out`() {
        assertTrue(learn(stay(null, 300, 60, 24.0, 90.0)).isEmpty())
        assertTrue(learn(stay("gone", 300, 60, 24.0, 90.0)).isEmpty())
        assertTrue(learn(stay("sky", 300, 60, 24.0, 90.0).map { it.copy(charging = true) }).isEmpty())
        assertTrue(learn(stay("sky", 8 * 1440, 60, 24.0, 90.0)).isEmpty())
    }

    private fun use(app: String, rate: Float?, seat: Seat = Seat.MAIN) = AppUse(app, names[app]!!, seat, 2f, rate)
    private val five = listOf(use("dorso", 10f), use("sky", 25f), use("maps", 18f), use("tube", 20f), use("news", 14f))

    @Test fun `the three costliest and the cheapest`() {
        assertEquals(listOf("Sky Go", "YouTube", "Maps", "Dorso"), Consumo.rows(five, Seat.MAIN).map { it.name })
        assertEquals(2, Consumo.rows(five.take(2), Seat.MAIN).size)
        assertTrue(Consumo.rows(listOf(use("sky", 25f), use("dorso", null), use("maps", 5f, Seat.COVER)), Seat.MAIN).isEmpty())
        // Job 56: the list follows the screen being held, each screen by its own rates
        val cover = listOf(use("sky", 9f, Seat.COVER), use("maps", 5f, Seat.COVER), use("dorso", 8f))
        assertEquals(2, Consumo.rows(cover, Seat.COVER).size)
        assertTrue(Consumo.rows(cover, Seat.MAIN).isEmpty())
    }

    @Test fun `the app in use is the one with ten of the last fifteen minutes`() {
        val s = stay("dorso", 40, 25, 9.0, 60.0) + stay("sky", 14, 14, 24.0, 56.0, step = 2)
        val apps = listOf(use("sky", 25f), use("dorso", 10f))
        assertEquals("Sky Go", Consumo.inUse(s, s.last(), cap, apps)!!.name)
        // Four minutes in, it has no say yet
        val early = stay("dorso", 40, 34, 9.0, 60.0) + stay("sky", 4, 4, 24.0, 54.0, step = 2)
        assertTrue(Consumo.inUse(early, early.last(), cap, apps)?.name != "Sky Go")
        assertNull(Consumo.inUse(s, s.last().copy(charging = true), cap, apps))
    }

    @Test fun `the swap that buys the most time, or none`() {
        val sky = InUse("sky", "Sky Go", Seat.MAIN, 25f)
        assertEquals("On the cover, Sky Go would last 5 h 00 instead of 1 h 00.", Consumo.swap(sky, five, 25f, 5f)!!.words())
        assertEquals("Dorso would last 2 h 30, Sky Go only 1 h 00.", Consumo.swap(sky, five, 25f, 12f)!!.words())
        // Its own rate on the cover comes before the cover's usual
        assertEquals("Dorso", Consumo.swap(sky, five + use("sky", 20f, Seat.COVER), 25f, 5f)!!.to)
        assertNull(Consumo.swap(InUse("dorso", "Dorso", Seat.COVER, 4f), five, 25f, 5f))
        assertNull(Consumo.swap(sky, listOf(use("sky", 25f), use("maps", 24f)), 25f, null))
        assertNull(Consumo.swap(null, five, 25f, 5f))
    }

    @Test fun `a touched row says where it leaves the tank`() {
        val next = now + 120 * min
        assertEquals(Drain(20f, "20% left by 02:00 with Dorso", false), Consumo.drain(use("dorso", 10f), 40f, now, next, clock))
        assertEquals("Empty by 01:35 with Sky Go", Consumo.drain(use("sky", 25f), 40f, now, next, clock)!!.words)
        assertEquals(Drain(15f, "An hour of Sky Go uses 25%", false), Consumo.drain(use("sky", 25f), 40f, now, null, clock))
    }

    @Test fun `a reading keeps its app, and older ones still read`() {
        val s = Sample(1L, Seat.MAIN, 50, 9, -4, false, "com.sky.go")
        assertEquals(s, Sample.parse(s.line()))
        assertNull(Sample.parse("1,main,50,9,-4,0")!!.app)
    }
}
