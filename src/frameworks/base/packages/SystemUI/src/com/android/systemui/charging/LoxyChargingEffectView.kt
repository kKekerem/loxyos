/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.charging

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.view.Choreographer
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import com.loxy.common.LoxyCam
import com.loxy.drawing.charge.ChargePainter
import com.loxy.drawing.charge.ChargeSetup
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The charging animation in its full screen trusted overlay (items 317.8, 317.9). What is drawn is [ChargePainter]'s,
 * the same as on the choice page in Settings; this view only runs its clock. [ChargePainter.CRYSTAL] is the system's
 * glass itself: a clear lens that opens at the port and runs over the screen, bending what it passes.
 */
class LoxyChargingEffectView(context: Context) : FrameLayout(context), Choreographer.FrameCallback {

    private val density = resources.displayMetrics.density
    private val painter = ChargePainter()
    private val setup = ChargeSetup()
    private var lens: View? = null
    private var radius = 0f
    private var time = 0f
    private var lastFrame = 0L
    private var running = false
    private var finished: Runnable? = null

    init {
        setWillNotDraw(false)
        clipChildren = false
    }

    fun start(setup: ChargeSetup, onFinished: Runnable) {
        with(this.setup) {
            mode = setup.mode
            locked = setup.locked
            onLight = setup.onLight
            portX = setup.portX
            portY = setup.portY
            reach = setup.reach
            level = setup.level
            barEnd = setup.barEnd
            barMiddle = setup.barMiddle
            barHeight = setup.barHeight
            camera.set(setup.camera)
            notch = setup.notch
            watts = 0f
        }
        finished = onFinished
        time = 0f
        lastFrame = 0L
        if (setup.mode == ChargePainter.CRYSTAL) addLens()
        running = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    /** The power the charger really gives, once it has been measured. */
    fun setWatts(watts: Float) {
        if (watts < 0.5f || setup.watts > 0f) return
        setup.watts = watts
        setup.wattsAt = time
    }

    private fun addLens() {
        val v = View(context)
        v.outlineProvider =
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, o: Outline) {
                    val x = view.width * setup.portX
                    val y = view.height * setup.portY
                    o.setRoundRect((x - radius).roundToInt(), (y - radius).roundToInt(), (x + radius).roundToInt(),
                        (y + radius).roundToInt(), radius)
                }
            }
        v.setLoxyGlassKind(LoxyCam.now().kind("sarj"))
        addView(v, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        lens = v
    }

    override fun doFrame(now: Long) {
        if (!running) return
        // a long frame does not make the drops jump
        if (lastFrame != 0L) time += min(1f / 24f, (now - lastFrame) / 1e9f)
        lastFrame = now
        lens?.let {
            radius = ChargePainter.lens(time, height.toFloat())
            it.invalidateOutline()
            // past every corner: nothing of its edge is on the screen any more
            if (radius > height * 1.2f) {
                removeView(it)
                lens = null
            }
        }
        invalidate()
        if (time >= painter.length(setup)) finish() else Choreographer.getInstance().postFrameCallback(this)
    }

    private fun finish() {
        stop()
        finished?.run()
        finished = null
    }

    private fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) = painter.draw(canvas, width.toFloat(), height.toFloat(), density, time, setup)
}
