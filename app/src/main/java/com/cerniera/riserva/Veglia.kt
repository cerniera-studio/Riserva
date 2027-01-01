package com.cerniera.riserva

/**
 * The vigil (Veglia, 1 Jan 2027), staying awake when it should sleep: "when the phone loses far more
 * charge than usual while folded, Riserva says so the next time you look. If you allow it, it also names
 * the apps that kept running".
 *
 * A stretch with the screen off and no charger. [hours] and [lost] count only the time the screen was off,
 * so a glance at the clock neither ends a stretch nor adds to it. [folded] is true only where it is known:
 * the cover was the screen in use before it and after it.
 */
data class Stretch(val start: Long, val end: Long, val hours: Float, val from: Float, val to: Float, val lost: Float, val folded: Boolean) {
    val perHour get() = lost / hours
}

/** An app that kept running: for how long in the stretch, and whether it does in most stretches. */
data class Kept(val app: String, val name: String, val ms: Long, val often: Boolean)

/** A stretch worth a word: what it lost, what it would usually have, and what kept running (null: not allowed to look). */
data class Lost(val stretch: Stretch, val usual: Float, val kept: List<Kept>? = null) {
    private val much get() = "${Math.round(stretch.lost)}%"
    /** The charge it took beyond the usual: what the hatch on the tank covers, from where the stretch left the liquid. */
    val beyond get() = (stretch.lost - usual).coerceAtLeast(0f)
    fun head() = "Lost $much " + if (stretch.folded) "while folded" else "with the screen off"
    fun usually() = if (Math.round(usual) < 1) "under 1%" else "${Math.round(usual)}%"
    /** As the gauge says it: "Lost 14% while folded · 13:05 to 15:10, usually 4%". */
    fun words(clock: (Long) -> String) = "${head()} · ${clock(stretch.start)} to ${clock(stretch.end)}, usually ${usually()}"
    /** The widget's label, the fullest first. */
    fun labels() = listOf("Riserva · ${head().replaceFirstChar { it.lowercase() }}", head(), "Lost $much")
}

/** One thing Android recorded: a service in the foreground starting or stopping, or the phone restarting. */
data class Beat(val t: Long, val app: String, val service: String, val kind: Kind) { enum class Kind { START, STOP, RESTART } }

object Veglia {
    /** A stretch is judged once it has had this much time with the screen off, in hours. */
    const val LONG = 1.5f
    /** And lost at least this much, in points. */
    const val MUCH = 5f
    /** And at this many times the usual rate. */
    const val TIMES = 2.5f
    /** The usual: the median of the other stretches of the last seven days at least [ENOUGH_LONG] hours long, three or more. */
    const val DAYS = 7
    const val ENOUGH_LONG = 0.75f
    const val ENOUGH = 3
    /** How long it is said for after the stretch ended. */
    const val SHOW = 3 * 3600_000L
    /** The screen lit for no longer than this is a glance, and the stretch goes on. */
    const val GLANCE = 2 * 60_000L
    private const val MAX_GAP = 16 * 3600_000L
    /** An app must have run for this part of a stretch to be named in it. */
    const val PART = 0.25f

    /** Every stretch in [samples] (oldest first), the one still going on included. */
    fun stretches(samples: List<Sample>, cap: Double?): List<Stretch> {
        val out = ArrayList<Stretch>()
        var start: Sample? = null; var end: Sample? = null; var off = 0L; var drop = 0.0
        var before: Seat? = null; var lit = 0L; var glances = true
        var seen: Seat? = null  // the last screen that was on
        fun close(after: Seat?) {
            val a = start; val b = end
            if (a != null && b != null && off > 0) out += Stretch(a.t, b.t, off / 3600_000f, Model.pct(a, cap).toFloat(), Model.pct(b, cap).toFloat(),
                drop.toFloat(), before == Seat.COVER && after == Seat.COVER && glances)
            start = null; end = null; off = 0L; drop = 0.0; lit = 0L; glances = true
        }
        samples.zipWithNext().forEach { (a, b) ->
            val dt = b.t - a.t
            if (a.seat != Seat.OFF) seen = a.seat
            if (dt <= 0) return@forEach
            val d = Model.pct(a, cap) - Model.pct(b, cap)
            // On the charger, or charged in between unseen: whatever was going on is over
            if (a.charging || d < -0.5) { close(a.seat.takeIf { it != Seat.OFF }); return@forEach }
            if (a.seat == Seat.OFF) {
                if (dt > MAX_GAP) { close(null); return@forEach }
                if (start == null) { start = a; before = seen }
                lit = 0L; off += dt; drop += d.coerceAtLeast(0.0); end = b
                // Plugged in without a look: what it had lost by then still stands
                if (b.charging) close(before)
            } else if (start != null) {
                lit += dt
                if (a.seat != Seat.COVER && lit <= GLANCE) glances = false
                if (lit > GLANCE) close(a.seat)
            }
        }
        // The last reading is the screen it ended on
        close(samples.lastOrNull()?.seat?.takeIf { it != Seat.OFF } ?: before)
        return out
    }

    private fun median(l: List<Float>) = l.sorted().let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2f }

    /** The stretch to speak of at [now], the newest that ended in the last three hours and was far from usual, or null. */
    fun of(samples: List<Sample>, now: Sample, cap: Double?): Lost? {
        val all = (if (samples.isNotEmpty() && now.t > samples.last().t) samples + now else samples).filter { it.t >= now.t - DAYS * Store.DAY }
        val list = stretches(all, cap)
        return list.asReversed().takeWhile { now.t - it.end <= SHOW }.firstNotNullOfOrNull { s ->
            val others = list.filter { it !== s && it.hours >= ENOUGH_LONG }
            if (s.hours < LONG || s.lost < MUCH || others.size < ENOUGH) return@firstNotNullOfOrNull null
            val rate = median(others.map { it.perHour })
            if (s.perHour < rate * TIMES) null else Lost(s, rate * s.hours)
        }
    }

    /**
     * How long each app had a service running in the foreground between [from] and [to], from [beats] (oldest
     * first, and from well before [from], as one can run for days). A stop with no start seen means it was
     * running before the record begins.
     */
    fun ran(beats: List<Beat>, from: Long, to: Long): Map<String, Long> {
        val going = HashMap<String, HashSet<String>>(); val since = HashMap<String, Long>(); val sum = LinkedHashMap<String, Long>()
        val known = HashSet<Pair<String, String>>(); val first = beats.firstOrNull()?.t ?: return emptyMap()
        fun end(app: String, t: Long) { val s = since.remove(app) ?: return; val ms = minOf(t, to) - maxOf(s, from); if (ms > 0) sum.merge(app, ms, Long::plus) }
        // Running before the record begins: its first word is a stop
        beats.forEach { b ->
            if (b.kind == Beat.Kind.RESTART) return@forEach
            if (known.add(b.app to b.service) && b.kind == Beat.Kind.STOP) { going.getOrPut(b.app) { HashSet() } += b.service; since[b.app] = first }
        }
        beats.forEach { b ->
            when (b.kind) {
                Beat.Kind.RESTART -> { going.keys.toList().forEach { end(it, b.t) }; going.clear() }
                Beat.Kind.START -> { val g = going.getOrPut(b.app) { HashSet() }; if (g.isEmpty()) since[b.app] = b.t; g += b.service }
                Beat.Kind.STOP -> going[b.app]?.let { g -> if (g.remove(b.service) && g.isEmpty()) end(b.app, b.t) }
            }
        }
        since.keys.toList().forEach { end(it, to) }
        return sum
    }

    /**
     * The apps to name for [s]: those that ran for a quarter of it or more. The ones that don't usually are first,
     * since an app that runs through every quiet night isn't what made this one different.
     */
    fun kept(beats: List<Beat>, s: Stretch, others: List<Stretch>, name: (String) -> String?): List<Kept> {
        fun enough(ms: Long, x: Stretch) = ms >= (x.end - x.start) * PART
        val first = beats.firstOrNull()?.t ?: return emptyList()
        val past = others.filter { it !== s && it.start != s.start && it.hours >= ENOUGH_LONG && it.start >= first }.map { x -> ran(beats, x.start, x.end).filterValues { enough(it, x) }.keys }
        return ran(beats, s.start, s.end).filterValues { enough(it, s) }.mapNotNull { (app, ms) ->
            val n = name(app) ?: return@mapNotNull null
            Kept(app, n, ms, past.size >= 2 && past.count { app in it } * 2 >= past.size)
        }.sortedWith(compareBy<Kept> { it.often }.thenByDescending { it.ms })
    }
}
