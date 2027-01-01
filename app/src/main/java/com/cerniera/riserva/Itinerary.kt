package com.cerniera.riserva

import com.cerniera.kit.Trip

/** One moment of a trip: when, what happens, what follows from it, and the charge there will be (null: not known, or gone by). */
data class Step(val t: Long, val what: String, val then: String?, val level: Int?)

/**
 * The next trip told in order (Job 34, 1 Jan 2027). It had been one line, "Out 12:32, back about 15:27", which
 * never said that the first was when to leave, nor that the second was the event's end and the drive home.
 */
object Itinerary {
    private const val MIN = 60_000L

    fun drive(t: Trip) = hm(Math.round(t.driveS / 60f) / 60f + 0.001f)

    /** How long before the start you would get there, to the nearest five minutes, as Partenza allows for it. */
    fun early(t: Trip): Int = Math.round(((t.start - t.leaveBy) / MIN - t.driveS / 60f) / 5f) * 5

    fun steps(t: Trip, a: Away?): List<Step> {
        fun level(at: Long) = a?.takeIf { it.left != null }?.let { level(it.course, at) }
        return listOf(
            Step(t.leaveBy, "Leave", "${drive(t)} drive" + if (early(t) >= 5) ", to arrive about ${early(t)} min early" else "", level(t.leaveBy)),
            Step(t.start, "${t.title} starts", null, level(t.start)),
            Step(t.end, "${t.title} ends", "${drive(t)} drive, straight home", level(t.end)),
            Step(t.back, "Home", null, level(t.back)))
    }

    /** The charge at [at] on the forecast's own line; null before it begins. */
    fun level(course: List<Pair<Long, Float>>, at: Long): Int? {
        if (course.isEmpty() || at < course.first().first) return null
        val i = course.indexOfFirst { it.first >= at }
        if (i <= 0) return (if (i == 0) course.first() else course.last()).second.toInt()
        val (t0, l0) = course[i - 1]; val (t1, l1) = course[i]
        return (if (t1 == t0) l1 else l0 + (l1 - l0) * (at - t0) / (t1 - t0)).toInt()
    }

    /** What it comes to, and whether that needs doing something about. On the charger the words are when there'll be enough. */
    data class Verdict(val head: String, val words: String?, val short: Boolean)

    fun verdict(t: Trip, a: Away?, now: Long, charging: Boolean, clock: (Long) -> String): Verdict = when {
        a == null && t.leaveBy - now > Trasferta.AHEAD -> Verdict("Too early to say", "Riserva works out the charge from 12 hours before you leave.", false)
        // The only other silence: a usual charge comes first
        a == null -> Verdict("You usually charge before this", "Riserva works out the trip after that charge.", false)
        a.left == null -> Verdict("Still learning", "Riserva needs three days of readings to work out the charge.", false)
        !a.short -> Verdict("You have enough charge", "No need to top up for this trip.", false)
        else -> Verdict(if (a.emptyAt != null) "You'd run out at about ${clock(a.emptyAt)}" else "You'd get home with only ${a.left.toInt()}%",
            (a.takeIf { charging }?.filling(clock) ?: a.top?.words()?.replaceFirstChar(Char::uppercase) ?: if (a.out) "Charge while you're out if you can" else null)?.let { "$it." }, true)
    }
}
