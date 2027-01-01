package com.cerniera.riserva

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.cerniera.kit.Card
import com.cerniera.kit.Kit
import com.cerniera.kit.Row
import com.cerniera.kit.Toggle
import com.cerniera.kit.px
import com.cerniera.kit.text
import com.cerniera.kit.withAlpha

/**
 * The next trip as a road (Job 34, 1 Jan 2027): leave, arrive, finish, home, with the charge at each. Dashes are
 * the drives and the solid part is the event, so the two halves of being out are told apart without a word.
 */
fun Context.tripCard(t: com.cerniera.kit.Trip, a: Away?, counted: Boolean, tomorrow: Boolean, charging: Boolean, change: (Boolean) -> Unit): View = Card(this).apply {
    val c = this@tripCard
    val steps = Itinerary.steps(t, a)
    val road = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(c.px(18), c.px(16), c.px(18), c.px(12))
        addView(c.text(if (tomorrow) "${t.title}, tomorrow" else t.title, 16f, Kit.INK, 450))
        addView(c.text(t.where, 13f, Kit.MUTED), LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.px(3); bottomMargin = c.px(14) })
        steps.forEachIndexed { i, s ->
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(c.text(clock(s.t), 16f, Kit.INK, 550).apply { minWidth = c.px(46) })
                // In from the drive (1, 3) or from the event (2), out to the drive (0, 2) or the event (1)
                addView(Rail(c, above = when (i) { 0 -> null; 2 -> false; else -> true }, below = when (i) { 3 -> null; 1 -> false; else -> true }, home = i == 3),
                    LinearLayout.LayoutParams(c.px(30), -1))
                addView(LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(c.text(s.what, 16f, Kit.INK, 450))
                    s.then?.let { addView(c.text(it, 13f, Kit.MUTED), LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.px(2) }) }
                    setPadding(0, 0, 0, c.px(if (i == 3) 4 else 16))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                s.level?.let { l -> addView(c.text(if (l < 1) "empty" else "$l%", 15f, if (i == 3 && a?.short == true || l < 1) amberWords() else if (i == 3) Kit.INK else Kit.MUTED, if (i == 3) 550 else 450)
                    .apply { gravity = Gravity.END }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = c.px(10) }) }
                contentDescription = "${clock(s.t)}, ${s.what}" + (s.then?.let { ", $it" } ?: "") + (s.level?.let { ", $it percent left" } ?: "")
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }
    row(road)
    if (counted) Itinerary.verdict(t, a, System.currentTimeMillis(), charging, ::clock).let { v ->
        row(Row(c, v.head, v.words).apply { if (v.short) titleView.setTextColor(amberWords()) })
    }
    row(Row(c, "Count this trip", if (counted) "Turn off if you're not going, or not taking the phone" else "Left out of everything Riserva says", Toggle(c, counted) { change(it) }))
}

/** The family's amber for words: a lamp's colour is too pale to read on the light ground, so it deepens there. */
private fun amberWords() = if (android.graphics.Color.luminance(Kit.GROUND) > 0.5f) 0xFF8F5200.toInt() else Gauge.AMBER

/** The stretch of road beside a step: a bead, dashes for a drive ([above], [below] true), a solid line for the event (false). */
private class Rail(c: Context, val above: Boolean?, val below: Boolean?, val home: Boolean) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    // The words give the row its height; the road takes it
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), if (MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) MeasureSpec.getSize(h) else 0)
    override fun onDraw(cv: Canvas) {
        val x = width / 2f - context.px(1); val y = context.px(12).toFloat(); val r = context.px(4).toFloat()
        fun line(from: Float, to: Float, drive: Boolean) {
            p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.BUTT; p.strokeWidth = context.px(2).toFloat()
            p.color = if (drive) withAlpha(Kit.CHAMPAGNE, 0.55f) else Kit.CHAMPAGNE
            p.pathEffect = if (drive) DashPathEffect(floatArrayOf(context.px(4).toFloat(), context.px(4).toFloat()), 0f) else null
            cv.drawLine(x, from, x, to, p); p.pathEffect = null
        }
        above?.let { line(0f, y - r, it) }
        below?.let { line(y + r, height.toFloat(), it) }
        p.color = Kit.CHAMPAGNE
        // Home is where the road closes: a full bead
        if (home) { p.style = Paint.Style.FILL; cv.drawCircle(x, y, r + context.px(1), p) }
        else { p.style = Paint.Style.STROKE; p.strokeWidth = context.px(2).toFloat(); cv.drawCircle(x, y, r, p) }
    }
}
