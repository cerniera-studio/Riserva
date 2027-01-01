package com.cerniera.riserva

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * Veglia on the phone (1 Jan 2027): the stretch to speak of, with the apps Android saw running in it where
 * Usage access is given. Android is asked once for each stretch, and the answer kept. It names apps, so this
 * file is left out of the Google backup, as the readings are (xml/data_rules).
 */
object Vigil {
    private fun of(c: Context) = c.getSharedPreferences("veglia", Context.MODE_PRIVATE)
    /** How far back Android's record is read: an app can have been running since well before. */
    private const val BACK = 3 * Store.DAY
    /** After "Not unusual", the same app goes unmentioned this many times. */
    private const val QUIET = 2

    fun on(c: Context) = of(c).getBoolean("on", true)
    fun setOn(c: Context, v: Boolean) = of(c).edit().putBoolean("on", v).apply()
    fun forget(c: Context) { val was = on(c); of(c).edit().clear().putBoolean("on", was).apply() }

    fun allowed(c: Context): Boolean {
        val m = c.getSystemService(AppOpsManager::class.java)
        return m.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
    }

    /** Android's own page for it: Riserva's where the phone has one, otherwise the list. */
    fun ask(c: Context) {
        runCatching { c.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${c.packageName}"))) }
            .onFailure { runCatching { c.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } }
    }

    fun look(c: Context, samples: List<Sample>, now: Sample, cap: Double?): Lost? {
        if (!on(c)) return null
        val l = Veglia.of(samples, now, cap) ?: return null
        val p = of(c); val s = l.stretch
        if (p.getLong("cleared", 0L) == s.start) return null
        if (!allowed(c)) return l
        val key = "${s.start}-${s.end}"
        val kept = if (p.getString("key", null) == key) parse(c, p.getString("kept", "")!!) else {
            val k = Veglia.kept(beats(c, s.start - BACK, s.end), s, Veglia.stretches(samples, cap)) { AppNames.of(c, it) }
            p.edit().putString("key", key).putString("kept", k.joinToString(";") { "${it.app},${it.ms},${if (it.often) 1 else 0}" }).apply()
            // Said not to be unusual before: this one passes without a word
            k.firstOrNull()?.let { a -> val left = p.getInt("quiet:${a.app}", 0)
                if (left > 0) { p.edit().putInt("quiet:${a.app}", left - 1).putLong("cleared", s.start).apply(); return null } }
            k
        }
        return l.copy(kept = kept)
    }

    /** "Not unusual": this stretch goes, and the app named first in it is let be the next two times. */
    fun clear(c: Context, l: Lost) {
        of(c).edit().putLong("cleared", l.stretch.start).apply { l.kept?.firstOrNull()?.let { putInt("quiet:${it.app}", QUIET) } }.apply()
    }

    private fun parse(c: Context, s: String) = s.split(';').mapNotNull { x ->
        val p = x.split(','); if (p.size < 3) return@mapNotNull null
        AppNames.of(c, p[0])?.let { Kept(p[0], it, p[1].toLongOrNull() ?: 0L, p[2] == "1") }
    }

    /** Services in the foreground starting and stopping, as Android recorded them. Nothing else is kept from the record. */
    fun beats(c: Context, from: Long, to: Long): List<Beat> = runCatching {
        val out = ArrayList<Beat>(); val e = UsageEvents.Event()
        val q = c.getSystemService(UsageStatsManager::class.java).queryEvents(from, to) ?: return emptyList()
        while (q.hasNextEvent()) {
            q.getNextEvent(e)
            val kind = when (e.eventType) {
                UsageEvents.Event.FOREGROUND_SERVICE_START -> Beat.Kind.START
                UsageEvents.Event.FOREGROUND_SERVICE_STOP -> Beat.Kind.STOP
                UsageEvents.Event.DEVICE_SHUTDOWN, UsageEvents.Event.DEVICE_STARTUP -> Beat.Kind.RESTART
                else -> continue
            }
            out += Beat(e.timeStamp, e.packageName ?: "", e.className ?: "", kind)
        }
        out.sortedBy { it.t }
    }.getOrDefault(emptyList())
}
