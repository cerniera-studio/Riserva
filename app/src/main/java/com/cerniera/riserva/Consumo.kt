package com.cerniera.riserva

import kotlin.math.pow

/**
 * Consumption (Consumo, 23 Dec 2026), as on an Alfa's trip computer: "Riserva learns each app's own rate
 * on each screen, so the gauge can say '1 h 50 of Sky Go unfolded, 4 h 40 of Dorso' from the charge you
 * have now, and the reserve lamp's notice names the swap that buys the most time".
 *
 * One app on one screen. [hours] is how long it has been seen there; [perHour] is null until that is
 * twenty minutes.
 */
data class AppUse(val app: String, val name: String, val seat: Seat, val hours: Float, val perHour: Float?)

/** What the phone is being used for now: [app] on [seat], and what it uses there once learned. */
data class InUse(val app: String, val name: String, val seat: Seat, val perHour: Float?)

/** The one change that buys the most time: how long [from] lasts as things are, and how long [to] would. */
data class Swap(val from: String, val now: Float, val to: String, val folded: Boolean, val then: Float) {
    fun words() = if (folded) "On the cover, $from would last ${hm(then)} instead of ${hm(now)}."
        else "$to would last ${hm(then)}, $from only ${hm(now)}."
}

/** An app's row under a finger: where the tank would be left by it, and the gauge's sentence for it. */
data class Drain(val level: Float, val words: String, val short: Boolean)

object Consumo {
    const val DAYS = 7
    /** An app earns its own rate on a screen after this much use there. */
    const val LEARN = 1f / 3f
    /** A stay shorter than this says more about the last app than this one, so it isn't counted. */
    const val STAY = 2 * 60_000L
    /** Apps with less than this aren't worth listing as being learned. */
    const val SEEN = 1f / 60f
    /** The list needs this many learned apps: one alone compares with nothing. */
    const val ENOUGH = 2
    const val ROWS = 4
    /** An app sets the forecast's pace once it has had this much of the last [LATELY]. */
    const val SETTLED = 10 * 60_000L
    const val LATELY = 15 * 60_000L
    /** A swap must buy at least this many hours to be worth a sentence. */
    const val WORTH = 0.25f

    private const val HALF_LIFE_DAYS = 3.5
    private const val MAX_GAP = 15 * 60_000L

    /** Whether the charge lost from [a] to [b] can be put down to the app in [a]. */
    private fun counts(a: Sample, b: Sample, cap: Double?): Boolean {
        val dt = b.t - a.t
        return a.app != null && a.seat != Seat.OFF && dt in 1..MAX_GAP && !a.charging && !b.charging && Model.pct(a, cap) - Model.pct(b, cap) >= -0.5
    }

    /**
     * What each app uses on each screen, from [samples] (oldest first) up to [now]. The readings are
     * joined into stays, one app on one screen without a break, and each stay is judged whole, from its
     * first reading to its last. Recent stays count most, as in [Model]. [name] gives an app's name, or
     * null for one that shouldn't be listed (Riserva itself, or one since removed).
     */
    fun learn(samples: List<Sample>, now: Long, cap: Double?, name: (String) -> String?): List<AppUse> {
        class Sum { var drop = 0.0; var hours = 0.0; var raw = 0.0 }
        val sums = LinkedHashMap<Pair<String, Seat>, Sum>()
        val all = samples.filter { it.t >= now - DAYS * Store.DAY }
        var i = 0
        while (i < all.size - 1) {
            var j = i
            while (j < all.size - 1 && all[j].app == all[i].app && all[j].seat == all[i].seat && counts(all[j], all[j + 1], cap)) j++
            if (j == i) { i++; continue }
            val a = all[i]; val b = all[j]
            if (b.t - a.t >= STAY) {
                val w = 0.5.pow((now - b.t) / (Store.DAY * HALF_LIFE_DAYS)); val h = (b.t - a.t) / 3600_000.0
                sums.getOrPut(a.app!! to a.seat) { Sum() }.apply {
                    drop += (Model.pct(a, cap) - Model.pct(b, cap)).coerceAtLeast(0.0) * w; hours += h * w; raw += h
                }
            }
            i = j
        }
        return sums.mapNotNull { (k, s) ->
            val n = name(k.first) ?: return@mapNotNull null
            AppUse(k.first, n, k.second, s.raw.toFloat(), if (s.raw < LEARN || s.drop <= 0) null else (s.drop / s.hours).toFloat().coerceAtLeast(0.05f))
        }.filter { it.hours >= SEEN }.sortedByDescending { it.hours }
    }

    /** The app in use now: the one that has had ten of the last fifteen minutes on battery, and what it uses. */
    fun inUse(samples: List<Sample>, now: Sample, cap: Double?, apps: List<AppUse>): InUse? {
        if (now.charging) return null
        val all = (if (samples.isNotEmpty() && now.t > samples.last().t) samples + now else samples).filter { it.t >= now.t - LATELY - MAX_GAP }
        val spent = HashMap<Pair<String, Seat>, Long>()
        all.zipWithNext().forEach { (a, b) ->
            if (counts(a, b, cap)) spent.merge(a.app!! to a.seat, minOf(b.t, now.t) - maxOf(a.t, now.t - LATELY)) { x, y -> x + maxOf(y, 0L) }
        }
        val (k, _) = spent.entries.filter { it.value >= SETTLED }.maxByOrNull { it.value } ?: return null
        val u = apps.firstOrNull { it.app == k.first && it.seat == k.second } ?: return null
        return InUse(u.app, u.name, u.seat, u.perHour)
    }

    /** Every app with its own rate on [seat], costliest first. Empty until [ENOUGH] have one: one alone compares with nothing. */
    fun known(apps: List<AppUse>, seat: Seat): List<AppUse> =
        apps.filter { it.seat == seat && it.perHour != null }.sortedByDescending { it.perHour }.takeIf { it.size >= ENOUGH } ?: emptyList()

    /** The rows on the page: the three costliest apps on the screen being held ([seat]; Job 56) and the cheapest, costliest first. */
    fun rows(apps: List<AppUse>, seat: Seat): List<AppUse> = known(apps, seat).let { if (it.size <= ROWS) it else it.take(ROWS - 1) + it.last() }

    /**
     * The one change that buys the most time from [level]: the same app on the cover ([cover], the cover's
     * usual rate, where the app hasn't its own there), or the cheapest other app on the screen in use.
     * Null when nothing buys a quarter of an hour.
     */
    fun swap(use: InUse?, apps: List<AppUse>, level: Float, cover: Float?): Swap? {
        val rate = use?.perHour ?: return null
        val now = level / rate
        val folded = if (use.seat != Seat.MAIN) null else
            (apps.firstOrNull { it.app == use.app && it.seat == Seat.COVER }?.perHour ?: cover)?.let { Swap(use.name, now, use.name, true, level / it) }
        val other = apps.filter { it.seat == use.seat && it.app != use.app && it.perHour != null }.minByOrNull { it.perHour!! }
            ?.let { Swap(use.name, now, it.name, false, level / it.perHour!!) }
        return listOfNotNull(folded, other).maxByOrNull { it.then }?.takeIf { it.then - it.now >= WORTH }
    }

    /**
     * Where [a] alone would leave the tank: by the next usual charge at [next], or with none known, in an hour.
     */
    fun drain(a: AppUse, level: Float, now: Long, next: Long?, clock: (Long) -> String): Drain? {
        val rate = a.perHour ?: return null
        val hours = level / rate
        if (next == null || next <= now) return Drain((level - rate).coerceAtLeast(0f), "An hour of ${a.name} uses ${Math.round(rate)}%", rate >= level)
        val left = level - rate * (next - now) / 3600_000f
        // Rounded down to five minutes, as the gauge's own warning is
        return if (left > 0f) Drain(left, "${left.toInt()}% left by ${clock(next)} with ${a.name}", left < Traguardo.LOW)
            else Drain(0f, "Empty by ${clock(maxOf(now, (now + (hours * 3600_000f).toLong()) / FIVE * FIVE))} with ${a.name}", true)
    }

    /** What is being learned on the main screen, for the line before the list: "So far: Sky Go 14 min, Dorso 6 min". */
    fun progress(apps: List<AppUse>, seat: Seat): String {
        val seen = apps.filter { it.seat == seat }.take(3)
        return "Each needs 20 minutes on the ${if (seat == Seat.MAIN) "main screen" else "cover"}." + if (seen.isEmpty()) "" else
            " So far: " + seen.joinToString(", ") { "${it.name} ${if (it.perHour != null) "ready" else hm(it.hours)}" } + "."
    }

    private const val FIVE = 5 * 60_000L
}
