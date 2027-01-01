/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy

import android.animation.ValueAnimator
import android.view.View
import android.view.animation.LinearInterpolator // parca: yalnız saat, hareket yayın
import com.android.launcher3.LauncherAnimUtils.VIEW_TRANSLATE_X
import com.android.launcher3.LauncherAnimUtils.VIEW_TRANSLATE_Y
import com.android.launcher3.dragndrop.DragView
import com.loxy.drawing.Springs.clamp
import com.loxy.drawing.window.Curve
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Item 338.3: what the hand lets go of keeps the hand's speed and swings into its place on a spring; near or far, no
 * fixed time. What is let go over a target (a folder, "Kaldır") is drawn into it, without a swing.
 */
object LoxyDrop {
    private val LANDS = Curve(330f, 0.80f)
    private val SWALLOWED = Curve(620f, 1f)

    /** Let go faster than this it is still caught: it must not fly over half the screen. */
    private const val FASTEST = 3200f
    private const val STEP = 0.008f
    private const val LONGEST = 1.2f

    /** [anchor]: the pages; while they still scroll, the place moves with them. */
    @JvmStatic
    fun into(view: DragView, toX: Float, toY: Float, alpha: Float, scaleX: Float, scaleY: Float, anchor: View?): ValueAnimator { // parca: yalnız saat, hareket yayın
        val swallowed = alpha < 1f || scaleX < 0.5f
        val curve = if (swallowed) SWALLOWED else LANDS
        val x0 = VIEW_TRANSLATE_X.get(view)
        val y0 = VIEW_TRANSLATE_Y.get(view)
        val sx0 = view.scaleX
        val sy0 = view.scaleY
        val a0 = view.alpha
        val v = FloatArray(2)
        if (!swallowed) view.getLoxyVelocity(v)
        val fast = hypot(v[0], v[1])
        if (fast > FASTEST) {
            v[0] *= FASTEST / fast
            v[1] *= FASTEST / fast
        }
        val scroll = anchor?.scrollX ?: 0

        // until all of it is within half a pixel of its place
        val size = maxOf(1f, view.measuredWidth / 2f)
        var last = 0.1f
        var t = 0f
        while (t < LONGEST) {
            val off = maxOf(
                abs(curve.from(t, x0, toX, v[0]) - toX),
                abs(curve.from(t, y0, toY, v[1]) - toY),
                abs(curve.from(t, sx0, scaleX, 0f) - scaleX) * size,
            )
            if (off > 0.5f) last = t
            t += STEP
        }
        val length = last + STEP

        return ValueAnimator.ofFloat(0f, length).apply { // parca: yalnız saat, hareket yayın
            // only the clock: where things are is the spring's, whatever moment the frame comes at
            interpolator = LinearInterpolator() // parca: yalnız saat, hareket yayın
            duration = (length * 1000f).toLong()
            addUpdateListener {
                val at = it.animatedValue as Float
                val end = at >= length
                val moved = if (anchor != null) anchor.scaleX * (scroll - anchor.scrollX) else 0f
                VIEW_TRANSLATE_X.set(view, (if (end) toX else curve.from(at, x0, toX, v[0])) + moved)
                VIEW_TRANSLATE_Y.set(view, if (end) toY else curve.from(at, y0, toY, v[1]))
                view.scaleX = if (end) scaleX else maxOf(0f, curve.from(at, sx0, scaleX, 0f))
                view.scaleY = if (end) scaleY else maxOf(0f, curve.from(at, sy0, scaleY, 0f))
                view.alpha = if (end) alpha else clamp(curve.from(at, a0, alpha, 0f))
            }
        }
    }
}
