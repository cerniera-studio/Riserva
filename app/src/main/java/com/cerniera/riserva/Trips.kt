package com.cerniera.riserva

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.cerniera.kit.Kit
import com.cerniera.kit.Partenza
import com.cerniera.kit.Trip
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/**
 * The next trip, as Partenza shares it from Fold Widgets (Trasferta, 29 Dec 2026). Riserva reads no calendar.
 * Asked for at most every few minutes and never waited on for long: a slow answer, or none, keeps the last one.
 */
object Trips {
    private const val FRESH = 4 * 60_000L
    private val reader = Executors.newSingleThreadExecutor { Thread(it, "trips").apply { isDaemon = true } }

    fun next(c: Context): Trip? {
        val now = System.currentTimeMillis()
        val age = now - Prefs.tripRead(c)
        if (age !in 0..FRESH) {
            val app = c.applicationContext
            // Kept by the reader itself, so an answer that comes too late for this picture is there for the next
            val asked = reader.submit(Runnable { runCatching { Prefs.setTrip(app, Partenza.trip(app)?.let(::write)) } })
            runCatching { asked.get(1200, TimeUnit.MILLISECONDS) }
        }
        return Prefs.trip(c)?.let(::read)?.takeIf { now < it.back }
    }

    private fun write(t: Trip) = JSONObject().put("title", t.title).put("start", t.start).put("end", t.end).put("where", t.where)
        .put("leaveBy", t.leaveBy).put("driveS", t.driveS).put("checkedAt", t.checkedAt).toString()

    private fun read(s: String): Trip? = runCatching {
        val o = JSONObject(s)
        Trip(o.getString("title"), o.getLong("start"), o.getLong("end"), o.getString("where"), o.getLong("leaveBy"), o.getInt("driveS"), o.getLong("checkedAt"))
    }.getOrNull()
}

/**
 * The warning, hours ahead: once a trip, quietly, and withdrawn when there is enough, when you leave, or when the
 * trip is called off. "Not this time" leaves that trip out of everything Riserva says.
 */
object TripNotice {
    private const val CHANNEL = "trips"
    private const val ID = 9

    /** Whether this trip's shortage is this notice's to tell: the reserve lamp's own then stays quiet. */
    fun speaks(c: Context, e: Estimate) = e.away?.let { it.short && !it.out } == true && Prefs.tellTrips(c)

    fun check(c: Context, e: Estimate) {
        val nm = c.getSystemService(NotificationManager::class.java)
        val a = e.away
        val key = a?.let { Trasferta.key(it.trip) }
        if (a == null || !a.short || a.out) {
            if (Prefs.toldTrip(c) != null) { Prefs.setToldTrip(c, null); nm.cancel(ID) }
            return
        }
        // Plugged in, it is being put right: nothing new to say
        if (e.charging || Prefs.toldTrip(c) == key) return
        Prefs.setToldTrip(c, key)
        if (!Prefs.tellTrips(c)) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Trips", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Hours ahead, when a trip in your diary would leave you short"
        })
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val skip = PendingIntent.getBroadcast(c, 1, Intent(c, SkipTrip::class.java).putExtra(SkipTrip.KEY, key), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val words = a.text(::clock)
        val n = Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(Kit.Fixed.ROSSO)
            .setContentTitle(a.title(::clock))
            .setContentText(words)
            .setStyle(Notification.BigTextStyle().bigText(words))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Not this time", skip).build())
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(ID, n) }
    }

    fun withdraw(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(ID)
}

/** "Not this time": that trip is left out, and the gauge, the lamp and the widget go back to an ordinary day. */
class SkipTrip : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Prefs.setSkippedTrip(c, i.getStringExtra(KEY) ?: return)
        TripNotice.withdraw(c)
        Reading.refresh(c, Sample.now(c, Store.last(c)?.seat ?: Seat.COVER))
    }
    companion object { const val KEY = "trip" }
}
