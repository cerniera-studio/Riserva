package com.cerniera.riserva

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import com.cerniera.kit.Kit
import com.cerniera.kit.pressable
import com.cerniera.kit.px
import com.cerniera.kit.rounded
import com.cerniera.kit.text
import com.cerniera.kit.withAlpha

/** Apps' names, as the launcher shows them. Null for Riserva itself and for anything without an icon to open. */
object AppNames {
    private val known = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun of(c: Context, app: String): String? {
        if (app == c.packageName) return null
        known[app]?.let { return it }
        val pm = c.packageManager
        return runCatching {
            pm.getLaunchIntentForPackage(app) ?: return null
            pm.getApplicationLabel(pm.getApplicationInfo(app, 0)).toString()
        }.getOrNull()?.also { known[app] = it }
    }
}

/**
 * The trip computer (Consumo, 23 Dec 2026): how long the charge would last in each app on the screen being
 * held ([seat]; Job 56, 2 Jan 2027), costliest first. Each row is a small tank of its own, filled to its hours.
 * A row under the finger runs the big tank down to where that app would leave it.
 *
 * On the page it is the three costliest and the cheapest, and nothing else. [full], on Battery use, lists
 * every app known there, with that screen's usual cut across them as one line.
 */
class AppList(c: Context, private val seat: Seat, private val full: Boolean, private val touched: (AppUse?) -> Unit) : LinearLayout(c) {
    private val rows = ArrayList<Line>()
    private var chosen: String? = null
    private var widest = 0f
    /** A touched app's answer, where the gauge's own sentence isn't on the page to give it. */
    var answer: String? = null
        set(v) { field = v; note() }
    private var usually = ""
    private val under = c.text("", 13f, Kit.MUTED).apply { minLines = 2; setPadding(0, c.px(2), 0, c.px(4)) }

    init {
        orientation = VERTICAL
        addView(LinearLayout(c).apply {
            orientation = HORIZONTAL; gravity = android.view.Gravity.BOTTOM
            addView(c.text("Time left in each app", 16f, Kit.INK, 450), LayoutParams(0, -2, 1f))
            addView(c.text(if (seat == Seat.MAIN) "main screen" else "cover", 13f, Kit.MUTED))
            setPadding(0, 0, 0, c.px(4))
        })
        if (full) addView(under, LayoutParams(-1, -2))
    }

    private fun note() { under.text = answer ?: usually; under.setTextColor(if (answer != null) Kit.INK else Kit.MUTED) }

    private fun list(e: Estimate) = if (full) Consumo.known(e.apps, seat).take(MOST) else Consumo.rows(e.apps, seat)

    /** The figures as they are this minute; the rows themselves only change with the page. */
    fun show(e: Estimate) {
        val list = list(e)
        if (rows.map { it.use.app } != list.map { it.app }) {
            rows.forEach(::removeView); rows.clear()
            list.forEach { u -> rows += Line(u).also { addView(it, LayoutParams(-1, -2)) } }
        }
        val usual = if (seat == Seat.MAIN) e.hoursMain else e.hoursCover
        val hours = list.map { e.level / it.perHour!! }
        val most = maxOf(hours.maxOrNull() ?: 1f, usual ?: 0f).coerceAtLeast(0.01f)
        usually = "From the charge you have now." + (usual?.let { " The line marks your usual ${hm(it)}." } ?: "")
        note()
        widest = Paint(Paint.ANTI_ALIAS_FLAG).run { typeface = Kit.display(context); textSize = 20 * resources.displayMetrics.scaledDensity; hours.maxOfOrNull { measureText(hm(it)) } ?: 0f }
        // On the charger there is nothing to run down, so a row isn't a button
        rows.forEachIndexed { i, r -> r.set(list[i], hours[i], hours[i] / most, usual?.let { it / most }, e.fill == null) }
    }

    /** The rows fill in once, one after another, as Riserva opens: the tank and its figures are seen first. */
    fun settle() = rows.forEachIndexed { i, r -> r.pour(520L + i * 70L) }

    fun choose(app: String?) { chosen = app; rows.forEach { it.lit = it.use.app == app } }

    private inner class Line(var use: AppUse) : View(context) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()
        private val sp = resources.displayMetrics.scaledDensity
        private var hours = 0f; private var part = 0f; private var usual: Float? = null
        private var filled = 1f
        private var pouring: ValueAnimator? = null
        var lit = false
            set(v) { if (field != v) { field = v; isSelected = v; invalidate() } }

        init {
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                touched(if (chosen == use.app) null else use)
            }
            pressable()
        }

        fun set(u: AppUse, h: Float, of: Float, line: Float?, live: Boolean) {
            use = u; hours = h; part = of; usual = line; isClickable = live; isEnabled = live
            contentDescription = "${u.name}, ${hm(h)} on the ${if (seat == Seat.MAIN) "main screen" else "cover"}." + if (live) " Shows where it would leave the tank" else ""
            invalidate()
        }

        fun pour(after: Long) {
            if (!ValueAnimator.areAnimatorsEnabled()) return
            filled = 0f
            pouring = ValueAnimator.ofFloat(0f, 1f).apply { startDelay = after; duration = 760; interpolator = Kit.ease
                addUpdateListener { filled = it.animatedValue as Float; invalidate() } }
            if (isAttachedToWindow) pouring?.start()
        }
        override fun onAttachedToWindow() { super.onAttachedToWindow(); pouring?.let { if (!it.isStarted) it.start() } }
        override fun onDetachedFromWindow() { super.onDetachedFromWindow(); pouring?.cancel(); pouring = null; filled = 1f }

        // One line to a row, and still a finger high
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), maxOf(context.px(48), (28 * sp).toInt()))

        override fun onDraw(cv: Canvas) {
            val w = width.toFloat(); val mid = height / 2f; val bar = context.px(7).toFloat()
            // The hours, in the figures' own face; the name takes its column, made smaller rather than cut
            p.shader = null; p.style = Paint.Style.FILL; p.letterSpacing = 0f
            p.typeface = Kit.display(context); p.textSize = 20 * sp; p.textAlign = Paint.Align.RIGHT; p.color = Kit.INK
            cv.drawText(hm(hours), w, mid + 7 * sp, p)
            val room = w * 0.3f
            p.typeface = Kit.sans(context, if (lit) 550 else 450); p.textSize = 15.5f * sp; p.textAlign = Paint.Align.LEFT; p.color = if (lit) Kit.CHAMPAGNE else Kit.INK
            var name = use.name
            val m = p.measureText(name); if (m > room) p.textSize = (p.textSize * room / m).coerceAtLeast(12 * sp)
            // A name too long even at 12 sp ends in an ellipsis at a letter, not under its tank
            if (p.measureText(name) > room) { while (name.length > 1 && p.measureText("$name…") > room) name = name.dropLast(1).trimEnd(); name += "…" }
            cv.drawText(name, 0f, mid + p.textSize * 0.36f, p)
            // Its own small tank: glass, then the liquid
            val x = room + context.px(12); val bw = w - widest - context.px(16) - x
            if (bw < context.px(24)) return
            val top = mid - bar / 2
            r.set(x, top, x + bw, top + bar)
            p.color = withAlpha(Kit.INK, if (lit) 0.14f else 0.08f); cv.drawRoundRect(r, bar / 2, bar / 2, p)
            val end = x + maxOf(bar, bw * part * filled)
            // Dearer than usual by a quarter or more: the family's amber, as on a heavy day. Rosso stays the reserve's own
            val dear = usual?.let { part <= it * 0.8f } == true
            val lo = if (dear) 0xFFB8741F.toInt() else 0xFFB8995F.toInt(); val hi = if (dear) 0xFFF9BE68.toInt() else 0xFFF1DDB2.toInt()
            p.color = 0xFF000000.toInt(); p.shader = LinearGradient(x, 0f, end, 0f, lo, hi, Shader.TileMode.CLAMP)
            r.set(x, top, end, top + bar); cv.drawRoundRect(r, bar / 2, bar / 2, p); p.shader = null
            if (full) usual?.let {
                val at = (x + bw * it).coerceAtMost(x + bw - context.px(1))
                val half = context.px(1).toFloat().coerceAtLeast(1f) * 0.75f
                p.color = withAlpha(Kit.INK, 0.62f); r.set(at - half, top - context.px(5), at + half, top + bar + context.px(5))
                cv.drawRoundRect(r, half, half, p)
            }
        }
    }

    private companion object { const val MOST = 12 }
}
