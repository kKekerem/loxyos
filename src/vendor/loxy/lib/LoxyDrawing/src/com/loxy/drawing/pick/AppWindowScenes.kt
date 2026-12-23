/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyKeys
import com.loxy.drawing.Springs.clamp
import com.loxy.drawing.Springs.lerp
import com.loxy.drawing.Springs.smooth
import com.loxy.drawing.window.WindowFrame
import com.loxy.drawing.window.WindowPlan
import com.loxy.drawing.window.WindowTuning

/**
 * An app is tapped, opens, and a swipe from the bottom sends it home. What moves is the launcher's own [WindowPlan];
 * [opening] says which half of it is being chosen, the other half is the one that is set.
 */
class AppWindowScene(private val opening: Boolean) : PhoneScene() {
    override val columns = 4
    override val cellHeight = 150f
    override val cycle = 3.9f
    private val painter = AppWindowPainter()
    private val frame get() = painter.frame
    private val icon = RectF()
    private val held = RectF()
    private var plans = HashMap<Int, WindowPlan>()

    override fun pose(value: String) = if (opening) TAP + 0.13f else LET_GO + 0.13f

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        val chosen = to.toIntOrNull() ?: WindowPlan.ICON
        val other = k.choice(if (opening) LoxyKeys.MOTION_APP_CLOSE else LoxyKeys.MOTION_APP_OPEN, "0").toIntOrNull() ?: 0
        Home.place(s, k, APP, icon)
        val size = icon.width()
        val corner = k.dp(SCREEN_RADIUS)
        // the finger takes the window by its lower edge and lets go of it on the way up
        val pull = smooth(LIFT, LET_GO + 0.08f, t)
        val scale = lerp(1f, 0.70f, pull)
        val y = s.centerY() - s.height() * 0.06f * pull
        held.set(s.centerX() - s.width() * scale / 2f, y - s.height() * scale / 2f, s.centerX() + s.width() * scale / 2f, y + s.height() * scale / 2f)
        when {
            t < TAP -> return painter.home(c, s, k)
            t < LIFT -> plan(if (opening) chosen else other, true, k).open(t - TAP, icon, size * AppWindowPainter.ICON_RADIUS, s, corner, frame)
            t < LET_GO -> {
                val plan = plan(if (opening) other else chosen, false, k)
                frame.window.set(held)
                plan.land(0f, corner, icon, size * AppWindowPainter.ICON_RADIUS, s, frame)
            }
            else -> plan(if (opening) other else chosen, false, k)
                .close(t - LET_GO, held, corner, 0f, -s.height() * SPEED, icon, size * AppWindowPainter.ICON_RADIUS, s, frame)
        }
        painter.draw(c, s, APP, icon, k)
        if (t in LIFT - 0.15f..LET_GO + 0.2f) {
            val on = smooth(LIFT - 0.15f, LIFT, t) * (1f - smooth(LET_GO, LET_GO + 0.2f, t))
            k.fill.color = LoxyDesign.withAlpha(Color.WHITE, 0.34f * on)
            c.drawCircle(s.centerX(), lerp(s.bottom - k.dp(12f), s.top + s.height() * 0.60f, pull), k.dp(26f), k.fill)
        }
    }

    private fun plan(style: Int, open: Boolean, k: PickKit): WindowPlan =
        plans.getOrPut(style * 2 + if (open) 1 else 0) { WindowPlan(style, WindowTuning(k.values), open) }

    private companion object {
        const val TAP = 0.45f
        const val LIFT = 1.75f
        const val LET_GO = 2.15f
        const val SPEED = 1.1f
        const val APP = 15
    }
}

/** The home screen with one app's window over it, as a [WindowFrame] says. */
class AppWindowPainter {
    val frame = WindowFrame()

    /** Where the icon of app [app] is on the home screen [s]. */
    fun place(s: RectF, k: PickKit, app: Int, out: RectF) = Home.place(s, k, app, out)

    /** The app whose icon is at [x], [y]; -1 = none. */
    fun hit(s: RectF, k: PickKit, x: Float, y: Float): Int {
        val r = RectF()
        for (i in 0 until 6 * Home.COLUMNS) {
            Home.place(s, k, i, r)
            r.inset(-r.width() * 0.12f, -r.height() * 0.12f)
            if (r.contains(x, y)) return i
        }
        return -1
    }

    /** The home screen at rest. */
    fun home(c: Canvas, s: RectF, k: PickKit) {
        k.wall(c, s, 1f)
        Home.grid(c, s, k)
        Home.bar(c, s, k)
    }

    /** [frame] of the app [app], whose icon belongs at [icon]. */
    fun draw(c: Canvas, s: RectF, app: Int, icon: RectF, k: PickKit) {
        val f = frame
        k.wall(c, s, f.wall)
        if (f.homeAlpha > 0.01f) {
            c.save()
            c.translate(f.homeX, f.homeY)
            c.scale(f.home, f.home, s.centerX(), s.centerY())
            Home.grid(c, s, k, alpha = f.homeAlpha, away = if (f.rides) app else -1)
            c.restore()
        }
        if (f.dim > 0f) {
            k.fill.shader = null
            k.fill.color = LoxyDesign.withAlpha(Color.BLACK, f.dim)
            c.drawRect(s, k.fill)
        }
        window(c, s, app, icon, k)
        if (f.front < 0.5f) Home.bar(c, s, k) else Home.bar(c, s, k, k.theme != LoxyDesign.THEME_LIGHT)
    }

    /** The app's window with the picture the system starts every app with, and the icon that came along from home. */
    private fun window(c: Canvas, s: RectF, app: Int, icon: RectF, k: PickKit) {
        val f = frame
        val w = f.window
        if (f.alpha > 0.01f && RectF.intersects(w, s)) {
            val color = if (k.icons.isEmpty()) k.accent else k.icons[app % k.icons.size].color
            val base = if (k.theme == LoxyDesign.THEME_LIGHT) Color.WHITE else 0xFF101114.toInt()
            // round corners like the ones the system gives a moving window, and nothing for the processor to work out
            k.fill.shader = null
            k.fill.color = LoxyDesign.withAlpha(LoxyDesign.tint(base, color, 0.16f), f.alpha)
            val round = minOf(f.radius, w.width() / 2f, w.height() / 2f)
            c.drawRoundRect(w, round, round, k.fill)
            if (!f.rides) {
                val side = MARK * s.width() * f.scale(s.width(), s.height())
                c.save()
                c.clipRect(w)
                Home.icon(c, w.centerX(), w.centerY(), side, app, k, f.alpha)
                c.restore()
            }
        }
        if (f.rides) {
            // one icon all the way: the app's own in the middle of its window becomes the one on the home screen
            val mark = MARK * s.width()
            val side = lerp(mark * f.scale(s.width(), s.height(), icon.width(), mark), w.width(), clamp(f.icon))
            Home.icon(c, w.centerX(), w.centerY(), side, app, k, maxOf(f.alpha, clamp(f.icon)))
        }
    }

    companion object {
        /** Corner radius of an icon as a share of its size. */
        const val ICON_RADIUS = 0.5f
        const val SCREEN_RADIUS = PhoneScene.SCREEN_RADIUS

        /** The icon in the middle of a starting app, as a share of the screen's width. */
        private const val MARK = 0.30f
    }
}
