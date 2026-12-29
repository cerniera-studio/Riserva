package com.cerniera.riserva

/**
 * On the charger (Rifornimento, 18 Dec 2026). From the Holding Basket: "on the charger, Riserva shows
 * the main-screen hours put back and the time there'll be enough for your usual day".
 *
 * [from] and [level] are the charge when the plug went in and now; [perHour] is the main screen's
 * learned rate, which turns charge into hours; [need] is the main-screen hours that count as enough,
 * the usual day or [chosen] in settings; [top] is where this phone stops charging (100, or the level
 * One UI's battery protection has been seen to stop at).
 */
data class Fill(
    /** When the plug went in, or null when that went unseen (a charge begun with nothing reading). */
    val since: Long?,
    val from: Float,
    val level: Float,
    val perHour: Float?,
    val need: Float?,
    val chosen: Boolean,
    val top: Float,
    /** When the tank reaches enough, and when it reaches its top, where there is enough to go on. */
    val enoughAt: Long?,
    val topAt: Long?,
    /** How fast it is filling: [Rifornimento.work] a millisecond, where there is enough to go on. */
    val speed: Float? = null,
) {
    /** Main-screen hours put back since the plug went in. */
    val back get() = perHour?.let { (level - from).coerceAtLeast(0f) / it }
    /** The level that holds enough, or null while the rate or the usual day is still being learned. */
    val enoughLevel get() = if (perHour != null && need != null) need * perHour else null
    val done get() = enoughLevel?.let { level >= it } == true
    /** There was already enough as the plug went in: nothing to announce. */
    val hadEnough get() = enoughLevel?.let { from >= it } == true
    /** Even at its top the tank holds less than that. */
    val short get() = enoughLevel?.let { it > top } == true
    /** Within half a point of where it stops. */
    val full get() = level >= top - 0.5f

    /** The main figure: "+2 h 50", or the charge itself while the rate is being learned. */
    fun figure() = back?.let { "+" + hm(it) } ?: "+${(level - from).coerceAtLeast(0f).toInt()}%"

    /** Beneath it: "added since 14:05 · 5 h 10 in total". */
    fun put(clock: (Long) -> String): String {
        val a = "added" + (since?.let { " since ${clock(it)}" } ?: " this charge")
        return perHour?.let { "$a · ${hm(level / it)} in total" } ?: a
    }

    /** The answer: "Enough by 15:40 · your usual 5 h 30". */
    fun enough(clock: (Long) -> String): String {
        if (perHour == null) return "Learning how much you use"
        val n = need ?: return "Learning how much you use"
        val what = if (chosen) "the ${hm(n)} you chose" else "your usual ${hm(n)}"
        return when {
            done -> "Enough now · $what"
            short && full -> "Full · short of $what"
            short -> "${hm(top / perHour)}${topAt?.let { " by ${clock(it)}" } ?: " when full"} · short of $what"
            enoughAt != null -> "Enough by ${clock(enoughAt)} · $what"
            else -> "Enough at ${kotlin.math.ceil(enoughLevel!!).toInt()}% · $what"
        }
    }

    /** The widget's label, fullest first; it takes the longest that fits. */
    fun labels(clock: (Long) -> String): List<String> {
        val end = when {
            done -> "enough"
            short && full -> "full"
            short -> topAt?.let { "full by ${clock(it)}" }
            else -> enoughAt?.let { "enough by ${clock(it)}" }
        }
        return listOfNotNull(end?.let { "Riserva · ${figure()} · $it" }, end?.let { "Riserva · $it" }, "Riserva · ${figure()}", "Riserva · filling")
    }
}

object Rifornimento {
    /** Off the charger (or on it) for less than this is a knock or a moved cable, not a day or a charge. */
    const val BUMP = 5 * 60_000L
    /** A usual day: the last seven days, from at least three stretches of an hour or more off the charger. */
    const val DAYS = 7
    const val MIN_STINTS = 3
    const val MIN_STINT = 3600_000L
    /** Charging held at one level this long has stopped there. */
    const val HELD = 20 * 60_000L
    private const val MAX_ON_GAP = 15 * 60_000L

    /** One charge: the readings [first] to [last] of the list, all of them plugged in but for knocks. */
    data class Charge(val first: Int, val last: Int)

    /** Every charge in [all], oldest first, with knocks closed up. */
    fun charges(all: List<Sample>): List<Charge> {
        val out = ArrayList<Charge>()
        var i = 0
        while (i < all.size) {
            if (!all[i].charging) { i++; continue }
            var j = i
            while (j + 1 < all.size && all[j + 1].charging) j++
            val before = out.lastOrNull()
            // Off from the first reading on battery to the first back on the charger
            if (before != null && all[i].t - all[before.last + 1].t <= BUMP) out[out.size - 1] = Charge(before.first, j)
            else out += Charge(i, j)
            i = j + 1
        }
        return out
    }

    /**
     * Main-screen hours of a usual day: the median, over the last seven days, of the hours the main
     * screen was used between unplugging and the next charge. A charge that went unseen still shows, as
     * a rise in the level between two readings on battery, and ends a stretch too.
     */
    fun usualDay(all: List<Sample>, now: Long, cap: Double?): Float? {
        val knocks = BooleanArray(all.size)
        val charging = BooleanArray(all.size) { all[it].charging }
        charges(all).forEach { c ->
            for (k in c.first..c.last) if (!all[k].charging) charging[k] = true
            if (all[minOf(c.last + 1, all.size - 1)].t - all[c.first].t <= BUMP && c.last + 1 < all.size)
                for (k in c.first..c.last) { charging[k] = false; knocks[k] = true }
        }
        val stints = ArrayList<Float>()
        var began: Long? = null; var main = 0L
        fun close(at: Long) {
            val b = began
            if (b != null && at - b >= MIN_STINT && main > 0 && at >= now - DAYS * Store.DAY) stints += main / 3600_000f
            main = 0L
        }
        for (k in 0 until all.size - 1) {
            val a = all[k]; val b = all[k + 1]
            when {
                charging[k] && !charging[k + 1] -> { began = b.t; main = 0L }
                !charging[k] && charging[k + 1] -> { close(b.t); began = null }
                !charging[k] -> {
                    val rise = Model.pct(b, cap) - Model.pct(a, cap)
                    if (rise > 2.0 && !knocks[k] && !knocks[k + 1]) { close(a.t); began = b.t }
                    else if (a.seat == Seat.MAIN && b.t - a.t in 1..MAX_ON_GAP) main += b.t - a.t
                }
            }
        }
        if (stints.size < MIN_STINTS) return null
        stints.sort()
        val m = stints.size / 2
        return if (stints.size % 2 == 1) stints[m] else (stints[m - 1] + stints[m]) / 2f
    }

    /**
     * Where this phone stops charging. Apps can't ask One UI about its battery protection, so it is
     * learned: when the last three charges that came to rest all did so at the same level short of
     * full, that level is the tank's top. One charge past it, and the top is 100 again.
     */
    fun top(all: List<Sample>, level: Float): Float {
        val rests = charges(all).filter { it.last < all.size - 1 }.mapNotNull { c ->
            val end = all[c.last]
            val since = (c.first..c.last).reversed().takeWhile { all[it].level == end.level }.last()
            end.level.takeIf { end.t - all[since].t >= HELD }
        }.takeLast(3)
        if (rests.size < 3 || rests.max() - rests.min() > 1 || rests.max() !in 70..96) return 100f
        return rests.max().toFloat().takeIf { level <= it + 1f } ?: 100f
    }

    /**
     * How fast a battery takes charge at [level], against its fastest: steady to three quarters, then
     * easing off towards full. A general shape of fast charging, not this phone's measured curve; the
     * phone's own speed sets the scale.
     */
    private fun ease(level: Float) = if (level <= 75f) 1f else 1f - 0.7f * (level - 75f) / 25f

    /**
     * How fast this phone usually charges, for a top-up not yet begun (Trasferta, 29 Dec 2026): the median over the
     * charges kept of the first hour's [work] a millisecond. The first hour, because a night on the plug is slowed
     * or paused on purpose and says nothing about a top-up. Two charges at least.
     */
    fun usualSpeed(all: List<Sample>, cap: Double?): Float? {
        val v = charges(all).mapNotNull { c ->
            val on = (c.first..c.last).map { all[it] }.filter { it.charging && it.t - all[c.first].t <= 3600_000L }
            val a = on.firstOrNull() ?: return@mapNotNull null
            // Up to where it stopped rising
            val most = on.maxOf { Model.pct(it, cap) }; val b = on.first { Model.pct(it, cap) >= most - 0.01 }
            val from = Model.pct(a, cap).toFloat(); val to = most.toFloat()
            if (b.t - a.t < 8 * 60_000L || to - from < 5f) null else work(from, to.coerceAtMost(100f)) / (b.t - a.t)
        }.sorted()
        return if (v.size < 2) null else if (v.size % 2 == 1) v[v.size / 2] else (v[v.size / 2 - 1] + v[v.size / 2]) / 2f
    }

    /** The work of filling from [a] to [b], in points at full speed. */
    fun work(a: Float, b: Float): Float {
        var w = 0f; var l = a
        while (l < b) { val step = minOf(0.5f, b - l); w += step / ease(l + step / 2); l += step }
        return w
    }

    /**
     * The charge under way at the end of [samples] (oldest first), with [now] the reading this minute.
     * Null off the charger. [remaining] is Android's own time to full in ms, where it gives one.
     */
    fun of(samples: List<Sample>, now: Sample, cap: Double?, level: Float, perHour: Float?, usual: Float?, chosen: Float?, remaining: Long?): Fill? {
        if (!now.charging) return null
        val all = if (samples.isEmpty() || now.t > samples.last().t) samples + now else samples
        val c = charges(all).lastOrNull()?.takeIf { it.last == all.size - 1 } ?: return null
        val first = all[c.first]; val before = all.getOrNull(c.first - 1)
        val at = Model.pct(first, cap).toFloat()
        val then = before?.let { Model.pct(it, cap).toFloat() }
        // Begun unseen: the last reading on battery is long past, and the level has already risen
        val unseen = before != null && then!! < at - 1f && first.t - before.t > MAX_ON_GAP
        val from = minOf(at, then ?: at, level).coerceIn(0f, 100f)
        val top = top(all, level)
        val need = chosen ?: usual

        // Points at full speed per ms: from the last half hour of this charge, else from Android's estimate
        val recent = all.subList(c.first, all.size).firstOrNull { it.charging && now.t - it.t <= 30 * 60_000L }
        val speed = recent?.let {
            val l = Model.pct(it, cap).toFloat(); val dt = now.t - it.t
            if (dt >= 8 * 60_000L && level - l >= 1f) work(l, level) / dt else null
        } ?: remaining?.takeIf { it > 0 && level < 99.5f }?.let { work(level, 100f) / it }
        fun reach(l: Float) = when {
            level >= l -> now.t
            speed == null -> null
            // Rounded up to five minutes: a time to leave by, not a stopwatch
            else -> (now.t + (work(level, l) / speed).toLong()).takeIf { it - now.t < 12 * 3600_000L }?.let { (it + FIVE - 1) / FIVE * FIVE }
        }
        val enough = if (perHour != null && need != null) need * perHour else null
        return Fill(first.t.takeIf { !unseen }, from, level, perHour, need, chosen != null, top,
            enough?.takeIf { it <= top }?.let(::reach), reach(top), speed)
    }

    private const val FIVE = 5 * 60_000L
}
