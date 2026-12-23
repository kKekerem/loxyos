/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.view.animation.PathInterpolator
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyKeys
import com.loxy.drawing.Springs
import com.loxy.drawing.Springs.lerp
import com.loxy.drawing.Springs.smooth
import com.loxy.drawing.window.BackPlan
import com.loxy.drawing.window.RecentsPlan
import com.loxy.drawing.window.WindowPlan
import com.loxy.drawing.window.WindowTuning
import kotlin.math.floor
import kotlin.math.round

/** Recents: the launcher's own places of the cards ([RecentsPlan]), two swipes and the way back. */
class RecentsScene : PhoneScene() {
    override val cycle = 5.4f
    override fun pose(value: String) = 3.1f
    private val r = RectF()
    private val a = RecentsPlan()
    private val b = RecentsPlan()

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        k.wall(c, s)
        k.fill.shader = null
        k.fill.color = 0x59000000
        c.drawRect(s, k.fill)
        val at = 2f + Springs.at(t - 0.7f, 90f, 0.95f) + Springs.at(t - 2f, 90f, 0.95f) - 2f * Springs.at(t - 3.7f, 60f, 1f)
        val w = s.width() * 0.70f
        val h = w * s.height() / s.width() * 0.96f
        for (i in 0 until CARDS) {
            place(a, from, i, at, w, h, k)
            place(b, to, i, at, w, h, k)
            val size = lerp(a.scale, b.scale, p)
            val cx = s.centerX() + lerp(a.x, b.x, p)
            val cy = s.centerY() - k.dp(6f) + lerp(a.y, b.y, p)
            r.set(cx - w * size / 2f, cy - h * size / 2f, cx + w * size / 2f, cy + h * size / 2f)
            if (!RectF.intersects(r, s)) continue
            // the card stays where it is and the canvas moves: its outline is worked out once, not in every frame
            c.save()
            c.translate(round(cx), round(cy))
            c.scale(size, size)
            r.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
            val corner = w * 0.10f
            Home.app(c, r, corner, i, k)
            k.line.strokeWidth = k.dp(0.7f) / size
            k.line.color = LoxyDesign.withAlpha(k.ink, 0.16f)
            c.drawPath(k.outline(r, corner), k.line)
            c.restore()
        }
    }

    private fun place(o: RecentsPlan, style: String, i: Int, at: Float, w: Float, h: Float, k: PickKit) {
        val gap = k.dp(16f)
        if (style != RecentsPlan.GRID) return o.place(style, i - at, w, h, gap)
        // two rows, the strip runs sideways
        val column = floor(i / 2f) - at / 2f
        o.scale = 0.60f
        o.x = -0.18f * w + column * (0.60f * w + gap)
        o.y = (if (i % 2 == 0) -0.5f else 0.5f) * (0.60f * h + gap)
    }

    private companion object {
        const val CARDS = 7
    }
}

/**
 * The back gesture: a finger comes in from the left side, the app gives way ([BackPlan]), is let go and goes home the way
 * that is set for closing; then it opens again.
 */
class BackScene : PhoneScene() {
    override val columns = 4
    override val cellHeight = 150f
    override val cycle = 4.4f
    override val live = 1
    private val painter = AppWindowPainter()
    private val icon = RectF()
    private val held = RectF()
    private val plans = HashMap<String, BackPlan>()
    private var home: WindowPlan? = null
    private var open: WindowPlan? = null

    override fun pose(value: String) = LET_GO - 0.05f

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        val f = painter.frame
        val corner = k.dp(SCREEN_RADIUS)
        Home.place(s, k, APP, icon)
        val round = icon.width() * AppWindowPainter.ICON_RADIUS
        val finger = smooth(TOUCH, LET_GO + 0.25f, t.coerceAtMost(LET_GO)) / smooth(TOUCH, LET_GO + 0.25f, LET_GO)
        val dx = WAY * s.width() * finger
        val dy = 0.05f * s.height() * finger
        val x = s.left + k.dp(10f) + dx
        when {
            t >= BACK -> {
                val plan = open ?: WindowPlan.of(k.values, true).also { open = it }
                plan.open(t - BACK, icon, round, s, corner, f)
            }
            else -> {
                val reach = dx / s.width()
                val plan = plans.getOrPut(to) { BackPlan(to, WindowTuning(k.values)) }
                plan.at(EASE.getInterpolation(reach), reach, 1, dx, dy, s, corner, k.unit, f)
                if (t > LET_GO) {
                    held.set(f.window)
                    val close = home ?: WindowPlan.of(k.values, false).also { home = it }
                    close.carry(f)
                    close.close(t - LET_GO, held, f.radius, SPEED * s.width(), 0f, icon, round, s, f)
                }
            }
        }
        painter.draw(c, s, APP, icon, k)
        val on = smooth(TOUCH - 0.15f, TOUCH, t) * (1f - smooth(LET_GO, LET_GO + 0.2f, t))
        if (on > 0f) {
            k.fill.shader = null
            k.fill.color = LoxyDesign.withAlpha(Color.WHITE, 0.34f * on)
            c.drawCircle(x, s.top + s.height() * 0.56f + dy, k.dp(26f), k.fill)
        }
    }

    private companion object {
        const val TOUCH = 0.5f
        const val LET_GO = 1.55f
        const val BACK = 3.3f
        const val WAY = 0.62f
        const val SPEED = 0.5f
        const val APP = 14

        /** The launcher's Interpolators.BACK_GESTURE. */
        val EASE = PathInterpolator(0.1f, 0.1f, 0f, 1f)
    }
}
