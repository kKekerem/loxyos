/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.loxy.common.LoxyDesign
import com.loxy.drawing.Springs
import com.loxy.drawing.pick.PickKit.Companion.clamp
import com.loxy.drawing.pick.PickKit.Companion.lerp

/**
 * The theme, the accent and the colour of the settings' icons, each on a page of the settings: rows with their icons, a
 * switch and a slider, in the very colours the system takes. From one choice to the next the colours flow, nothing jumps.
 */
class ThemeScene(private val key: String) : ScreenScene(0f) {
    override val columns = if (key == ACCENT) 3 else 2
    override val cellHeight = if (key == ACCENT) 84f else 124f
    override val stageHeight = 316f

    /** Everything the page is painted with. */
    private class Look(val ground: Int, val card: Int, val ink: Int, val accent: Int, val glyphs: IntArray, val plates: Float)

    private val r = RectF()
    private val at = RectF()

    private fun look(k: PickKit, value: String): Look {
        val mode = if (key == MODE) value else ""
        val theme = when (mode) {
            "light" -> LoxyDesign.THEME_LIGHT
            "dark" -> LoxyDesign.THEME_DARK
            "extra_dark" -> LoxyDesign.THEME_EXTRA_DARK
            else -> k.theme
        }
        val accent = if (key == ACCENT) k.colors(value).let { if (it == 0) k.accent else it or (0xFF shl 24) } else k.accent
        val ink = LoxyDesign.TEXT_PRIMARY[theme]
        val tint = if (key == ICONS) value else k.choice(ICONS, "accent")
        val glyphs = IntArray(ROWS.size) {
            when (tint) {
                "category", "aosp" -> CATEGORY[it]
                "mono" -> ink
                "gray" -> LoxyDesign.withAlpha(ink, 0.6f)
                else -> accent
            }
        }
        return Look(LoxyDesign.BG[theme], if (theme == LoxyDesign.THEME_EXTRA_DARK) 0xFF0B0B0C.toInt() else LoxyDesign.CARD[theme], ink, accent, glyphs, if (tint == "aosp") 1f else 0f)
    }

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        val b = look(k, to)
        if (from == to) {
            page(c, s, b, k)
        } else {
            val a = look(k, from)
            val q = clamp(p)
            page(c, s, Look(mix(a.ground, b.ground, q), mix(a.card, b.card, q), mix(a.ink, b.ink, q), mix(a.accent, b.accent, q),
                IntArray(ROWS.size) { mix(a.glyphs[it], b.glyphs[it], q) }, lerp(a.plates, b.plates, q)), k)
        }
        // by the sun: the other half of the day over the same page, along a soft diagonal
        val sun = if (key != MODE) 0f else lerp(if (from == "solar") 1f else 0f, if (to == "solar") 1f else 0f, clamp(p))
        if (sun > 0.01f) {
            val n = c.saveLayerAlpha(s, (255 * sun).toInt())
            half.rewind()
            half.moveTo(s.left + s.width() * 0.66f, s.top)
            half.lineTo(s.right, s.top)
            half.lineTo(s.right, s.bottom)
            half.lineTo(s.left + s.width() * 0.66f - s.height() * 0.30f, s.bottom)
            half.close()
            c.clipPath(half)
            page(c, s, look(k, if (k.theme == LoxyDesign.THEME_LIGHT) "dark" else "light"), k)
            c.restoreToCount(n)
        }
    }

    private val half = android.graphics.Path()

    private fun page(c: Canvas, s: RectF, l: Look, k: PickKit) {
        k.fill.shader = null
        k.fill.color = l.ground
        c.drawRect(s, k.fill)
        bar(c, s.left + k.dp(28f), s.top + k.dp(52f), 142f, 20f, LoxyDesign.withAlpha(l.ink, 0.86f), k)
        // the controls first: they carry the accent
        r.set(s.left + k.dp(16f), s.top + k.dp(98f), s.right - k.dp(16f), s.top + k.dp(98f + 118f))
        k.body(c, r, k.dp(30f), l.card)
        bar(c, r.left + k.dp(24f), r.top + k.dp(29f), 138f, 11f, LoxyDesign.withAlpha(l.ink, 0.72f), k)
        at.set(r.right - k.dp(24f + 56f), r.top + k.dp(19f), r.right - k.dp(24f), r.top + k.dp(19f + 32f))
        k.body(c, at, at.height() / 2f, l.accent, 2f)
        k.fill.color = Color.WHITE
        c.drawRoundRect(at.right - k.dp(3f + 32f), at.top + k.dp(3f), at.right - k.dp(3f), at.bottom - k.dp(3f), k.dp(13f), k.dp(13f), k.fill)
        val y = r.bottom - k.dp(33f)
        val x0 = r.left + k.dp(24f)
        val x1 = r.right - k.dp(24f)
        val x = lerp(x0, x1, 0.62f)
        bar(c, x0, y - k.dp(3f), (x1 - x0) / k.unit, 6f, LoxyDesign.withAlpha(l.ink, 0.16f), k)
        bar(c, x0, y - k.dp(3f), (x - x0) / k.unit, 6f, l.accent, k)
        k.fill.color = Color.WHITE
        k.fill.setShadowLayer(k.dp(3f), 0f, k.dp(1f), 0x30000000)
        c.drawRoundRect(x - k.dp(19f), y - k.dp(12f), x + k.dp(19f), y + k.dp(12f), k.dp(12f), k.dp(12f), k.fill)
        k.fill.clearShadowLayer()
        // then the entries
        var top = r.bottom + k.dp(14f)
        var i = 0
        while (i < ROWS.size && top < s.bottom) {
            val rows = if (i == 0) 2 else 3
            r.set(s.left + k.dp(16f), top, s.right - k.dp(16f), top + k.dp(12f + 64f * rows))
            k.body(c, r, k.dp(30f), l.card)
            for (j in 0 until rows) if (i < ROWS.size) entry(c, r, top + k.dp(6f + 64f * j + 32f), i++, l, k)
            top = r.bottom + k.dp(14f)
        }
    }

    private fun entry(c: Canvas, card: RectF, y: Float, i: Int, l: Look, k: PickKit) {
        val x = card.left + k.dp(42f)
        if (l.plates > 0.01f) {
            k.fill.color = LoxyDesign.withAlpha(CATEGORY[i], l.plates)
            c.drawCircle(x, y, k.dp(20f), k.fill)
        }
        val h = k.dp(lerp(13f, 11f, l.plates))
        at.set(x - h, y - h, x + h, y + h)
        k.system(c, ROWS[i], at, if (l.plates > 0.01f) mix(l.glyphs[i], Color.WHITE, l.plates) else l.glyphs[i])
        bar(c, card.left + k.dp(80f), y - k.dp(13f), 104f + 38f * (i * 2 % 3), 10f, LoxyDesign.withAlpha(l.ink, 0.72f), k)
        bar(c, card.left + k.dp(80f), y + k.dp(6f), 176f - 30f * (i % 3), 7f, LoxyDesign.withAlpha(l.ink, 0.32f), k)
    }

    private fun bar(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int, k: PickKit) {
        k.fill.shader = null
        k.fill.color = color
        c.drawRoundRect(x, y, x + k.dp(w), y + k.dp(h), k.dp(h) / 2f, k.dp(h) / 2f, k.fill)
    }

    companion object {
        const val MODE = "loxy_theme_mode"
        const val ACCENT = "loxy_v_accent"
        const val ICONS = "loxy_settings_icon_tint"
        private val ROWS = arrayOf("ic_wifi_signal_4", "ic_qs_bluetooth", "ic_audio_notification", "ic_audio_vol", "ic_qs_ui_mode_night", "ic_qs_battery_saver", "ic_signal_location", "ic_lock_lockdown_round")

        /** As the settings colour these entries by category. */
        private val CATEGORY = intArrayOf(0xFF387AFF.toInt(), 0xFF387AFF.toInt(), 0xFFEC4899.toInt(), 0xFFEC4899.toInt(), 0xFFF59E0B.toInt(), 0xFF10B981.toInt(), 0xFF10B981.toInt(), 0xFF8B5CF6.toInt())

        internal fun mix(a: Int, b: Int, q: Float): Int {
            fun ch(shift: Int) = lerp((a ushr shift and 0xFF).toFloat(), (b ushr shift and 0xFF).toFloat(), q).toInt().coerceIn(0, 255) shl shift
            return ch(24) or ch(16) or ch(8) or ch(0)
        }
    }
}

/** The system's typeface: the time of day and the names of the user's own apps in it. */
class FontScene : PickScene() {
    override val columns = 2
    override val cellHeight = 96f
    override val stageHeight = 236f
    override val still = true
    private val faces = HashMap<String, Typeface>()

    private fun face(k: PickKit, value: String, weight: Int): Typeface =
        faces.getOrPut("$value/$weight") { Typeface.create(k.fonts(value) ?: Typeface.DEFAULT, weight, false) }

    override fun cell(c: Canvas, r: RectF, value: String, t: Float, k: PickKit) {
        k.text.textAlign = Paint.Align.CENTER
        k.text.color = k.ink
        k.text.typeface = face(k, value, 500)
        k.text.textSize = k.dp(34f)
        c.drawText("Aağ", r.centerX(), r.top + r.height() * 0.50f, k.text)
        k.text.typeface = face(k, value, 400)
        k.text.textSize = k.dp(15f)
        k.text.color = k.ink2
        c.drawText(k.time, r.centerX(), r.top + r.height() * 0.76f, k.text)
    }

    override fun stage(c: Canvas, r: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        k.fill.shader = null
        k.fill.color = k.card
        c.drawRect(r, k.fill)
        val q = clamp(p)
        if (from == to || q >= 1f) return words(c, r, to, 1f, 0f, k)
        // the old words leave upwards, the new ones come from below; never both at full strength
        words(c, r, from, 1f - clamp(q * 2.2f), -k.dp(16f) * q, k)
        words(c, r, to, clamp(q * 1.8f - 0.8f), k.dp(18f) * (1f - p), k)
    }

    private fun words(c: Canvas, r: RectF, value: String, a: Float, dy: Float, k: PickKit) {
        if (a <= 0.01f) return
        k.text.textAlign = Paint.Align.LEFT
        val x = r.left + k.dp(28f)
        fun line(s: String, y: Float, size: Float, weight: Int, color: Int) {
            k.text.typeface = face(k, value, weight)
            k.text.textSize = k.dp(size)
            val wide = k.text.measureText(s)
            val room = r.width() - k.dp(56f)
            if (wide > room) k.text.textSize *= room / wide
            k.text.color = LoxyDesign.withAlpha(color, a * Color.alpha(color) / 255f)
            c.drawText(s, x, r.top + k.dp(y) + dy, k.text)
        }
        line(k.time, 78f, 58f, 300, k.ink)
        for ((i, name) in k.icons.take(3).map { it.label }.withIndex()) line(name, 122f + 34f * i, 24f - 4f * i, 700 - 150 * i, k.ink)
        line("ABCÇDEFGĞHIİ abcçdefgğhıi 0123456789", 216f, 14f, 400, k.ink2)
    }
}
