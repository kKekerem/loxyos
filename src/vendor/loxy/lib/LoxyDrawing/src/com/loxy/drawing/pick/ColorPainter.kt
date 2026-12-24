/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.RectF
import android.graphics.Shader
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyKeys
import com.loxy.drawing.pick.PickKit.Companion.clamp
import com.loxy.drawing.pick.PickKit.Companion.lerp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * A colour, chosen on the thing it colours (item 287): that thing on the stage, the colours the phone already has as
 * circles, and three tracks for any other one: hue, strength, lightness. [color] = what a stored value paints.
 */
class ColorPainter(val k: PickKit, val key: String, start: String, private val color: (String) -> Int = k.colors) {
    /** "" = automatic, a role ("wallpaper1", "accent1_600") or "#RRGGBB". */
    var value = start
        private set

    /** The value changed; settled = the finger let go. */
    var onChange: (String, Boolean) -> Unit = { _, _ -> }

    private val sceneKey = sceneOf(key)
    private val scene = PickScenes.of(sceneKey)
    val swatches: List<String> = swatches()

    private val hsv = floatArrayOf(0f, 0f, 1f)
    private val stage = RectF()
    private val circles = Array(swatches.size) { RectF() }
    private val tracks = Array(3) { RectF() }
    private val code = RectF()
    private val box = RectF()
    private val marks = Array(swatches.size) { PickSpring(if (same(swatches[it], value)) 1f else 0f, 380f, 0.9f) }
    private val press = Array(swatches.size) { PickSpring(1f, 500f, 0.7f) }
    private val knobs = Array(3) { PickSpring(0f, 900f, 1f) }
    private val grip = Array(3) { PickSpring(1f, 500f, 0.7f) }
    private val ramps = arrayOfNulls<LinearGradient>(3)
    private var held = -1

    /** The knob has reached the finger and stays under it. */
    private var caught = false
    private var clock = 0f
    var height = 0f
        private set

    init {
        read(value)
        for (i in 0..2) knobs[i].snap(part(i))
    }

    private fun swatches(): List<String> {
        val ground = key.endsWith("_bg") || key.endsWith("_bg_color")
        val out = arrayListOf("")
        val seen = HashSet<Int>()
        for (n in 1..3) {
            val role = "wallpaper$n"
            val c = color(role)
            if (c != 0 && seen.add(c)) out += if (rolesOf(key)) role else hex(c)
        }
        if (key != ACCENT) (if (ground) "accent1_600" else "accent1_200").let { out += if (rolesOf(key)) it else hex(color(it)) }
        out += "#FFFFFF"
        if (key != ACCENT) out += "#000000"
        return out.distinct()
    }

    private fun same(a: String, b: String) = a.equals(b, ignoreCase = true)

    /** The tracks show [v]; the hue of a grey stays where it was. */
    private fun read(v: String) {
        val c = if (v.isEmpty()) k.accent else color(v).let { if (it == 0) k.accent else it }
        val now = FloatArray(3)
        Color.colorToHSV(c, now)
        if (now[1] > 0.01f && now[2] > 0.01f) hsv[0] = now[0]
        if (now[2] > 0.01f) hsv[1] = now[1]
        hsv[2] = now[2]
        ramps.fill(null)
    }

    private fun part(i: Int) = if (i == 0) hsv[0] / 360f else hsv[i]

    private fun shown() = Color.HSVToColor(hsv)

    fun codeText(): String = hex(if (value.isEmpty()) shown() else color(value).let { if (it == 0) shown() else it })

    fun layout(width: Float): Float {
        val m = k.dp(LoxyDesign.PAGE_MARGIN)
        val stageHeight = scene?.stageHeight ?: 0f
        stage.set(m, k.dp(4f), width - m, k.dp(4f + stageHeight))
        val n = circles.size
        val gap = min(k.dp(16f), (stage.width() - n * k.dp(SWATCH)) / (n - 1))
        var x = stage.centerX() - (n * k.dp(SWATCH) + (n - 1) * gap) / 2f
        var y = stage.bottom + k.dp(20f)
        for (r in circles) {
            r.set(x, y, x + k.dp(SWATCH), y + k.dp(SWATCH))
            x += k.dp(SWATCH) + gap
        }
        y += k.dp(SWATCH + 24f)
        for (r in tracks) {
            r.set(stage.left, y, stage.right, y + k.dp(TRACK))
            y += k.dp(TRACK + 18f)
        }
        code.set(stage.centerX() - k.dp(62f), y + k.dp(4f), stage.centerX() + k.dp(62f), y + k.dp(4f + 44f))
        height = code.bottom + k.dp(16f)
        ramps.fill(null)
        return height
    }

    // ------------------------------------------------------------------ touch

    /** What is under the finger: 0.. = a circle, [TRACKS].. = a track, [CODE], or -1. */
    fun hit(x: Float, y: Float): Int {
        circles.indexOfFirst { it.contains(x, y) }.let { if (it >= 0) return it }
        val reach = k.dp(8f)
        tracks.indexOfFirst { x >= it.left && x <= it.right && y >= it.top - reach && y <= it.bottom + reach }.let { if (it >= 0) return TRACKS + it }
        return if (code.contains(x, y)) CODE else -1
    }

    fun bounds(part: Int): RectF = when {
        part == CODE -> code
        part >= TRACKS -> tracks[part - TRACKS]
        else -> circles[part]
    }

    fun name(part: Int): String = when {
        part == CODE -> "Renk kodu " + codeText()
        part >= TRACKS -> TRACK_NAMES[part - TRACKS]
        else -> swatchName(swatches[part])
    }

    fun isChosen(part: Int) = part < TRACKS && same(swatches[part], value)

    /** 0..100 of a track. */
    fun percent(part: Int): Int = Math.round(100f * part(part - TRACKS))

    fun press(part: Int) {
        for (i in press.indices) press[i].target = if (i == part) 0.9f else 1f
    }

    fun choose(part: Int) = put(swatches[part])

    /** Any value, for instance a code that was typed. */
    fun put(v: String) {
        value = v
        read(v)
        settle()
        onChange(v, true)
    }

    private fun settle() {
        for (i in marks.indices) marks[i].target = if (same(swatches[i], value)) 1f else 0f
        for (i in 0..2) if (i != held || !caught) knobs[i].target = part(i)
    }

    /** The finger is on the track [part]. */
    fun hold(part: Int, x: Float) {
        held = part - TRACKS
        caught = false
        grip[held].target = 1.14f
        drag(x)
    }

    fun drag(x: Float) {
        if (held < 0) return
        val r = tracks[held]
        val end = r.height() / 2f
        set(held, clamp((x - r.left - end) / (r.width() - 2f * end)), false)
    }

    fun letGo() {
        if (held < 0) return
        grip[held].target = 1f
        held = -1
        onChange(value, true)
    }

    /** One step of a track for TalkBack and the keyboard. */
    fun nudge(part: Int, by: Float) = set(part - TRACKS, clamp(part(part - TRACKS) + by), true)

    private fun set(i: Int, v: Float, settled: Boolean) {
        // a black or a grey has no hue to see: moving along the hues brings some of it
        if (i == 0) {
            if (hsv[1] < 0.05f) hsv[1] = 0.7f
            if (hsv[2] < 0.05f) hsv[2] = 0.8f
        }
        hsv[i] = if (i == 0) min(v * 360f, 359.9f) else v
        if (i == held && caught) knobs[i].snap(part(i))
        ramps.fill(null)
        value = hex(shown())
        settle()
        onChange(value, settled)
    }

    // ------------------------------------------------------------------ frames

    /** One frame on; true while something still moves. */
    fun step(dt: Float): Boolean {
        clock += dt
        var moving = scene?.still == false
        for (s in marks) { s.step(dt); moving = moving || s.moving }
        for (s in press) { s.step(dt); moving = moving || s.moving }
        for (s in grip) { s.step(dt); moving = moving || s.moving }
        for (i in 0..2) {
            knobs[i].step(dt)
            if (i == held && !caught && abs(knobs[i].target - knobs[i].value) < 0.004f) caught = true
            moving = moving || knobs[i].moving
        }
        return moving
    }

    fun draw(c: Canvas) {
        k.frame()
        scene?.let { s ->
            k.clipped(c, stage, k.dp(34f)) {
                k.ground = k.card
                val v = sceneValue()
                s.stage(c, stage, v, v, 1f, clock % s.cycle, k)
            }
        }
        for (i in circles.indices) circle(c, i)
        for (i in 0..2) track(c, i)
        k.body(c, code, code.height() / 2f, k.card, 2f)
        k.label(c, codeText(), code.centerX(), code.centerY() + k.dp(5.5f), 15f, 500, k.ink)
        k.hold(c)
    }

    private fun circle(c: Canvas, i: Int) {
        val r = circles[i]
        val s = press[i].value
        val on = clamp(marks[i].value)
        c.save()
        c.scale(s, s, r.centerX(), r.centerY())
        // the chosen one makes room for its ring
        val full = r.width() / 2f
        val radius = lerp(full, full - k.dp(6f), on)
        k.fill.shader = null
        if (swatches[i].isEmpty()) {
            k.fill.color = k.card
            c.drawCircle(r.centerX(), r.centerY(), radius, k.fill)
            k.label(c, "Oto", r.centerX(), r.centerY() + k.dp(4.5f), 12.5f, 600, k.ink)
        } else {
            k.fill.color = color(swatches[i]) or (0xFF shl 24)
            c.drawCircle(r.centerX(), r.centerY(), radius, k.fill)
        }
        k.line.strokeWidth = k.dp(1f)
        k.line.color = LoxyDesign.withAlpha(k.ink, 0.16f)
        c.drawCircle(r.centerX(), r.centerY(), radius - k.dp(0.5f), k.line)
        if (on > 0.01f) {
            k.line.strokeWidth = k.dp(2.5f)
            k.line.color = LoxyDesign.withAlpha(k.accent, on)
            c.drawCircle(r.centerX(), r.centerY(), full - k.dp(1.25f), k.line)
        }
        c.restore()
    }

    private fun track(c: Canvas, i: Int) {
        val r = tracks[i]
        val end = r.height() / 2f
        k.fill.color = Color.BLACK
        k.fill.shader = ramps[i] ?: ramp(i, r.left + end, r.right - end).also { ramps[i] = it }
        c.drawRoundRect(r, end, end, k.fill)
        k.fill.shader = null
        k.line.strokeWidth = k.dp(1f)
        k.line.color = LoxyDesign.withAlpha(k.ink, 0.14f)
        box.set(r)
        box.inset(k.dp(0.5f), k.dp(0.5f))
        c.drawRoundRect(box, end, end, k.line)
        val x = lerp(r.left + end, r.right - end, clamp(knobs[i].value))
        val radius = (end - k.dp(3f)) * grip[i].value
        k.fill.color = Color.WHITE
        k.fill.setShadowLayer(k.dp(4f), 0f, k.dp(1f), 0x40000000)
        c.drawCircle(x, r.centerY(), radius, k.fill)
        k.fill.clearShadowLayer()
        k.fill.color = if (i == 0) Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f)) else shown()
        c.drawCircle(x, r.centerY(), radius - k.dp(3.5f), k.fill)
    }

    private fun ramp(i: Int, x0: Float, x1: Float): LinearGradient {
        val colors = when (i) {
            0 -> IntArray(7) { Color.HSVToColor(floatArrayOf(60f * it % 360f, 1f, 1f)) }
            1 -> intArrayOf(Color.HSVToColor(floatArrayOf(hsv[0], 0f, hsv[2])), Color.HSVToColor(floatArrayOf(hsv[0], 1f, hsv[2])))
            else -> intArrayOf(Color.BLACK, Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], 1f)))
        }
        return LinearGradient(x0, 0f, x1, 0f, colors, null, Shader.TileMode.CLAMP)
    }

    /** The choice the stage shows: what is set, or the nearest one that has this colour in it. */
    private fun sceneValue(): String {
        val now = k.choice(sceneKey, PickScenes.first(sceneKey))
        return when (key) {
            ACCENT -> value.ifEmpty { "auto" }
            LoxyKeys.ICON_COLOR_DETAIL -> "trio"
            LoxyKeys.ICON_COLOR_BG -> if (now in COLOURED) now else "tones"
            LoxyKeys.ICON_COLOR_GLYPH -> if (now in COLOURED && now != "tones") now else "tinted"
            LoxyKeys.KB_BG_COLOR -> if (now == "theme") "solid" else now
            else -> now
        }
    }

    companion object {
        const val TRACKS = 100
        const val CODE = 200
        const val ACCENT = "loxy_v_accent_hex"
        private const val SWATCH = 46f
        private const val TRACK = 38f
        private val COLOURED = setOf("pixel", "tinted", "duo", "trio", "tones")
        private val TRACK_NAMES = arrayOf("Renk", "Doygunluk", "Parlaklık")

        private fun sceneOf(key: String) = when (key) {
            ACCENT -> ThemeScene.ACCENT
            LoxyKeys.KB_BG_COLOR -> LoxyKeys.KB_BG
            LoxyKeys.KB_KEY_COLOR, LoxyKeys.KB_TEXT_COLOR -> LoxyKeys.KB_THEME
            PickScenes.LOCK_CLOCK + "_color" -> PickScenes.LOCK_CLOCK
            else -> LoxyKeys.ICON_MODE
        }

        /** Whether the setting [key] is chosen here. */
        fun has(key: String) = key == ACCENT || key == LoxyKeys.ICON_COLOR_BG || key == LoxyKeys.ICON_COLOR_GLYPH || key == LoxyKeys.ICON_COLOR_DETAIL ||
            key == LoxyKeys.KB_BG_COLOR || key == LoxyKeys.KB_KEY_COLOR || key == LoxyKeys.KB_TEXT_COLOR || key == PickScenes.LOCK_CLOCK + "_color"

        /** Whether it can store a colour of the wallpaper or of the system that changes with it; otherwise only the colour itself. */
        fun rolesOf(key: String) = key != ACCENT && key != PickScenes.LOCK_CLOCK + "_color"

        /** True for the colour of something on the lock screen: over that one's wallpaper. */
        fun lock(key: String) = PickScenes.of(sceneOf(key))?.lock == true

        fun hex(c: Int): String = String.format(Locale.ROOT, "#%06X", c and 0xFFFFFF)

        /** "Duvar kağıdı 1", "Vurgu", "#38BDF8", "Otomatik". */
        fun swatchName(v: String): String = when {
            v.isEmpty() -> "Otomatik"
            v.startsWith("wallpaper") -> "Duvar kağıdı " + v.last()
            v.startsWith("accent") -> "Vurgu"
            v.equals("#FFFFFF", ignoreCase = true) -> "Beyaz"
            v.equals("#000000", ignoreCase = true) -> "Siyah"
            else -> v.uppercase(Locale.ROOT)
        }
    }
}
