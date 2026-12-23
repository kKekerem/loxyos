/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.loxy.statusbar

import android.view.View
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
 * An island opened so far that nothing fits beside it hides what is under it instead of squeezing it.
 */
object LoxyIslandRoom : LoxyPrefs.Listener {
    /** The least width beside the island that still shows something whole: a clock. */
    private const val SIDE_DP = 58f

    private var half by mutableIntStateOf(0)
    private var bottom by mutableIntStateOf(0)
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
    private fun covers(barWidth: Int, density: Float) = barWidth > 0 && half > barWidth / 2 - SIDE_DP * density

    /** Keeps [bar] beside the island: [relayout] measures its gap again; [content] fades while the island covers it. */
    @JvmStatic
    fun follow(bar: View, content: View, relayout: Runnable) {
        watch()
        val b = Bar(bar, content, relayout)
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
        val before = half
        read()
        for (b in bars.toList()) b.refresh(half != before)
    }

    private fun read() {
        val v = LoxyPrefs.getString(LoxyKeys.ISLAND_ROOM, "").split(",")
        half = v.getOrNull(0)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        bottom = v.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
    }

    private class Bar(private val bar: View, private val content: View, private val relayout: Runnable) :
        View.OnAttachStateChangeListener {
        private var hidden = false
        private val alpha =
            LoxySpringValue(1f, floatArrayOf(520f, 1f)) { v, _, _ -> content.transitionAlpha = v.coerceIn(0f, 1f) }

        fun refresh(widthChanged: Boolean) {
            if (!bar.isAttachedToWindow || bar.display?.displayId != 0) return
            if (widthChanged) {
                relayout.run()
                bar.requestLayout()
            }
            val h = covers(bar.rootView.width, bar.resources.displayMetrics.density)
            if (h != hidden) {
                hidden = h
                alpha.animateTo(if (h) 0f else 1f)
            }
        }

        override fun onViewAttachedToWindow(v: View) {
            bars.add(this)
            refresh(true)
        }

        override fun onViewDetachedFromWindow(v: View) {
            bars.remove(this)
            alpha.stop()
            hidden = false
            alpha.snapTo(1f)
        }
    }
}
