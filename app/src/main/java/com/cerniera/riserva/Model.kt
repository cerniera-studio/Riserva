package com.cerniera.riserva

import android.content.Context
import android.os.BatteryManager
import java.io.File
import kotlin.math.pow

/** Which screen was on: the main screen, the cover screen, or neither. */
enum class Seat(val key: String, val label: String) {
    MAIN("main", "Main screen"), COVER("cover", "Cover screen"), OFF("off", "Screen off");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } }
}

/**
 * One reading of the meter: when, which screen was on, the charge as a percentage, the charge
 * counter in µAh (0 where the phone doesn't report it), the current in µA, whether charging, and
 * the app in front (Consumo, 23 Dec 2026; null for none, or not known).
 */
data class Sample(val t: Long, val seat: Seat, val level: Int, val charge: Int, val current: Int, val charging: Boolean, val app: String? = null) {
    fun line() = "$t,${seat.key},$level,$charge,$current,${if (charging) 1 else 0}" + (app?.let { ",$it" } ?: "")
    companion object {
        fun parse(s: String): Sample? = s.split(',').takeIf { it.size >= 6 }?.let { p ->
            runCatching { Sample(p[0].toLong(), Seat.of(p[1])!!, p[2].toInt(), p[3].toInt(), p[4].toInt(), p[5] == "1", p.getOrNull(6)?.ifEmpty { null }) }.getOrNull()
        }

        /** A reading taken by Riserva itself, while it is open on [seat]. */
        fun now(c: Context, seat: Seat, app: String? = null): Sample {
            val bm = c.getSystemService(BatteryManager::class.java)
            return Sample(System.currentTimeMillis(), seat, bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
                bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER), bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW), plugged(c), app)
        }

        /**
         * Whether the plug is in (Rifornimento, 18 Dec 2026). Android's isCharging can come a minute and
         * a half late, and says no once battery protection holds the charge; the plug itself is neither.
         */
        fun plugged(c: Context): Boolean {
            val b = runCatching { c.applicationContext.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
            return b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)?.let { it != 0 } ?: c.getSystemService(BatteryManager::class.java).isCharging
        }
    }
}

/**
 * The readings, one line each in a file of Riserva's own. Kept for [KEEP_DAYS] days; nothing
 * leaves the phone: since the readings name apps (23 Dec 2026) the file is kept out of the Google
 * backup too (xml/data_rules). A move straight to a new phone still carries it.
 */
object Store {
    private const val KEEP_DAYS = 14
    private const val FULL = 1_200_000
    private fun file(c: Context) = File(c.filesDir, "readings.csv")

    @Synchronized fun add(c: Context, s: Sample) {
        val f = file(c)
        f.appendText(s.line() + "\n")
        // Trimmed now and then: when the file has grown past roughly two weeks of readings. Days with a
        // great many changes of app keep fewer, never under the seven every figure is learned from
        if (f.length() > FULL) {
            val now = System.currentTimeMillis(); val lines = all(c)
            for (days in listOf(KEEP_DAYS, 11, 8)) {
                val kept = lines.filter { it.t >= now - days * DAY }.joinToString("") { it.line() + "\n" }
                if (kept.length < FULL * 0.8 || days == 8) { f.writeText(kept); break }
            }
        }
    }

    @Synchronized fun all(c: Context): List<Sample> =
        runCatching { file(c).readLines().mapNotNull(Sample::parse).sortedBy { it.t } }.getOrDefault(emptyList())

    fun last(c: Context): Sample? = all(c).lastOrNull()

    @Synchronized fun forget(c: Context) { file(c).delete() }

    const val DAY = 24 * 3600_000L
}

/** A learned rate: percentage points an hour, and how many hours of use it was learned from. */
data class Rate(val perHour: Float, val hours: Float)

/** Everything the gauge shows. Hours are null while a rate is still being learned. */
data class Estimate(
    val level: Float,
    val charging: Boolean,
    val main: Rate?,
    val cover: Rate?,
    val off: Rate?,
    val learnedMain: Float,
    val learnedCover: Float,
    val reserveAt: Float,
    val lastReading: Long?,
    /** Andatura (10 Dec 2026): the pace kept now beside the usual one, when there is enough to say. */
    val pace: Pace? = null,
    /** Rifornimento (18 Dec 2026): the charge under way, on the charger only. */
    val fill: Fill? = null,
    /** Main-screen hours of a usual day, once three have been seen. */
    val usualDay: Float? = null,
    /** Traguardo (20 Dec 2026): the next usual charge and what will be left by then. */
    val finish: Finish? = null,
    /** Whether the lamp was lit at the last reading, so it doesn't flicker at the edge. */
    val wasLit: Boolean = false,
    /** Consumo (23 Dec 2026): what each app uses on each screen, the ones still being learned included. */
    val apps: List<AppUse> = emptyList(),
    /** The swap that would buy the most time from here, where one is worth naming. */
    val swap: Swap? = null,
    /** Trasferta (29 Dec 2026): the next trip in the diary, and the charge there will be when you're back. */
    val away: Away? = null,
    /** Veglia (1 Jan 2027): a stretch with the screen off that lost far more than usual, for three hours after it. */
    val lost: Lost? = null,
) {
    val hoursMain get() = main?.let { level / it.perHour }
    val hoursCover get() = cover?.let { level / it.perHour }
    /** The pace, only on a heavy day: most days the gauge says nothing about it. */
    val heavy get() = pace?.takeIf { !charging && it.heavy }
    /**
     * The gauge's amber line: what was lost with the screen off, or a heavy day's pace. One at a time, as
     * the charge lost is what makes the last ninety minutes heavy, and would be said twice.
     */
    val amber: String? get() = lost?.takeIf { !charging }?.words(::clock) ?: heavy?.words()
    /**
     * The reserve lamp (Traguardo, 20 Dec 2026): lit when the next usual charge won't be reached with a
     * tenth of the tank left, and always under a tenth. Until there is a forecast it keeps the older rule:
     * less than the chosen hours on the main screen, or at the pace being kept on a heavy day.
     */
    val reserve get() = !charging && when {
        level < Traguardo.LOW -> true
        finish?.arrival != null -> finish.arrival.level < (if (wasLit) Traguardo.CLEAR else Traguardo.LOW)
        finish?.due == true -> false
        else -> minOf(hoursMain ?: Float.MAX_VALUE, heavy?.hoursNow ?: Float.MAX_VALUE) < reserveAt
    }
    /** With no forecast, lit by the pace rather than the main screen's usual rate: the notice says so. */
    val reserveByPace get() = reserve && heavy?.let { it.hoursNow < (hoursMain ?: Float.MAX_VALUE) } == true
}

/**
 * Turns readings into a drain rate for each screen, the way a trip computer turns litres into miles.
 * Between two readings the phone was in the first reading's state, so the charge lost between them
 * belongs to that state. Charging is left out. Recent days count most: a reading's weight halves
 * every [HALF_LIFE_DAYS], so a change in how the phone is used shows within a few days.
 */
object Model {
    private const val HALF_LIFE_DAYS = 3.5
    /** Longest believable gap between readings with a screen on (readings come every five minutes). */
    private const val MAX_ON_GAP = 15 * 60_000L
    private const val MAX_OFF_GAP = 16 * 3600_000L
    /** How much use a rate needs before it is shown, in hours. */
    private const val LEARN_ON = 0.33f
    private const val LEARN_OFF = 2f

    /** The battery's full charge in µAh, worked out from the charge counter against the percentage. */
    fun capacity(samples: List<Sample>): Double? {
        val est = samples.filter { it.charge > 0 && it.level in 20..100 }.map { it.charge * 100.0 / it.level }.sorted()
        return if (est.size < 3) null else est[est.size / 2]
    }

    /** The charge as a percentage, finer than the 1% steps where the counter is reported. */
    fun pct(s: Sample, cap: Double?): Double = if (cap != null && s.charge > 0) s.charge * 100.0 / cap else s.level.toDouble()

    fun estimate(c: Context, now: Sample): Estimate {
        val all = Store.all(c)
        val cap = capacity(all)
        val since = now.t - 7 * Store.DAY
        val drop = DoubleArray(3); val hours = DoubleArray(3); val raw = DoubleArray(3)
        all.filter { it.t >= since }.zipWithNext().forEach { (a, b) ->
            val dt = b.t - a.t
            if (dt <= 0 || a.charging || b.charging) return@forEach
            if (dt > (if (a.seat == Seat.OFF) MAX_OFF_GAP else MAX_ON_GAP)) return@forEach
            val d = pct(a, cap) - pct(b, cap)
            if (d < -0.5) return@forEach  // charged in between, unseen
            val w = 0.5.pow((now.t - b.t) / (Store.DAY * HALF_LIFE_DAYS))
            val h = dt / 3600_000.0
            val i = a.seat.ordinal
            drop[i] += d.coerceAtLeast(0.0) * w; hours[i] += h * w; raw[i] += h
        }
        fun rate(s: Seat, need: Float): Rate? {
            val i = s.ordinal
            if (raw[i] < need || hours[i] <= 0 || drop[i] <= 0) return null
            return Rate((drop[i] / hours[i]).toFloat().coerceAtLeast(0.05f), raw[i].toFloat())
        }
        val level = pct(now, cap).toFloat().coerceIn(0f, 100f)
        val main = rate(Seat.MAIN, LEARN_ON); val cover = rate(Seat.COVER, LEARN_ON); val off = rate(Seat.OFF, LEARN_OFF)
        val pace = Andatura.of(all, now, cap, level)
        val usual = Rifornimento.usualDay(all, now.t, cap)
        val remaining = if (now.charging) runCatching { c.getSystemService(BatteryManager::class.java).computeChargeTimeRemaining() }.getOrNull() else null
        val apps = Consumo.learn(all, now.t, cap) { AppNames.of(c, it) }
        val use = Consumo.inUse(all, now, cap, apps)
        val fill = Rifornimento.of(all, now, cap, level, main?.perHour, usual, Prefs.enoughHours(c), remaining)
        val plain = Traguardo.of(all, now, cap, level, pace?.takeIf { it.heavy }, main?.perHour, cover?.perHour, off?.perHour, app = use?.perHour)
        val trip = Trips.next(c)
        val key = trip?.let(Trasferta::key)
        val away = if (key == null || key == Prefs.skippedTrip(c)) null else Trasferta.of(all, now, cap, level, trip, plain, main?.perHour, apps,
            use?.perHour ?: pace?.takeIf { it.heavy }?.now, fill?.speed ?: Rifornimento.usualSpeed(all, cap), Rifornimento.top(all, level), Prefs.toldTrip(c) == key)
        return Estimate(level, now.charging,
            main, cover, off,
            raw[Seat.MAIN.ordinal].toFloat(), raw[Seat.COVER.ordinal].toFloat(), Prefs.reserveHours(c),
            Prefs.lastMeter(c).takeIf { it > 0 }, pace,
            // One forecast: with a trip ahead, the next usual charge is reached by way of it
            fill, usual, away?.arrival?.let { plain.copy(arrival = it) } ?: plain, Prefs.lit(c),
            apps, Consumo.swap(use, apps, level, cover?.perHour), away, Vigil.look(c, all, now, cap))
    }

    /** Today's readings, for the timeline: midnight to now. */
    fun today(c: Context): List<Sample> {
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }
        return Store.all(c).filter { it.t >= cal.timeInMillis }
    }
}

/** Hours as "3 h 40", or "45 min" under an hour. */
fun hm(h: Float?): String {
    if (h == null || h.isNaN() || h.isInfinite()) return "—"
    val m = (h * 60).toInt()
    return if (m < 60) "$m min" else "${m / 60} h ${"%02d".format(m % 60)}"
}

object Prefs {
    private fun of(c: Context) = c.getSharedPreferences("riserva", Context.MODE_PRIVATE)
    val RESERVE_CHOICES = listOf(1f, 2f, 3f)
    fun reserveHours(c: Context) = of(c).getFloat("reserve_hours", 2f)
    fun setReserveHours(c: Context, v: Float) = of(c).edit().putFloat("reserve_hours", v).apply()
    fun tell(c: Context) = of(c).getBoolean("tell", true)
    fun setTell(c: Context, v: Boolean) = of(c).edit().putBoolean("tell", v).apply()
    /** Enough for: null is the usual day, as learned; otherwise these many main-screen hours. */
    val ENOUGH_CHOICES = listOf<Float?>(null, 4f, 6f, 8f)
    fun enoughHours(c: Context): Float? = of(c).getFloat("enough_hours", 0f).takeIf { it > 0f }
    fun setEnoughHours(c: Context, v: Float?) = of(c).edit().putFloat("enough_hours", v ?: 0f).apply()
    fun tellEnough(c: Context) = of(c).getBoolean("tell_enough", true)
    fun setTellEnough(c: Context, v: Boolean) = of(c).edit().putBoolean("tell_enough", v).apply()
    /** This charge has had its notice. Cleared as the plug comes out. */
    fun toldEnough(c: Context) = of(c).getBoolean("told_enough", false)
    fun setToldEnough(c: Context, v: Boolean) = of(c).edit().putBoolean("told_enough", v).apply()
    /** Trasferta (29 Dec 2026): tell before a trip; the trip as last read, and when; the one told of; the one left out. */
    fun tellTrips(c: Context) = of(c).getBoolean("tell_trips", true)
    fun setTellTrips(c: Context, v: Boolean) = of(c).edit().putBoolean("tell_trips", v).apply()
    fun trip(c: Context): String? = of(c).getString("trip", null)
    fun tripRead(c: Context) = of(c).getLong("trip_read", 0L)
    fun setTrip(c: Context, v: String?) = of(c).edit().putString("trip", v).putLong("trip_read", System.currentTimeMillis()).apply()
    fun toldTrip(c: Context): String? = of(c).getString("trip_told", null)
    fun setToldTrip(c: Context, v: String?) = of(c).edit().putString("trip_told", v).apply()
    fun skippedTrip(c: Context): String? = of(c).getString("trip_skipped", null)
    fun setSkippedTrip(c: Context, v: String?) = of(c).edit().putString("trip_skipped", v).apply()
    /** Permission for notices is asked for once, the first time Riserva is open on the charger. */
    fun asked(c: Context) = of(c).getBoolean("asked_notices", false)
    fun setAsked(c: Context) = of(c).edit().putBoolean("asked_notices", true).apply()
    /** Whether the reserve lamp was lit at the last reading, so a notice goes only when it lights. */
    fun lit(c: Context) = of(c).getBoolean("lit", false)
    fun setLit(c: Context, v: Boolean) = of(c).edit().putBoolean("lit", v).apply()
    /** When Fold Taskbar's meter last sent a reading. */
    fun lastMeter(c: Context) = of(c).getLong("last_meter", 0L)
    /** Fold Taskbar has named the app in front at least once: it is new enough for Consumo. */
    fun namesApps(c: Context) = of(c).getBoolean("names_apps", false)
    fun setNamesApps(c: Context) = of(c).edit().putBoolean("names_apps", true).apply()
    fun setLastMeter(c: Context, v: Long) = of(c).edit().putLong("last_meter", v).apply()
}
