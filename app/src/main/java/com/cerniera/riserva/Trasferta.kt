package com.cerniera.riserva

import com.cerniera.kit.Trip
import java.time.Instant
import java.time.ZoneId
import kotlin.math.ceil

/**
 * An away trip (Trasferta, 29 Dec 2026): "when your next diary event with a place keeps you out past your usual
 * charge, Riserva warns you hours ahead with the top-up that fixes it".
 *
 * [trip] is Partenza's: when to leave, the event, and home again. [left] is the charge there will be by then,
 * null until three days have been seen, and 0 when it runs out first, at [emptyAt].
 */
data class Away(
    val trip: Trip,
    val left: Float?,
    val emptyAt: Long?,
    /** A usual charge goes by while you're out. */
    val past: Boolean,
    /** Too little by the time you're back: under 15% past a usual charge, under 10% otherwise. */
    val short: Boolean,
    /** What would put it right, where it is short and there is still time to plug in. */
    val top: TopUp? = null,
    /** On the charger and still short: when there will be enough, or null while that can't be told. */
    val enoughAt: Long? = null,
    /** Already set off. */
    val out: Boolean = false,
    /** It begins tomorrow. */
    val tomorrow: Boolean = false,
    /** The charge from now until home, as (time, level) points, for today's line. */
    val course: List<Pair<Long, Float>> = emptyList(),
    /** What will be left at the next usual charge with the trip counted, in place of an ordinary day's. */
    val arrival: Arrival? = null,
) {
    val back get() = trip.back

    /** The gauge's sentence off the charger. Two halves, split where it is narrow. */
    fun words(clock: (Long) -> String): String {
        val day = if (tomorrow) "tomorrow " else ""
        val what = when {
            left == null -> return "Back about $day${clock(back)} · learning your usual use"
            emptyAt != null -> "Empty by ${clock(emptyAt)}, before you're back"
            else -> "Back $day${clock(back)} with about ${left.toInt()}%"
        }
        return what + (top?.takeIf { short }?.let { " · ${it.words()}" } ?: "")
    }

    /** On the charger: when there will be enough for the trip. Null once there is. */
    fun filling(clock: (Long) -> String): String? = when {
        !short || left == null -> null
        enoughAt == null -> top?.let { "Enough for your trip at ${it.to}%" }
        enoughAt > trip.leaveBy -> "Enough for your trip by ${clock(enoughAt)} · you leave at ${clock(trip.leaveBy)}"
        else -> "Enough for your trip by ${clock(enoughAt)} · back ${clock(back)}"
    }

    /** The widget's label when it is short, fullest first. */
    fun labels(clock: (Long) -> String): List<String> = when {
        !short || left == null -> emptyList()
        emptyAt != null -> listOf("Riserva · empty by ${clock(emptyAt)}, still out", "Empty by ${clock(emptyAt)}, still out", "Empty by ${clock(emptyAt)}")
        else -> listOf("Riserva · back ${clock(back)} · about ${left.toInt()}%", "Back ${clock(back)} · about ${left.toInt()}%")
    }

    /** The notice: what will happen, then the trip and what to do. */
    fun title(clock: (Long) -> String) = if (emptyAt != null) "Riserva: empty by ${clock(emptyAt)}, before you're back"
        else "Riserva: about ${left?.toInt() ?: 0}% when you're back at ${clock(back)}"
    fun text(clock: (Long) -> String) = "${trip.title}, ${clock(trip.start)} to ${clock(trip.end)}, then the drive home." +
        (top?.let { " ${it.words().replaceFirstChar(Char::uppercase)}, at ${clock(trip.leaveBy)}." } ?: "")
}

/** The charge to put in before setting off: up to [to] percent, about [minutes] on the plug where this phone's speed is known. */
data class TopUp(val to: Int, val minutes: Int?, /** More than the time there is. */ val tight: Boolean, /** Even full, it stays short. */ val stillShort: Boolean) {
    fun words() = when {
        stillShort -> "charge to $to% and take a charger"
        tight -> "charge from now until you go"
        minutes != null -> "charge for ${hm(minutes / 60f + 0.001f)} before you go"
        else -> "charge to $to% before you go"
    }
}

object Trasferta {
    /** Home past a usual charge with less than this is too little: the next one is further off than usual. */
    const val LOW_PAST = 15f
    /** What a top-up aims to leave: clear of both limits, so it settles the matter. */
    const val AIM = 20f
    /** Once told, it takes this much more before it is taken back. */
    const val CLEAR = 3f
    /** Nothing is said about a trip further off than this. */
    const val AHEAD = 12 * 3600_000L
    /** A usual charge this long before leaving comes first, and changes everything: wait for it. */
    const val CHARGED_FIRST = 3600_000L
    /** The apps that find the way, whose own rate the drives take once Consumo knows it. */
    val WAY = setOf("com.google.android.apps.maps", "com.waze", "com.tomtom.gplay.navapp", "com.tomtom.speedcams.android.map", "com.sygic.aura", "com.here.app.maps")
    private const val MIN = 60_000L
    private const val HOUR = 60 * MIN
    private const val FIVE = 5 * MIN

    /** How a trip is known again: its start and its place. */
    fun key(t: Trip) = "${t.start}|${t.where}"

    /** One stretch of the forecast: from, to, and points an hour. */
    private class Stretch(val from: Long, val to: Long, val perHour: Float) { val loss get() = perHour * (to - from) / HOUR }

    /**
     * How the tank gets home from [trip]: what this stretch of the day usually uses until leaving, the drive at the
     * navigation app's own rate (or the main screen's), the event at what those hours usually use, and the drive
     * back. [told] is whether this trip's warning has gone out. Null when there is nothing to say: no trip, too far
     * off, or a usual charge still to come before it.
     */
    fun of(samples: List<Sample>, now: Sample, cap: Double?, level: Float, trip: Trip?, finish: Finish, main: Float?, apps: List<AppUse>,
           fast: Float?, speed: Float?, top: Float, told: Boolean, zone: ZoneId = ZoneId.systemDefault()): Away? {
        val t = trip?.takeIf { now.t < it.back } ?: return null
        val out = now.t >= t.leaveBy
        if (!out && t.leaveBy - now.t > AHEAD) return null
        if (!now.charging && !finish.due && finish.next != null && finish.next + CHARGED_FIRST <= t.leaveBy) return null

        val all = if (samples.isNotEmpty() && now.t > samples.last().t) samples + now else samples
        val tomorrow = Instant.ofEpochMilli(t.leaveBy).atZone(zone).toLocalDate() > Instant.ofEpochMilli(now.t).atZone(zone).toLocalDate()
        val date = Instant.ofEpochMilli(t.leaveBy).atZone(zone).toLocalDate()
        val past = (0L..1L).any { d -> finish.times.any { m ->
            date.plusDays(d).atTime(m / 60, m % 60).atZone(zone).toInstant().toEpochMilli() in t.leaveBy + 1..t.back } }

        fun usual(from: Long, to: Long) = Traguardo.usual(all, from, to, cap, zone)
        val whole = usual(now.t, t.back) ?: return Away(t, null, null, past, false, out = out, tomorrow = tomorrow)
        val way = apps.filter { it.app in WAY && it.perHour != null }.maxByOrNull { it.hours }?.perHour ?: main
        val there = minOf(t.leaveBy + t.driveS * 1000L, t.start)
        val plan = ArrayList<Stretch>()
        fun add(from: Long, to: Long, rate: (Long, Long) -> Float) {
            val a = maxOf(from, now.t)
            if (to > a) plan += Stretch(a, to, rate(a, to).coerceAtLeast(0f))
        }
        val here: (Long, Long) -> Float = { a, b -> usual(a, b) ?: whole }
        val drive: (Long, Long) -> Float = { a, b -> maxOf(way ?: 0f, here(a, b)) }
        if (now.charging) add(now.t, t.leaveBy) { _, _ -> 0f } else {
            // The app in use, or a heavy day's pace, holds for the next ninety minutes, as in Traguardo
            val quick = if (fast == null) now.t else minOf(t.leaveBy, now.t + Andatura.WINDOW)
            add(now.t, quick) { _, _ -> fast ?: 0f }
            add(quick, t.leaveBy, here)
        }
        add(t.leaveBy, there, drive)
        add(there, t.end, here)
        add(t.end, t.back, drive)

        val course = ArrayList<Pair<Long, Float>>().apply { add(now.t to level) }
        for (s in plan) course += s.to to course.last().second - s.loss
        val raw = course.last().second
        val short = raw < (if (past) LOW_PAST else Traguardo.LOW) + (if (told) CLEAR else 0f) || (now.charging && told && raw < AIM)

        val fix = if (!short || out && !now.charging) null else {
            val want = level + AIM - raw
            val to = ceil(minOf(want, top)).toInt()
            val mins = speed?.takeIf { it > 0f }?.let { (ceil(Rifornimento.work(level, to.toFloat()) / it / FIVE) * 5).toInt() }
            TopUp(to, mins, mins != null && now.t + mins * MIN > t.leaveBy, raw + to - level < (if (past) LOW_PAST else Traguardo.LOW))
        }
        val enoughAt = if (now.charging && fix != null && fix.minutes != null) (now.t + fix.minutes * MIN + FIVE - 1) / FIVE * FIVE else null

        // The next usual charge, seen through the trip: one forecast, never two that disagree
        val line = finish.next?.takeIf { finish.arrival != null && !finish.due && it > t.leaveBy }
        val arrival = line?.let { l ->
            val on = if (l > t.back) plan + Stretch(t.back, l, here(t.back, l)) else plan
            Arrival(at(on, level, l).coerceAtLeast(0f), empty(on, level, l), null)
        }
        return Away(t, raw.coerceAtLeast(0f), empty(plan, level, t.back), past, short, fix, enoughAt, out, tomorrow,
            course.map { it.first to it.second.coerceAtLeast(0f) }, arrival)
    }

    private fun at(plan: List<Stretch>, level: Float, t: Long): Float {
        var l = level
        for (s in plan) { if (t <= s.from) break; l -= s.perHour * (minOf(t, s.to) - s.from) / HOUR }
        return l
    }

    /** When the tank runs dry before [until], rounded down to five minutes so a warning errs early; null if it doesn't. */
    private fun empty(plan: List<Stretch>, level: Float, until: Long): Long? {
        var l = level
        for (s in plan) {
            if (s.from >= until) return null
            if (s.perHour > 0f && l - s.loss <= 0f) {
                val t = s.from + (l / s.perHour * HOUR).toLong()
                return if (t > until) null else maxOf(plan.first().from, t / FIVE * FIVE)
            }
            l -= s.loss
        }
        return null
    }
}
