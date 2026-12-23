/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyGlassShape
import com.loxy.drawing.Springs
import com.loxy.drawing.pick.PickKit.Companion.clamp
import com.loxy.drawing.pick.PickKit.Companion.lerp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Item 317.20: a control of the system in use, larger than life on the stage. The measures and springs are those of the
 * framework's own LoxySwitch, LoxySeekBar and LoxyMark; the held knob is the system glass of the place "tutamak".
 */
abstract class ControlScene : PickScene() {
    override val columns = 2
    override val cellHeight = 86f
    override val stageHeight = 188f
    protected val r = RectF()
    protected val knob = RectF()
    protected val track = RectF()
    private val air = RectF()
    private var floor = 0

    abstract fun paint(c: Canvas, r: RectF, value: String, t: Float, k: PickKit)

    /** Times the control is drawn larger than it is. */
    open val large = 2.1f
    open val small = 1.15f

    override fun cell(c: Canvas, r: RectF, value: String, t: Float, k: PickKit) {
        floor = k.ground
        k.at(k.unit * small) { paint(c, r, value, t, k) }
    }

    override fun stage(c: Canvas, r: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        k.fill.shader = null
        k.fill.color = k.card
        c.drawRect(r, k.fill)
        floor = k.card
        val q = clamp(p)
        // the old one goes, the new one comes, on the same spot
        if (from != to && q < 0.5f) shown(c, r, 1f - q * 2f) { k.at(k.unit * large) { paint(c, r, from, 0f, k) } }
        else shown(c, r, if (from == to) 1f else q * 2f - 1f) { k.at(k.unit * large) { paint(c, r, to, t % cycle, k) } }
    }

    private inline fun shown(c: Canvas, r: RectF, a: Float, draw: () -> Unit) {
        val n = if (a < 0.999f) c.saveLayerAlpha(r, (255 * clamp(a)).toInt()) else c.save()
        c.scale(0.92f + 0.08f * a, 0.92f + 0.08f * a, r.centerX(), r.centerY())
        draw()
        c.restoreToCount(n)
    }

    /** [under] and over it the held knob: glass by [held], white by what is left. */
    protected fun knob(c: Canvas, held: Float, k: PickKit, under: (Canvas) -> Unit) {
        val h = clamp(held)
        val round = min(knob.width(), knob.height()) / 2f
        val kind = k.number(KNOB, LoxyGlassShape.CLEAR)
        if (h > 0.01f && kind != 0) {
            air.set(min(track.left, knob.left), min(track.top, knob.top), max(track.right, knob.right), max(track.bottom, knob.bottom))
            air.inset(-k.dp(6f), -k.dp(6f))
            k.behind(c, air) {
                k.fill.shader = null
                k.fill.color = floor
                it.drawRect(air, k.fill)
                under(it)
            }
            k.glass(c, knob, round, kind, h, n = 2f)
        } else {
            under(c)
        }
        val white = if (kind == 0) 1f else 1f - h
        if (white <= 0.01f) return
        k.fill.shader = null
        k.fill.color = LoxyDesign.withAlpha(Color.WHITE, white)
        k.fill.setShadowLayer(k.dp(3f), 0f, k.dp(1.5f), (((if (k.theme == LoxyDesign.THEME_LIGHT) 0x40 else 0x18) * white).toInt() shl 24))
        c.drawRoundRect(knob, round, round, k.fill)
        k.fill.clearShadowLayer()
    }

    protected fun capsule(c: Canvas, r: RectF, color: Int, k: PickKit) {
        k.fill.shader = null
        k.fill.color = color
        val q = min(r.width(), r.height()) / 2f
        c.drawRoundRect(r, q, q, k.fill)
    }

    protected fun dark(k: PickKit) = k.theme != LoxyDesign.THEME_LIGHT

    /** The system's grey for the empty part of a control. */
    protected fun quiet(k: PickKit) = if (dark(k)) 0x5C787880 else 0x33787880

    protected fun hold(t: Float) = Springs.at(t, 700f, 0.74f)

    companion object {
        /** Kind of glass of the knobs (LoxyMaterial's place "tutamak"). */
        const val KNOB = "loxy_cam_yer_tutamak"
    }
}

/** loxy_switch_style, loxy_switch_color: a tap switches it on, then the finger takes the knob and pulls it back. */
class SwitchScene(private val key: String) : ControlScene() {
    override val cycle = 4.2f

    override fun pose(value: String) = LAND + 0.7f

    private fun on(t: Float) = if (t < TAKE) Springs.at(t - TAP - 0.06f, 800f, 0.78f) else 1f - Springs.smooth(PULL, DROP, t)

    override fun paint(c: Canvas, r: RectF, value: String, t: Float, k: PickKit) {
        val style = if (key == STYLE) value else k.choice(STYLE, "standart")
        val accent = (if (key == COLOR) value else k.choice(COLOR, "yesil")) == "vurgu"
        val at = on(t)
        val speed = (at - on(t - 0.008f)) / 0.008f
        val held = hold(t - TAP) - hold(t - LAND) + hold(t - TAKE) - hold(t - DROP)
        if (style == "aosp") return android(c, r, at, held, k)
        val q = clamp(at)
        val green = if (dark(k)) 0xFF30D158.toInt() else 0xFF34C759.toInt()
        val color = LoxyDesign.tint(if (dark(k)) 0xFF39393D.toInt() else 0xFFE9E9EB.toInt(), if (accent) k.accent else green, q)
        val w = k.dp(63f)
        val h = k.dp(28f)
        track.set(r.centerX() - w / 2f, r.centerY() - h / 2f, r.centerX() + w / 2f, r.centerY() + h / 2f)
        val h1 = clamp(held)
        val inset = k.dp(2f)
        val stretch = k.dp(8f) * h1 + min(k.dp(9f), abs(speed) * k.dp(1.6f))
        val lift = k.dp(4f) * h1
        val left = track.left + inset + (w - 2 * inset - k.dp(39f) - stretch) * q
        knob.set(left - lift / 2f, track.top + inset - lift, left + k.dp(39f) + stretch + lift / 2f, track.bottom - inset + lift)
        val outline = style == "cerceveli"
        knob(c, held, k) {
            capsule(it, track, color, k)
            if (outline) {
                k.line.strokeWidth = k.dp(1.5f)
                k.line.color = LoxyDesign.withAlpha(if (dark(k)) 0xFF8E8E93.toInt() else 0xFFAEAEB2.toInt(), 0.6f * (1f - q))
                it.drawRoundRect(track, h / 2f, h / 2f, k.line)
            }
            if (outline || style == "etiketli") marks(it, q, outline, k)
        }
    }

    private fun marks(c: Canvas, q: Float, bold: Boolean, k: PickKit) {
        val free = track.width() - k.dp(4f + 39f)
        val y = track.centerY()
        val bar = k.dp(if (bold) 2.2f else 1.6f)
        val x = track.left + k.dp(2f) + free / 2f
        val h = track.height() * if (bold) 0.20f else 0.18f
        k.fill.shader = null
        k.fill.color = LoxyDesign.withAlpha(Color.WHITE, max(0f, q * 1.6f - 0.6f))
        c.drawRoundRect(x - bar / 2f, y - h, x + bar / 2f, y + h, bar / 2f, bar / 2f, k.fill)
        k.line.strokeWidth = k.dp(if (bold) 2f else 1.4f)
        k.line.color = LoxyDesign.withAlpha(if (dark(k)) 0xFFAEAEB2.toInt() else 0xFFB8B8BD.toInt(), max(0f, (1f - q) * 1.6f - 0.6f))
        c.drawCircle(track.right - k.dp(2f) - free / 2f, y, k.dp(if (bold) 4.4f else 3.8f), k.line)
    }

    /** Material's switch, as an app without the Loxy one shows it. */
    private fun android(c: Canvas, r: RectF, at: Float, held: Float, k: PickKit) {
        val q = clamp(at)
        val w = k.dp(52f)
        val h = k.dp(32f)
        track.set(r.centerX() - w / 2f, r.centerY() - h / 2f, r.centerX() + w / 2f, r.centerY() + h / 2f)
        val grey = if (dark(k)) 0xFF938F99.toInt() else 0xFF79747E.toInt()
        capsule(c, track, LoxyDesign.tint(if (dark(k)) 0xFF36343B.toInt() else 0xFFE6E0E9.toInt(), k.accent, q), k)
        k.line.strokeWidth = k.dp(2f)
        k.line.color = LoxyDesign.withAlpha(grey, 1f - q)
        knob.set(track)
        knob.inset(k.dp(1f), k.dp(1f))
        c.drawRoundRect(knob, h / 2f, h / 2f, k.line)
        val size = lerp(lerp(8f, 12f, q), 14f, clamp(held))
        k.fill.color = LoxyDesign.tint(grey, if (Color.luminance(k.accent) > 0.4f) 0xFF10131A.toInt() else Color.WHITE, q)
        c.drawCircle(lerp(track.left + h / 2f, track.right - h / 2f, at), track.centerY(), k.dp(size), k.fill)
    }

    companion object {
        const val STYLE = "loxy_switch_style"
        const val COLOR = "loxy_switch_color"
        private const val TAP = 0.6f
        private const val LAND = TAP + 0.15f
        private const val TAKE = 2.2f
        private const val PULL = 2.5f
        private const val DROP = 3.1f
    }
}

/** loxy_slider_style: the finger takes the thumb, pulls it far and half back, and a tap sends it to where it was. */
class SliderScene : ControlScene() {
    override val cycle = 4.8f
    override val large = 1.35f
    override val small = 0.72f

    override fun pose(value: String) = 2.05f

    private fun at(t: Float) = 0.28f + 0.50f * Springs.smooth(TAKE + 0.25f, 1.35f, t) - 0.26f * Springs.smooth(1.5f, LEAVE - 0.2f, t) -
        0.24f * Springs.at(t - TAP, 900f, 0.85f)

    override fun paint(c: Canvas, r: RectF, value: String, t: Float, k: PickKit) {
        val held = hold(t - TAKE) - hold(t - LEAVE) + hold(t - TAP) - hold(t - TAP - 0.12f)
        val h1 = clamp(held)
        val v = at(t)
        val y = r.centerY()
        val room = k.dp(34f)
        val l = r.left + room
        val e = r.right - room
        val x = lerp(l, e, v)
        when (value) {
            "m3" -> {
                val gap = k.dp(6f + 2f)
                val h = k.dp(16f)
                val q = k.dp(3f)
                track.set(l - k.dp(10f), y - h / 2f, x - gap, y + h / 2f)
                piece(c, k.accent, h / 2f, q, k)
                track.set(x + gap, y - h / 2f, e + k.dp(10f), y + h / 2f)
                piece(c, LoxyDesign.withAlpha(k.accent, 0.28f), q, h / 2f, k)
                val w = k.dp(4f - 2f * h1)
                knob.set(x - w / 2f, y - k.dp(22f), x + w / 2f, y + k.dp(22f))
                capsule(c, knob, k.accent, k)
            }
            "thick", "thin" -> {
                val thin = value == "thin"
                val h = k.dp(if (thin) LoxyDesign.SLIDER_TRACK_THIN else lerp(LoxyDesign.SLIDER_TRACK, LoxyDesign.SLIDER_TRACK_PRESSED, held))
                val d = k.dp(if (thin) lerp(20f, 24f, held) else lerp(LoxyDesign.SLIDER_KNOB, LoxyDesign.SLIDER_KNOB_PRESSED, held))
                rail(c, l - h / 2f, e + h / 2f, y, h, x, k)
                if (!thin) k.fill.setShadowLayer(k.dp(2f), 0f, k.dp(1f), 0x33000000)
                k.fill.color = if (thin) k.accent else Color.WHITE
                c.drawCircle(x, y, d / 2f, k.fill)
                k.fill.clearShadowLayer()
            }
            else -> {
                val h = k.dp(6f)
                val w = k.dp(38f + 14f * h1)
                val tall = k.dp(24f + 8f * h1)
                // drawn out along its way, as a drop is
                val tail = max(-k.dp(12f), min(k.dp(12f), (at(t - 0.05f) - v) * (e - l) * 0.6f * h1))
                knob.set(x - w / 2f + min(0f, tail), y - tall / 2f, x + w / 2f + max(0f, tail), y + tall / 2f)
                knob.inset(0f, abs(tail) * 0.10f)
                track.set(l - k.dp(19f), y - h / 2f, e + k.dp(19f), y + h / 2f)
                knob(c, held, k) { rail(it, l - k.dp(19f), e + k.dp(19f), y, h, x, k) }
            }
        }
    }

    private fun rail(c: Canvas, l: Float, e: Float, y: Float, h: Float, x: Float, k: PickKit) {
        r.set(l, y - h / 2f, e, y + h / 2f)
        capsule(c, r, quiet(k), k)
        r.right = max(l + h, x)
        capsule(c, r, k.accent, k)
    }

    private val shape = Path()

    /** One of Material's two halves: round at the outside, nearly straight at the gap. */
    private fun piece(c: Canvas, color: Int, a: Float, b: Float, k: PickKit) {
        if (track.width() < 1f) return
        shape.rewind()
        shape.addRoundRect(track, floatArrayOf(a, a, b, b, b, b, a, a), Path.Direction.CW)
        k.fill.shader = null
        k.fill.color = color
        c.drawPath(shape, k.fill)
    }

    private companion object {
        const val TAKE = 0.5f
        const val LEAVE = 2.5f
        const val TAP = 3.5f
    }
}

/** loxy_check_style: a box, a choice and a line of a list are ticked one after another, and let go again. */
class CheckScene : ControlScene() {
    override val cycle = 3.8f
    override val large = 2f
    override val small = 1.05f

    override fun pose(value: String) = 2f

    private val whole = Path()
    private val part = Path()
    private val measure = PathMeasure()

    override fun paint(c: Canvas, r: RectF, value: String, t: Float, k: PickKit) {
        for (i in 0..2) {
            val q = Springs.at(t - ON - i * 0.28f, 520f, 0.62f) - Springs.at(t - OFF - i * 0.2f, 520f, 0.62f)
            val x = r.centerX() + (i - 1) * k.dp(44f)
            if (value == "aosp") android(c, x, r.centerY(), clamp(q), i, k) else mark(c, x, r.centerY(), q, i, k)
        }
    }

    private fun mark(c: Canvas, x: Float, y: Float, raw: Float, kind: Int, k: PickKit) {
        val a = max(0f, raw)
        val on = min(1f, a)
        val radius = k.dp(11f) * (1f + max(-0.12f, min(0f, raw)) * 1.2f)
        if (kind == TICK) {
            if (a > 0.01f) tick(c, x, y, radius * 0.95f, on, k.accent, 2.4f, k)
            return
        }
        k.fill.shader = null
        k.fill.color = quiet(k)
        c.drawCircle(x, y, radius, k.fill)
        if (a <= 0.01f) return
        if (kind == CHOICE) {
            k.fill.color = k.accent
            c.drawCircle(x, y, radius * min(1f, a * 1.25f), k.fill)
            k.fill.color = Color.WHITE
            c.drawCircle(x, y, radius * 0.38f * clamp((a - 0.35f) / 0.65f) * max(1f, a), k.fill)
            return
        }
        c.save()
        c.translate(0f, (1f - on) * k.dp(4f))
        val z = 0.86f + 0.14f * max(on, min(1.06f, a))
        c.scale(z, z, x, y)
        k.fill.color = LoxyDesign.withAlpha(k.accent, on)
        c.drawCircle(x, y, radius, k.fill)
        tick(c, x, y, radius * 0.62f, on, Color.WHITE, 2.2f, k)
        c.restore()
    }

    private fun tick(c: Canvas, x: Float, y: Float, r: Float, on: Float, color: Int, width: Float, k: PickKit) {
        whole.rewind()
        whole.moveTo(x - r * 0.72f, y + r * 0.04f)
        whole.lineTo(x - r * 0.22f, y + r * 0.52f)
        whole.lineTo(x + r * 0.78f, y - r * 0.52f)
        measure.setPath(whole, false)
        part.rewind()
        measure.getSegment(0f, measure.length * on, part, true)
        k.line.strokeWidth = k.dp(width)
        k.line.color = color
        c.drawPath(part, k.line)
    }

    /** Material's marks. */
    private fun android(c: Canvas, x: Float, y: Float, on: Float, kind: Int, k: PickKit) {
        val grey = if (dark(k)) 0xFFCAC4D0.toInt() else 0xFF49454F.toInt()
        k.fill.shader = null
        k.line.strokeWidth = k.dp(2f)
        if (kind != BOX) {
            k.line.color = LoxyDesign.tint(grey, k.accent, on)
            c.drawCircle(x, y, k.dp(9f), k.line)
            k.fill.color = k.accent
            c.drawCircle(x, y, k.dp(5f) * on, k.fill)
            return
        }
        r.set(x - k.dp(8f), y - k.dp(8f), x + k.dp(8f), y + k.dp(8f))
        k.line.color = LoxyDesign.tint(grey, k.accent, on)
        c.drawRoundRect(r, k.dp(2f), k.dp(2f), k.line)
        k.fill.color = LoxyDesign.withAlpha(k.accent, on)
        c.drawRoundRect(r, k.dp(2f), k.dp(2f), k.fill)
        tick(c, x, y, k.dp(8f), on, if (Color.luminance(k.accent) > 0.4f) 0xFF10131A.toInt() else Color.WHITE, 2f, k)
    }

    private companion object {
        const val ON = 0.5f
        const val OFF = 2.5f
        const val BOX = 0
        const val CHOICE = 1
        const val TICK = 2
    }
}

/** What the alert and the menu stand over: an app of this phone, its texts as lines. */
internal fun page(c: Canvas, s: RectF, k: PickKit, dots: Boolean) {
    val light = k.theme == LoxyDesign.THEME_LIGHT
    k.fill.shader = null
    k.fill.color = if (light) 0xFFF4F4F7.toInt() else 0xFF0B0B0D.toInt()
    c.drawRect(s, k.fill)
    val r = RectF()
    val ink = if (light) Color.BLACK else Color.WHITE
    fun line(x: Float, y: Float, w: Float, h: Float, a: Float) {
        r.set(x, y, x + w, y + h)
        k.fill.color = LoxyDesign.withAlpha(ink, a)
        c.drawRoundRect(r, h / 2f, h / 2f, k.fill)
    }
    line(s.left + k.dp(28f), s.top + k.dp(66f), k.dp(150f), k.dp(20f), 0.80f)
    if (dots) for (i in -1..1) {
        k.fill.color = LoxyDesign.withAlpha(ink, 0.85f)
        c.drawCircle(s.right - k.dp(40f), s.top + k.dp(76f) + i * k.dp(7f), k.dp(2.4f), k.fill)
    }
    var y = s.top + k.dp(122f)
    var i = 0
    while (y < s.bottom) {
        r.set(s.left + k.dp(16f), y, s.right - k.dp(16f), y + k.dp(76f))
        k.body(c, r, k.dp(26f), if (light) Color.WHITE else 0xFF1A1A1D.toInt())
        if (k.icons.isNotEmpty()) Home.icon(c, s.left + k.dp(52f), y + k.dp(38f), k.dp(44f), i, k)
        line(s.left + k.dp(92f), y + k.dp(24f), k.dp(if (i % 2 == 0) 130f else 170f), k.dp(10f), 0.62f)
        line(s.left + k.dp(92f), y + k.dp(44f), k.dp(if (i % 3 == 0) 210f else 180f), k.dp(8f), 0.28f)
        y += k.dp(86f)
        i++
    }
}

/** loxy_alert_style: an alert comes, its button is pressed, it goes. */
class AlertScene : ScreenScene(0.5f) {
    override val cellHeight = 128f
    override val stageHeight = 262f
    override val cycle = 4f
    override val still = false
    private val card = RectF()
    private val b = RectF()

    override fun pose(value: String) = 1.5f

    private fun word(id: Int) = Resources.getSystem().getString(id)

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        val stock = to == "aosp"
        val at = if (stock) Springs.at(t - SHOW, 700f, 1f) else Springs.at(t - SHOW, 600f, 0.8f)
        val gone = Springs.at(t - HIDE, 900f, 1f)
        val seen = clamp(Springs.at(t - SHOW, 600f, 1f)) * (1f - clamp(gone))
        k.behind(c, s) {
            page(it, s, k, false)
            k.fill.color = LoxyDesign.withAlpha(Color.BLACK, (if (stock) 0.32f else 0.20f) * seen)
            it.drawRect(s, k.fill)
        }
        if (seen <= 0.01f) return
        val z = if (stock) 0.92f + 0.08f * at else 1.12f - 0.12f * at
        val w = k.dp(if (stock) 320f else 340f)
        val h = k.dp(if (stock) 172f else 186f)
        card.set(s.centerX() - w / 2f, s.centerY() - h / 2f, s.centerX() + w / 2f, s.centerY() + h / 2f)
        scale(card, z)
        val light = k.theme == LoxyDesign.THEME_LIGHT
        val glass = k.number("loxy_cam_yer_uyari", LoxyGlassShape.HEAVY)
        if (stock || glass == 0) k.body(c, card, k.dp(if (stock) 28f else 34f), LoxyDesign.withAlpha(if (light) 0xFFECE6F0.toInt() else 0xFF2B2930.toInt(), seen), 2f)
        else k.glass(c, card, k.dp(34f) * z, glass, seen)
        val pressed = Springs.at(t - PRESS, 500f, 0.6f) - Springs.at(t - PRESS - 0.14f, 500f, 0.6f)
        c.save()
        c.scale(z, z, s.centerX(), s.centerY())
        val l = s.centerX() - w / 2f
        val top = s.centerY() - h / 2f
        line(c, l + k.dp(24f), top + k.dp(26f), k.dp(170f), k.dp(13f), 0.85f * seen, k)
        line(c, l + k.dp(24f), top + k.dp(56f), k.dp(262f), k.dp(9f), 0.42f * seen, k)
        line(c, l + k.dp(24f), top + k.dp(74f), k.dp(196f), k.dp(9f), 0.42f * seen, k)
        val ink = LoxyDesign.withAlpha(k.ink, seen)
        if (stock) {
            val y = top + h - k.dp(32f)
            val color = LoxyDesign.withAlpha(k.accent, seen)
            k.label(c, word(android.R.string.ok), l + w - k.dp(28f), y, 15f, 600, color, Paint.Align.RIGHT)
            k.label(c, word(android.R.string.cancel), l + w - k.dp(52f) - k.textWidth(word(android.R.string.ok), 15f, 600), y, 15f, 600, color, Paint.Align.RIGHT)
        }
        c.restore()
        if (stock) return
        val place = k.number("loxy_cam_yer_dugme", LoxyGlassShape.LIGHT)
        for (i in 0..1) {
            val bw = (w - k.dp(48f)) / 2f
            val x = l + k.dp(20f) + i * (bw + k.dp(8f))
            b.set(x, top + h - k.dp(68f), x + bw, top + h - k.dp(20f))
            // from the screen's middle, as the card
            b.set(s.centerX() + (b.left - s.centerX()) * z, s.centerY() + (b.top - s.centerY()) * z, s.centerX() + (b.right - s.centerX()) * z, s.centerY() + (b.bottom - s.centerY()) * z)
            if (i == 1) scale(b, 1f + 0.085f * pressed)
            // on the frosted card the button bends what the card lets through
            if (place == 0) k.body(c, b, b.height() / 2f, if (i == 1) LoxyDesign.withAlpha(k.accent, seen) else LoxyDesign.withAlpha(k.ink, 0.12f * seen))
            else k.glass(c, b, b.height() / 2f, max(place, glass), seen, if (i == 1) PickGlass.inside(k.accent) else 0)
            k.label(c, word(if (i == 1) android.R.string.ok else android.R.string.cancel), b.centerX(), b.centerY() + k.dp(5.6f), 16f, 600,
                if (i == 1) LoxyDesign.withAlpha(Color.WHITE, seen) else ink)
        }
    }

    private fun scale(r: RectF, z: Float) = r.inset(r.width() * (1f - z) / 2f, r.height() * (1f - z) / 2f)

    private fun line(c: Canvas, x: Float, y: Float, w: Float, h: Float, a: Float, k: PickKit) {
        k.fill.shader = null
        k.fill.color = LoxyDesign.withAlpha(k.ink, a)
        c.drawRoundRect(x, y, x + w, y + h, h / 2f, h / 2f, k.fill)
    }

    private companion object {
        const val SHOW = 0.45f
        const val PRESS = 2.4f
        const val HIDE = 2.65f
    }
}

/** loxy_menu_style: the three dots are tapped; the glass flows out of them and back. The numbers are LoxyMenu's. */
class MenuScene : ScreenScene(0f) {
    override val cellHeight = 128f
    override val stageHeight = 262f
    override val cycle = 3.6f
    override val still = false
    private val button = RectF()
    private val card = RectF()
    private val now = RectF()

    override fun pose(value: String) = SHOW + 0.13f

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        k.behind(c, s) { page(it, s, k, true) }
        val cx = s.right - k.dp(40f)
        val cy = s.top + k.dp(76f)
        val b = k.dp(20f)
        card.set(s.right - k.dp(16f + 232f), s.top + k.dp(56f), s.right - k.dp(16f), s.top + k.dp(56f + 16f + ROWS * 48f))
        button.set(cx - b, max(cy - b, card.top), cx + b, max(cy - b, card.top) + 2f * b)
        val down = Springs.at(t - SHOW + 0.1f, 900f, 0.8f) - Springs.at(t - SHOW - 0.05f, 900f, 0.8f)
        if (down > 0.01f) {
            k.fill.shader = null
            k.fill.color = LoxyDesign.withAlpha(k.ink, 0.16f * clamp(down))
            c.drawCircle(cx, cy, k.dp(22f), k.fill)
        }
        val light = k.theme == LoxyDesign.THEME_LIGHT
        if (to == "aosp") {
            // Android's: the finished card fades in, a little smaller at first
            val q = Springs.at(t - SHOW, 700f, 1f)
            val a = clamp(q) * (1f - clamp(Springs.at(t - HIDE, 1200f, 1f)))
            if (a <= 0.01f) return
            val z = 0.9f + 0.1f * q
            c.save()
            c.scale(z, z, card.right, card.top)
            k.body(c, card, k.dp(16f), LoxyDesign.withAlpha(if (light) 0xFFF3EDF7.toInt() else 0xFF2B2930.toInt(), a), 2f)
            rows(c, a, k)
            c.restore()
            return
        }
        val q = Springs.at(t - SHOW, 273f, 0.78f) - Springs.at(t - HIDE, 520f, 1f)
        if (q <= 0.002f) return
        val e = clamp(q)
        now.set(lerp(button.left, card.left, e), lerp(button.top, card.top, e), lerp(button.right, card.right, e), lerp(button.bottom, card.bottom, e))
        val swell = max(0f, q - 1f)
        now.inset(-now.width() * swell / 2f, -now.height() * swell / 2f)
        val kind = k.number("loxy_cam_yer_menu", LoxyGlassShape.HEAVY)
        val radius = min(min(now.width(), now.height()) / 2f, lerp(button.height() / 2f, k.dp(26f), e))
        val seen = clamp(q / 0.10f)
        if (kind == 0) k.body(c, now, radius, LoxyDesign.withAlpha(if (light) Color.WHITE else 0xFF1E1E21.toInt(), seen)) else k.glass(c, now, radius, kind, seen)
        // the rows come once there is room for them
        val a = clamp(Springs.at(t - SHOW - 0.075f, 420f, 1f)) * (1f - clamp(Springs.at(t - HIDE, 1500f, 1f)))
        if (a > 0.01f) k.clipped(c, now, radius) {
            // as large as the glass is by now, so that no row is ever cut
            val z = min(1f, now.width() / card.width())
            c.save()
            c.translate(now.left, now.top)
            c.scale(z, z)
            c.translate(-card.left, -card.top)
            rows(c, a, k)
            c.restore()
        }
    }

    private fun rows(c: Canvas, a: Float, k: PickKit) {
        k.fill.shader = null
        for (i in 0 until ROWS) {
            val y = card.top + k.dp(8f + 48f * i + 24f)
            k.fill.color = LoxyDesign.withAlpha(k.ink, 0.86f * a)
            c.drawCircle(card.left + k.dp(30f), y, k.dp(8f), k.fill)
            c.drawRoundRect(card.left + k.dp(56f), y - k.dp(5f), card.left + k.dp(56f + WIDTH[i]), y + k.dp(5f), k.dp(5f), k.dp(5f), k.fill)
        }
    }

    private companion object {
        const val SHOW = 0.55f
        const val HIDE = 2.5f
        const val ROWS = 4
        val WIDTH = floatArrayOf(96f, 132f, 84f, 118f)
    }
}
