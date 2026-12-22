/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyGlassShape
import com.loxy.common.LoxySquircle
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** One of the phone's own apps, as the home screen shows it. */
class PickIcon(val label: String, val bitmap: Bitmap, val color: Int)

/** What the scenes of a choice page draw with: the phone's own wallpaper, icons, colours and live values. */
class PickKit(val density: Float) {
    /** Pixels of one unit: a dp, or a dp of the small screen that is being drawn ([at]). */
    var unit = density

    /** The phone's screen in dp. */
    var screenWidth = 436f
    var screenHeight = 945f
    var theme = LoxyDesign.THEME_DARK
    var accent = LoxyDesign.ACCENT_DEFAULT
    var card = 0xFF151515.toInt()
    var ink = Color.WHITE
    var ink2 = 0x99FFFFFF.toInt()

    /** The home screen wallpaper; null while it loads (the stage is the card colour until then). */
    var wallpaper: Bitmap? = null
        set(b) {
            field = b
            wallDark = b == null && theme != LoxyDesign.THEME_LIGHT || b != null && topLuminance(b) < 0.5f
        }

    /** Whether the top of the wallpaper is dark: the status bar over it is white then. */
    var wallDark = true
        private set
    var icons: List<PickIcon> = emptyList()

    /** The lock screen's document (for a scene of the lock screen), and the colours its clock takes from the wallpaper. */
    var lock: LoxyCanvasLayout? = null
    var wallInkDark = 0
    var wallInkLight = 0
    var hours24 = true

    /** Height of the status bar in dp: the lock screen's elements start below it. */
    var barsTop = 40f

    /** The phone's own charge and clock. */
    var level = 100
    var time = ""

    /** Other values of the same page that the scenes follow (key -> stored value). */
    var values: (String) -> String? = { null }
    var typeface: (Int) -> Typeface = { w ->
        Typeface.create(Typeface.create(LoxyDesign.FONT_FAMILY, Typeface.NORMAL), w, false)
    }

    val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)

    /** Draws the app [Int] the way the home screen does; the two strings are a setting to show it with (null = as set). */
    var iconPainter: ((Canvas, RectF, Int, String?, String?) -> Unit)? = null
    private val path = Path()
    private val src = android.graphics.Rect()
    private val matrix = Matrix()
    private val faces = HashMap<Int, Typeface>()
    private val drawables = HashMap<String, Drawable?>()

    fun dp(v: Float) = v * unit

    /** Everything in [draw] is measured in [u]. */
    inline fun at(u: Float, draw: () -> Unit) {
        val old = unit
        unit = u
        draw()
        unit = old
    }

    fun flag(key: String, def: Boolean): Boolean =
        when (values(key)) {
            null, "" -> def
            "0", "false" -> false
            else -> true
        }

    fun number(key: String, def: Int): Int = values(key)?.toFloatOrNull()?.toInt() ?: def

    fun choice(key: String, def: String): String = values(key)?.ifEmpty { null } ?: def

    /** A rounded body: near-circular corners (never a square one). */
    fun body(c: Canvas, r: RectF, radius: Float, color: Int, n: Float = LoxySquircle.N_CARD) {
        fill.shader = null
        fill.color = color
        c.drawPath(outline(r, radius, n), fill)
    }

    fun outline(r: RectF, radius: Float, n: Float = LoxySquircle.N_CARD): Path {
        path.rewind()
        LoxySquircle.addRect(path, r, min(radius, min(r.width(), r.height()) / 2f), n)
        return path
    }

    inline fun clipped(c: Canvas, r: RectF, radius: Float, draw: () -> Unit) {
        val s = c.save()
        c.clipPath(outline(r, radius))
        draw()
        c.restoreToCount(s)
    }

    /** The wallpaper filling [r] (centre crop); [zoom] around the middle. */
    fun wall(c: Canvas, r: RectF, zoom: Float = 1f, alpha: Float = 1f) {
        val b = wallpaper
        if (b == null) {
            fill.color = LoxyDesign.withAlpha(card, alpha)
            c.drawRect(r, fill)
            return
        }
        val s = max(r.width() / b.width, r.height() / b.height) * zoom
        val w = r.width() / s
        val h = r.height() / s
        src.set(
            ((b.width - w) / 2f).toInt(), ((b.height - h) / 2f).toInt(),
            ((b.width + w) / 2f).toInt(), ((b.height + h) / 2f).toInt(),
        )
        fill.shader = null
        fill.color = Color.BLACK
        fill.alpha = (255 * clamp(alpha)).toInt()
        c.drawBitmap(b, src, r, fill)
        fill.alpha = 255
    }

    fun icon(c: Canvas, r: RectF, i: Int, key: String? = null, value: String? = null, alpha: Float = 1f) {
        val n = if (alpha < 1f) c.saveLayerAlpha(r, (255 * clamp(alpha)).toInt()) else c.save()
        val own = iconPainter
        if (own != null) {
            own(c, r, i, key, value)
        } else {
            c.clipPath(outline(r, r.width() / 2f, LoxySquircle.N_ICON))
            fill.shader = null
            fill.color = Color.BLACK
            c.drawBitmap(icons[i].bitmap, null, r, fill)
        }
        c.restoreToCount(n)
    }

    /** What [wall] draws on [r], as something to paint with. */
    fun wallShader(r: RectF, zoom: Float = 1f): Shader? {
        val b = wallpaper ?: return null
        val s = max(r.width() / b.width, r.height() / b.height) * zoom
        matrix.setScale(s, s)
        matrix.postTranslate(r.centerX() - b.width * s / 2f, r.centerY() - b.height * s / 2f)
        val shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.filterMode = BitmapShader.FILTER_MODE_LINEAR
        shader.setLocalMatrix(matrix)
        return shader
    }

    internal val glass = PickGlass()

    /** Draws [draw], what the glass of this scene lies on; the glass drawn after it bends exactly this. */
    fun behind(c: Canvas, s: RectF, draw: (Canvas) -> Unit) = glass.behind(c, s, draw)

    /**
     * A body of the system's glass ([LoxyGlassShape.CLEAR], LIGHT or HEAVY) over what [behind] drew. [tint]: a colour
     * inside it ([PickGlass.inside]). [toScene]: how [c] was moved since [behind], null = not at all.
     */
    fun glass(
        c: Canvas, r: RectF, radius: Float, kind: Int, alpha: Float = 1f, tint: Int = 0,
        n: Float = LoxySquircle.N_CARD, toScene: Matrix? = null,
    ) {
        if (alpha <= 0.01f) return
        if (glass.draw(c, r, radius, kind, unit, theme != LoxyDesign.THEME_LIGHT, tint, alpha, n, toScene)) return
        body(c, r, radius, LoxyDesign.withAlpha(if (tint != 0) tint or (0xFF shl 24) else ink, (if (tint != 0) 0.72f else 0.13f) * alpha), n)
    }

    fun face(weight: Int): Typeface = faces.getOrPut(weight) { typeface(weight) }

    fun label(
        c: Canvas,
        s: String,
        x: Float,
        baseline: Float,
        sizeDp: Float,
        weight: Int,
        color: Int,
        align: Paint.Align = Paint.Align.CENTER,
        maxWidth: Float = Float.MAX_VALUE,
    ) {
        text.typeface = face(weight)
        text.textSize = dp(sizeDp)
        text.textAlign = align
        text.color = color
        var t = s
        if (text.measureText(t) > maxWidth) {
            val n = text.breakText(t, true, maxWidth - text.measureText("…"), null)
            t = t.substring(0, max(0, n)).trimEnd() + "…"
        }
        c.drawText(t, x, baseline, text)
    }

    fun textWidth(s: String, sizeDp: Float, weight: Int): Float {
        text.typeface = face(weight)
        text.textSize = dp(sizeDp)
        return text.measureText(s)
    }

    /** One of the system's own pictures (framework-res), tinted. */
    fun system(c: Canvas, name: String, r: RectF, color: Int) {
        val d =
            drawables.getOrPut(name) {
                val res = Resources.getSystem()
                val id = res.getIdentifier(name, "drawable", "android")
                if (id == 0) null else runCatching { res.getDrawable(id, null).mutate() }.getOrNull()
            } ?: return
        d.setTint(color)
        d.setBounds(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt())
        d.draw(c)
    }

    private fun topLuminance(b: Bitmap): Float {
        if (b.config == Bitmap.Config.HARDWARE) return 0f
        var sum = 0f
        for (y in 0 until 4) for (x in 0 until 12) {
            sum += Color.luminance(b.getPixel(b.width * (2 * x + 1) / 24, b.height * (2 * y + 1) / 40))
        }
        return sum / 48f
    }

    companion object {
        fun clamp(v: Float) = if (v < 0f) 0f else if (v > 1f) 1f else v

        fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

        /** Where a spring that starts at 0 stands on its way to 1 after [t] seconds. */
        fun spring(t: Float, k: Float, z: Float): Float {
            if (t <= 0f) return 0f
            val w = sqrt(k)
            if (z >= 1f) return 1f - exp(-w * t) * (1f + w * t)
            val wd = w * sqrt(1f - z * z)
            return 1f - exp(-z * w * t) * (cos(wd * t) + z * w / wd * sin(wd * t))
        }
    }
}

/** A value on a spring, stepped by the frame clock. */
class PickSpring(var value: Float, var stiffness: Float, var damping: Float) {
    var target = value
    private var velocity = 0f

    val moving: Boolean
        get() = abs(target - value) > 0.001f || abs(velocity) > 0.01f

    fun snap(v: Float) {
        value = v
        target = v
        velocity = 0f
    }

    fun step(dt: Float) {
        // small fixed steps: exact enough, and the same on 60 and 120 Hz
        var left = min(dt, 0.064f)
        while (left > 0f) {
            val h = min(left, 0.002f)
            velocity += (stiffness * (target - value) - 2f * damping * sqrt(stiffness) * velocity) * h
            value += velocity * h
            left -= h
        }
        if (!moving) snap(target)
    }
}
