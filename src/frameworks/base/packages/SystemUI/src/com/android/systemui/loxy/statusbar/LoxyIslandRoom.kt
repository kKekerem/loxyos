/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.loxy.statusbar

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.loxy.LoxyPrefs
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxySpringValue
import kotlin.math.max

/**
 * The island is an obstacle like the camera it stands on (items 108, 120). LoxyServices writes how far it reaches
 * ([LoxyKeys.ISLAND_ROOM]: half its width from the camera's middle, then its lower edge, in pixels) each time it heads for a
 * new size; whatever stands beside the camera leaves that much free: the status bar, the lock screen's status bar and
 * the panel's header.
 *
 * An island opened so far that nothing fits beside it hides what is under it instead of squeezing it. The status bar
 * knows its two sides apart (359): a bubble on one side takes nothing from the other. What no longer fits goes in this
 * order: the speed text, the notification and system icons from the island outwards, the clock's seconds; the clock
 * and the battery stay the longest.
 */
object LoxyIslandRoom : LoxyPrefs.Listener {
    /** The least width beside the island that still shows something whole: a clock. */
    private const val SIDE_DP = 58f
    /** The air between the island and what stands beside it. */
    private const val AIR_DP = 4f

    private var half by mutableIntStateOf(0)
    private var bottom by mutableIntStateOf(0)
    private var left = 0
    private var right = 0
    /** The bars on screen; one that leaves its window leaves this too. */
    private val bars = LinkedHashSet<Bar>()
    private var watching = false

    /** How wide the gap in the middle of a bar must be: the camera, or the island on it. */
    @JvmStatic
    fun gap(camera: Int, bar: View): Int = gap(camera, bar.rootView.width, bar.resources.displayMetrics.density)

    fun gap(camera: Int, barWidth: Int, density: Float): Int {
        watch()
        return if (covers(barWidth, density)) camera else max(camera, 2 * half)
    }

    /** Whether the open island takes the place of the bar. */
    private fun covers(barWidth: Int, density: Float) = covers(half, barWidth, density)

    private fun covers(reach: Int, barWidth: Int, density: Float) =
        barWidth > 0 && reach > barWidth / 2 - SIDE_DP * density

    /** Keeps [bar] beside the island: [relayout] measures its gap again; [content] fades while the island covers it. */
    @JvmStatic
    fun follow(bar: View, content: View, relayout: Runnable) = follow(bar, content, null, relayout)

    /** The same for a bar whose two sides, [start] and [end], go on their own. */
    @JvmStatic
    fun follow(bar: View, start: View, end: View?, relayout: Runnable) {
        watch()
        val b = Bar(bar, start, end, relayout)
        bar.addOnAttachStateChangeListener(b)
        if (bar.isAttachedToWindow) b.onViewAttachedToWindow(bar)
    }

    private fun watch() {
        if (watching || LoxyPrefs.context() == null) return
        watching = true
        LoxyPrefs.addListener(this)
        read()
    }

    override fun onLoxySettingChanged(key: String) {
        if (key != LoxyKeys.ISLAND_ROOM) return
        val l = left
        val r = right
        read()
        for (b in bars.toList()) b.refresh(l != left || r != right)
    }

    private fun read() {
        val v = LoxyPrefs.getString(LoxyKeys.ISLAND_ROOM, "").split(",")
        half = v.getOrNull(0)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        bottom = v.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        left = v.getOrNull(2)?.toIntOrNull()?.coerceAtLeast(0) ?: half
        right = v.getOrNull(3)?.toIntOrNull()?.coerceAtLeast(0) ?: half
    }

    /**
     * Lays [row] (start side, [space] in the middle, end side) out around the camera or the island on it: [camera] is
     * the camera's width, its middle the middle of the screen. Returns how much is left for the start side, in pixels.
     */
    @JvmStatic
    fun place(row: ViewGroup, start: View, space: View, end: View, camera: Int): Int {
        watch()
        val width = row.rootView.width
        val density = row.resources.displayMetrics.density
        val lp = space.layoutParams as LinearLayout.LayoutParams
        if (width <= 0) {
            lp.width = max(camera, 2 * half)
            space.layoutParams = lp
            return Int.MAX_VALUE
        }
        val air = (AIR_DP * density).toInt()
        val l = if (covers(left, width, density)) camera / 2 else max(camera / 2, left + air)
        val r = if (covers(right, width, density)) camera / 2 else max(camera / 2, right + air)
        var padL = 0
        var padR = 0
        var v: View? = row
        while (v != null && v !== row.rootView) {
            padL += v.paddingLeft
            padR += v.paddingRight
            v = v.parent as? View
        }
        val roomL = (width / 2 - l - padL).coerceAtLeast(1)
        val roomR = (width / 2 - r - padR).coerceAtLeast(1)
        val rtl = row.layoutDirection == View.LAYOUT_DIRECTION_RTL
        lp.width = l + r
        space.layoutParams = lp
        weigh(start, if (rtl) roomR else roomL)
        weigh(end, if (rtl) roomL else roomR)
        return if (rtl) roomR else roomL
    }

    private fun weigh(side: View, room: Int) {
        val lp = side.layoutParams as LinearLayout.LayoutParams
        if (lp.weight == room.toFloat()) return
        lp.weight = room.toFloat()
        side.layoutParams = lp
    }

    /** What fades while the island lies over it. */
    private class Part(private val view: View) {
        private var hidden = false
        private val alpha =
            LoxySpringValue(1f, floatArrayOf(520f, 1f)) { v, _, _ -> view.transitionAlpha = v.coerceIn(0f, 1f) }

        fun hide(h: Boolean) {
            if (h == hidden) return
            hidden = h
            alpha.animateTo(if (h) 0f else 1f)
        }

        fun show() {
            alpha.stop()
            hidden = false
            alpha.snapTo(1f)
        }
    }

    private class Bar(private val bar: View, start: View, end: View?, private val relayout: Runnable) :
        View.OnAttachStateChangeListener {
        private val start = Part(start)
        private val end = end?.let { Part(it) }

        fun refresh(widthChanged: Boolean) {
            if (!bar.isAttachedToWindow || bar.display?.displayId != 0) return
            if (widthChanged) {
                relayout.run()
                bar.requestLayout()
            }
            val width = bar.rootView.width
            val density = bar.resources.displayMetrics.density
            val e = end
            if (e == null) {
                start.hide(covers(width, density))
                return
            }
            val rtl = bar.layoutDirection == View.LAYOUT_DIRECTION_RTL
            start.hide(covers(if (rtl) right else left, width, density))
            e.hide(covers(if (rtl) left else right, width, density))
        }

        override fun onViewAttachedToWindow(v: View) {
            bars.add(this)
            refresh(true)
        }

        override fun onViewDetachedFromWindow(v: View) {
            bars.remove(this)
            start.show()
            end?.show()
        }
    }
}
