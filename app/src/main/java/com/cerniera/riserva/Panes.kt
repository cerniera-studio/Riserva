package com.cerniera.riserva

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.LinearLayout
import com.cerniera.kit.Kit
import com.cerniera.kit.Screen
import com.cerniera.kit.px

/**
 * Riserva in every shape of the phone, as in Sveglia, Solco and Fold Motion. Upright on the cover:
 * one column, the gauge first, with Power saving held at the foot under the thumb. Anywhere wider (the
 * cover turned, the main screen either way round): the gauge keeps a pane of its own, fitted to the
 * height, and the page, Battery use or Settings stands beside it (Job 56, 2 Jan 2027).
 */
class Panes(private val a: Activity, val screen: Screen) {
    val wide: Boolean = a.resources.configuration.let { it.screenWidthDp > it.screenHeightDp || it.smallestScreenWidthDp >= 600 }

    val lead = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }

    /** The height in px a page really has, between the bars. */
    val height: Int = a.windowManager.currentWindowMetrics.let { m ->
        val b = m.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        m.bounds.height() - b.top - b.bottom
    }
    /** The width in px the page's own column has, inside its margins. */
    val column: Int = a.windowManager.currentWindowMetrics.let { m ->
        val b = m.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val w = m.bounds.width() - b.left - b.right
        minOf(if (wide) w / 2 else w, a.px(620)) - a.px(40)
    }

    /** Call once the lead is added, before the rest: returns the Activity's content. [foot] stays put below the one column. */
    fun build(foot: View? = null): View {
        val row = LinearLayout(a).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setBackgroundColor(Kit.GROUND)
            // The panes keep clear of the bars and the camera on every side
            setOnApplyWindowInsetsListener { v, i ->
                val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(b.left, b.top, b.right, b.bottom)
                WindowInsets.CONSUMED
            }
        }
        if (!wide) {
            row.addView(screen.root, LinearLayout.LayoutParams(-1, 0, 1f))
            foot?.let { row.addView(it, LinearLayout.LayoutParams(-1, -2).apply { setMargins(a.px(20), a.px(8), a.px(20), a.px(12)) }) }
            return row
        }
        lead.setPadding(a.px(24), a.px(20), a.px(8), a.px(20))
        row.addView(lead, LinearLayout.LayoutParams(0, -1, 1f))
        row.addView(screen.root, LinearLayout.LayoutParams(0, -1, 1f))
        return row
    }

    /**
     * Records where the parts that must be in view at rest ended up, for the shapes test. Written to
     * files/layout.json once laid out; boxes are in window coordinates, origin is where the view starts.
     */
    fun record(root: View, parts: Map<String, View?>) {
        root.viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                if (root.height <= 0) return
                fun box(v: View): String { val p = IntArray(2); v.getLocationInWindow(p); return "[${p[0]}, ${p[1]}, ${p[0] + v.width}, ${p[1] + v.height}]" }
                val inset = root.rootWindowInsets?.getInsets(WindowInsets.Type.systemBars())
                val o = IntArray(2).also { root.getLocationInWindow(it) }
                val boxes = parts.entries.filter { it.value != null && it.value!!.height > 0 }.joinToString(", ") { "\"${it.key}\": ${box(it.value!!)}" }
                val turn = a.display?.rotation ?: 0
                val json = "{\"wide\": $wide, \"rotation\": $turn, \"origin\": [${o[0]}, ${o[1]}], \"view\": [${root.width}, ${root.height}], \"window\": ${a.windowManager.currentWindowMetrics.bounds.height()}, " +
                    "\"insets\": [${inset?.left ?: 0}, ${inset?.top ?: 0}, ${inset?.right ?: 0}, ${inset?.bottom ?: 0}], \"parts\": {$boxes}}"
                runCatching { java.io.File(a.filesDir, "layout.json").writeText(json) }
            }
        })
    }
}
