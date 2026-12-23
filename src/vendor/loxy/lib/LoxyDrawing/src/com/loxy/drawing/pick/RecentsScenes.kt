/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.RectF
import com.loxy.common.LoxyDesign
import com.loxy.drawing.pick.PickKit.Companion.clamp
import com.loxy.drawing.pick.PickKit.Companion.lerp
import com.loxy.drawing.pick.PickKit.Companion.spring
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Recents: the numbers of RecentsView.loxyApplyRecentsStyle, two swipes and the way back. */
class RecentsScene : PhoneScene() {
    override val cycle = 5.4f
    override fun pose(value: String) = 3.1f
    private val r = RectF()
    private val a = FloatArray(4)
    private val b = FloatArray(4)

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        k.wall(c, s)
        k.fill.color = 0x59000000
        c.drawRect(s, k.fill)
        val at = 2f + spring(t - 0.7f, 90f, 0.95f) + spring(t - 2f, 90f, 0.95f) - 2f * spring(t - 3.7f, 60f, 1f)
        val order = (0 until CARDS).toMutableList()
        // the stack: the card further right lies on top; the deck: the front card on top
        if (to == "dikey") order.sortBy { val d = it - at; if (d > 0.5f) 100f + d else d } else order.sort()
        for (i in order) {
            place(from, i - at, s, k, a, i)
            place(to, i - at, s, k, b, i)
            val cx = lerp(a[0], b[0], p)
            val cy = lerp(a[1], b[1], p)
            val w = lerp(a[2], b[2], p)
            val h = lerp(a[3], b[3], p)
            if (cx + w / 2f < s.left || cx - w / 2f > s.right || cy - h / 2f > s.bottom) continue
            r.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
            Home.app(c, r, w * 0.12f, i, k)
            k.line.strokeWidth = k.dp(1.2f)
            k.line.color = LoxyDesign.withAlpha(k.ink, 0.14f)
            c.drawPath(k.outline(r, w * 0.12f), k.line)
        }
    }

    /** Centre and size of the card [d] pages right of the middle one. */
    private fun place(style: String, d: Float, s: RectF, k: PickKit, o: FloatArray, i: Int) {
        val w = s.width() * 0.70f
        val h = w * s.height() / s.width() * 0.96f
        val page = w + k.dp(16f)
        val ad = min(2f, abs(d))
        val my = s.centerY() - k.dp(6f)
        var shrink = 0f
        var x = d * page
        var y = 0f
        when (style) {
            "egri" -> shrink = 0.12f * min(1f, ad)
            "yigin" -> {
                shrink = 0.05f * ad
                x -= d * page * 0.42f
            }
            "dikey" -> {
                val behind = max(0f, min(4f, -d))
                val ahead = max(0f, min(1.5f, d))
                x = 0f
                y = -behind * h * 0.09f + ahead * h * 0.8f
                shrink = 0.07f * behind
            }
            "kucuk" -> {
                shrink = 0.14f
                x -= d * w * 0.14f
            }
            "izgara" -> {
                // two rows, the strip runs sideways
                val gw = w * 0.60f
                val gh = h * 0.60f
                val col = floor(i / 2f)
                val at = (i - d) / 2f
                o[0] = s.left + k.dp(18f) + gw / 2f + (col - at + 1f) * (gw + k.dp(14f))
                o[1] = my + (if (i % 2 == 0) -0.5f else 0.5f) * (gh + k.dp(14f))
                o[2] = gw
                o[3] = gh
                return
            }
        }
        o[0] = s.centerX() + x
        o[1] = my + y
        o[2] = w * (1f - shrink)
        o[3] = h * (1f - shrink)
    }

    private companion object {
        const val CARDS = 7
    }
}

/** The back gesture: a finger comes in from the left edge, the app follows it, then goes home. */
class BackScene : PhoneScene() {
    override val columns = 4
    override val cellHeight = 150f
    override val cycle = 4.2f
    override fun pose(value: String) = 1.9f
    private val r = RectF()
    private val a = FloatArray(3)
    private val b = FloatArray(3)

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        val drag = spring(t - 0.6f, 16f, 1f)
        val go = spring(t - 2.3f, 190f, 0.92f)
        val back = clamp((t - 3.7f) / 0.35f)
        k.wall(c, s, 1f + 0.06f * (1f - clamp(go)))
        Home.grid(c, s, k)
        k.fill.color = LoxyDesign.withAlpha(0xFF000000.toInt(), 0.35f * (1f - clamp(go)))
        c.drawRect(s, k.fill)
        val fx = s.left + k.dp(8f) + s.width() * 0.52f * drag
        val fy = s.top + s.height() * (0.56f + 0.05f * drag)
        place(from, drag, s, fx, fy, k, a)
        place(to, drag, s, fx, fy, k, b)
        // let go: the window returns into its icon
        val size = Home.iconSize(s, k)
        val ix = s.left + s.width() / 4f * 1.5f
        val iy = s.top + k.dp(70f) + (s.height() - k.dp(220f)) / 5f * 2f + size / 2f
        val scale = lerp(a[2], b[2], p)
        val w = lerp(s.width() * scale, size, go)
        val h = lerp(s.height() * scale, size, go)
        val cx = lerp(lerp(a[0], b[0], p), ix, go)
        val cy = lerp(lerp(a[1], b[1], p), iy, go)
        r.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
        val shown = 1f - clamp((go - 0.72f) / 0.25f)
        Home.app(c, r, lerp(k.dp(SCREEN_RADIUS), size * 0.5f, clamp(go)), 13, k, shown)
        if (back > 0f) {
            r.set(s)
            Home.app(c, r, 0f, 13, k, back)
        }
        if (t in 0.35f..2.45f) {
            val on = clamp((t - 0.35f) / 0.2f) * clamp((2.45f - t) / 0.2f)
            k.fill.color = LoxyDesign.withAlpha(k.ink, 0.30f * on)
            c.drawCircle(fx, fy, k.dp(30f), k.fill)
        }
    }

    /** LauncherBackAnimationController: centre x, centre y and scale of the window. */
    private fun place(style: String, q: Float, s: RectF, fx: Float, fy: Float, k: PickKit, o: FloatArray) {
        val m = k.dp(8f)
        when (style) {
            "sayfa" -> {
                o[2] = lerp(1f, 0.94f, q)
                o[0] = s.centerX() + q * s.width() * 0.55f
                o[1] = s.centerY()
            }
            "orta" -> {
                o[2] = lerp(1f, 0.82f, q)
                o[0] = s.centerX() + (fx - s.left) * 0.08f
                o[1] = s.centerY() + (fy - s.centerY()) * 0.08f
            }
            "parmak" -> {
                o[2] = lerp(1f, 0.6f, q)
                val hw = s.width() * o[2] / 2f + m * q
                o[0] = lerp(s.centerX(), fx, q).coerceIn(s.left + hw, s.right - hw)
                o[1] = lerp(s.centerY(), s.centerY() + (fy - s.top - s.height() * 0.56f) * 0.6f, q)
            }
            else -> {
                o[2] = lerp(1f, 0.75f, q)
                o[0] = s.right - q * m - s.width() * o[2] / 2f
                o[1] = s.centerY()
            }
        }
    }
}
