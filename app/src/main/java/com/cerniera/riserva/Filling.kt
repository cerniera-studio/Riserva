package com.cerniera.riserva

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.cerniera.kit.Kit

/** A time as the gauge says it: 15:40. */
fun clock(t: Long): String = java.text.SimpleDateFormat("HH:mm", java.util.Locale.UK).format(java.util.Date(t))

/**
 * Watches a charge (Rifornimento, 18 Dec 2026). Fold Taskbar's readings stop while the screen is off,
 * and a plug going in is only read if the screen changes with it, so Riserva takes its own: a job
 * Android runs only while charging, as the charge begins and every quarter of an hour after, and once
 * more at the minute there should be enough. Off the charger it never runs, so it costs nothing.
 */
class Filling : JobService() {
    override fun onStartJob(p: JobParameters): Boolean {
        runCatching {
            if (Sample.plugged(this)) {
                val on = getSystemService(PowerManager::class.java).isInteractive
                // Which screen is the meter's to say: the last one it saw, if a screen is on at all
                val seat = if (on) Store.last(this)?.seat?.takeIf { it != Seat.OFF } ?: Seat.COVER else Seat.OFF
                val now = Sample.now(this, seat)
                if (now.level in 0..100) { Store.add(this, now); Reading.refresh(this, now) }
            }
        }
        return false
    }

    override fun onStopJob(p: JobParameters) = false

    companion object {
        private const val WATCH = 31
        private const val ENOUGH = 32

        /** Books the watch, once; Android keeps it until the app is updated or the phone restarts. */
        fun watch(c: Context) {
            runCatching {
                val js = c.getSystemService(JobScheduler::class.java)
                if (js.getPendingJob(WATCH) == null)
                    js.schedule(JobInfo.Builder(WATCH, ComponentName(c, Filling::class.java)).setRequiresCharging(true).setPeriodic(15 * 60_000L).build())
            }
        }

        /** A look at the minute there should be enough, so the notice isn't left to the next quarter hour. */
        fun lookAt(c: Context, e: Estimate) {
            runCatching {
                val js = c.getSystemService(JobScheduler::class.java)
                val at = e.fill?.takeIf { !it.done }?.enoughAt
                if (at == null) { js.cancel(ENOUGH); return }
                js.schedule(JobInfo.Builder(ENOUGH, ComponentName(c, Filling::class.java)).setRequiresCharging(true)
                    .setMinimumLatency((at - System.currentTimeMillis()).coerceAtLeast(60_000L)).build())
            }
        }
    }
}

/**
 * "Enough now", said once a charge, quietly, and withdrawn as the plug comes out. Nothing is said when
 * there was already enough as it went in.
 */
object Enough {
    private const val CHANNEL = "enough"
    private const val ID = 8

    fun check(c: Context, e: Estimate) {
        val nm = c.getSystemService(NotificationManager::class.java)
        val f = e.fill
        if (f == null) {
            if (Prefs.toldEnough(c)) { Prefs.setToldEnough(c, false); nm.cancel(ID) }
            return
        }
        Filling.lookAt(c, e)
        if (!f.done || f.hadEnough || Prefs.toldEnough(c)) return
        Prefs.setToldEnough(c, true)
        if (!Prefs.tellEnough(c)) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Enough charge", NotificationManager.IMPORTANCE_LOW).apply {
            description = "While charging, when there is enough to last to your next usual charge"
        })
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val what = if (f.chosen) "enough for the ${hm(f.need)} you chose" else "enough to last to ${f.until?.let(::clock)}"
        val words = (if (f.chosen) "" else "That's your next usual charge. ") + (e.hoursMain?.let { "About ${hm(it)} on the main screen from here." } ?: "")
        val n = Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(Kit.Fixed.CHAMPAGNE)
            .setContentTitle("Riserva: $what")
            .setContentText(words)
            .setStyle(Notification.BigTextStyle().bigText(words))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(ID, n) }
    }
}
