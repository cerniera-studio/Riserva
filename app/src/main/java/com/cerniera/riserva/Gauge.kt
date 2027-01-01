package com.cerniera.riserva

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import com.cerniera.kit.Grammar
import com.cerniera.kit.Kit
import com.cerniera.kit.withAlpha

/**
 * The gauge (16 Nov 2026): one tank of charge, and the two readings it gives, hours on the main
 * screen and hours on the cover. Spend either and both fall, because it is the same tank: a trip
 * computer's two figures from one fuel level. Beneath them the reserve lamp, dark most days, lit
 * rosso when the main screen has less than the chosen hours left.
 *
 * Upright, the tank stands at the left and the figures stack beside it. Wide, the tank lies along
 * the foot and the figures stand side by side above it. The same drawing makes the widget.
 */
object Gauge {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    /** [ink] and [muted] are the light's own colours; the liquid and the lamp are fixed. */
    fun draw(c: Context, cv: Canvas, w: Float, h: Float, e: Estimate, ink: Int, muted: Int, flow: Flow = Flow()) {
        e.fill?.let { return filling(c, cv, w, h, e, it, ink, muted, flow) }
        val upright = h > w * 1.05f
        val u = minOf(w, h)
        if (upright) {
            val tankW = (w * 0.24f).coerceAtMost(u * 0.34f)
            tank(cv, RectF(0f, h * 0.04f, tankW, h * 0.96f), e, vertical = true, ink = ink, flow = flow)
            val x = tankW + w * 0.1f
            val big = (h * 0.13f).coerceAtMost((w - x) * 0.3f)
            var y = h * 0.1f
            y = figure(c, cv, x, y, "MAIN SCREEN", e.hoursMain, e.learnedMain, big, ink, muted)
            y += big * 0.55f
            y = figure(c, cv, x, y, "COVER SCREEN", e.hoursCover, e.learnedCover, big, ink, muted)
            y = said(c, cv, x, y + big * 0.42f, w - x, small(c, big), e, ink, muted, flow)
            y += big * 0.5f
            lamp(c, cv, x, y, big * 0.9f, e, ink, muted)
        } else {
            val tankH = (h * 0.2f).coerceIn(u * 0.12f, u * 0.3f)
            val big = (h * 0.3f).coerceAtMost(w * 0.11f)
            val top = h * 0.08f
            val small = small(c, big).coerceAtMost(big * 0.45f)
            // The tank lies just under the figures and their lines, never stranded at the foot of a tall box
            val lines = (if (flow.drain != null || e.finish?.words(::clock) != null) 1 else 0) + (if (e.amber != null) 1 else 0)
            // A trip's line (Trasferta) can bring the words to four rows: those are measured, not guessed
            val room = if (e.away == null && e.lost == null) small * (if (lines == 2) 3.8f else 2.3f)
                else said(c, Canvas(), 0f, 0f, w, small, e, ink, muted, Flow(drain = flow.drain)) + small * 1.1f
            val tankTop = minOf(h - tankH, top + big * 1.68f + room)
            tank(cv, RectF(0f, tankTop, w, tankTop + tankH), e, vertical = false, ink = ink, flow = flow)
            figure(c, cv, 0f, top, "MAIN", e.hoursMain, e.learnedMain, big, ink, muted)
            figure(c, cv, w * 0.42f, top, "COVER", e.hoursCover, e.learnedCover, big, ink, muted)
            said(c, cv, 0f, top + big * 1.68f, w, small, e, ink, muted, flow)
            // The lamp sits at the far end, above the tank's F
            lamp(c, cv, w * 0.82f, top + big * 0.25f, big * 0.8f, e, ink, muted, compact = true)
        }
    }

    /**
     * How the charge is being drawn this frame: [level] is the liquid on its way up as the gauge opens
     * (null once settled), or on its way down to where a touched app would leave it ([drain], Consumo), and [tide], 0 to 1, is the slow light that climbs what has been put back.
     */
    class Flow(val level: Float? = null, val tide: Float? = null, /** The sentence settling in, 0 to 1. */ val said: Float = 1f, val drain: Drain? = null)

    /** A line beneath the figures: in proportion to them, and never under 12 dp. */
    private fun small(c: Context, big: Float) = (big * 0.3f).coerceAtLeast(12f * c.resources.displayMetrics.density)

    /**
     * Off the charger, what the gauge says (Traguardo, 20 Dec 2026): whether the next usual charge will be
     * reached, after a champagne bead, or rosso when the lamp is lit by it; then, on a heavy day, Andatura's
     * pace after its amber one. Returns the y below.
     */
    private fun said(c: Context, cv: Canvas, x: Float, top: Float, w: Float, small: Float, e: Estimate, ink: Int, muted: Int, flow: Flow): Float {
        var y = top; val shown = flow.said
        if (shown < 1f) cv.saveLayerAlpha(null, (shown * 255).toInt())
        // An app's row touched: its answer stands where the forecast's does
        if (flow.drain != null) {
            y = line(c, cv, x, y, w, small, flow.drain.words, if (flow.drain.short) AMBER else Kit.CHAMPAGNE, ink)
            if (e.amber != null) y += small * 0.45f
        } else {
            // The trip first when it is the news; when there is enough for it, quietly under the usual charge
            val away = e.away; val first = away?.short == true
            fun trip() { away?.let {
                y = line(c, cv, x, y, w, small, it.words(::clock), if (!it.short) null else if (e.reserve) Kit.Fixed.ROSSO else AMBER, if (it.short) ink else muted)
                if (e.amber != null || first) y += small * 0.45f
            } }
            if (first) trip()
            // Running out before you're back is said once: the usual charge after it adds nothing
            e.finish?.takeIf { !(first && it.arrival?.emptyAt != null) }?.let { f -> f.words(::clock)?.let {
                val plain = f.arrival == null && !f.due
                y = line(c, cv, x, y, w, small, it, if (plain) null else if (e.reserve) Kit.Fixed.ROSSO else Kit.CHAMPAGNE, if (plain) muted else ink)
                if (e.amber != null || (away != null && !first)) y += small * 0.45f
            } }
            if (!first) trip()
        }
        e.amber?.let { y = line(c, cv, x, y, w, small, it, AMBER, ink) }
        if (shown < 1f) cv.restore()
        return y
    }

    /** At rest on the main screen, the words across the crease from the tank: figures, sentence, lamp. */
    fun resting(c: Context, cv: Canvas, w: Float, h: Float, e: Estimate, ink: Int, muted: Int, flow: Flow) {
        var big = minOf(h * 0.19f, w * 0.26f)
        // With a trip's line as well, or what was lost with the screen off, the figures give a little until everything stands in the pane
        if (e.away != null || e.lost != null) while (big > h * 0.1f && big * 3.44f + said(c, Canvas(), 0f, 0f, w, small(c, big), e, ink, muted, Flow(drain = flow.drain)) + big * 0.95f > h) big *= 0.96f
        var y = figure(c, cv, 0f, 0f, "MAIN SCREEN", e.hoursMain, e.learnedMain, big, ink, muted)
        y = figure(c, cv, 0f, y + big * 0.5f, "COVER SCREEN", e.hoursCover, e.learnedCover, big, ink, muted)
        y = said(c, cv, 0f, y + big * 0.42f, w, small(c, big), e, ink, muted, flow)
        // The tank names its own level, so the lamp has words only when it is lit
        lamp(c, cv, big * 0.1f, y + big * 0.45f, big * 0.8f, e, ink, muted, compact = !e.reserve)
    }

    /** Which of the gauge a view draws: all of it, or on the main screen the tank and the words apart. */
    enum class Part { ALL, TANK, WORDS }

    /**
     * On the charger (Rifornimento, 18 Dec 2026): the main figure becomes the hours put back, with when
     * there will be enough beneath it, and the tank fills towards a mark on its wall. The same places as
     * the gauge at rest, so plugging in changes what it says and not where it says it.
     */
    private fun filling(c: Context, cv: Canvas, w: Float, h: Float, e: Estimate, f: Fill, ink: Int, muted: Int, flow: Flow) {
        val upright = h > w * 1.05f
        val u = minOf(w, h)
        if (upright) {
            val tankW = (w * 0.24f).coerceAtMost(u * 0.34f)
            tank(cv, RectF(0f, h * 0.04f, tankW, h * 0.96f), e, vertical = true, ink = ink, flow = flow)
            val x = tankW + w * 0.1f
            words(c, cv, x, h * 0.04f, w - x, h * 0.92f, e, f, ink, muted, lamp = true)
        } else {
            val tankH = (h * 0.2f).coerceIn(u * 0.12f, u * 0.3f)
            val big = (h * 0.3f).coerceAtMost(w * 0.11f)
            val top = h * 0.08f
            val small = (big * 0.3f).coerceAtLeast(12f * c.resources.displayMetrics.density).coerceAtMost(big * 0.45f)
            val tankTop = minOf(h - tankH, top + big * 1.52f + small * 3.7f)
            tank(cv, RectF(0f, tankTop, w, tankTop + tankH), e, vertical = false, ink = ink, flow = flow)
            put(c, cv, 0f, top, "MAIN", f, big, w * 0.44f, ink)
            figure(c, cv, w * 0.5f, top, "COVER", e.hoursCover, e.learnedCover, big, ink, muted)
            val y = line(c, cv, 0f, top + big * 1.52f, w, small, f.put(::clock), null, muted)
            line(c, cv, 0f, y + small * 0.45f, w, small, e.away?.filling(::clock) ?: f.enough(::clock), if (e.away?.filling(::clock) != null) Kit.GOOD else bead(f), ink)
            lamp(c, cv, w * 0.88f, top + big * 0.1f, big * 0.8f, e, ink, muted, compact = true)
        }
    }

    /** The words alone, set as large as the room allows: the main figure and its two lines, then the cover's. */
    fun words(c: Context, cv: Canvas, x: Float, top: Float, w: Float, h: Float, e: Estimate, f: Fill, ink: Int, muted: Int, lamp: Boolean = false) {
        val big = minOf(h * (if (lamp) 0.15f else 0.19f), w * 0.26f)
        val small = (big * 0.3f).coerceAtLeast(12f * c.resources.displayMetrics.density)
        var y = put(c, cv, x, top, "MAIN SCREEN", f, big, w, ink)
        y = line(c, cv, x, y + small * 0.95f, w, small, f.put(::clock), null, muted)
        // Short for a trip, the charge is for that first (Trasferta); then for the usual day, as ever
        y = line(c, cv, x, y + small * 0.5f, w, small, e.away?.filling(::clock) ?: f.enough(::clock), if (e.away?.filling(::clock) != null) Kit.GOOD else bead(f), ink)
        y = figure(c, cv, x, y + big * 0.5f, "COVER SCREEN", e.hoursCover, e.learnedCover, big, ink, muted)
        // Apart from the tank, the charge is named on the tank itself
        if (lamp) lamp(c, cv, x, y + big * 0.42f, big * 0.9f, e, ink, muted)
    }

    /** The tank alone, standing the height of its pane, with its marks named beside it. */
    fun standing(c: Context, cv: Canvas, w: Float, h: Float, e: Estimate, ink: Int, muted: Int, flow: Flow) {
        val tw = minOf(w * 0.34f, h * 0.3f)
        val x = (w - tw) / 2f - w * 0.08f
        val box = RectF(x, h * 0.02f, x + tw, h * 0.98f)
        tank(cv, box, e, vertical = true, ink = ink, flow = flow)
        val inner = inner(box, true)
        val d = c.resources.displayMetrics.density
        p.shader = null; p.style = Paint.Style.FILL; p.textAlign = Paint.Align.LEFT; p.letterSpacing = 0f
        val size = (tw * 0.12f).coerceIn(12f * d, 17f * d)
        // Clear of the notch, which stands two walls proud of the glass
        val nx = box.right + tw * 0.12f + 10f * d
        val room = w - nx
        // Enough first; the others give way where they would touch it
        val taken = ArrayList<Float>()
        fun name(level: Float, words: String, colour: Int) {
            val y = inner.bottom - inner.height() * (level / 100f).coerceIn(0f, 1f)
            if (taken.any { Math.abs(it - y) < size * 1.5f }) return
            taken += y
            p.typeface = Kit.sans(c, 450); p.textSize = size; p.color = colour
            val m = p.measureText(words); if (m > room) p.textSize *= room / m
            cv.drawText(words, nx, y + p.textSize * 0.36f, p)
        }
        val f = e.fill
        if (f == null) {
            // Where it is first, then where it will be; with an app touched, where that would leave it first
            flow.drain?.let { name(it.level, if (it.level < 1f) "empty" else "${it.level.toInt()}%", if (it.short) AMBER else ink) }
            name(e.level, "${e.level.toInt()}% now", if (flow.drain == null) ink else muted)
            val a = e.away?.takeIf { it.short && flow.drain == null }
            a?.top?.let { name(it.to.toFloat(), "charge to ${it.to}%", Kit.CHAMPAGNE) }
            mark(e)?.let { name(it, if (a != null) "${it.toInt()}% back at ${clock(a.back)}" else "${it.toInt()}% by ${clock(e.finish!!.next!!)}", if (e.reserve) Kit.Fixed.ROSSO else if (a != null) ink else Kit.CHAMPAGNE) }
            return
        }
        // Short for a trip, the mark is the trip's (Trasferta), as the words are
        if (trip(e) != null) mark(e)?.let { name(it, "enough for your trip", Kit.CHAMPAGNE) }
        else f.enoughLevel?.takeIf { it <= f.top }?.let { name(it, f.enoughAt?.takeIf { !f.done }?.let { t -> "enough at ${clock(t)}" } ?: "enough", Kit.CHAMPAGNE) }
        if (f.top < 100f) name(f.top, "stops at ${f.top.toInt()}%", muted)
        name(e.level, "${e.level.toInt()}%", ink)
        f.since?.let { name(f.from, clock(it), muted) }
    }

    /** The level cut into the tank's wall: enough on the charger; off it, what will be left at the next usual charge. */
    fun mark(e: Estimate): Float? = if (e.fill != null) trip(e) ?: e.fill.enoughLevel?.takeIf { it <= e.fill.top } else (if (e.away?.short == true) e.away.left else e.finish?.arrival?.level)?.takeIf { it >= 1f }

    /** On the charger and short for a trip: the level that settles it. */
    private fun trip(e: Estimate): Float? = e.away?.takeIf { it.filling(::clock) != null }?.top?.to?.toFloat()

    /** Green while it fills, the charge's own colour on today's line; champagne once there is enough. */
    private fun bead(f: Fill) = if (f.done) Kit.CHAMPAGNE else if (f.short) AMBER else Kit.GOOD

    /** The eyebrow and "+2 h 50", made smaller rather than cut. Returns the y below it. */
    private fun put(c: Context, cv: Canvas, x: Float, top: Float, label: String, f: Fill, big: Float, width: Float, ink: Int): Float {
        p.shader = null; p.style = Paint.Style.FILL; p.textAlign = Paint.Align.LEFT
        p.typeface = Kit.sans(c, 500); p.textSize = big * 0.24f; p.letterSpacing = 0.16f; p.color = Kit.CHAMPAGNE
        var y = top + p.textSize
        cv.drawText(label, x, y, p)
        p.letterSpacing = 0f; p.typeface = Kit.display(c); p.textSize = big; p.color = ink
        val m = p.measureText(f.figure()); if (m > width) p.textSize *= width / m
        y += big * 1.02f
        cv.drawText(f.figure(), x, y, p)
        return y
    }

    /** One line, or its halves on two, after a bead where it has one. Never cut. Returns the y below it. */
    private fun line(c: Context, cv: Canvas, x: Float, top: Float, width: Float, size: Float, words: String, bead: Int?, ink: Int): Float {
        p.shader = null; p.style = Paint.Style.FILL; p.textAlign = Paint.Align.LEFT; p.letterSpacing = 0f
        p.typeface = Kit.sans(c, 450); p.textSize = size
        val r = size * 0.36f
        val cx = x + r * 1.7f  // the glow stays inside the view
        val tx = if (bead != null) cx + r * 1.7f + size * 0.3f else x
        val room = width - (tx - x)
        val lines = if (p.measureText(words) <= room) listOf(words) else words.split(" · ")
        val widest = lines.maxOf { p.measureText(it) }
        if (widest > room) p.textSize *= room / widest
        var y = top + p.textSize
        if (bead != null) {
            p.color = withAlpha(bead, 0.28f); cv.drawCircle(cx, y - p.textSize * 0.34f, r * 1.7f, p)
            p.color = bead; cv.drawCircle(cx, y - p.textSize * 0.34f, r, p)
        }
        lines.forEachIndexed { i, l ->
            if (i > 0) y += p.textSize * 1.3f
            p.color = if (i == 0) ink else withAlpha(ink, 0.72f)
            cv.drawText(l, tx, y, p)
        }
        return y
    }

    /** The space inside the tank's wall, which the levels are measured along. */
    private fun inner(box: RectF, vertical: Boolean): RectF {
        val wall = (if (vertical) box.width() else box.height()) / 2f * 0.12f
        return RectF(box).apply { inset(wall * 1.6f, wall * 1.6f) }
    }

    /** The tank: a capsule filled to the charge, champagne, or rosso once in reserve. */
    private fun tank(cv: Canvas, box: RectF, e: Estimate, vertical: Boolean, ink: Int, flow: Flow = Flow()) {
        val rad = (if (vertical) box.width() else box.height()) / 2f
        val wall = rad * 0.12f
        p.shader = null; p.style = Paint.Style.FILL
        p.color = withAlpha(ink, 0.06f)
        cv.drawRoundRect(box, rad, rad, p)
        val inner = RectF(box).apply { inset(wall * 1.6f, wall * 1.6f) }
        val f = ((flow.level ?: e.level) / 100f).coerceIn(0f, 1f)
        val liquid = RectF(inner)
        if (vertical) liquid.top = inner.bottom - inner.height() * f else liquid.right = inner.left + inner.width() * f
        val hi = if (e.reserve) 0xFFE8505A.toInt() else 0xFFF7E6C2.toInt()
        val lo = if (e.reserve) Kit.Fixed.ROSSO else 0xFFB8995F.toInt()
        // The paint still holds the tank's faint wash: the liquid must be fully opaque
        p.color = 0xFF000000.toInt()
        p.shader = if (vertical) LinearGradient(0f, liquid.top, 0f, liquid.bottom, hi, lo, Shader.TileMode.CLAMP)
            else LinearGradient(liquid.left, 0f, liquid.right, 0f, lo, hi, Shader.TileMode.CLAMP)
        val ir = (if (vertical) inner.width() else inner.height()) / 2f
        cv.save()
        val clip = android.graphics.Path().apply { addRoundRect(inner, ir, ir, android.graphics.Path.Direction.CW) }
        cv.clipPath(clip)
        if (flow.drain != null) {
            // What the touched app would use stays as a stain on the glass above the liquid
            val sh = p.shader; p.shader = null; p.color = withAlpha(Kit.CHAMPAGNE, 0.26f)
            val was = (e.level / 100f).coerceIn(0f, 1f)
            if (vertical) cv.drawRect(inner.left, inner.bottom - inner.height() * was, inner.right, inner.bottom, p) else cv.drawRect(inner.left, inner.top, inner.left + inner.width() * was, inner.bottom, p)
            p.color = 0xFF000000.toInt(); p.shader = sh
        }
        cv.drawRect(liquid, p)
        e.fill?.let { putBack(cv, inner, liquid, it, mark(e), vertical, ink, flow, wall) } ?: mark(e)?.let { kept(cv, inner, it, vertical, wall, flow.level) }
        // The top-up a trip needs (Trasferta): the empty glass above the liquid, ruled in champagne up to where to fill it
        e.away?.top?.takeIf { e.fill == null && flow.drain == null && flow.level == null }?.let { topUp(cv, inner, e.level, it.to.toFloat(), vertical, wall) }
        // What the screen-off stretch took beyond the usual (Veglia): the glass it emptied, ruled in amber where it
        // stood. Charged since, that glass is full again and the words say it alone
        e.lost?.takeIf { e.fill == null && e.level <= it.stretch.to + 1f && flow.drain == null && flow.level == null && e.away?.top == null }?.let {
            topUp(cv, inner, it.stretch.to, minOf(it.stretch.to + it.beyond, 100f), vertical, wall, AMBER) }
        // The meniscus: a fine bright line where the liquid meets the air
        p.shader = null; p.color = withAlpha(0xFFFFFFFF.toInt(), 0.55f)
        val m = wall * 0.9f
        if (vertical) cv.drawRect(liquid.left, liquid.top, liquid.right, liquid.top + m, p) else cv.drawRect(liquid.right - m, liquid.top, liquid.right, liquid.bottom, p)
        cv.restore()
        // The glass: a hairline, and E, half and F marked along it
        p.style = Paint.Style.STROKE; p.strokeWidth = wall; p.color = withAlpha(ink, 0.32f)
        val g = RectF(box).apply { inset(wall / 2, wall / 2) }
        cv.drawRoundRect(g, rad - wall / 2, rad - wall / 2, p)
        // The mark, cut into the wall itself: a champagne notch at each side of it
        mark(e)?.let {
            val t = (it / 100f).coerceIn(0f, 1f)
            p.color = Kit.CHAMPAGNE; p.strokeWidth = wall * 0.9f; p.strokeCap = Paint.Cap.BUTT
            if (vertical) { val y = inner.bottom - inner.height() * t
                cv.drawLine(box.left - wall, y, box.left + wall * 2f, y, p); cv.drawLine(box.right - wall * 2f, y, box.right + wall * 2f, y, p) }
            else { val x = inner.left + inner.width() * t
                cv.drawLine(x, box.top - wall * 2f, x, box.top + wall * 2f, p); cv.drawLine(x, box.bottom - wall * 2f, x, box.bottom + wall, p) }
        }
        p.strokeWidth = wall * 0.8f; p.strokeCap = Paint.Cap.ROUND; p.color = withAlpha(ink, 0.4f)
        for (k in 1..3) {
            val t = k / 4f
            if (vertical) { val y = inner.bottom - inner.height() * t; cv.drawLine(box.right - rad * 0.55f, y, box.right - wall * 2.4f, y, p) }
            else { val x = inner.left + inner.width() * t; cv.drawLine(x, box.top + wall * 2.4f, x, box.top + rad * 0.55f, p) }
        }
        p.style = Paint.Style.FILL
    }

    /**
     * Off the charger (Traguardo): what will be left at the next usual charge lies a shade deeper, and what
     * will be spent on the way stands bright above it, so the liquid visibly sinks towards its line.
     */
    private fun kept(cv: Canvas, inner: RectF, level: Float, vertical: Boolean, wall: Float, down: Float? = null) {
        val at = (level / 100f).coerceIn(0f, 1f).let { if (vertical) inner.bottom - inner.height() * it else inner.left + inner.width() * it }
        p.shader = null; p.style = Paint.Style.FILL; p.color = 0x40352410
        // Run down past its line, only the liquid that is there is shaded
        val to = if (down == null) at else (down / 100f).coerceIn(0f, 1f).let { if (vertical) maxOf(at, inner.bottom - inner.height() * it) else minOf(at, inner.left + inner.width() * it) }
        if (vertical) cv.drawRect(inner.left, to, inner.right, inner.bottom, p) else cv.drawRect(inner.left, inner.top, to, inner.bottom, p)
        p.color = 0xB0352410.toInt(); val t = wall * 0.3f
        if (vertical) cv.drawRect(inner.left, at - t, inner.right, at + t, p) else cv.drawRect(at - t, inner.top, at + t, inner.bottom, p)
    }

    /** Slanted rules from [level] to [to] and a line across at the top of them, inside the glass (the clip is the tank's). */
    private fun topUp(cv: Canvas, inner: RectF, level: Float, to: Float, vertical: Boolean, wall: Float, hue: Int = Kit.CHAMPAGNE) {
        if (to <= level) return
        fun at(l: Float) = (l / 100f).coerceIn(0f, 1f).let { if (vertical) inner.bottom - inner.height() * it else inner.left + inner.width() * it }
        val a = at(level); val b = at(to)
        val box = if (vertical) RectF(inner.left, b, inner.right, a) else RectF(a, inner.top, b, inner.bottom)
        val step = wall * 2.4f; val across = minOf(inner.width(), inner.height())
        cv.save(); cv.clipRect(box)
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.BUTT; p.strokeWidth = wall * 0.55f; p.color = withAlpha(hue, 0.5f)
        var x = box.left - box.height()
        while (x < box.right) { cv.drawLine(x, box.bottom, x + box.height(), box.top, p); x += step }
        p.strokeWidth = (wall * 0.6f).coerceAtMost(across * 0.1f); p.color = hue
        if (vertical) cv.drawLine(box.left, b, box.right, b, p) else cv.drawLine(b, box.top, b, box.bottom, p)
        cv.restore(); p.style = Paint.Style.FILL
    }

    /**
     * Inside the tank on the charger: what was there when the plug went in sits a shade deeper beneath
     * what has been put back, a slow light climbs the new charge to the surface, a fine line crosses at
     * enough, and the space past where this phone stops charging is closed off.
     */
    private fun putBack(cv: Canvas, inner: RectF, liquid: RectF, f: Fill, enough: Float?, vertical: Boolean, ink: Int, flow: Flow, wall: Float) {
        fun at(level: Float) = (level / 100f).coerceIn(0f, 1f).let { if (vertical) inner.bottom - inner.height() * it else inner.left + inner.width() * it }
        fun band(a: Float, b: Float) = if (vertical) cv.drawRect(inner.left, minOf(a, b), inner.right, maxOf(a, b), p) else cv.drawRect(minOf(a, b), inner.top, maxOf(a, b), inner.bottom, p)
        val from = at(f.from); val surface = if (vertical) liquid.top else liquid.right
        p.shader = null; p.style = Paint.Style.FILL
        p.color = 0x40352410; band(at(0f), from)
        p.color = withAlpha(0xFFFFFFFF.toInt(), 0.35f); band(from - wall * 0.2f, from + wall * 0.2f)
        flow.tide?.let { t ->
            // Brightest midway, gone at each end, so it never jumps
            val mid = from + (surface - from) * t
            val half = (if (vertical) inner.width() else inner.height()) * 0.45f
            val a = (Math.sin(Math.PI * t) * 0.42).toFloat()
            val clear = 0x00FFF6E0; val light = withAlpha(0xFFFFF6E0.toInt(), a)
            p.color = 0xFF000000.toInt()
            p.shader = if (vertical) LinearGradient(0f, mid - half, 0f, mid + half, intArrayOf(clear, light, clear), null, Shader.TileMode.CLAMP)
                else LinearGradient(mid - half, 0f, mid + half, 0f, intArrayOf(clear, light, clear), null, Shader.TileMode.CLAMP)
            cv.save()
            if (vertical) cv.clipRect(inner.left, minOf(surface, from), inner.right, maxOf(surface, from)) else cv.clipRect(minOf(surface, from), inner.top, maxOf(surface, from), inner.bottom)
            band(mid - half, mid + half)
            cv.restore(); p.shader = null
        }
        if (f.top < 100f) {
            p.color = withAlpha(ink, 0.16f); band(at(f.top), at(100f))
            p.color = withAlpha(ink, 0.5f); band(at(f.top) - wall * 0.25f, at(f.top) + wall * 0.25f)
        }
        enough?.let {
            // Champagne over the empty glass, dark once the liquid has passed it
            p.color = if (f.level >= it) 0xB0352410.toInt() else withAlpha(Kit.CHAMPAGNE, 0.9f)
            band(at(it) - wall * 0.3f, at(it) + wall * 0.3f)
        }
    }

    /** An eyebrow, then the hours in Italiana. Returns the y below it. */
    private fun figure(c: Context, cv: Canvas, x: Float, top: Float, label: String, hours: Float?, learned: Float, big: Float, ink: Int, muted: Int): Float {
        p.shader = null; p.style = Paint.Style.FILL; p.textAlign = Paint.Align.LEFT
        p.typeface = Kit.sans(c, 500); p.textSize = big * 0.24f; p.letterSpacing = 0.16f
        p.color = Kit.CHAMPAGNE
        var y = top + p.textSize
        cv.drawText(label, x, y, p)
        p.letterSpacing = 0f
        if (hours != null) {
            p.typeface = Kit.display(c); p.textSize = big; p.color = ink
            y += big * 1.02f
            cv.drawText(hm(hours), x, y, p)
        } else {
            // Still learning: how much use it has seen so far
            p.typeface = Kit.display(c); p.textSize = big * 0.62f; p.color = ink
            y += big * 0.75f
            cv.drawText("Learning", x, y, p)
            p.typeface = Kit.sans(c, 400); p.textSize = big * 0.24f; p.color = muted
            y += big * 0.38f
            cv.drawText(if (learned < 1f / 60) "no use yet" else "${hm(learned)} of use so far", x, y, p)
        }
        return y
    }

    /** Spia's amber (fold-taskbar, 30 Nov 2026): the same lamp colour across the family. */
    const val AMBER = 0xFFF5A232.toInt()

    /** The reserve lamp: an ember most days, lit rosso with a glow in reserve. */
    private fun lamp(c: Context, cv: Canvas, x: Float, top: Float, size: Float, e: Estimate, ink: Int, muted: Int, compact: Boolean = false) {
        val lw = size * 0.62f; val lh = size * 0.34f
        r.set(x, top, x + lw, top + lh)
        p.shader = null; p.style = Paint.Style.FILL
        if (e.reserve) {
            p.color = withAlpha(Kit.Fixed.ROSSO, 0.35f)
            val g = RectF(r).apply { inset(-lh * 0.45f, -lh * 0.45f) }
            cv.drawRoundRect(g, g.height() / 2, g.height() / 2, p)
            p.color = Kit.Fixed.ROSSO
        } else p.color = withAlpha(ink, 0.12f)
        cv.drawRoundRect(r, lh / 2, lh / 2, p)
        if (compact) return
        p.typeface = Kit.sans(c, 450); p.textSize = (size * 0.28f).coerceAtLeast(12f * c.resources.displayMetrics.density); p.textAlign = Paint.Align.LEFT
        p.color = if (e.reserve) ink else muted
        val words = when {
            e.charging -> "Charging · ${e.level.toInt()}%"
            // Before a trip the way out is the plug, not the cover
            e.reserve && e.away?.short == true && !e.away.out -> "Reserve: charge before you go"
            e.reserve -> "Reserve: stay folded"
            else -> "${e.level.toInt()}% left"
        }
        cv.drawText(words, x + lw + size * 0.22f, top + lh / 2 + p.textSize * 0.36f, p)
    }
}

/**
 * The widget, composed from the family's widget grammar (Kit Grammar, 22 Nov 2026), so it reads as
 * one set with Fold Widgets, Nodo and Dorso: the label at the top left, the two figures (hours left
 * on each screen) as large as the room allows in the middle, and the tank as the foot, a capsule
 * filled to the charge with the reserve lamp at its end. Every word takes the Surface's proven ink.
 */
fun Gauge.widget(c: Context, cv: Canvas, full: com.cerniera.kit.Surface, e: Estimate) {
    // The content keeps clear of the strip where a launcher draws a stack's dots; the finish fills the whole widget (24 Dec 2026)
    val s = com.cerniera.kit.Spec.above(full)
    val G = com.cerniera.kit.Grammar
    val w = s.w; val h = s.h
    val k = G.scale(w, h); val pad = G.inset(w, h, k)
    val shape = G.shape(w, h)
    if (com.cerniera.kit.SizeClass.of(w, h) == com.cerniera.kit.SizeClass.TALL_SLIVER) { Gauge.sliver(c, cv, s, e); return }
    // The smallest square (24 Dec 2026): the name gives its room to the figures, one over the other, which
    // had stood side by side at the size of a caption with an empty band above them
    val micro = w < 140f && h < 140f && h >= 95f
    // A small card keeps its labels closer too, so the figures can stand one over the other at a size to read
    val tight = micro || (w < 240f && h in 95f..180f && shape != Grammar.Shape.STRIP)
    val showLabel = h >= 100f && shape != Grammar.Shape.TILE && !micro
    // Andatura: on a heavy day the label carries the pace, as fully as the width allows
    val eyebrow = when {
        // Traguardo: lit, the label says why where it fits
        e.fill == null && e.away?.short == true && e.away.labels(::clock).any { l -> G.label(c, k, 0).measureText(l.uppercase()) <= w - 2 * pad } ->
            e.away.labels(::clock).first { l -> G.label(c, k, 0).measureText(l.uppercase()) <= w - 2 * pad }
        e.reserve -> e.finish?.labels(::clock)?.firstOrNull { l -> G.label(c, k, 0).measureText(l.uppercase()) <= w - 2 * pad } ?: "Reserve"
        // Rifornimento: on the charger the label carries the hours put back and when there's enough
        e.fill != null -> G.label(c, k, 0).let { lp -> e.fill.labels(::clock).let { l -> l.firstOrNull { lp.measureText(it.uppercase()) <= w - 2 * pad } ?: "Riserva" } }
        // Veglia: what went with the screen off, while it is news
        e.lost != null -> e.lost.labels().firstOrNull { l -> G.label(c, k, 0).measureText(l.uppercase()) <= w - 2 * pad } ?: "Riserva"
        else -> e.heavy?.let { pc ->
            val lp = G.label(c, k, 0)
            listOf("Riserva · ${hm(pc.hoursNow)} at this pace", "Riserva · quick pace").firstOrNull { lp.measureText(it.uppercase()) <= w - 2 * pad }
        } ?: e.finish?.labels(::clock)?.firstOrNull { l -> G.label(c, k, 0).measureText(l.uppercase()) <= w - 2 * pad } ?: "Riserva"
    }
    val top = if (showLabel) G.eyebrow(c, cv, s, eyebrow, pad, pad, w - 2 * pad, k) else pad
    // The foot: the tank, a thick line, with the lamp at its end
    val tankH = (6f * k).coerceAtMost(h * 0.08f).coerceAtLeast(4f)
    val lampW = tankH * 2.2f
    val footY = h - pad - tankH
    val track = RectF(pad, footY, w - pad - lampW - 8f * k, footY + tankH)
    val pt = Paint(Paint.ANTI_ALIAS_FLAG)
    pt.color = s.faint(w / 2, footY); cv.drawRoundRect(track, tankH / 2, tankH / 2, pt)
    val f = (e.level / 100f).coerceIn(0f, 1f)
    if (f > 0.01f) {
        pt.color = if (e.reserve) Kit.Fixed.ROSSO else s.accent(w / 2, footY)
        cv.drawRoundRect(RectF(track.left, track.top, track.left + maxOf(tankH, track.width() * f), track.bottom), tankH / 2, tankH / 2, pt)
    }
    e.fill?.let { fill ->
        // What was there as the plug went in, a shade deeper; and a notch on the track where enough is
        val from = track.left + track.width() * (fill.from / 100f).coerceIn(0f, 1f)
        if (fill.level - fill.from >= 1f && from - track.left > tankH) {
            pt.color = 0x66352410; cv.save(); cv.clipRect(track.left, track.top, from, track.bottom)
            cv.drawRoundRect(RectF(track.left, track.top, track.left + track.width() * f, track.bottom), tankH / 2, tankH / 2, pt); cv.restore()
        }
    }
    // The mark: enough on the charger, what will be left at the next usual charge off it
    Gauge.mark(e)?.let {
        val x = (track.left + track.width() * it / 100f).coerceAtMost(track.right - k)
        pt.color = s.ink(x, footY); cv.drawRoundRect(RectF(x - k, track.top - 2.5f * k, x + k, track.bottom + 2.5f * k), k, k, pt)
    }
    val lamp = RectF(w - pad - lampW, footY, w - pad, footY + tankH)
    pt.color = if (e.reserve) Kit.Fixed.ROSSO else withAlpha(s.ink(lamp.centerX(), lamp.centerY()), 0.18f)
    cv.drawRoundRect(lamp, tankH / 2, tankH / 2, pt)
    // The figures fill the room between the label and the foot
    val bottom = footY - G.GAP * k
    val between = 24f * k
    // Side by side or stacked: whichever lets the figures be larger (no empty band above a pair that fills the width)
    fun largest(st: Boolean): Float {
        val cw = if (st) w - 2 * pad else (w - 2 * pad - between) / 2
        val ch = if (st) (bottom - top - G.GAP * k * 1.6f) / 2 else bottom - top
        val fp = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Kit.display(c) }
        val t = "24 h 58"; val r = android.graphics.Rect(); var sz = 140f * k
        while (sz > 10f) { fp.textSize = sz; fp.getTextBounds(t, 0, t.length, r); if (r.height() <= ch - (if (st && tight) 13f else 20f) * k && fp.measureText(t) <= cw) break; sz -= 1f }
        return sz
    }
    val stacked = shape == Grammar.Shape.COLUMN || (shape != Grammar.Shape.STRIP && h >= 90f && (micro || largest(true) > largest(false) * .92f))
    val cols = if (stacked) 1 else 2
    val colW = (w - 2 * pad - (cols - 1) * between) / cols
    val rows = if (stacked) 2 else 1
    val cell = (bottom - top - (rows - 1) * G.GAP * k * 1.6f) / rows
    val items = listOf("Main" to e.hoursMain, "Cover" to e.hoursCover)
    val bounds = android.graphics.Rect()
    // One size for both figures (the smaller of the two fits), so they read as a pair
    fun paintFor(text: String, known: Boolean, x: Float, y: Float) = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = if (known) Kit.display(c) else Kit.sans(c, 600); color = s.ink(x, y) }
    val lp0 = G.label(c, k, 0)
    val withLabels = colW >= 60f && cell >= if (tight) 26f else 40f * k
    val labelH = if (withLabels) G.cap(lp0) + (if (tight) 5f else 16f * k) else 0f  // 8 under the label, 8 clear above it
    var size = 140f * k
    for ((_, hours) in items) {
        val text = if (hours != null) hm(hours) else "Learning"
        val fp = paintFor(text, hours != null, 0f, 0f)
        var sz = size
        while (sz > 10f) { fp.textSize = sz; fp.getTextBounds(text, 0, text.length, bounds); if (bounds.height() <= cell - labelH && fp.measureText(text) <= colW) break; sz -= 1f }
        size = minOf(size, sz)
    }
    items.forEachIndexed { i, (name, hours) ->
        val x = pad + (if (stacked) 0 else i) * (colW + between)
        val cellBottom = top + (if (stacked) i + 1 else 1) * cell + (if (stacked) i else 0) * G.GAP * k * 1.6f
        val text = if (hours != null) hm(hours) else "Learning"
        val fp = paintFor(text, hours != null, x + colW / 2, cellBottom - 10f).apply { textSize = size }
        fp.getTextBounds(text, 0, text.length, bounds)
        // Side by side the two share one line and one label height (24 Dec 2026): old-style figures hang to
        // different depths, and each had been set by its own
        if (!stacked) items.forEach { (_, v) ->
            val t = if (v != null) hm(v) else "Learning"; val o = android.graphics.Rect()
            paintFor(t, v != null, 0f, 0f).apply { textSize = size }.getTextBounds(t, 0, t.length, o); bounds.union(o)
        }
        // Each figure rests on the foot of its cell, its label just above it
        val base = cellBottom - bounds.bottom
        // The top of the ink. It had been the whole height above the baseline, so whatever hung below the line (the g
        // of Learning, an old-style 4 or 9) lifted the label by as much again, into the name above it (24 Dec 2026)
        val inkTop = base + bounds.top
        cv.drawText(text, x, base, fp)
        if (withLabels) {
            val lp = G.label(c, k, s.muted(x + colW / 2, inkTop - 6f))
            cv.drawText(name.uppercase(), x, inkTop - (if (tight) 5f else 8f * k), lp)
        }
        if (!stacked && i == 0) {
            val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = s.hairline; color = s.faint(x + colW + between / 2, cellBottom) }
            cv.drawLine(x + colW + between / 2, inkTop - labelH, x + colW + between / 2, base, rule)
        }
    }
}

/**
 * One column wide (24 Dec 2026, the family's standard): the cover on its side. The two figures one under the
 * other, at one size, down the middle; then the tank stood on its end, filled from the foot, the mark across it
 * and the lamp beneath; and what the gauge has to say at the foot, whole. The tank takes the height that is
 * left, so nothing is stretched and nothing stands beside anything.
 */
private fun Gauge.sliver(c: Context, cv: Canvas, s: com.cerniera.kit.Surface, e: Estimate) {
    val G = com.cerniera.kit.Grammar; val S = com.cerniera.kit.Sliver
    val h = s.h; val pad = G.inset(s.w, h); val iw = s.w - 2 * pad; val cx = s.w / 2
    val lp = G.paint(c, 10f, s.muted(cx, pad + 4f), 600, 0.12f).let { p -> if (p.measureText("RISERVA") <= iw) p else G.paint(c, 9f, s.muted(cx, pad + 4f), 600, 0.06f) }
    S.centred(cv, "RISERVA", cx, pad + G.cap(lp), lp)
    var y = pad + G.cap(lp) + 10f
    S.rule(cv, s, pad, y); y += 12f
    // The pair, at the size both fit the column
    val items = listOf("Main" to e.hoursMain, "Cover" to e.hoursCover)
    val known = items.all { it.second != null }
    val texts = items.map { (_, v) -> if (v != null) hm(v) else "Learning" }
    val fp = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = if (known) Kit.display(c) else Kit.sans(c, 600) }
    var size = if (h >= 260f) 34f else 24f
    while (size > 10f) { fp.textSize = size; if (texts.all { fp.measureText(it) <= iw }) break; size -= 0.5f }
    val r = android.graphics.Rect()
    items.forEachIndexed { i, (name, _) ->
        val np = G.paint(c, 9.5f, s.muted(cx, y + 4f), 600, 0.12f)
        S.centred(cv, name.uppercase(), cx, y + G.cap(np), np); y += G.cap(np) + 6f
        fp.color = s.ink(cx, y + size / 3); fp.getTextBounds(texts[i], 0, texts[i].length, r)
        cv.drawText(texts[i], cx - r.exactCenterX(), y - r.top, fp); y += r.height() + if (i == 0) 13f else 15f
    }
    // The foot: what the gauge has to say, whole or not at all, over the charge itself
    var foot = h - pad
    val says = (if (e.fill != null) e.fill.labels(::clock) else if (e.away?.short == true) e.away.labels(::clock) else if (e.lost != null && !e.reserve) e.lost.labels() else e.finish?.labels(::clock)).orEmpty()
        .map { it.removePrefix("Riserva · ").replaceFirstChar { ch -> ch.uppercase() } }  // The name is already at the head
    if (h >= 300f) {
        val sp = G.paint(c, 10.5f, if (e.reserve) s.ink(cx, foot - 10f) else s.muted(cx, foot - 10f), if (e.reserve) 600 else 500)
        says.firstOrNull { G.fitsWhole(it, sp, iw, 4) }?.let { t ->
            val l = G.wrap(t, sp, iw, 4); val lead = 13.5f
            foot -= (l.size - 1) * lead
            l.forEachIndexed { i, x -> S.centred(cv, x, cx, foot + i * lead, sp) }
            foot -= G.cap(sp) + 11f
        }
    }
    val level = "${Math.round(e.level)}%"
    val pp = G.paint(c, 12.5f, s.ink(cx, foot - 5f), 600)
    S.centred(cv, level, cx, foot, pp); foot -= G.cap(pp) + 10f
    // The tank on its end, with the lamp beneath it
    val tw = (s.w * .17f).coerceIn(12f, 20f)
    val pt = Paint(Paint.ANTI_ALIAS_FLAG)
    val lampH = 4.5f
    val lamp = RectF(cx - tw / 2, foot - lampH, cx + tw / 2, foot)
    pt.color = if (e.reserve) Kit.Fixed.ROSSO else withAlpha(s.ink(cx, lamp.centerY()), 0.18f)
    cv.drawRoundRect(lamp, lampH / 2, lampH / 2, pt)
    val tank = RectF(cx - tw / 2, y, cx + tw / 2, lamp.top - 6f)
    if (tank.height() < tw * 1.6f) return
    pt.color = s.faint(cx, tank.centerY()); cv.drawRoundRect(tank, tw / 2, tw / 2, pt)
    val clip = android.graphics.Path().apply { addRoundRect(tank, tw / 2, tw / 2, android.graphics.Path.Direction.CW) }
    fun at(l: Float) = tank.bottom - tank.height() * (l / 100f).coerceIn(0f, 1f)
    cv.save(); cv.clipPath(clip)
    pt.color = if (e.reserve) Kit.Fixed.ROSSO else s.accent(cx, tank.bottom - 8f)
    cv.drawRect(tank.left, at(e.level), tank.right, tank.bottom, pt)
    // On the charger, what was there as the plug went in stays a shade deeper
    e.fill?.let { if (it.level - it.from >= 1f) { pt.color = 0x66352410; cv.drawRect(tank.left, at(it.from), tank.right, tank.bottom, pt) } }
    cv.restore()
    Gauge.mark(e)?.let {
        val my = at(it).coerceIn(tank.top + 1f, tank.bottom - 1f)
        pt.color = s.ink(tank.right + 3f, my); cv.drawRoundRect(RectF(tank.left - 4f, my - 1f, tank.right + 4f, my + 1f), 1f, 1f, pt)
    }
}

/** The gauge as a view, for the app. */
class GaugeView(c: Context, private val part: Gauge.Part = Gauge.Part.ALL, settle: Boolean = false) : View(c) {
    /** Off the charger, as Riserva opens: a glance is the level and its mark, then the sentence settles in, once. */
    private var said = if (settle && android.animation.ValueAnimator.areAnimatorsEnabled()) 0f else 1f
    private var settling: android.animation.ValueAnimator? = if (said == 1f) null else android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
        startDelay = 260; duration = 520; interpolator = Kit.ease
        addUpdateListener { said = it.animatedValue as Float; invalidate() }
    }

    /** A touched app's answer (Consumo, 23 Dec 2026), and the level on its way to it or back. */
    private var drain: Drain? = null
    private var low: Float? = null
    private var draining: android.animation.ValueAnimator? = null

    /** Runs the tank down to where [d] leaves it, or for null back up to the charge there is. */
    fun run(d: Drain?) {
        val e = estimate ?: return
        if (d == null && drain == null) return
        draining?.cancel()
        val from = low ?: e.level; val to = d?.level ?: e.level
        if (d != null) drain = d
        contentDescription = d?.words ?: said(e)
        fun end() { if (d == null) { drain = null; low = null }; said = 1f; invalidate() }
        if (!android.animation.ValueAnimator.areAnimatorsEnabled() || !isAttachedToWindow) { low = to; end(); return }
        // Liquid runs out slowly and comes back sooner; the words change as it sets off
        draining = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (d != null) 900 else 520; interpolator = Kit.ease
            var over = false
            addUpdateListener { val t = it.animatedValue as Float; low = from + (to - from) * t; said = if (d != null) t else 1f - t; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationCancel(a: android.animation.Animator) { over = true }
                override fun onAnimationEnd(a: android.animation.Animator) { if (!over) { end(); if (d == null) fadeIn() } }
            })
            start()
        }
    }

    private fun fadeIn() {
        said = 0f
        draining = android.animation.ValueAnimator.ofFloat(0f, 1f).apply { duration = 260; addUpdateListener { said = it.animatedValue as Float; invalidate() }; start() }
    }

    /** On the charger only: the liquid rises once from where the plug found it, then a slow tide of light. */
    private var rise = 1f
    private var tide: Float? = null
    private var motion: android.animation.ValueAnimator? = null

    private fun move() {
        val want = estimate?.fill != null && part != Gauge.Part.WORDS && isAttachedToWindow && windowVisibility == VISIBLE && android.animation.ValueAnimator.areAnimatorsEnabled()
        if (!want) { motion?.cancel(); motion = null; rise = 1f; tide = null; return }
        if (motion != null) return
        motion = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 5200; repeatCount = android.animation.ValueAnimator.INFINITE; interpolator = null
            var first = true
            addUpdateListener {
                val t = it.animatedFraction
                if (first) { rise = Kit.ease.getInterpolation((t * 5200 / 1100).coerceAtMost(1f)); if (rise >= 1f) first = false }
                tide = if (first) null else t
                invalidate()
            }
            start()
        }
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); settling?.start(); settling = null; move() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); move() }
    override fun onWindowVisibilityChanged(v: Int) { super.onWindowVisibilityChanged(v); move() }

    var estimate: Estimate? = null
        set(v) { val tall = (field?.away != null) != (v?.away != null) || (field?.lost != null) != (v?.lost != null); field = v; if (tall) requestLayout(); move(); contentDescription = drain?.words ?: v?.let { said(it) }; invalidate() }

    private fun said(e: Estimate) = e.let { it.fill?.let { f ->
            "Charging, ${it.level.toInt()} percent. Main screen ${f.figure()}, ${f.put(::clock)}. ${it.away?.filling(::clock) ?: f.enough(::clock)}. Cover screen ${hm(it.hoursCover)}".replace(" · ", ", ") } ?: "Main screen ${hm(it.hoursMain)}, cover screen ${hm(it.hoursCover)}, ${it.level.toInt()} percent" +
            (it.finish?.words(::clock)?.let { s -> ". ${s.replace(" · ", ", ")}" } ?: "") + (it.away?.let { a -> ". ${a.trip.title}: ${a.words(::clock).replace(" · ", ", ")}" } ?: "") + (it.amber?.let { a -> ". ${a.replace(" · ", ", ")}" } ?: "") + (if (it.reserve) ", reserve" else "") }

    // Given a height by its pane, it takes it; in the cover's single column it asks for up to 300 dp. The words
    // alone ask for up to 360: they scroll with the page, which gives no height of its own
    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        val more = estimate?.let { it.fill == null && (it.away != null || it.lost != null) } == true
        val height = if (MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) MeasureSpec.getSize(h)
            else (if (part == Gauge.Part.WORDS) minOf(((if (more) 420 else 360) * resources.displayMetrics.density).toInt(), width * (if (more) 21 else 18) / 20) else minOf((300 * resources.displayMetrics.density).toInt(), width / 2) +
                // The amber line of a loss can take two rows on a narrow phone: the tank moves down rather than touch it
                (if (estimate?.lost != null && estimate?.fill == null) (36 * resources.displayMetrics.density).toInt() else 0)).let { if (MeasureSpec.getMode(h) == MeasureSpec.AT_MOST) minOf(it, MeasureSpec.getSize(h)) else it }
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        val e = estimate ?: return
        val w = width.toFloat(); val h = height.toFloat()
        val f = e.fill
        val flow = Gauge.Flow(if (rise < 1f && f != null) f.from + (e.level - f.from) * rise else low, tide, said, drain)
        when {
            part == Gauge.Part.ALL -> Gauge.draw(context, canvas, w, h, e, Kit.INK, Kit.MUTED, flow = flow)
            part == Gauge.Part.TANK -> Gauge.standing(context, canvas, w, h, e, Kit.INK, Kit.MUTED, flow)
            f == null -> Gauge.resting(context, canvas, w, h, e, Kit.INK, Kit.MUTED, flow)
            else -> Gauge.words(context, canvas, 0f, 0f, w, h, e, f, Kit.INK, Kit.MUTED)
        }
    }
}
