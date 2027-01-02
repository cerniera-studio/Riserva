package com.cerniera.riserva

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import com.cerniera.kit.Kit
import com.cerniera.kit.px
import com.cerniera.kit.withAlpha

/**
 * Today, midnight to midnight: the charge as a line, each stretch drawn in the colour of the screen
 * that was spending it. Champagne for the main screen, ivory for the cover, a faint line with the
 * screen off, green while charging. The steeper the line, the faster that screen drank.
 */
class TimelineView(c: Context) : View(c) {
    var samples: List<Sample> = emptyList()
        set(v) { field = v; invalidate() }
    /** The trip ahead (Trasferta, 29 Dec 2026): the hours away ruled across the day, and the charge as it will fall. */
    var away: Away? = null
        set(v) { field = v; invalidate() }
    /** The stretch that lost far more than usual (Veglia, 1 Jan 2027): its part of the line, in amber. */
    var lost: Lost? = null
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    /** Its height in px: what the page has left for it, so the page fills its screen without running past it. */
    var tall = context.px(170)
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), tall)

    companion object {
        fun colour(s: Sample): Int = when {
            s.charging -> Kit.GOOD
            s.seat == Seat.MAIN -> Kit.CHAMPAGNE
            s.seat == Seat.COVER -> Kit.INK
            else -> withAlpha(Kit.MUTED, 0.6f)
        }
    }

    override fun onDraw(cv: Canvas) {
        val padL = context.px(2).toFloat(); val padB = context.px(22).toFloat(); val padT = context.px(8).toFloat()
        val w = width - padL * 2; val h = height - padB - padT
        val day = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        fun x(t: Long) = padL + w * ((t - day) / Store.DAY.toFloat()).coerceIn(0f, 1f)
        fun y(level: Int) = padT + h * (1f - level / 100f)
        // The grid: quarters of the day, and 50% faintly
        p.style = Paint.Style.STROKE; p.strokeWidth = context.px(1).toFloat(); p.color = Kit.HAIRLINE
        cv.drawLine(padL, y(0), padL + w, y(0), p)
        cv.drawLine(padL, y(50), padL + w, y(50), p)
        p.style = Paint.Style.FILL; p.textSize = context.px(11).toFloat(); p.typeface = Kit.sans(context, 450); p.color = Kit.MUTED
        for (q in 0..4) {
            val label = "%02d:00".format(q * 6)
            p.textAlign = when (q) { 0 -> Paint.Align.LEFT; 4 -> Paint.Align.RIGHT; else -> Paint.Align.CENTER }
            cv.drawText(label, padL + w * q / 4f, height - context.px(5).toFloat(), p)
        }
        away?.let { a ->
            // Drawn past the edge and clipped there, so a trip home after midnight runs off the page rather than bending
            fun tx(t: Long) = padL + w * ((t - day) / Store.DAY.toFloat())
            fun ty(l: Float) = padT + h * (1f - l / 100f)
            val hue = if (a.short) Kit.Fixed.ROSSO else Kit.CHAMPAGNE
            val from = tx(a.trip.leaveBy); val to = tx(a.back)
            cv.save(); cv.clipRect(maxOf(from, padL), padT, minOf(to, padL + w), y(0))
            p.style = Paint.Style.STROKE; p.strokeWidth = context.px(1).toFloat(); p.color = withAlpha(hue, 0.28f)
            var sx = from - h
            while (sx < to) { cv.drawLine(sx, y(0), sx + h, padT, p); sx += context.px(7) }
            p.color = withAlpha(hue, 0.7f)
            cv.drawLine(from, padT, from, y(0), p); cv.drawLine(to, padT, to, y(0), p)
            cv.restore()
            cv.save(); cv.clipRect(padL, padT - context.px(2), padL + w, y(0) + context.px(2))
            fun run(lift: Float, colour: Int, since: Long) {
                val path = android.graphics.Path(); var begun = false
                a.course.filter { it.first >= since }.forEach { (t, l) -> val py = ty((l + lift).coerceAtMost(100f)); if (begun) path.lineTo(tx(t), py) else { path.moveTo(tx(t), py); begun = true } }
                p.color = colour; p.strokeWidth = context.px(2).toFloat()
                p.pathEffect = android.graphics.DashPathEffect(floatArrayOf(context.px(5).toFloat(), context.px(5).toFloat()), 0f)
                cv.drawPath(path, p); p.pathEffect = null
            }
            if (a.course.size > 1) {
                run(0f, Kit.CHAMPAGNE, 0L)
                // With the top-up, from setting off
                a.top?.takeIf { a.emptyAt == null }?.let { run(it.to - a.course.first().second, Kit.GOOD, a.trip.leaveBy) }
            }
            cv.restore()
            p.style = Paint.Style.FILL
        }
        // Now
        val now = System.currentTimeMillis()
        p.color = withAlpha(Kit.CHAMPAGNE, 0.35f)
        cv.drawRect(x(now) - context.px(0.75f), padT, x(now) + context.px(0.75f), y(0), p)
        if (samples.size < 2) {
            p.textAlign = Paint.Align.CENTER; p.color = Kit.MUTED; p.textSize = context.px(13).toFloat()
            cv.drawText("Nothing yet today", width / 2f, padT + h / 2f, p)
            return
        }
        p.style = Paint.Style.STROKE
        samples.zipWithNext().forEach { (a, b) ->
            if (b.t - a.t > 16 * 3600_000L) return@forEach
            p.color = colour(a)
            p.strokeWidth = context.px(if (a.seat == Seat.OFF && !a.charging) 1.5f else 2.6f).toFloat()
            cv.drawLine(x(a.t), y(a.level), x(b.t), y(b.level), p)
        }
        // Over the faint line of the screen off. One begun last night comes in from the left edge at the charge it had by midnight
        lost?.stretch?.takeIf { it.end > day }?.let { s ->
            val t = maxOf(s.start, day)
            val l = s.from + (s.to - s.from) * (t - s.start) / (s.end - s.start).toFloat()
            fun ly(v: Float) = padT + h * (1f - v / 100f)
            p.color = withAlpha(Gauge.AMBER, 0.22f); p.strokeWidth = context.px(9).toFloat()
            cv.drawLine(x(t), ly(l), x(s.end), ly(s.to), p)
            p.color = Gauge.AMBER; p.strokeWidth = context.px(3).toFloat()
            cv.drawLine(x(t), ly(l), x(s.end), ly(s.to), p)
        }
    }
}
