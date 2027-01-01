/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.charging

import android.content.Context
import android.graphics.Canvas
import android.view.View
import com.loxy.common.LoxySpringValue
import com.loxy.drawing.charge.ChargePainter

/**
 * A low glow at the charging port for as long as a charger is plugged in (user decision 23 Oct): what is left of the
 * charging animation's energy ([ChargePainter.ember]). It lives in its own short, untouchable window at the bottom of
 * the screen and comes and goes with a spring.
 */
class LoxyChargeGlowView(context: Context, private val portX: Float) : View(context) {

    private val density = resources.displayMetrics.density
    private val painter = ChargePainter()
    private var onHidden: Runnable? = null
    private val alphaSpring =
        LoxySpringValue(0f, floatArrayOf(120f, 1.0f)) { value, _, settled ->
            invalidate()
            if (settled && value < 0.01f) {
                onHidden?.run()
                onHidden = null
            }
        }

    fun show() {
        onHidden = null
        alphaSpring.animateTo(1f)
    }

    /** Fades out, then runs [whenHidden] (the caller removes the window). */
    fun hide(whenHidden: Runnable) {
        onHidden = whenHidden
        alphaSpring.animateTo(0f)
    }

    override fun onDraw(canvas: Canvas) {
        val a = alphaSpring.value().coerceIn(0f, 1f)
        if (a < 0.005f) return
        painter.ember(canvas, width.toFloat(), height.toFloat(), density, portX, a)
    }

    override fun onDetachedFromWindow() {
        alphaSpring.stop()
        super.onDetachedFromWindow()
    }

    companion object {
        /** Height of the glow window, in dp. */
        const val HEIGHT_DP = 80
    }
}
