package com.cerniera.riserva

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.View
import com.cerniera.kit.Kit
import com.cerniera.kit.pressable
import com.cerniera.kit.px

/** The page's two small controls (Job 56, 2 Jan 2027), each a finger wide: the way to Settings, and the way back. */
class Mark(c: Context, private val back: Boolean, said: String, tap: () -> Unit) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    init {
        contentDescription = said
        isClickable = true; isFocusable = true
        setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); tap() }
        pressable()
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.px(if (back) 38 else 48), context.px(48))

    override fun onDraw(cv: Canvas) {
        val m = height / 2f
        p.strokeWidth = context.px(1.8f).toFloat(); p.color = Kit.INK
        if (back) {
            val x = context.px(2).toFloat(); val s = context.px(7.5f).toFloat()
            cv.drawLines(floatArrayOf(x + s, m - s, x, m, x, m, x + s, m + s), p)
            return
        }
        // Two sliders, set apart, their ends on the page's own margin
        val r = width - context.px(2).toFloat(); val l = r - context.px(23); val g = context.px(5).toFloat(); val k = context.px(3.4f).toFloat()
        for ((y, x) in listOf(m - g to l + context.px(8), m + g to r - context.px(8))) {
            cv.drawLine(l, y, x - k, y, p); cv.drawLine(x + k, y, r, y, p); cv.drawCircle(x, y, k, p)
        }
    }
}
