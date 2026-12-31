package com.cerniera.riserva

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

/**
 * The reserve lamp, for Solco (Quiete, 31 Dec 2026): "when Battery Saver is on, or Riserva's reserve
 * lamp lights, the wallpaper goes still". Solco is told as the lamp lights or goes out, and can ask
 * at [LampProvider] when it starts. Only lit or not crosses: no charge, no times, no apps.
 */
object Lamp {
    const val CHANGED = "com.cerniera.RESERVE_CHANGED"
    private const val SOLCO = "com.fergusonconsultancy.solco"
    /** A lamp lit by a reading older than this says nothing about now (Fold Taskbar is off, say). */
    const val STALE = Store.DAY

    /** The lamp lights or goes out; whoever goes by it is told, only when it changes. */
    fun set(c: Context, lit: Boolean) {
        if (Prefs.lit(c) == lit) return
        Prefs.setLit(c, lit)
        c.sendBroadcast(Intent(CHANGED).setPackage(SOLCO))
    }

    fun lit(c: Context): Boolean = Prefs.lit(c) && fresh(Store.last(c)?.t, System.currentTimeMillis())

    fun fresh(reading: Long?, now: Long) = reading != null && now - reading < STALE
}

/** content://com.cerniera.riserva.lamp/now: one row, "lit" 1 or 0. Family only. */
class LampProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? {
        val c = context ?: return null
        val p = callingPackage
        if (p != c.packageName && !com.cerniera.kit.FamilyRules.isFamily(p)) throw SecurityException("Shared with Cerniera's apps only")
        return MatrixCursor(arrayOf("lit")).apply { addRow(arrayOf<Any>(if (Lamp.lit(c)) 1 else 0)) }
    }

    override fun getType(uri: Uri) = "vnd.android.cursor.item/lamp"
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}
