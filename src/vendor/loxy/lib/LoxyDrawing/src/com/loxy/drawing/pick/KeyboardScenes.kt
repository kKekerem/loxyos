/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyGlassShape
import com.loxy.common.LoxySquircle
import com.loxy.drawing.Springs
import com.loxy.drawing.typing.KeyPress
import com.loxy.drawing.typing.KeyboardLook
import com.loxy.drawing.typing.TypingPainter
import kotlin.math.min

/** The Loxy keyboard with the user's colours and height, typing a word (item 317.18). */
abstract class KeyboardScene : ScreenScene(1f) {
    override val columns = 2
    override val cellHeight = 118f
    override val stageHeight = 250f
    override val cycle = 3.4f

    private class Key(val label: String, val function: Boolean) {
        val cell = RectF()
        val plate = RectF()
    }

    private val rows = arrayOf(
        "qwertyuıopğü".map { Key(it.toString(), false) },
        "asdfghjklşi".map { Key(it.toString(), false) },
        listOf(Key(SHIFT, true)) + "zxcvbnmöç".map { Key(it.toString(), false) } + Key(DELETE, true),
        listOf(Key("?123", true), Key(",", false), Key("", false), Key(".", false), Key(ENTER, true)),
    )
    private val panel = RectF()
    private val r = RectF()
    private val press = KeyPress()
    private val painter = TypingPainter()

    abstract fun look(value: String, k: PickKit): KeyboardLook
    abstract fun effect(value: String, k: PickKit): String

    protected fun look(theme: String, bg: String, k: PickKit): KeyboardLook =
        KeyboardLook.of(theme, k.theme, k.accent, bg, own("loxy_kb_bg_color", k), own("loxy_kb_key_color", k), own("loxy_kb_text_color", k))

    private fun own(key: String, k: PickKit): Int {
        val v = k.values(key) ?: return 0
        return if (v.startsWith("#")) runCatching { Color.parseColor(v) }.getOrDefault(0) else 0
    }

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        val look = look(to, k)
        val glass = k.number("loxy_cam_yer_klavye", LoxyGlassShape.HEAVY)
        val effect = effect(to, k)
        lay(s, glass != 0, k)
        val typed = TIMES.count { t > it }
        if (glass != 0) k.behind(c, s) { app(it, s, typed, k) } else app(c, s, typed, k)
        val radius = if (glass != 0) k.dp(30f) else 0f
        if (glass != 0) k.glass(c, panel, radius, glass)
        else {
            k.fill.shader = LinearGradient(0f, panel.top, 0f, panel.bottom, look.ground or OPAQUE, look.groundEnd or OPAQUE, Shader.TileMode.CLAMP)
            k.fill.color = Color.BLACK
            c.drawRect(panel, k.fill)
            k.fill.shader = null
        }
        for (row in rows) for (key in row) {
            val i = WORD.indexOf(key.label)
            val down = i >= 0 && key.label.isNotEmpty() && t > TIMES[i] && t < TIMES[i] + HELD
            plate(c, key, look, glass != 0, down, k)
        }
        if (glass != 0) for (i in WORD.indices) {
            // on the glass keyboard the key under the finger is glass itself
            val on = Springs.at(t - TIMES[i], 900f, 0.62f) - Springs.at(t - TIMES[i] - HELD, 900f, 0.9f)
            if (on > 0.02f && effect != TypingPainter.LIFT) {
                r.set(find(WORD[i]).plate)
                k.glass(c, r, round(r), LoxyGlassShape.LIGHT, PickKit.clamp(on))
            }
        }
        for (i in WORD.indices) {
            val at = t - TIMES[i]
            if (at < 0f) continue
            val key = find(WORD[i])
            press.key.set(key.plate)
            press.radius = round(key.plate)
            press.touchX = key.plate.centerX() + key.plate.width() * 0.1f
            press.touchY = key.plate.centerY() + key.plate.height() * 0.08f
            press.cap = cap(look, glass != 0)
            press.ink = look.ink
            press.label = key.label
            press.size = k.dp(LETTER)
            press.face = k.face(500)
            press.light = k.accent
            press.seed = i + 3
            painter.draw(c, effect, press, at, if (at > HELD) at - HELD else -1f, k.unit)
        }
    }

    /** The pressed key's colour without what shines through it. */
    private fun cap(look: KeyboardLook, glass: Boolean): Int {
        val a = Color.alpha(look.keyPressed) / 255f
        val under = if (glass) LoxyDesign.tint(look.ground or OPAQUE, look.ink, 0.12f) else look.ground or OPAQUE
        return LoxyDesign.tint(under, look.keyPressed or OPAQUE, a) or OPAQUE
    }

    private fun find(label: String): Key = rows.firstNotNullOf { row -> row.firstOrNull { it.label == label } }

    private fun round(r: RectF) = min(r.width(), r.height()) * 0.42f

    private fun plate(c: Canvas, key: Key, look: KeyboardLook, bare: Boolean, down: Boolean, k: PickKit) {
        val enter = key.label == ENTER
        val color = when {
            enter && down -> look.actionPressed
            enter -> look.action
            key.function -> if (down) look.functionPressed else look.function
            else -> if (down) look.keyPressed else look.key
        }
        // the space bar shows itself on glass too
        if (bare && key.label.isEmpty()) k.body(c, key.plate, round(key.plate), LoxyDesign.withAlpha(look.ink, 0.10f), LoxySquircle.N_CARD)
        else if (!bare && Color.alpha(color) != 0) k.body(c, key.plate, round(key.plate), color, LoxySquircle.N_CARD)
        if (key.label.isEmpty()) return
        val size = if (key.label.length > 1) 14f else if (key.function) SIGN else LETTER
        k.label(c, key.label, key.plate.centerX(), key.plate.centerY() + k.dp(size * 0.35f), size, 500, look.ink)
    }

    /** What is behind: a conversation (no words of anybody, only lines) and the field with what was typed. */
    private fun app(c: Canvas, s: RectF, typed: Int, k: PickKit) {
        val light = k.theme == LoxyDesign.THEME_LIGHT
        k.fill.shader = null
        k.fill.color = if (light) 0xFFF4F4F7.toInt() else 0xFF0B0B0D.toInt()
        c.drawRect(s, k.fill)
        val field = panel.top - k.dp(52f)
        var y = field - k.dp(22f)
        for ((i, w) in LINES.withIndex()) {
            val mine = i % 2 == 0
            val h = k.dp(38f)
            y -= h + k.dp(8f)
            if (mine) r.set(s.right - k.dp(14f + w), y, s.right - k.dp(14f), y + h) else r.set(s.left + k.dp(14f), y, s.left + k.dp(14f + w), y + h)
            k.body(c, r, h / 2f, if (mine) k.accent else if (light) 0xFFE3E3E8.toInt() else 0xFF26262A.toInt())
        }
        r.set(s.left + k.dp(14f), field, s.right - k.dp(14f), field + k.dp(42f))
        k.body(c, r, k.dp(21f), if (light) Color.WHITE else 0xFF1C1C20.toInt())
        val ink = if (light) Color.BLACK else Color.WHITE
        val word = WORD.take(typed).joinToString("").replaceFirstChar { it.uppercase() }
        k.label(c, word, r.left + k.dp(18f), r.centerY() + k.dp(6f), 17f, 400, ink, Paint.Align.LEFT)
        val x = r.left + k.dp(19f) + (if (word.isEmpty()) 0f else k.textWidth(word, 17f, 400))
        r.set(x, r.centerY() - k.dp(10f), x + k.dp(2f), r.centerY() + k.dp(10f))
        k.body(c, r, k.dp(1f), k.accent)
    }

    private fun lay(s: RectF, floating: Boolean, k: PickKit) {
        val inset = if (floating) k.dp(6f) else 0f
        val h = k.dp(205.6f) * k.number("loxy_kb_height", 100).coerceIn(60, 140) / 100f
        val bottom = s.bottom - k.dp(26f)
        panel.set(s.left + inset, bottom - h - k.dp(40f), s.right - inset, s.bottom - inset)
        val rh = h / 4f
        val w = s.width()
        var y = bottom - h
        for ((j, row) in rows.withIndex()) {
            var x = s.left + if (j == 1) w * 0.04167f else 0f
            for (key in row) {
                val share = when (key.label) {
                    SHIFT, DELETE -> 0.125f
                    "?123", ENTER -> 0.15f
                    ",", "." -> 0.1f
                    "" -> 0.5f
                    else -> 0.08333f
                }
                key.cell.set(x, y, x + w * share, y + rh)
                key.plate.set(key.cell)
                key.plate.inset(k.dp(3f), k.dp(3f))
                x += w * share
            }
            y += rh
        }
    }

    protected companion object {
        const val SHIFT = "⇧"
        const val DELETE = "⌫"
        const val ENTER = "⏎"
        const val OPAQUE = 0xFF shl 24
        const val LETTER = 21f
        const val SIGN = 25f
        const val HELD = 0.11f
        val WORD = listOf("l", "o", "x", "y")
        val TIMES = floatArrayOf(0.45f, 0.85f, 1.25f, 1.65f)
        val LINES = floatArrayOf(190f, 240f, 130f, 210f, 170f)
    }
}

/** loxy_kb_anim: what a key does when it is pressed. */
class TypingScene : KeyboardScene() {
    override val still = false
    override fun look(value: String, k: PickKit) =
        look(k.values("loxy_kb_theme") ?: KeyboardLook.AUTO, k.values("loxy_kb_bg") ?: KeyboardLook.BG_THEME, k)
    override fun effect(value: String, k: PickKit) = value
}

/** loxy_kb_theme: the keyboard's colours. */
class KeyboardThemeScene : KeyboardScene() {
    override fun look(value: String, k: PickKit) = look(value, k.values("loxy_kb_bg") ?: KeyboardLook.BG_THEME, k)
    override fun effect(value: String, k: PickKit) = k.values(TypingPainter.KEY) ?: TypingPainter.SPARKS
}

/** loxy_kb_bg: the ground under the keys. */
class KeyboardGroundScene : KeyboardScene() {
    override fun look(value: String, k: PickKit) = look(k.values("loxy_kb_theme") ?: KeyboardLook.AUTO, value, k)
    override fun effect(value: String, k: PickKit) = k.values(TypingPainter.KEY) ?: TypingPainter.SPARKS
}
