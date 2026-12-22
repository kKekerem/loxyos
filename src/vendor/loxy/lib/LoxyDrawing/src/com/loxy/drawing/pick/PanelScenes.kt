/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyKeys
import com.loxy.drawing.pick.PickKit.Companion.clamp
import com.loxy.drawing.pick.PickKit.Companion.lerp
import com.loxy.drawing.pick.PickKit.Companion.spring
import kotlin.math.min

/**
 * The control panel with the sizes of LoxyQsPanel / LoxyQsTiles: connectivity module, tiles, the two columns or the thin
 * slider, the player. Between two options every part glides to its new place and shape.
 */
internal class PanelPainter {
    class Look(val shape: String, val vertical: Boolean, val below: Boolean, val media: String)

    private class Part(val id: String, val r: RectF, val radius: Float, val icon: String, val on: Int, val level: Float)

    private val r = RectF()
    private val box = RectF()

    fun look(k: PickKit, key: String = "", value: String = ""): Look {
        fun v(name: String, def: String) = if (name == key) value else k.choice(name, def)
        return Look(v(LoxyKeys.QS_TILE_SHAPE, "ios"), v(SLIDERS, "vertical") != "horizontal",
            v(LoxyKeys.QS_SLIDER_POSITION, "top") == "bottom", v(MEDIA, "large"))
    }

    /** Height of the panel's parts in dp from its top. */
    fun draw(c: Canvas, s: RectF, a: Look, b: Look, p: Float, k: PickKit, top: Float = 84f, alpha: Float = 1f) {
        if (alpha <= 0.01f) return
        val pa = parts(s, a, top, k)
        val pb = if (a === b) pa else parts(s, b, top, k)
        val q = clamp(p)
        for (y in pb) {
            val x = pa.firstOrNull { it.id == y.id }
            if (x == null) {
                part(c, y, y.r, y.radius, alpha * clamp(2f * q - 1f), k)
            } else {
                r.set(lerp(x.r.left, y.r.left, p), lerp(x.r.top, y.r.top, p), lerp(x.r.right, y.r.right, p), lerp(x.r.bottom, y.r.bottom, p))
                part(c, y, r, lerp(x.radius, y.radius, q), alpha, k)
            }
        }
        for (x in pa) if (pb.none { it.id == x.id }) part(c, x, x.r, x.radius, alpha * clamp(1f - 2f * q), k)
    }

    private fun parts(s: RectF, l: Look, top: Float, k: PickKit): List<Part> {
        val out = ArrayList<Part>()
        val m = k.dp(16f)
        val left = s.left + m
        val right = s.right - m
        val gap = k.dp(8f)
        var y = s.top + k.dp(top)
        val radius = when (l.shape) {
            "squircle" -> k.dp(LoxyDesign.RADIUS_M)
            "rounded" -> k.dp(16f)
            else -> k.dp(36f)
        }
        val columns = if (l.vertical) 2 * k.dp(74f) else 0f
        val w = right - left - columns
        val slider = { at: Float ->
            out += Part("light", RectF(left, at, right, at + k.dp(44f)), k.dp(22f), "", 0, 0.62f)
        }
        if (!l.vertical && !l.below) {
            slider(y)
            y += k.dp(44f) + gap
        }
        val begin = y
        out += Part("net", RectF(left, y, left + w, y + k.dp(142f)), k.dp(LoxyDesign.RADIUS_L), "", 0, 0f)
        y += k.dp(142f) + gap
        val cell = (w - 3 * gap) / 4f
        val h = k.dp(72f)
        for (i in SMALL.indices) {
            val row = i / 4
            val x = left + (i % 4) * (cell + gap)
            out += Part("t$i", RectF(x, y + row * (h + gap), x + cell, y + row * (h + gap) + h), min(radius, cell / 2f), SMALL[i].first, SMALL[i].second, 0f)
        }
        y += 2 * (h + gap)
        if (l.vertical) {
            val hh = min(y - gap - begin, k.dp(340f))
            for (i in 0..1) {
                val x = left + w + k.dp(10f) + i * k.dp(74f)
                out += Part(if (i == 0) "light" else "sound", RectF(x, begin, x + k.dp(64f), begin + hh), k.dp(32f), if (i == 0) "" else "ic_audio_vol", 0, if (i == 0) 0.62f else 0.4f)
            }
        } else if (l.below) {
            slider(y)
            y += k.dp(44f) + gap
        }
        val mh = when (l.media) {
            "small" -> 72f
            "medium" -> 128f
            else -> 184f
        }
        out += Part("media", RectF(left, y, right, y + k.dp(mh)), k.dp(28f), "", 0, 0f)
        return out
    }

    private fun part(c: Canvas, q: Part, r: RectF, radius: Float, alpha: Float, k: PickKit) {
        if (alpha <= 0.01f) return
        val glass = LoxyDesign.withAlpha(k.ink, 0.13f * alpha)
        val ink = LoxyDesign.withAlpha(k.ink, 0.92f * alpha)
        when {
            q.id == "net" -> {
                k.body(c, r, radius, glass)
                val d = k.dp(44f)
                for (i in 0..3) {
                    val x = r.left + k.dp(12f) + (i % 2) * (r.width() - k.dp(16f)) / 2f
                    val y = r.top + k.dp(17f) + (i / 2) * k.dp(64f)
                    val on = i == 1 || i == 3
                    k.fill.shader = null
                    k.fill.color = if (on) LoxyDesign.withAlpha(k.accent, alpha) else LoxyDesign.withAlpha(k.ink, 0.16f * alpha)
                    c.drawCircle(x + d / 2f, y + d / 2f, d / 2f, k.fill)
                    icon(c, NET[i], x + d / 2f, y + d / 2f, 22f, if (on) LoxyDesign.withAlpha(Color.WHITE, alpha) else ink, k)
                    // the name and the state beside it
                    val room = r.left + k.dp(12f) + (i % 2 + 1) * (r.width() - k.dp(16f)) / 2f - x - d - k.dp(20f)
                    if (room > k.dp(16f)) {
                        bar(c, x + d + k.dp(10f), y + k.dp(13f), min(room, k.dp(54f)), 7f, LoxyDesign.withAlpha(k.ink, 0.75f * alpha), k)
                        bar(c, x + d + k.dp(10f), y + k.dp(27f), min(room, k.dp(36f)), 6f, LoxyDesign.withAlpha(k.ink, 0.35f * alpha), k)
                    }
                }
            }
            q.id == "media" -> {
                k.body(c, r, min(radius, r.height() / 2f), LoxyDesign.withAlpha(LoxyDesign.tint(k.card, k.accent, 0.28f), alpha))
                val art = min(r.height() - k.dp(28f), k.dp(56f))
                box.set(r.left + k.dp(16f), r.top + k.dp(14f), r.left + k.dp(16f) + art, r.top + k.dp(14f) + art)
                k.clipped(c, box, k.dp(16f)) { k.wall(c, box, 3f, alpha) }
                bar(c, box.right + k.dp(14f), box.top + art * 0.22f, k.dp(120f), 9f, ink, k)
                bar(c, box.right + k.dp(14f), box.top + art * 0.58f, k.dp(78f), 7f, LoxyDesign.withAlpha(k.ink, 0.45f * alpha), k)
                val tall = clamp((r.height() - k.dp(100f)) / k.dp(60f))
                val y = if (r.height() > k.dp(100f)) r.bottom - k.dp(36f) else r.centerY()
                val x = if (r.height() > k.dp(100f)) r.centerX() else r.right - k.dp(72f)
                play(c, x, y, ink, k)
                if (tall > 0f) {
                    val at = r.bottom - k.dp(72f)
                    bar(c, r.left + k.dp(16f), at, r.width() - k.dp(32f), 5f, LoxyDesign.withAlpha(k.ink, 0.2f * alpha * tall), k)
                    bar(c, r.left + k.dp(16f), at, (r.width() - k.dp(32f)) * 0.36f, 5f, LoxyDesign.withAlpha(k.ink, 0.9f * alpha * tall), k)
                }
            }
            q.level > 0f -> {
                k.body(c, r, radius, glass)
                val s = c.save()
                c.clipPath(k.outline(r, radius))
                k.fill.shader = null
                k.fill.color = LoxyDesign.withAlpha(Color.WHITE, 0.92f * alpha)
                val tall = r.height() > r.width()
                if (tall) c.drawRect(r.left, lerp(r.bottom, r.top, q.level), r.right, r.bottom, k.fill)
                else c.drawRect(r.left, r.top, lerp(r.left, r.right, q.level), r.bottom, k.fill)
                c.restoreToCount(s)
                val x = if (tall) r.centerX() else r.left + k.dp(24f)
                val y = if (tall) r.bottom - k.dp(30f) else r.centerY()
                if (q.id == "light") sun(c, x, y, LoxyDesign.withAlpha(0xFF1C1C1E.toInt(), alpha), k)
                else icon(c, q.icon, x, y, 24f, LoxyDesign.withAlpha(0xFF1C1C1E.toInt(), alpha), k)
            }
            else -> {
                k.body(c, r, radius, if (q.on != 0) LoxyDesign.withAlpha(q.on, alpha) else glass, com.loxy.common.LoxySquircle.N_TILE)
                icon(c, q.icon, r.centerX(), r.centerY(), 24f, if (q.on == Color.WHITE) LoxyDesign.withAlpha(0xFF1C1C1E.toInt(), alpha) else ink, k)
            }
        }
    }

    private fun icon(c: Canvas, name: String, x: Float, y: Float, size: Float, color: Int, k: PickKit) {
        val h = k.dp(size) / 2f
        box.set(x - h, y - h, x + h, y + h)
        k.system(c, name, box, color)
    }

    fun bar(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int, k: PickKit) {
        k.fill.shader = null
        k.fill.color = color
        val hh = k.dp(h)
        c.drawRoundRect(x, y, x + w, y + hh, hh / 2f, hh / 2f, k.fill)
    }

    private fun sun(c: Canvas, x: Float, y: Float, color: Int, k: PickKit) {
        k.fill.shader = null
        k.fill.color = color
        c.drawCircle(x, y, k.dp(5.4f), k.fill)
        k.line.color = color
        k.line.strokeWidth = k.dp(2.2f)
        for (i in 0 until 8) {
            c.save()
            c.rotate(i * 45f, x, y)
            c.drawLine(x, y - k.dp(9f), x, y - k.dp(10.8f), k.line)
            c.restore()
        }
    }

    private fun play(c: Canvas, x: Float, y: Float, color: Int, k: PickKit) {
        k.fill.shader = null
        k.fill.color = color
        for (i in intArrayOf(-1, 1)) c.drawRoundRect(x + k.dp(i * 5f - 2.6f), y - k.dp(9f), x + k.dp(i * 5f + 2.6f), y + k.dp(9f), k.dp(2f), k.dp(2f), k.fill)
    }

    companion object {
        const val SLIDERS = "loxy_qs_slider_style"
        const val MEDIA = "loxy_qs_media_size"
        const val LAYOUT = "loxy_qs_layout"
        private val NET = arrayOf("ic_qs_airplane", "ic_wifi_signal_4", "ic_signal_cellular_4_4_bar", "ic_qs_bluetooth")
        private val SMALL = listOf(
            "ic_qs_flashlight" to Color.WHITE, "ic_qs_auto_rotate" to 0, "ic_qs_dnd" to 0xFF5E5CE6.toInt(), "ic_qs_battery_saver" to 0,
            "ic_qs_night_display_on" to 0, "ic_qs_location" to 0xFF0A84FF.toInt(), "ic_qs_ui_mode_night" to 0, "ic_qs_screen_record" to 0,
        )
    }
}

/** The panel over the home screen, as the choice makes it. */
class PanelScene(private val key: String) : ScreenScene(0f) {
    override val stageHeight = 372f
    override val cellHeight = 132f
    override val columns = 2
    private val panel = PanelPainter()

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        ground(c, s, k)
        val a = panel.look(k, key, from)
        panel.draw(c, s, a, if (from == to) a else panel.look(k, key, to), p, k, top = 62f)
        k.label(c, k.time, s.left + k.dp(28f), s.top + k.dp(42f), 20f, 600, k.ink, Paint.Align.LEFT)
    }

    companion object {
        fun ground(c: Canvas, s: RectF, k: PickKit, alpha: Float = 1f) {
            k.wall(c, s)
            k.fill.shader = null
            k.fill.color = LoxyDesign.withAlpha(if (k.theme == LoxyDesign.THEME_LIGHT) Color.WHITE else Color.BLACK, 0.5f * alpha)
            c.drawRect(s, k.fill)
        }
    }
}

/** The player's size, on the whole panel. */
class PanelMediaScene : PhoneScene() {
    override val still = true
    private val panel = PanelPainter()

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        PanelScene.ground(c, s, k)
        val a = panel.look(k, PanelPainter.MEDIA, from)
        panel.draw(c, s, a, if (from == to) a else panel.look(k, PanelPainter.MEDIA, to), p, k)
    }
}

/** One panel, or two: pulled down on the left it is the notifications, on the right the controls. */
class PanelLayoutScene : PhoneScene() {
    override val columns = 2
    override val cycle = 6f
    private val panel = PanelPainter()
    private val r = RectF()

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        k.wall(c, s)
        Home.grid(c, s, k)
        val dual = to == "dual"
        val first = spring(t - 0.5f, 200f, 0.95f) - spring(t - 2.5f, 260f, 1f)
        val second = spring(t - 3.3f, 200f, 0.95f) - spring(t - 5.3f, 260f, 1f)
        val shown = clamp(if (dual) first + second else spring(t - 0.5f, 200f, 0.95f) - spring(t - 5.3f, 260f, 1f))
        if (shown > 0.01f) {
            k.fill.shader = null
            k.fill.color = LoxyDesign.withAlpha(if (k.theme == LoxyDesign.THEME_LIGHT) Color.WHITE else Color.BLACK, 0.62f * shown)
            c.drawRect(s, k.fill)
        }
        val look = panel.look(k)
        if (dual) {
            down(c, s, first) { NotificationScenes.stack(c, s, s.top + k.dp(84f), 5, "pixel", clamp(first), k) }
            down(c, s, second) { panel.draw(c, s, look, look, 1f, k, alpha = clamp(second)) }
            finger(c, s, s.left + s.width() * 0.2f, t - 0.3f, k)
            finger(c, s, s.right - s.width() * 0.2f, t - 3.1f, k)
        } else {
            down(c, s, shown) {
                panel.draw(c, s, look, look, 1f, k, alpha = shown)
                NotificationScenes.stack(c, s, s.top + k.dp(652f), 3, "pixel", shown, k)
            }
            finger(c, s, s.centerX(), t - 0.3f, k)
        }
    }

    private inline fun down(c: Canvas, s: RectF, q: Float, draw: () -> Unit) {
        if (q <= 0.01f) return
        c.save()
        c.translate(0f, -(1f - q) * s.height() * 0.16f)
        draw()
        c.restore()
    }

    private fun finger(c: Canvas, s: RectF, x: Float, t: Float, k: PickKit) {
        if (t <= 0f || t > 0.7f) return
        val on = clamp(t / 0.12f) * clamp((0.7f - t) / 0.2f)
        k.fill.shader = null
        k.fill.color = LoxyDesign.withAlpha(k.ink, 0.35f * on)
        c.drawCircle(x, s.top + k.dp(20f) + s.height() * 0.3f * spring(t - 0.1f, 120f, 1f), k.dp(30f), k.fill)
    }
}
