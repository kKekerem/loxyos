/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.loxy.edgelight

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.view.RoundedCorner
import android.view.View
import android.view.WindowInsets
import com.loxy.drawing.edge.EdgeLightPainter
import kotlin.math.max

/** The light along the edge of the screen: a full screen view nothing can touch, drawn by [EdgeLightPainter]. */
class LoxyEdgeLightView(context: Context) : View(context) {
    var style: String = EdgeLightPainter.LINE
    var color: Int = Color.WHITE
    var strokeWidthPx = 0f

    /** Runs once the light is gone. */
    var onHidden: (() -> Unit)? = null

    private val painter = EdgeLightPainter()
    private val unit = context.resources.displayMetrics.density
    private val screen = RectF()
    private var corner = 0f
    private var began = 0L
    private var left = 0L

    init {
        setWillNotDraw(false)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Starts the light; one that is on its way out begins anew. */
    fun show() {
        if (began == 0L || left != 0L) began = -1L
        left = 0L
        postInvalidateOnAnimation()
    }

    /** Sends the light away; [onHidden] follows. */
    fun hide() {
        if (left == 0L) left = -1L
        postInvalidateOnAnimation()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        var radius = 0
        for (corner in RoundedCorner.POSITION_TOP_LEFT..RoundedCorner.POSITION_BOTTOM_LEFT) {
            insets.getRoundedCorner(corner)?.let { radius = max(radius, it.radius) }
        }
        corner = radius.toFloat()
        return super.onApplyWindowInsets(insets)
    }

    override fun onDraw(canvas: Canvas) {
        if (began == 0L) return
        val now = drawingTime
        if (began < 0L) began = now - FRAME
        if (left < 0L) left = now - FRAME
        val off = if (left > 0L) (now - left) / 1000f else -1f
        if (off >= EdgeLightPainter.LEAVING) {
            began = 0L
            left = 0L
            post { if (began == 0L) onHidden?.invoke() }
            return
        }
        screen.set(0f, 0f, width.toFloat(), height.toFloat())
        val round = if (corner > 0f) corner else 0.06f * minOf(width, height)
        painter.draw(canvas, screen, round, strokeWidthPx, unit, style, color, (now - began) / 1000f, off)
        postInvalidateOnAnimation()
    }

    private companion object {
        const val FRAME = 16L
    }
}
