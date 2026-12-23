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
 * The trip computer (Consumo, 23 Dec 2026): how long the charge would last in each app on the main
 * screen, costliest first. Each row is a small tank of its own, filled to its hours, with the main
 * screen's usual cut across all of them as one line. A row under the finger runs the big tank down to
 * where that app would leave it.
 */
class AppList(c: Context, private val touched: (AppUse?) -> Unit) : LinearLayout(c) {
    private val rows = ArrayList<Line>()
    private var chosen: String? = null

    init {
        // A Kit card's own surface
        orientation = VERTICAL
        background = rounded(Kit.SURFACE, c.px(22).toFloat(), Kit.HAIRLINE, c.px(1))
        clipToOutline = true
        addView(c.text("How long each app would last", 16f, Kit.INK, 450).apply { setPadding(c.px(18), c.px(16), c.px(18), 0) })
        addView(c.text("On the main screen, from the charge you have now", 13f, Kit.MUTED).apply { setPadding(c.px(18), c.px(3), c.px(18), c.px(6)) })
    }
    private val foot = c.text("", 12.5f, Kit.MUTED).apply { setPadding(c.px(18), c.px(4), c.px(18), c.px(16)) }

    /** The figures as they are this minute; the rows themselves only change with the page. */
    fun show(e: Estimate) {
        val list = Consumo.rows(e.apps)
        if (rows.map { it.use.app } != list.map { it.app }) {
            rows.forEach(::removeView); removeView(foot); rows.clear()
            list.forEach { u -> rows += Line(u).also { addView(it, LinearLayout.LayoutParams(-1, -2)) } }
            addView(foot, LinearLayout.LayoutParams(-1, -2))
        }
        val hours = list.map { e.level / it.perHour!! }
        val most = maxOf(hours.maxOrNull() ?: 1f, e.hoursMain ?: 0f)
        foot.text = e.hoursMain?.let { "The line marks your usual ${hm(it)}" } ?: ""
        foot.visibility = if (e.hoursMain == null) INVISIBLE else VISIBLE
        rows.forEachIndexed { i, r -> r.set(list[i], hours[i], hours[i] / most, e.hoursMain?.let { it / most }) }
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
            isClickable = true
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                touched(if (chosen == use.app) null else use)
            }
            pressable()
        }

        fun set(u: AppUse, h: Float, of: Float, line: Float?) {
            use = u; hours = h; part = of; usual = line
            contentDescription = "${u.name}, ${hm(h)} on the main screen. Shows where it would leave the tank"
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

        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), maxOf(context.px(54), (24 * sp + context.px(30)).toInt()))

        override fun onDraw(cv: Canvas) {
            val x = context.px(18).toFloat(); val w = width - 2 * x
            val bar = context.px(8).toFloat()
            val top = height - context.px(10) - bar
            val base = top - context.px(9)
            // The hours, in the figures' own face; the name takes what room is left, made smaller rather than cut
            p.shader = null; p.style = Paint.Style.FILL; p.letterSpacing = 0f
            p.typeface = Kit.display(context); p.textSize = 22 * sp; p.textAlign = Paint.Align.RIGHT; p.color = Kit.INK
            val said = hm(hours)
            cv.drawText(said, x + w, base, p)
            val room = w - p.measureText(said) - context.px(14)
            p.typeface = Kit.sans(context, if (lit) 550 else 450); p.textSize = 15.5f * sp; p.textAlign = Paint.Align.LEFT; p.color = if (lit) Kit.CHAMPAGNE else Kit.INK
            var name = use.name
            val m = p.measureText(name); if (m > room) p.textSize = (p.textSize * room / m).coerceAtLeast(12 * sp)
            // A name too long even at 12 sp ends in an ellipsis at a letter, not under the hours
            if (p.measureText(name) > room) { while (name.length > 1 && p.measureText("$name…") > room) name = name.dropLast(1).trimEnd(); name += "…" }
            cv.drawText(name, x, base, p)
            // Its own small tank: glass, then the liquid with its meniscus
            r.set(x, top, x + w, top + bar)
            p.color = withAlpha(Kit.INK, if (lit) 0.14f else 0.08f); cv.drawRoundRect(r, bar / 2, bar / 2, p)
            val end = x + maxOf(bar, w * part * filled)
            // Dearer than usual by a quarter or more: the family's amber, as on a heavy day. Rosso stays the reserve's own
            val dear = usual?.let { part <= it * 0.8f } == true
            val lo = if (dear) 0xFFB8741F.toInt() else 0xFFB8995F.toInt(); val hi = if (dear) 0xFFF9BE68.toInt() else 0xFFF1DDB2.toInt()
            p.color = 0xFF000000.toInt(); p.shader = LinearGradient(x, 0f, end, 0f, lo, hi, Shader.TileMode.CLAMP)
            r.set(x, top, end, top + bar); cv.drawRoundRect(r, bar / 2, bar / 2, p); p.shader = null
            usual?.let {
                val at = (x + w * it).coerceAtMost(x + w - context.px(1))
                val half = context.px(1).toFloat().coerceAtLeast(1f) * 0.75f
                p.color = withAlpha(Kit.INK, 0.62f); r.set(at - half, top - context.px(3), at + half, top + bar + context.px(3))
                cv.drawRoundRect(r, half, half, p)
            }
        }
    }
}
