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
import com.loxy.common.LoxySquircle
import com.loxy.drawing.panel.PanelPlan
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
        // where the sliders stand is only asked when they lie
        val upright = key != LoxyKeys.QS_SLIDER_POSITION && v(SLIDERS, "vertical") != "horizontal"
        return Look(v(LoxyKeys.QS_TILE_SHAPE, "ios"), upright,
            v(LoxyKeys.QS_SLIDER_POSITION, "top") == "bottom", v(MEDIA, "large"))
    }

    /** The small tiles alone, large enough to tell their shape: three in a row, two rows. */
    fun tiles(c: Canvas, b: RectF, l: Look, k: PickKit) {
        val gap = k.dp(7f)
        // a cell as in the panel: taller than wide
        val h = (b.height() - k.dp(22f) - gap) / 2f
        val w = min((b.width() - k.dp(28f) - 2 * gap) / 3f, h * CELL)
        val radius = when (l.shape) {
            "rounded" -> 20f / 62f * w
            else -> w
        }
        for (i in 0..5) {
            val x = b.centerX() + (i % 3 - 1.5f) * (w + gap) + gap / 2f
            val y = b.top + k.dp(11f) + (i / 3) * (h + gap)
            r.set(x, y, x + w, y + h)
            small(r, l)
            part(c, Part("t$i", r, 0f, SMALL[i].first, SMALL[i].second, 0f), r, min(radius, min(w, h) / 2f), 1f, k)
        }
    }

    /** "Daire": a small control is the largest circle in its cell, as LoxyQsTiles.CenteredCircle. */
    private fun small(r: RectF, l: Look) {
        if (l.shape == "pill" || l.shape == "rounded") return
        val h = min(r.width(), r.height()) / 2f
        r.set(r.centerX() - h, r.centerY() - h, r.centerX() + h, r.centerY() + h)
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

    private val pose = PanelPlan.Pose()

    /** The panel on its way: every part where [PanelPlan] has it at [q]. */
    fun opening(c: Canvas, s: RectF, l: Look, style: String, q: Float, side: Int, k: PickKit, top: Float = 84f) {
        if (q <= 0.001f) return
        val all = parts(s, l, top, k)
        val hang = s.top + k.dp(top)
        val tall = all.maxOf { it.r.bottom } - s.top
        val unit = k.unit
        for (x in all) {
            PanelPlan.pose(pose, style, q, x.r.left - s.left, x.r.top - s.top, x.r.width(), x.r.height(), s.width(), tall, hang - s.top, side)
            if (pose.alpha <= 0.01f) continue
            val cx = x.r.centerX() + pose.x
            val cy = x.r.centerY() + pose.y
            val w = x.r.width() * pose.scale / 2f
            val h = x.r.height() * pose.scale / 2f
            r.set(cx - w, cy - h, cx + w, cy + h)
            // the inside of a part is measured in dp: a smaller dp is a smaller part
            k.at(unit * pose.scale) { part(c, x, r, x.radius * pose.scale, pose.alpha, k) }
        }
    }

    private fun parts(s: RectF, l: Look, top: Float, k: PickKit): List<Part> {
        val out = ArrayList<Part>()
        val m = k.dp(16f)
        val left = s.left + m
        val right = s.right - m
        val gap = k.dp(8f)
        var y = s.top + k.dp(top)
        val radius = when (l.shape) {
            "rounded" -> k.dp(20f)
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
            val at = RectF(x, y + row * (h + gap), x + cell, y + row * (h + gap) + h)
            small(at, l)
            out += Part("t$i", at, min(radius, cell / 2f), SMALL[i].first, SMALL[i].second, 0f)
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
        val ink = LoxyDesign.withAlpha(k.ink, 0.92f * alpha)
        when {
            q.id == "net" -> {
                k.placed(c, r, radius, "denetim_merkezi", alpha)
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
                k.placed(c, r, min(radius, r.height() / 2f), "denetim_merkezi", alpha)
                val art = min(r.height() - k.dp(28f), k.dp(56f))
                box.set(r.left + k.dp(16f), r.top + k.dp(14f), r.left + k.dp(16f) + art, r.top + k.dp(14f) + art)
                k.fill.color = LoxyDesign.withAlpha(Color.BLACK, alpha)
                k.fill.shader = k.wallShader(box, 3f)
                c.drawPath(k.outline(box, k.dp(16f)), k.fill)
                k.fill.shader = null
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
            q.level > 0f && r.width() > r.height() -> {
                // the thin rail with its knob (LoxySeekBar), the icon in front of it
                sun(c, r.left + k.dp(12f), r.centerY(), ink, k)
                val x0 = r.left + k.dp(36f)
                val x1 = r.right
                val at = lerp(x0 + k.dp(19f), x1 - k.dp(19f), q.level)
                bar(c, x0, r.centerY() - k.dp(3f), x1 - x0, 6f, LoxyDesign.withAlpha(k.ink, 0.18f * alpha), k)
                bar(c, x0, r.centerY() - k.dp(3f), at - x0, 6f, LoxyDesign.withAlpha(k.accent, alpha), k)
                k.fill.color = LoxyDesign.withAlpha(Color.WHITE, alpha)
                c.drawRoundRect(at - k.dp(19f), r.centerY() - k.dp(12f), at + k.dp(19f), r.centerY() + k.dp(12f), k.dp(12f), k.dp(12f), k.fill)
            }
            q.level > 0f -> {
                k.placed(c, r, radius, "denetim_merkezi", alpha)
                val s = c.save()
                c.clipRect(r.left, lerp(r.bottom, r.top, q.level), r.right, r.bottom)
                k.body(c, r, radius, LoxyDesign.withAlpha(Color.WHITE, 0.92f * alpha))
                c.restoreToCount(s)
                val x = r.centerX()
                val y = r.bottom - k.dp(30f)
                if (q.id == "light") sun(c, x, y, LoxyDesign.withAlpha(0xFF1C1C1E.toInt(), alpha), k)
                else icon(c, q.icon, x, y, 24f, LoxyDesign.withAlpha(0xFF1C1C1E.toInt(), alpha), k)
            }
            else -> {
                if (q.on != 0) k.body(c, r, radius, LoxyDesign.withAlpha(q.on, alpha), LoxySquircle.N_TILE)
                else k.placed(c, r, radius, "denetim_merkezi", alpha, n = LoxySquircle.N_TILE)
                icon(c, q.icon, r.centerX(), r.centerY(), 24f, when (q.on) {
                    Color.WHITE -> LoxyDesign.withAlpha(0xFF1C1C1E.toInt(), alpha)
                    0 -> ink
                    else -> LoxyDesign.withAlpha(Color.WHITE, alpha)
                }, k)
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
        private const val CELL = 62f / 72f
        private val NET = arrayOf("ic_qs_airplane", "ic_wifi_signal_4", "ic_signal_cellular_4_4_bar", "ic_qs_bluetooth")
        private val SMALL = listOf(
            "ic_qs_flashlight" to Color.WHITE, "ic_qs_auto_rotate" to 0, "ic_qs_dnd" to 0xFF5E5CE6.toInt(), "ic_qs_battery_saver" to 0,
            "ic_qs_night_display_on" to 0, "ic_signal_location" to 0xFF0A84FF.toInt(), "ic_qs_ui_mode_night" to 0, "ic_camera" to 0,
        )
    }
}

/** The panel over the home screen, as the choice makes it. */
class PanelScene(private val key: String) : ScreenScene(0f) {
    // the sliders' place is only seen on the whole panel
    override val stageHeight = if (key == LoxyKeys.QS_SLIDER_POSITION) 412f else 372f
    override val cellHeight = if (key == LoxyKeys.QS_SLIDER_POSITION) 184f else 132f
    override val columns = 2
    private val panel = PanelPainter()
    private val card = RectF()

    override fun cell(c: Canvas, r: RectF, value: String, t: Float, k: PickKit) {
        if (key != LoxyKeys.QS_TILE_SHAPE) return super.cell(c, r, value, t, k)
        card.set(r.left + k.dp(9f), r.top + k.dp(1f), r.right - k.dp(9f), r.bottom)
        k.framed(c, card, k.dp(21f)) {
            k.behind(c, card) { ground(it, card, k) }
            panel.tiles(c, card, panel.look(k, key, value), k)
        }
    }

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        k.behind(c, s) { ground(it, s, k) }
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

    // the player, and enough around it to see how much of the panel it takes
    override val cellHeight = 124f
    override val cellZoom = 1f
    override val cellTop = 300f
    private val panel = PanelPainter()

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        k.behind(c, s) { PanelScene.ground(it, s, k) }
        val a = panel.look(k, PanelPainter.MEDIA, from)
        panel.draw(c, s, a, if (from == to) a else panel.look(k, PanelPainter.MEDIA, to), p, k)
    }
}

/** One panel, or two: pulled down on the left it is the notifications, on the right the controls. */
class PanelLayoutScene : PhoneScene() {
    override val columns = 2
    override val cycle = 6f
    override fun pose(value: String) = 4.5f
    override val live = 1
    private val panel = PanelPainter()
    private val r = RectF()

    override fun rest(value: String, t: Float): String? = when {
        t < 0.3f || t > 5.95f -> "shut"
        value == "dual" -> if (t > 1.15f && t < 2.5f) "news" else if (t > 3.95f && t < 5.3f) "controls" else null
        else -> if (t > 1.15f && t < 5.3f) "open" else null
    }

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        val dual = to == "dual"
        val first = spring(t - 0.5f, 200f, 0.95f) - spring(t - 2.5f, 260f, 1f)
        val second = spring(t - 3.3f, 200f, 0.95f) - spring(t - 5.3f, 260f, 1f)
        val shown = clamp(if (dual) first + second else spring(t - 0.5f, 200f, 0.95f) - spring(t - 5.3f, 260f, 1f))
        k.behind(c, s) {
            k.wall(it, s)
            Home.grid(it, s, k, alpha = 1f - 0.85f * shown)
            if (shown > 0.01f) {
                k.fill.shader = null
                k.fill.color = LoxyDesign.withAlpha(if (k.theme == LoxyDesign.THEME_LIGHT) Color.WHITE else Color.BLACK, 0.5f * shown)
                it.drawRect(s, k.fill)
            }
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

/** How the panel opens: pulled down by a finger, let go halfway, and pushed up again. */
class PanelOpeningScene : PhoneScene() {
    override val columns = 2
    override val cycle = 4.4f
    override fun pose(value: String) = LET_GO + 0.04f
    override val live = 1
    private val panel = PanelPainter()

    override fun rest(value: String, t: Float): String? =
        if (t < DOWN || t > UP + 0.75f) "shut" else if (t > LET_GO + 1.1f && t < UP) "open" else null

    private fun progress(style: String, t: Float): Float {
        val k = PanelPlan.stiffness(style)
        val z = PanelPlan.damping(style)
        val pulled = HALF * (1f - (1f - clamp((t - DOWN) / (LET_GO - DOWN))).let { it * it })
        if (t < LET_GO) return pulled
        // the finger's speed carries on: the spring starts a moment inside its way
        val open = lerp(HALF, 1f, spring(t - LET_GO + 0.02f, k, z))
        return if (t < UP) open else 1f - spring(t - UP, k * 1.2f, 1f)
    }

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        val q = progress(to, t)
        val dim = clamp(q / 0.32f)
        k.behind(c, s) {
            k.wall(it, s)
            Home.grid(it, s, k, alpha = 1f - 0.9f * dim)
            if (dim > 0.01f) {
                k.fill.shader = null
                k.fill.color = LoxyDesign.withAlpha(if (k.theme == LoxyDesign.THEME_LIGHT) Color.WHITE else Color.BLACK, 0.5f * dim)
                it.drawRect(s, k.fill)
            }
        }
        val one = k.choice(PanelPainter.LAYOUT, "dual") != "dual"
        panel.opening(c, s, panel.look(k), to, q, if (one) 0 else 1, k)
        if (t > DOWN - 0.1f && t < LET_GO + 0.2f) {
            val on = clamp((t - DOWN + 0.1f) / 0.1f) * clamp((LET_GO + 0.2f - t) / 0.2f)
            k.fill.shader = null
            k.fill.color = LoxyDesign.withAlpha(k.ink, 0.3f * on)
            c.drawCircle(if (one) s.centerX() else s.right - s.width() * 0.2f, s.top + k.dp(24f) + k.dp(620f) * min(q, HALF), k.dp(30f), k.fill)
        }
    }

    private companion object {
        const val DOWN = 0.5f
        const val LET_GO = 1.05f
        const val UP = 3.3f
        const val HALF = 0.46f
    }
}
