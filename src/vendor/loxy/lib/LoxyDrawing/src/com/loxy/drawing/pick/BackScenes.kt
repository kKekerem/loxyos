/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.animation.PathInterpolator
import com.loxy.common.LoxyDesign
import com.loxy.drawing.Springs.lerp
import com.loxy.drawing.Springs.smooth
import com.loxy.drawing.window.BackPlan
import com.loxy.drawing.window.Curve
import com.loxy.drawing.window.PageFrame
import com.loxy.drawing.window.PagePlan
import com.loxy.drawing.window.WindowFrame
import com.loxy.drawing.window.WindowPlan
import com.loxy.drawing.window.WindowTuning
import kotlin.math.round

/**
 * The back gesture, the way it looks everywhere: an entry of an app's page is tapped and its own page comes ([PagePlan]); a
 * finger from the left side takes it back ([BackPlan]) to the page before; the next one takes the app home the way that is
 * set for closing, and it opens again.
 */
class BackScene : PhoneScene() {
    override val cycle = 8f
    private val painter = AppWindowPainter()
    private val pages = PagePainter()
    private val icon = RectF()
    private val held = RectF()
    private val out = RectF()
    private val at = WindowFrame()
    private val over = PageFrame()
    private val under = PageFrame()
    private val plans = HashMap<String, BackPlan>()
    private val changes = HashMap<String, PagePlan>()
    private var home: WindowPlan? = null
    private var open: WindowPlan? = null
    private var curve: Curve? = null

    override fun pose(value: String) = APART + LET_GO - 0.05f

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        if (t < APART) inApp(c, s, to, t, k) else toHome(c, s, to, t - APART, k)
    }

    /** How far the finger has come [t] seconds after it touched the screen, as a share of the screen's width. */
    private fun finger(t: Float) = smooth(0f, SWIPE + 0.25f, t.coerceAtMost(SWIPE)) / smooth(0f, SWIPE + 0.25f, SWIPE)

    private fun spring(k: PickKit) = curve ?: PagePlan.curve(WindowTuning(k.values)).also { curve = it }

    private fun back(style: String, k: PickKit) = plans.getOrPut(style) { BackPlan(style, WindowTuning(k.values)) }

    /** From the list to the page behind an entry, and back with a finger. */
    private fun inApp(c: Canvas, s: RectF, style: String, t: Float, k: PickKit) {
        val change = changes.getOrPut(style) { PagePlan(style) }
        val corner = k.dp(SCREEN_RADIUS)
        k.fill.shader = null
        k.fill.color = Color.BLACK
        c.drawRect(s, k.fill)
        val f = finger(t - TAKE)
        val dx = WAY * s.width() * f
        val dy = 0.05f * s.height() * f
        var seen = 1f
        var share = 0f
        when {
            t < TAP -> Unit
            t < TAKE -> {
                val e = spring(k).at(t - TAP)
                change.top(e, 1, s.width(), over)
                seen = over.alpha
                share = e
                val w = s.width() * over.scale
                val h = s.height() * over.scale
                out.set(s.centerX() + over.x - w / 2f, s.centerY() + over.y - h / 2f, s.centerX() + over.x + w / 2f, s.centerY() + over.y + h / 2f)
            }
            else -> {
                val reach = dx / s.width()
                val q = EASE.getInterpolation(reach)
                back(style, k).at(q, reach, 1, dx, dy, s, corner, k.unit, at)
                out.set(at.window)
                share = change.share(q, reach, 1)
                if (t > TAKE + SWIPE) {
                    held.set(out)
                    change.gone(held, s, 1, k.dp(8f), out)
                    val room = out.centerX() - held.centerX()
                    val e = spring(k).from(t - TAKE - SWIPE, 0f, 1f, if (room > 1f) SPEED * s.width() / room else 0f).coerceIn(0f, 1f)
                    seen = change.leaving(e)
                    share *= 1f - e
                    out.set(lerp(held.left, out.left, e), lerp(held.top, out.top, e), lerp(held.right, out.right, e), lerp(held.bottom, out.bottom, e))
                }
            }
        }
        change.under(share, 1, s.width(), under)
        pages.draw(c, s, 0, s.centerX() + under.x, s.centerY() + under.y, under.scale, 1f, k)
        if (under.dim > 0.003f) {
            k.fill.color = LoxyDesign.withAlpha(Color.BLACK, under.dim)
            c.drawRect(s, k.fill)
        }
        if (share > 0f && out.left < s.right) pages.draw(c, s, 1, out.centerX(), out.centerY(), out.width() / s.width(), seen, k)
        Home.bar(c, s, k, k.theme != LoxyDesign.THEME_LIGHT)
        val tap = smooth(TAP - 0.18f, TAP - 0.04f, t) * (1f - smooth(TAP, TAP + 0.18f, t))
        if (tap > 0f) dot(c, s.left + 0.42f * s.width(), s.top + k.dp(pages.entry), tap, k)
        val on = smooth(TAKE - 0.15f, TAKE, t) * (1f - smooth(TAKE + SWIPE, TAKE + SWIPE + 0.2f, t))
        if (on > 0f) dot(c, s.left + k.dp(10f) + dx, s.top + s.height() * 0.56f + dy, on, k)
    }

    /** From the app to the home screen. */
    private fun toHome(c: Canvas, s: RectF, style: String, t: Float, k: PickKit) {
        val f = painter.frame
        val corner = k.dp(SCREEN_RADIUS)
        Home.place(s, k, APP, icon)
        val round = icon.width() * AppWindowPainter.ICON_RADIUS
        val far = finger(t)
        val dx = WAY * s.width() * far
        val dy = 0.05f * s.height() * far
        if (t >= BACK) {
            val plan = open ?: WindowPlan.of(k.values, true).also { open = it }
            plan.open(t - BACK, icon, round, s, corner, f)
        } else {
            val reach = dx / s.width()
            back(style, k).at(EASE.getInterpolation(reach), reach, 1, dx, dy, s, corner, k.unit, f)
            if (t > SWIPE) {
                held.set(f.window)
                val close = home ?: WindowPlan.of(k.values, false).also { home = it }
                close.carry(f)
                close.close(t - SWIPE, held, f.radius, SPEED * s.width(), 0f, icon, round, s, f)
            }
        }
        painter.draw(c, s, APP, icon, k) { x, top, scale, seen -> pages.draw(c, s, 0, x, top + s.height() * scale / 2f, scale, seen, k) }
        val on = smooth(-0.15f, 0f, t) * (1f - smooth(SWIPE, SWIPE + 0.2f, t))
        if (on > 0f) dot(c, s.left + k.dp(10f) + dx, s.top + s.height() * 0.56f + dy, on, k)
    }

    private fun dot(c: Canvas, x: Float, y: Float, on: Float, k: PickKit) {
        k.fill.shader = null
        k.fill.color = if (k.theme == LoxyDesign.THEME_LIGHT) LoxyDesign.withAlpha(Color.BLACK, 0.22f * on) else LoxyDesign.withAlpha(Color.WHITE, 0.34f * on)
        c.drawCircle(x, y, k.dp(26f), k.fill)
    }

    private companion object {
        /** In the app: the entry is tapped, the finger comes for the new page. */
        const val TAP = 0.6f
        const val TAKE = 1.95f
        /** The finger's way until it lets go. */
        const val SWIPE = 0.95f
        /** When the app's own way home begins. */
        const val APART = 4f
        const val LET_GO = SWIPE
        const val BACK = 2.75f
        const val WAY = 0.62f
        const val SPEED = 0.5f
        const val APP = 14

        /** The launcher's Interpolators.BACK_GESTURE. */
        val EASE = PathInterpolator(0.1f, 0.1f, 0f, 1f)
    }
}

/** Two pages of Settings: the list, and the page behind its entry "Ekran". */
internal class PagePainter {
    private val r = RectF()
    private val at = RectF()

    /** Where the entry that opens the second page is, dp from the top of the screen. */
    val entry = TOP + 3 * PAD + GAP + ROW * (TAPPED + 0.5f)

    /** Page [n], [scale] times the size of the screen [s], with its middle at [cx], [cy]. */
    fun draw(c: Canvas, s: RectF, n: Int, cx: Float, cy: Float, scale: Float, alpha: Float, k: PickKit) {
        if (alpha <= 0.003f || scale <= 0f) return
        c.save()
        c.translate(round(cx), round(cy))
        c.scale(scale, scale)
        r.set(-s.width() / 2f, -s.height() / 2f, s.width() / 2f, s.height() / 2f)
        k.still(c, r, "page $n", alpha, { _, _ -> }, { on, all -> page(on, all, n, k) })
        c.restore()
    }

    private fun page(c: Canvas, s: RectF, n: Int, k: PickKit) {
        val ink = LoxyDesign.TEXT_PRIMARY[k.theme]
        val card = if (k.theme == LoxyDesign.THEME_EXTRA_DARK) 0xFF0F0F11.toInt() else LoxyDesign.CARD[k.theme]
        val round = k.dp(PhoneScene.SCREEN_RADIUS)
        k.fill.shader = null
        k.fill.color = LoxyDesign.BG[k.theme]
        c.drawRoundRect(s, round, round, k.fill)
        if (n == 0) {
            k.label(c, "Ayarlar", s.left + k.dp(28f), s.top + k.dp(84f), 30f, 700, ink, Paint.Align.LEFT)
            var top = s.top + k.dp(TOP)
            var i = 0
            for (rows in intArrayOf(2, 3, 3, 3)) {
                val box = RectF(s.left + k.dp(16f), top, s.right - k.dp(16f), top + k.dp(2 * PAD + ROW * rows))
                if (box.bottom > s.bottom - k.dp(20f)) break
                k.body(c, box, k.dp(30f), card)
                for (j in 0 until rows) row(c, box, box.top + k.dp(PAD + ROW * (j + 0.5f)), LIST[i], GLYPHS[i++], ink, k)
                top = box.bottom + k.dp(GAP)
            }
            return
        }
        // the round button that also goes back
        at.set(s.left + k.dp(20f), s.top + k.dp(50f), s.left + k.dp(64f), s.top + k.dp(94f))
        k.fill.color = card
        c.drawOval(at, k.fill)
        k.line.color = ink
        k.line.strokeWidth = k.dp(2.4f)
        c.drawLine(at.centerX() + k.dp(3.5f), at.centerY() - k.dp(7f), at.centerX() - k.dp(3.5f), at.centerY(), k.line)
        c.drawLine(at.centerX() - k.dp(3.5f), at.centerY(), at.centerX() + k.dp(3.5f), at.centerY() + k.dp(7f), k.line)
        k.label(c, "Ekran", s.left + k.dp(80f), s.top + k.dp(82f), 26f, 700, ink, Paint.Align.LEFT)
        val box = RectF(s.left + k.dp(16f), s.top + k.dp(TOP), s.right - k.dp(16f), s.top + k.dp(TOP + 108f))
        k.body(c, box, k.dp(30f), card)
        k.label(c, "Parlaklık", box.left + k.dp(24f), box.top + k.dp(36f), 17f, 500, ink, Paint.Align.LEFT)
        val y = box.bottom - k.dp(34f)
        val x0 = box.left + k.dp(24f)
        val x1 = box.right - k.dp(24f)
        val x = lerp(x0, x1, 0.62f)
        bar(c, x0, x1, y, LoxyDesign.withAlpha(ink, 0.16f), k)
        bar(c, x0, x, y, k.accent, k)
        knob(c, x - k.dp(19f), y - k.dp(12f), x + k.dp(19f), y + k.dp(12f), k)
        val list = RectF(box.left, box.bottom + k.dp(GAP), box.right, box.bottom + k.dp(GAP + 2 * PAD + ROW * PAGE.size))
        k.body(c, list, k.dp(30f), card)
        for (j in PAGE.indices) {
            val cy = list.top + k.dp(PAD + ROW * (j + 0.5f))
            k.label(c, PAGE[j], list.left + k.dp(24f), cy + k.dp(6f), 17f, 500, ink, Paint.Align.LEFT)
            if (j >= SWITCHES) continue
            val on = j == 0 == (k.theme != LoxyDesign.THEME_LIGHT) || j != 0
            at.set(list.right - k.dp(24f + 56f), cy - k.dp(16f), list.right - k.dp(24f), cy + k.dp(16f))
            k.fill.color = if (on) k.accent else LoxyDesign.withAlpha(ink, 0.16f)
            c.drawRoundRect(at, k.dp(16f), k.dp(16f), k.fill)
            val left = if (on) at.right - k.dp(3f + 32f) else at.left + k.dp(3f)
            knob(c, left, at.top + k.dp(3f), left + k.dp(32f), at.bottom - k.dp(3f), k)
        }
    }

    private fun row(c: Canvas, box: RectF, y: Float, name: String, glyph: String, ink: Int, k: PickKit) {
        val h = k.dp(13f)
        val x = box.left + k.dp(42f)
        at.set(x - h, y - h, x + h, y + h)
        k.system(c, glyph, at, k.accent)
        k.label(c, name, box.left + k.dp(80f), y + k.dp(6f), 17f, 500, ink, Paint.Align.LEFT)
    }

    private fun bar(c: Canvas, x0: Float, x1: Float, y: Float, color: Int, k: PickKit) {
        k.fill.shader = null
        k.fill.color = color
        c.drawRoundRect(x0, y - k.dp(3f), x1, y + k.dp(3f), k.dp(3f), k.dp(3f), k.fill)
    }

    private fun knob(c: Canvas, l: Float, t: Float, r: Float, b: Float, k: PickKit) {
        k.fill.shader = null
        k.fill.color = Color.WHITE
        k.fill.setShadowLayer(k.dp(3f), 0f, k.dp(1f), 0x30000000)
        c.drawRoundRect(l, t, r, b, (b - t) / 2f, (b - t) / 2f, k.fill)
        k.fill.clearShadowLayer()
    }

    private companion object {
        const val TOP = 118f
        const val ROW = 60f
        const val PAD = 6f
        const val GAP = 14f
        const val TAPPED = 4
        const val SWITCHES = 2
        val LIST = arrayOf("Wi-Fi", "Bluetooth", "Bildirimler", "Ses", "Ekran", "Pil", "Konum", "Güvenlik", "Uygulamalar", "Depolama", "Sistem")
        val GLYPHS = arrayOf("ic_wifi_signal_4", "ic_qs_bluetooth", "ic_notifications", "ic_audio_vol", "ic_qs_ui_mode_night", "ic_qs_battery_saver",
            "ic_signal_location", "ic_lock_lockdown_round", "ic_apps", "ic_folder_24dp", "ic_settings_24dp")
        val PAGE = arrayOf("Karanlık tema", "Otomatik parlaklık", "Yazı boyutu", "Ekran zaman aşımı")
    }
}
