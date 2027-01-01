package com.cerniera.riserva

import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/**
 * The finishing line (Traguardo, 20 Dec 2026): "Riserva says whether you'll reach your usual charge".
 *
 * [times] are the times of day a charge usually begins, in minutes past midnight. There can be more than
 * one: Mechack charges around midnight and again around noon, and one average of the two would be a time
 * he never charges. [next] is the one ahead, and [arrival] how the tank gets there.
 */
data class Finish(
    val times: List<Int>,
    val next: Long?,
    val arrival: Arrival?,
    /** A usual time has just gone by with the plug still out. [next] is that time. */
    val due: Boolean,
    /** Too few charges seen yet to know. False with no [times] means there is no regular time. */
    val learning: Boolean,
) {
    /** The gauge's sentence, or null when there is nothing worth saying. Two halves, split where it is narrow. */
    fun words(clock: (Long) -> String): String? = when {
        next == null -> if (learning) "Learning when you usually charge" else null
        due -> "Time to charge · usually ${clock(next)}"
        arrival == null -> "Next usual charge ${clock(next)}"
        arrival.emptyAt != null -> "Empty by ${clock(arrival.emptyAt)} · usual charge ${clock(next)}"
        else -> "${arrival.level.toInt()}% left by ${clock(next)} · your usual charge"
    }

    /** The widget's label, fullest first. */
    fun labels(clock: (Long) -> String): List<String> {
        val a = arrival ?: return emptyList()
        val say = if (a.emptyAt != null) "empty by ${clock(a.emptyAt)}" else "${a.level.toInt()}% by ${clock(next!!)}"
        return listOf("Riserva · $say", say.replaceFirstChar { it.uppercase() })
    }
}

/**
 * The charge left at the next usual charge: [level], 0 if it runs out first, at [emptyAt]. [folded] is
 * what would be left by staying on the cover screen, where that can be worked out.
 */
data class Arrival(val level: Float, val emptyAt: Long?, val folded: Float?)

/** The next usual charge after the one under way, and what the hours to it usually use, in points an hour. */
data class Ahead(val line: Long, val perHour: Float)

object Traguardo {
    /** Arriving with less than this lights the lamp, and so does having less than this now. */
    const val LOW = 10f
    /** Once lit, the lamp waits for a little more than that before going out, so it never flickers. */
    const val CLEAR = 13f

    const val DAYS = 7
    /** A usual time: charges on at least this many of those days, begun within [SPREAD] minutes of each other. */
    const val MIN_DAYS = 3
    const val SPREAD = 120
    /** A charge puts back at least this much; less is a top-up and says nothing about the day. */
    const val TOP_UP = 10f
    /** This many charges with no time in common means there is no regular time, rather than too little seen. */
    const val ENOUGH_SEEN = 6
    private const val MIN = 60_000L
    private const val HOUR = 60 * MIN
    private const val DAY_MIN = 1440
    private const val LATE = HOUR
    private const val MAX_ON_GAP = 15 * MIN
    private const val MAX_OFF_GAP = 16 * HOUR

    /** When each real charge began, oldest first. One whose beginning went unseen is left out. */
    fun starts(all: List<Sample>, cap: Double?): List<Long> = Rifornimento.charges(all).mapNotNull { c ->
        val first = all[c.first]; val before = all.getOrNull(c.first - 1) ?: return@mapNotNull null
        val was = Model.pct(before, cap); val at = Model.pct(first, cap)
        val most = (c.first..minOf(c.last + 1, all.size - 1)).maxOf { Model.pct(all[it], cap) }
        if (most - minOf(was, at) < TOP_UP) return@mapNotNull null
        val rise = (at - was).coerceAtLeast(0.0)
        when {
            first.t - before.t <= MAX_ON_GAP || rise <= 1.0 -> first.t
            // Read a little late: set back by what it had gained, at about a point a minute
            rise <= 10.0 -> maxOf(before.t, first.t - (rise * MIN).toLong())
            else -> null
        }
    }

    /**
     * The usual times among [starts]: the two hours of the clock that hold charges on the most days, then
     * the next such two hours, and so on. A late night or a one-off belongs to none of them, so it changes
     * nothing. The clock is a circle here, so 23:50 and 00:10 are twenty minutes apart.
     */
    fun times(starts: List<Long>, now: Long, zone: ZoneId): List<Int> {
        class At(val t: Long, val minute: Int)
        val left = starts.filter { it >= now - DAYS * Store.DAY }
            .map { t -> Instant.ofEpochMilli(t).atZone(zone).let { At(t, it.hour * 60 + it.minute) } }.toMutableList()
        val found = ArrayList<Int>()
        while (left.size >= MIN_DAYS) {
            var best: List<Pair<At, Int>>? = null; var begins = 0
            for (s in left) {
                val inside = left.map { it to Math.floorMod(it.minute - s.minute, DAY_MIN) }.filter { it.second <= SPREAD }
                    // One a day, counting the day from the window's own beginning, so midnight doesn't split a night
                    .distinctBy { (a, off) -> Instant.ofEpochMilli(a.t - off * MIN).atZone(zone).toLocalDate() }
                val b = best
                if (b == null || inside.size > b.size || (inside.size == b.size && inside.maxOf { it.second } < b.maxOf { it.second })) { best = inside; begins = s.minute }
            }
            val b = best!!
            if (b.size < MIN_DAYS) break
            val off = median(b.map { it.second.toFloat() })
            val centre = Math.floorMod(Math.round((begins + off) / 5f) * 5, DAY_MIN)
            left.removeAll { a -> b.any { it.first === a } }
            if (found.none { apart(it, centre) < SPREAD }) found += centre
        }
        return found.sorted()
    }

    private fun apart(a: Int, b: Int) = abs(a - b).let { minOf(it, DAY_MIN - it) }
    private fun median(v: List<Float>) = v.sorted().let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2f }

    /** What was spent on battery in a stretch of an earlier day: points an hour, and the share on the main screen. */
    private class Spent(val perHour: Float, val main: Float)

    private fun spent(all: List<Sample>, from: Long, to: Long, cap: Double?): Spent? {
        var drop = 0.0; var ms = 0L; var main = 0L
        for (k in 0 until all.size - 1) {
            val a = all[k]; val b = all[k + 1]
            if (b.t <= from) continue
            if (a.t >= to) break
            val dt = b.t - a.t
            if (dt <= 0 || a.charging || b.charging || dt > (if (a.seat == Seat.OFF) MAX_OFF_GAP else MAX_ON_GAP)) continue
            val d = Model.pct(a, cap) - Model.pct(b, cap)
            if (d < -0.5) continue
            val inside = minOf(b.t, to) - maxOf(a.t, from)
            drop += d.coerceAtLeast(0.0) * inside / dt; ms += inside
            if (a.seat == Seat.MAIN) main += inside
        }
        // Half the stretch or more must have been seen, or the day says too little about it
        return if (ms * 2 < to - from) null else Spent((drop / (ms / 3600_000.0)).toFloat(), main.toFloat() / ms)
    }

    /**
     * What the hours of the clock from [from] to [to] usually use, in points an hour: the median of the same
     * stretch on the last seven days, at least three of them (Trasferta, 29 Dec 2026). A short stretch says little
     * alone, so at least an hour is looked at.
     */
    fun usual(all: List<Sample>, from: Long, to: Long, cap: Double?, zone: ZoneId): Float? {
        val a = Instant.ofEpochMilli(minOf(from, to - HOUR)).atZone(zone); val b = Instant.ofEpochMilli(to).atZone(zone)
        val days = (1L..DAYS).mapNotNull { d -> spent(all, a.minusDays(d).toInstant().toEpochMilli(), b.minusDays(d).toInstant().toEpochMilli(), cap)?.perHour }
        return if (days.size < MIN_DAYS) null else median(days)
    }

    /**
     * From the charger, the usual charge after this one (Job 45, 1 Jan 2027). This charge counts from its first
     * minute, however little it has put back: plugged in at 11:50, the noon charge is the one under way.
     */
    fun ahead(samples: List<Sample>, now: Sample, cap: Double?, zone: ZoneId = ZoneId.systemDefault()): Ahead? {
        val all = if (samples.isEmpty() || now.t > samples.last().t) samples + now else samples
        val starts = starts(all, cap)
        val times = times(starts, now.t, zone).ifEmpty { return null }
        val began = Rifornimento.charges(all).lastOrNull()?.takeIf { it.last == all.size - 1 }?.let { all[it.first].t } ?: now.t
        val here = Instant.ofEpochMilli(now.t).atZone(zone).toLocalDate()
        val line = (0L..2L).flatMap { d -> times.map { m -> here.plusDays(d).atTime(m / 60, m % 60).atZone(zone).toInstant().toEpochMilli() } }.sorted()
            .first { l -> l > now.t && began < l - SPREAD * MIN }
        // Hours usually spent on the plug say nothing, so where too few were seen on battery the whole week stands in
        val rate = usual(all, now.t, line, cap, zone) ?: week(all, now.t, cap) ?: return null
        return Ahead(line, rate)
    }

    /** What the last seven days used on battery, screens on and off, in points an hour; twelve hours of it at least. */
    private fun week(all: List<Sample>, now: Long, cap: Double?): Float? {
        var drop = 0.0; var ms = 0L
        all.zipWithNext().forEach { (a, b) ->
            val dt = b.t - a.t; val d = Model.pct(a, cap) - Model.pct(b, cap)
            if (a.t < now - DAYS * Store.DAY || dt <= 0 || a.charging || b.charging || d < -0.5 || dt > (if (a.seat == Seat.OFF) MAX_OFF_GAP else MAX_ON_GAP)) return@forEach
            drop += d.coerceAtLeast(0.0); ms += dt
        }
        return if (ms < 12 * HOUR) null else (drop / (ms / 3600_000.0)).toFloat()
    }

    /** Where the tank stands against the next usual charge; on the charger, only the usual times. [heavy] is Andatura's pace on a heavy day; [app] is what the app in use now uses (Consumo, 23 Dec 2026), which comes before it. */
    fun of(samples: List<Sample>, now: Sample, cap: Double?, level: Float, heavy: Pace?, main: Float?, cover: Float?, off: Float?,
           zone: ZoneId = ZoneId.systemDefault(), app: Float? = null): Finish {
        val all = if (samples.isNotEmpty() && now.t > samples.last().t) samples + now else samples
        val starts = starts(all, cap)
        val times = times(starts, now.t, zone)
        if (times.isEmpty()) return Finish(times, null, null, false, starts.count { it >= now.t - DAYS * Store.DAY } < ENOUGH_SEEN)

        if (now.charging) return Finish(times, null, null, false, false)

        val here = Instant.ofEpochMilli(now.t).atZone(zone)
        val around = (-1L..2L).flatMap { d -> times.map { m ->
            here.toLocalDate().plusDays(d).atTime(m / 60, m % 60).atZone(zone).toInstant().toEpochMilli() } }.sorted()
        // A charge shortly before the usual time was that charge
        fun had(line: Long) = starts.any { it in line - SPREAD * MIN..maxOf(line, now.t) }
        around.lastOrNull { it <= now.t }?.let { if (now.t - it < LATE && !had(it)) return Finish(times, it, null, true, false) }
        val line = around.first { it > now.t && !had(it) }

        val hours = (line - now.t) / HOUR.toFloat()
        val days = (1L..DAYS).mapNotNull { d ->
            val to = Instant.ofEpochMilli(line).atZone(zone).minusDays(d).toInstant().toEpochMilli()
            val from = here.minusDays(d).toInstant().toEpochMilli()
            // The last minutes before a charge say little alone: at least an hour is looked at
            spent(all, minOf(from, to - HOUR), to, cap)
        }
        if (days.size < MIN_DAYS) return Finish(times, line, null, false, false)
        val usual = median(days.map { it.perHour })

        // The app in use, or else a heavy day's pace, holds for the next ninety minutes, then the usual one
        val quick = if (app != null || heavy != null) minOf(hours, Andatura.WINDOW / HOUR.toFloat()) else 0f
        val fast = app ?: heavy?.now ?: 0f
        val loss = fast * quick + usual * (hours - quick)
        val left = level - loss
        val emptyAt = if (left > 0f) null else {
            val h = if (fast * quick >= level) level / fast else quick + (level - fast * quick) / usual
            // Rounded down to five minutes: a warning errs early
            maxOf(now.t, (now.t + (h * HOUR).toLong()) / (5 * MIN) * (5 * MIN))
        }
        val folded = if (main != null && cover != null && main > cover) {
            val saved = median(days.map { it.main }) * hours * (main - cover)
            level - (loss - saved).coerceAtLeast((off ?: cover) * hours)
        } else null
        return Finish(times, line, Arrival(left.coerceAtLeast(0f), emptyAt, folded?.takeIf { it > left + 1f }?.coerceAtMost(level)), false, false)
    }
}
