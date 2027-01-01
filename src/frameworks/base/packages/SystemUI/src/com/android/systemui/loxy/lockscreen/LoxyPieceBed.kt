/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.loxy.lockscreen

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import com.android.systemui.loxy.LoxyMaterials
import com.android.systemui.loxy.LoxySquircleDrawable
import com.android.systemui.loxy.LoxyTheme
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyCanvasRenderer
import com.loxy.drawing.lock.LockParts
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Item 399: the system's glass under the small pieces and the matrices of the lock screen, one pane each, below the view
 * that writes on them ([LoxyCanvasView]). A pane goes with its piece on the way to the AOD and goes out there. Its kind
 * is what the user chose for "widget" in Loxy UI; where that is no glass, the pane is a card.
 */
@SuppressLint("ViewConstructor")
class LoxyPieceBed(context: Context, private val parts: LockParts) : ViewGroup(context) {
    private class Pane(context: Context) : View(context) {
        val shape = LoxySquircleDrawable(LoxyTheme.card(context), 0f)
        var used = false

        init {
            background = shape
            shape.systemGlass = LoxyMaterials.systemGlass(this, PLACE)
        }

        override fun hasOverlappingRendering() = false
    }

    private val panes = HashMap<String, Pane>()
    private val box = RectF()

    /** The panes stay where [place] put them. */
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (p in panes.values) p.layout(p.left, p.top, p.right, p.bottom)
    }

    /** [turn]: 0 the lock screen .. 1 the AOD; [there]: how much of the lock screen is there at all. */
    fun place(layout: LoxyCanvasLayout?, area: Rect, turn: Float, there: Float) {
        for (p in panes.values) p.used = false
        if (layout != null && there > 0.004f && turn < 0.996f && !area.isEmpty) {
            LoxyCanvasRenderer.places(layout, area, turn.coerceIn(0f, 1f)) { e, cells, alpha ->
                if (parts.draws(e) && parts.glass(e)) put(e, cells, alpha * there)
            }
        }
        val gone = panes.values.iterator()
        while (gone.hasNext()) {
            val p = gone.next()
            if (p.used) continue
            // a piece the user took away takes its glass with it
            if (layout != null && layout.canvas(LoxyCanvasLayout.LOCK).none { panes[it.id] === p }) {
                gone.remove()
                removeView(p)
            } else if (p.visibility != INVISIBLE) p.visibility = INVISIBLE
        }
    }

    private fun put(e: LoxyCanvasLayout.Element, cells: RectF, alpha: Float) {
        val p = panes.getOrPut(e.id) { Pane(context).also { addView(it) } }
        parts.body(e, cells, resources.displayMetrics.density, box)
        val l = box.left.roundToInt()
        val t = box.top.roundToInt()
        val r = box.right.roundToInt()
        val b = box.bottom.roundToInt()
        if (r - l != p.width || b - t != p.height) p.shape.setRadius(min(r - l, b - t) / 2f)
        if (l != p.left || t != p.top || r != p.right || b != p.bottom) p.layout(l, t, r, b)
        if (abs(p.alpha - alpha) > 0.002f) p.alpha = alpha
        if (p.visibility != VISIBLE) p.visibility = VISIBLE
        p.used = true
    }

    private companion object {
        const val PLACE = "widget"
    }
}
