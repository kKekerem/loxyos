/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyGlassShape
import com.loxy.drawing.pick.PickKit.Companion.clamp
import com.loxy.drawing.pick.PickKit.Companion.lerp
import com.loxy.drawing.pick.PickKit.Companion.spring
import kotlin.math.max

/** Notification cards as LoxyNotifStyle measures them. */
internal object NotificationScenes {
    const val HEIGHT = 84f
    private val r = RectF()

    fun radius(style: String) = when (style) {
        "ios" -> 26f
        "oneui" -> 24f
        "minimal" -> 20f
        else -> 28f
    }

    fun gap(style: String) = when (style) {
        "ios" -> 10f
        "oneui" -> 7f
        "minimal" -> 4f
        else -> 6f
    }

    fun stack(c: Canvas, s: RectF, top: Float, n: Int, style: String, alpha: Float, k: PickKit) {
        var y = top
        for (i in 0 until n) {
            r.set(s.left + k.dp(16f), y, s.right - k.dp(16f), y + k.dp(HEIGHT))
            card(c, r, k.dp(radius(style)), i, k, alpha)
            y = r.bottom + k.dp(gap(style))
        }
    }

    /** A card: the app's icon and name, its lines as bars (nobody's words are made up). */
    fun card(c: Canvas, r: RectF, radius: Float, i: Int, k: PickKit, alpha: Float = 1f, body: Float = 1f, cover: Int = 0, toScene: Matrix? = null) {
        if (alpha <= 0.01f) return
        k.glass(c, r, radius, LoxyGlassShape.HEAVY, alpha, toScene = toScene)
        if (cover ushr 24 > 2) k.body(c, r, radius, cover)
        val on = alpha * body
        if (on <= 0.01f || k.icons.isEmpty()) return
        val d = k.dp(40f)
        val y = r.top + k.dp(HEIGHT) / 2f
        Home.icon(c, r.left + k.dp(16f) + d / 2f, y, d, i + 3, k, on)
        val x = r.left + k.dp(16f) + d + k.dp(14f)
        k.label(c, k.icons[(i + 3) % k.icons.size].label, x, y - k.dp(5f), 15f, 600, LoxyDesign.withAlpha(k.ink, on), Paint.Align.LEFT, r.right - x - k.dp(20f))
        k.fill.shader = null
        k.fill.color = LoxyDesign.withAlpha(k.ink, 0.28f * on)
        val w = max(0f, r.right - x - k.dp(20f)) * (0.86f - 0.17f * (i % 3))
        c.drawRoundRect(x, y + k.dp(8f), x + w, y + k.dp(16f), k.dp(4f), k.dp(4f), k.fill)
    }
}

/** How the cards of the shade look. */
class NotificationCardScene : ScreenScene(0f) {
    override val stageHeight = 316f
    override val cellHeight = 118f
    private val r = RectF()

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        k.behind(c, s) { PanelScene.ground(it, s, k) }
        var y = s.top + k.dp(40f)
        val radius = lerp(NotificationScenes.radius(from), NotificationScenes.radius(to), p)
        val gap = lerp(NotificationScenes.gap(from), NotificationScenes.gap(to), p)
        for (i in 0..5) {
            r.set(s.left + k.dp(16f), y, s.right - k.dp(16f), y + k.dp(NotificationScenes.HEIGHT))
            NotificationScenes.card(c, r, k.dp(radius), i, k)
            y = r.bottom + k.dp(gap)
        }
    }
}

/** How a notification arrives: the motions of LoxyNotifMotion and LoxyNotchDetach, then it leaves upwards. */
class NotificationArrivalScene : ScreenScene(0f) {
    override val columns = 3
    override val stageHeight = 236f
    override val cellHeight = 92f
    override val cycle = 3.8f
    override val still = false
    private val r = RectF()
    private val m = Matrix()
    private val moved = Matrix()
    private val camera = Camera()
    private val path = Path()

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        k.behind(c, s) {
            k.wall(it, s)
            Home.grid(it, s, k)
        }
        k.label(c, k.time, s.left + k.dp(30f), s.top + k.dp(25f), 14f, 600, if (k.wallDark) Color.WHITE else Color.BLACK, Paint.Align.LEFT)
        val gone = spring(t - 2.9f, 240f, 1f)
        val y = s.top + k.dp(44f)
        r.set(s.left + k.dp(16f), y, s.right - k.dp(16f), y + k.dp(NotificationScenes.HEIGHT))
        c.save()
        val up = -(r.bottom - s.top + k.dp(12f)) * gone
        c.translate(0f, up)
        moved.setTranslate(0f, up)
        arrive(c, s, to, t - 0.5f, k)
        c.restore()
        // the camera
        k.fill.shader = null
        k.fill.color = Color.BLACK
        c.drawCircle(s.centerX(), s.top + k.dp(14f), k.dp(8f), k.fill)
    }

    private fun arrive(c: Canvas, s: RectF, style: String, t: Float, k: PickKit) {
        if (t <= 0f) return
        val w = r.width()
        val h = r.height()
        val radius = k.dp(28f)
        val d = k.unit
        val finalY = r.top - s.top
        val island = 24f * d
        var alpha = 1f
        m.reset()
        when (style) {
            "spring_drop" -> m.setTranslate(0f, -(finalY + h + 12f * d) * (1f - spring(t, 380f, 0.58f)))
            "slide_side" -> {
                val q = spring(t, 420f, 0.80f)
                m.setTranslate((w + 16f * d) * (1f - q), 0f)
                alpha = q * 2f
            }
            "pop" -> {
                val q = spring(t, 560f, 0.55f)
                m.setScale(0.5f + 0.5f * q, 0.5f + 0.5f * q, w / 2f, 0f)
                alpha = q * 2.5f
            }
            "droplet" -> {
                val q = spring(t, 520f, 0.70f)
                val e = spring(t, 300f, 0.68f)
                m.setScale(0.22f + 0.78f * q, 0.28f + 0.72f * e, w / 2f, 0f)
                m.postTranslate(0f, -(finalY - island) * (1f - e))
                alpha = e * 3f
            }
            "fade_rise" -> {
                val q = spring(t, 300f, 0.95f)
                m.setScale(0.96f + 0.04f * q, 0.96f + 0.04f * q, w / 2f, h / 2f)
                m.postTranslate(0f, 28f * d * (1f - q))
                alpha = q
            }
            "flip" -> {
                val q = spring(t, 340f, 0.66f)
                camera.save()
                camera.rotateX(-80f * (1f - q))
                camera.getMatrix(m)
                camera.restore()
                m.preTranslate(-w / 2f, 0f)
                m.postTranslate(w / 2f, 0f)
                alpha = q * 2f
            }
            "notch_detach", "island" -> {
                grow(c, s, style == "island", t, radius, k)
                return
            }
            else -> {
                val q = spring(t, 300f, 1f)
                m.setTranslate(0f, -(finalY + h) * (1f - q))
                alpha = q
            }
        }
        c.save()
        c.translate(r.left, r.top)
        c.concat(m)
        c.translate(-r.left, -r.top)
        moved.preTranslate(r.left, r.top)
        moved.preConcat(m)
        moved.preTranslate(-r.left, -r.top)
        NotificationScenes.card(c, r, radius, 0, k, clamp(alpha), toScene = moved)
        c.restore()
    }

    /** Out of the camera: a black drop that lets go (or the island itself) and becomes the card. */
    private fun grow(c: Canvas, s: RectF, island: Boolean, t: Float, radius: Float, k: PickKit) {
        val x = s.centerX()
        val y0 = s.top + k.dp(14f)
        val drop = if (island) 1f else spring(t, 260f, 0.9f)
        val fall = if (island) spring(t - 0.12f, 300f, 0.78f) else spring(t - 0.16f, 300f, 0.82f)
        val wide = if (island) spring(t - 0.12f, 300f, 0.74f) else spring(t - 0.36f, 260f, 0.78f)
        val pill = if (island) spring(t, 420f, 0.8f) else drop
        val hw = lerp(lerp(k.dp(9f), k.dp(if (island) 74f else 40f), pill), r.width() / 2f, wide)
        val hh = lerp(lerp(k.dp(8f), k.dp(if (island) 17f else 16f), pill), r.height() / 2f, wide)
        val cy = lerp(lerp(y0, y0 + k.dp(if (island) 3f else 16f), pill), r.centerY(), fall)
        // the neck gets thinner until it lets go
        val far = cy - hh - y0
        if (!island && far < k.dp(30f)) {
            val neck = k.dp(9f) * (1f - clamp(far / k.dp(30f)))
            if (neck > 0.5f && far > -hh) {
                path.rewind()
                path.moveTo(x - k.dp(9f), y0)
                path.quadTo(x - neck, (y0 + cy) / 2f, x - hw * 0.8f, cy)
                path.lineTo(x + hw * 0.8f, cy)
                path.quadTo(x + neck, (y0 + cy) / 2f, x + k.dp(9f), y0)
                path.close()
                k.fill.shader = null
                k.fill.color = Color.BLACK
                c.drawPath(path, k.fill)
            }
        }
        val b = RectF(x - hw, cy - hh, x + hw, cy + hh)
        val q = clamp(wide)
        val black = LoxyDesign.withAlpha(Color.BLACK, 1f - clamp(q * 1.4f - 0.4f))
        k.clipped(c, b, lerp(hh, radius, q)) {
            NotificationScenes.card(c, b, lerp(hh, radius, q), 0, k, 1f, clamp((q - 0.75f) * 4f), black, moved)
        }
    }
}
