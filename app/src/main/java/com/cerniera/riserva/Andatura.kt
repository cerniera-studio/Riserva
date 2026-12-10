package com.cerniera.riserva

/**
 * The pace (Andatura, 10 Dec 2026): how fast the tank is falling now, beside how fast it usually
 * falls at this time of day. From the Holding Basket, 6 Dec 2026: "on a heavy day the gauge shows the
 * pace you're keeping beside your usual one, and the reserve lamp lights in time".
 *
 * [now] and [usual] are percentage points an hour, every screen counted together, because the pace
 * is how the day is going, whatever screen it is spent on. [level] is the charge it applies to.
 */
data class Pace(val now: Float, val usual: Float, val level: Float) {
    /** Hours left if the day carries on as the last ninety minutes went. */
    val hoursNow get() = level / now
    /** Hours left if it goes as it usually does from this time of day. */
    val hoursUsual get() = level / usual
    /**
     * A heavy day: the tank falling at least a third faster than usual, and the difference worth
     * saying (half an hour or more). Only then does the gauge show the pace; most days it says nothing.
     */
    val heavy get() = now >= usual * Andatura.HEAVY && hoursUsual - hoursNow >= 0.5f

    /** As the gauge says it: "2 h 40 at this pace · 6 h 00 usually". */
    fun words() = "${hm(hoursNow)} at this pace · ${hm(hoursUsual)} usually"
}

object Andatura {
    /** How far back "now" looks: long enough to be steady, short enough to notice a heavy afternoon. */
    const val WINDOW = 90 * 60_000L
    /** Readings must cover this much of the window (on battery) for a pace to be read. */
    const val NEED = 30 * 60_000L
    /** "Usually": the same ninety minutes of the clock on the last seven days, at least three of them. */
    const val DAYS = 7
    const val MIN_DAYS = 3
    const val HEAVY = 4f / 3f

    private const val MAX_ON_GAP = 15 * 60_000L
    private const val MAX_OFF_GAP = 16 * 3600_000L

    /**
     * Charge lost per hour on battery between [from] and [to], every screen together, or null when
     * readings cover less than [NEED] of it. A pair of readings that straddles an edge counts only for
     * the part inside, at the same steady rate, so a long screen-off stretch isn't lost at the edge.
     * The same rules as [Model]: charging left out, unbelievable gaps dropped, a rise (charged unseen)
     * dropped.
     */
    fun drain(samples: List<Sample>, from: Long, to: Long, cap: Double?): Float? {
        var drop = 0.0; var ms = 0L
        samples.zipWithNext().forEach { (a, b) ->
            val dt = b.t - a.t
            if (dt <= 0 || a.charging || b.charging) return@forEach
            if (dt > (if (a.seat == Seat.OFF) MAX_OFF_GAP else MAX_ON_GAP)) return@forEach
            val inside = minOf(b.t, to) - maxOf(a.t, from)
            if (inside <= 0) return@forEach
            val d = Model.pct(a, cap) - Model.pct(b, cap)
            if (d < -0.5) return@forEach
            drop += d.coerceAtLeast(0.0) * inside / dt
            ms += inside
        }
        if (ms < NEED || drop <= 0.0) return null
        return (drop / (ms / 3600_000.0)).toFloat().coerceAtLeast(0.05f)
    }

    /**
     * The pace at [now], from [samples] (oldest first). Null on the charger, or while there is too
     * little to go on: under half an hour of the last ninety minutes, or fewer than three days that
     * had readings at this time.
     */
    fun of(samples: List<Sample>, now: Sample, cap: Double?, level: Float): Pace? {
        if (now.charging || level <= 0f) return null
        // The reading taken this minute closes the last stretch, if it is newer than the store's
        val all = if (samples.isNotEmpty() && now.t > samples.last().t + 30_000L) samples + now else samples
        val current = drain(all, now.t - WINDOW, now.t, cap) ?: return null
        val days = (1..DAYS).mapNotNull { d ->
            val end = now.t - d * Store.DAY
            drain(all, end - WINDOW, end, cap)
        }.sorted()
        if (days.size < MIN_DAYS) return null
        val usual = if (days.size % 2 == 1) days[days.size / 2] else (days[days.size / 2 - 1] + days[days.size / 2]) / 2f
        return Pace(current, usual, level)
    }
}
