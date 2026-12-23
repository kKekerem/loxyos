/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.window

import android.graphics.RectF
import com.loxy.common.LoxyKeys
import com.loxy.drawing.Springs.clamp
import com.loxy.drawing.Springs.lerp
import com.loxy.drawing.Springs.smooth
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** One moment of an app opening or closing: the window, its icon, and what lies behind them. */
class WindowFrame {
    /** What is seen of the window, in pixels of the screen. */
    @JvmField val window = RectF()
    @JvmField var radius = 0f
    @JvmField var alpha = 1f

    /** The app's icon over the window; with [rides] false it stays in its place on the home screen. */
    @JvmField var icon = 0f
    @JvmField var rides = true

    /** The home screen: its size around the middle of the screen, how far it is pushed aside, how much of it is seen. */
    @JvmField var home = 1f
    @JvmField var homeX = 0f
    @JvmField var homeY = 0f
    @JvmField var homeAlpha = 1f

    /** Black over the home screen. */
    @JvmField var dim = 0f

    /** Size of the wallpaper around the middle of the screen, never below 1. */
    @JvmField var wall = 1f

    /** How far in front of the home screen the app is, 0..1. */
    @JvmField var front = 0f

    /** Scale of the app's picture ([w] x [h] pixels at rest) that fills [window]. */
    fun scale(w: Float, h: Float) = max(window.width() / w, window.height() / h)

    /**
     * Size of the picture when it has an app icon of [mark] pixels in its middle: the icon on the home screen, [side]
     * pixels wide, and this one are the same size at first, so one icon is seen and not two.
     */
    fun scale(w: Float, h: Float, side: Float, mark: Float): Float {
        val fit = scale(w, h)
        if (!rides || mark <= 0f || w <= side) return fit
        return max(fit, lerp(side / mark, 1f, clamp((window.width() - side) / (w - side))))
    }

    internal fun reset() {
        alpha = 1f
        icon = 0f
        rides = true
        home = 1f
        homeX = 0f
        homeY = 0f
        homeAlpha = 1f
        dim = 0f
        wall = 1f
        front = 0f
    }
}

/**
 * Items 309, 317.1, 317.2: how an app opens out of its icon and goes back into it, ten ways each. Everything on the screen
 * comes from one plan, so the window, its icon, the home screen and the wallpaper cannot drift apart, and the choice page
 * shows the very motion the launcher plays.
 */
class WindowPlan(@JvmField val style: Int, private val tuning: WindowTuning, private val opening: Boolean) {
    private val move = if (opening) tuning.move else tuning.move.times(1f, tuning.move.damping - HOMEWARD_MOVE)
    private val size = if (opening) tuning.size else tuning.size.times(1f, tuning.size.damping - HOMEWARD_SIZE)

    @JvmField val x: Curve
    @JvmField val y: Curve
    @JvmField val wide: Curve
    @JvmField val high: Curve
    private val back = Curve(size.stiffness, max(size.damping, 0.9f))

    init {
        when (style) {
            ARC -> {
                x = move.times(0.40f, 1f)
                y = move.times(1.7f, 0.92f)
                wide = size
                high = size.times(0.85f)
            }
            ELASTIC -> {
                x = move.times(1.1f, if (opening) 0.8f else 0.60f)
                y = move.times(1.1f, if (opening) 0.8f else 0.56f)
                wide = size.times(1.15f, 0.62f)
                high = size.times(0.8f, 0.58f)
            }
            DROP -> {
                x = move.times(0.9f)
                y = move
                wide = size.times(0.62f, 0.9f)
                high = size.times(1.9f, 0.95f)
            }
            PLAIN -> {
                x = move.times(1.5f, 1f)
                y = x
                wide = size.times(1.5f, 1f)
                high = wide
            }
            DIVE -> {
                x = move.times(0.85f, 1f)
                y = x
                wide = size.times(0.75f, 1f)
                high = wide
            }
            SHEET, SIDE -> {
                x = move.times(1.05f, max(move.damping, 0.94f))
                y = x
                wide = x
                high = x
            }
            else -> {
                x = move
                y = move
                wide = size.times(1.12f)
                high = size.times(0.86f)
            }
        }
    }

    /** Seconds until nothing moves that could be seen. */
    @JvmField val length = maxOf(x.rest(REST), y.rest(REST), max(wide.rest(REST), high.rest(REST))).coerceIn(0.2f, 1.2f)
    private val endX = x.at(length)
    private val endY = y.at(length)
    private val endWide = wide.at(length)
    private val endHigh = high.at(length)
    private val endBack = back.at(length)

    /** The spring a closing window shrinks with; [shape] makes width and height of it. */
    val sizeSpring get() = size

    /** The window does not come out of its icon. */
    val apart get() = style == CENTRE || style == SHEET || style == SIDE

    /** The app is opening since [t] seconds: from [icon] (its shape has the radius [iconRadius]) to the whole [screen]. */
    fun open(t: Float, icon: RectF, iconRadius: Float, screen: RectF, screenRadius: Float, out: WindowFrame) {
        out.reset()
        val px = if (t >= length) 1f else x.at(t) / endX
        val py = if (t >= length) 1f else y.at(t) / endY
        val pw = if (t >= length) 1f else wide.at(t) / endWide
        val ph = if (t >= length) 1f else high.at(t) / endHigh
        val pb = if (t >= length) 1f else back.at(t) / endBack
        val r = out.window
        val start = screenRadius + (iconRadius - screenRadius) * tuning.corner
        when (style) {
            SHEET -> {
                r.set(screen)
                r.offset(0f, (1f - py) * screen.height())
                out.radius = screenRadius
                out.rides = false
                out.icon = 1f
                out.homeY = -0.03f * screen.height() * pb
            }
            SIDE -> {
                val from = if (icon.centerX() < screen.centerX()) -1f else 1f
                r.set(screen)
                r.offset(from * (1f - px) * screen.width(), 0f)
                out.radius = screenRadius
                out.rides = false
                out.icon = 1f
                out.homeX = -from * BEHIND * screen.width() * px
            }
            CENTRE -> {
                val side = screen.width() * SEED
                place(r, screen.centerX(), screen.centerY(), grow(side, screen.width(), pw), grow(side, screen.height(), ph))
                out.radius = lerp(side / 2f, screenRadius, clamp(min(pw, ph)))
                out.alpha = smooth(0f, 0.16f, pw)
                out.rides = false
                out.icon = 1f - smooth(0f, 0.3f, pw)
            }
            else -> {
                place(r, lerp(icon.centerX(), screen.centerX(), px), lerp(icon.centerY(), screen.centerY(), py),
                    grow(icon.width(), screen.width(), pw), grow(icon.height(), screen.height(), ph))
                out.radius = lerp(start, screenRadius, clamp(if (style == DROP) pw else min(pw, ph)))
                out.icon = 1f - smooth(0.02f, 0.30f, max(pw, ph))
                if (style == DIVE) into(icon, screen, r, out)
            }
        }
        round(out)
        behind(pb, out)
    }

    /**
     * The app goes home since [t] seconds: from [from], where the finger left it, into [icon]; [vx], [vy] = the finger's
     * speed in pixels a second.
     */
    fun close(
        t: Float, from: RectF, fromRadius: Float, vx: Float, vy: Float, icon: RectF, iconRadius: Float, screen: RectF, out: WindowFrame,
    ) {
        target(icon, screen, goal)
        val p = min(1f, size.at(t))
        shape(p, both)
        val w = lerp(from.width(), goal.width(), both[0])
        val h = lerp(from.height(), goal.height(), both[1])
        place(out.window, x.from(t, from.centerX(), goal.centerX(), vx), y.from(t, from.centerY(), goal.centerY(), vy), w, h)
        land(p, fromRadius, icon, iconRadius, screen, out)
    }

    private val goal = RectF()
    private val both = FloatArray(2)

    /** Where a closing window goes. */
    fun target(icon: RectF, screen: RectF, out: RectF) {
        when (style) {
            CENTRE -> place(out, screen.centerX(), screen.centerY(), screen.width() * 0.5f, screen.height() * 0.5f)
            SHEET -> {
                out.set(screen)
                out.offset(0f, screen.height() * 1.02f)
            }
            SIDE -> {
                out.set(screen)
                out.offset((if (icon.centerX() < screen.centerX()) -1.02f else 1.02f) * screen.width(), 0f)
            }
            else -> out.set(icon)
        }
    }

    /** How far the width and the height are when the window is [p] of the way: one leads, the other follows. */
    fun shape(p: Float, out: FloatArray) {
        val q = 1f - clamp(p)
        when (style) {
            DROP -> {
                out[0] = 1f - q.pow(2.1f)
                out[1] = clamp(p).pow(1.35f)
            }
            PLAIN, DIVE, CENTRE, SHEET, SIDE -> {
                out[0] = 1f - q
                out[1] = 1f - q
            }
            else -> {
                out[0] = 1f - q
                out[1] = 1f - q.pow(1.35f)
            }
        }
    }

    /** What goes with a closing window that is [p] of the way home; its springs have set [WindowFrame.window] already. */
    fun land(p: Float, fromRadius: Float, icon: RectF, iconRadius: Float, screen: RectF, out: WindowFrame) {
        out.reset()
        behind(1f - p, out)
        if (!apart) goOn(p, out)
        if (!apart && (style != DIVE || kept != null)) {
            // the home screen is still coming forward, and the icon with it: the window aims at where the icon is now
            val q = clamp(p)
            val near = (out.home - 1f) * q
            out.window.offset((icon.centerX() - screen.centerX()) * near + out.homeX * q, (icon.centerY() - screen.centerY()) * near + out.homeY * q)
        }
        when (style) {
            CENTRE -> {
                out.radius = fromRadius
                out.alpha = 1f - smooth(0.25f, 0.85f, p)
                out.rides = false
            }
            SHEET -> {
                out.radius = fromRadius
                out.rides = false
                out.homeY = -0.03f * screen.height() * (1f - p)
            }
            SIDE -> {
                out.radius = fromRadius
                out.rides = false
                val to = if (icon.centerX() < screen.centerX()) -1f else 1f
                out.homeX = -to * BEHIND * screen.width() * (1f - p)
            }
            else -> {
                out.radius = lerp(fromRadius, iconRadius, clamp(p))
                out.icon = smooth(if (style == DROP) 0.45f else 0.55f, 0.92f, p)
                out.alpha = 1f - smooth(0.80f, 0.99f, p)
                if (style == DIVE && kept == null) into(icon, screen, out.window, out)
            }
        }
        // under the finger only the wallpaper is seen; the home screen comes back once the window is let go
        if (kept != null) out.homeAlpha = 1f else if (style != DIVE) out.homeAlpha = smooth(0f, 0.30f, p)
        if (apart) goOn(p, out)
        round(out)
    }

    private var kept: WindowFrame? = null

    /** The home screen was seen already when the app was let go (the back gesture): it goes on from where [last] shows it. */
    fun carry(last: WindowFrame) {
        kept = WindowFrame().apply {
            home = last.home
            homeX = last.homeX
            homeY = last.homeY
            dim = last.dim
        }
    }

    private fun goOn(p: Float, out: WindowFrame) {
        val from = kept ?: return
        val a = 1f - smooth(0f, 0.75f, p)
        out.home = lerp(out.home, from.home, a)
        out.homeX = lerp(out.homeX, from.homeX, a)
        out.homeY = lerp(out.homeY, from.homeY, a)
        out.dim = lerp(out.dim, from.dim, a)
    }

    /** The home screen, the shade over it and the wallpaper, with the app [q] of the way in front. */
    private fun behind(q: Float, out: WindowFrame) {
        val a = clamp(q)
        out.front = a
        out.wall = lerp(1f, tuning.wall, a)
        when (style) {
            DEPTH -> {
                out.home = lerp(1f, tuning.home * DEEP, a)
                out.dim = 0.5f * a
            }
            ELASTIC -> {
                out.home = lerp(1f, tuning.home, q)
                out.dim = 0.25f * a
            }
            PLAIN -> out.dim = 0.12f * a
            SIDE -> out.dim = 0.35f * a
            DIVE -> Unit
            else -> {
                out.home = lerp(1f, tuning.home, a)
                out.dim = 0.25f * a
            }
        }
    }

    /** The eye flies into the icon: the home screen grows with the window that comes out of it. */
    private fun into(icon: RectF, screen: RectF, w: RectF, out: WindowFrame) {
        val s = max(1f, w.width() / icon.width())
        out.home = s
        out.homeX = w.centerX() - (screen.centerX() + (icon.centerX() - screen.centerX()) * s)
        out.homeY = w.centerY() - (screen.centerY() + (icon.centerY() - screen.centerY()) * s)
        out.homeAlpha = 1f - smooth(1.6f, 3.6f, s)
    }

    /** From [a] to [b]; what swings past the end shows only as a hint of it. */
    private fun grow(a: Float, b: Float, p: Float) = if (p <= 1f) lerp(a, b, p) else b * (1f + (p - 1f) * PAST)

    private fun place(r: RectF, cx: Float, cy: Float, w: Float, h: Float) = r.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)

    private fun round(o: WindowFrame) {
        o.radius = min(o.radius, min(o.window.width(), o.window.height()) / 2f)
    }

    companion object {
        const val ICON = 0
        const val ARC = 1
        const val ELASTIC = 2
        const val DEPTH = 3
        const val CENTRE = 4
        const val SHEET = 5
        const val SIDE = 6
        const val DROP = 7
        const val PLAIN = 8
        const val DIVE = 9

        private const val REST = 0.003f
        private const val HOMEWARD_MOVE = 0.15f
        private const val HOMEWARD_SIZE = 0.08f
        private const val PAST = 0.35f
        private const val BEHIND = 0.28f
        private const val SEED = 0.34f
        private const val DEEP = 0.85f

        /** The way chosen in Loxy UI; [values] reads a setting. */
        @JvmStatic
        fun of(values: (String) -> String?, opening: Boolean): WindowPlan {
            val style = values(if (opening) LoxyKeys.MOTION_APP_OPEN else LoxyKeys.MOTION_APP_CLOSE)?.trim()?.toIntOrNull() ?: ICON
            return WindowPlan(if (style in ICON..DIVE) style else ICON, WindowTuning(values), opening)
        }
    }
}
