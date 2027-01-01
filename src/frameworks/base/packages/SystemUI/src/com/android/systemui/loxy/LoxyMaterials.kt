/*
 * Copyright (C) 2026 Loxy OS
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.loxy

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import com.android.internal.graphics.ColorUtils
import com.loxy.common.LoxyEdge
import com.loxy.common.LoxyMaterial
import com.loxy.common.LoxySquircle
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Applies [LoxyMaterial] specs to SystemUI surfaces. All helpers return the stock value when the
 * Loxy cache is not initialised, so they are safe to call from any AOSP code path.
 */
object LoxyMaterials {

    /** Whether this device/session can render cross-window (backdrop) blur at all. */
    @JvmStatic
    fun deviceSupportsBlur(): Boolean =
        com.android.systemui.shared.system.BlurUtils.supportsBlursOnWindows()

    /** True when [surface] is GLASS and the device can actually blur behind it. */
    @JvmStatic
    fun wantsBackdropBlur(surface: String): Boolean {
        val spec = LoxyPrefs.material(surface) ?: return false
        return spec.material == LoxyMaterial.GLASS && spec.needsBlur() && deviceSupportsBlur()
    }

    /** Backdrop blur radius in px for [surface] or [fallbackPx] when it has none. */
    @JvmStatic
    fun blurRadiusPx(surface: String, fallbackPx: Int): Int {
        val spec = LoxyPrefs.material(surface) ?: return fallbackPx
        return if (spec.material == LoxyMaterial.GLASS && spec.needsBlur()) spec.blurRadiusPx
        else 0
    }

    /**
     * Fill alpha 0..255 for [surface]. GLASS on a device that cannot blur falls back to an
     * "opaque acrylic" fill (constitution: no Gaussian substitute, opaque fallback), so content
     * always stays readable.
     */
    @JvmStatic
    fun fillAlpha(surface: String): Int {
        val spec = LoxyPrefs.material(surface) ?: return 255
        if (spec.material == LoxyMaterial.GLASS && (!spec.needsBlur() || !deviceSupportsBlur())) {
            return max(spec.fillAlpha, ACRYLIC_FALLBACK_ALPHA)
        }
        return spec.fillAlpha.coerceIn(0, 255)
    }

    /** ~92 % opaque fill used when glass cannot blur. */
    private const val ACRYLIC_FALLBACK_ALPHA = 235

    /**
     * The ground of the shade and of everything that takes it over from there (bouncer, unlock): the colour chosen for
     * the panel, as much of it as the user lets cover the screen behind (item 340.7a, [com.loxy.common.LoxyGround]).
     * Without a colour of the user's it is the palette's own page ground, never the wallpaper's hue (items 25 / 26), with
     * the faint wash of the accent (item 45). [aospColor] stays before the settings can be read.
     */
    @JvmStatic
    fun shadePanel(context: Context, aospColor: Int, blurSupported: Boolean): Int {
        val spec = LoxyPrefs.material(context, LoxyMaterial.SHADE) ?: return aospColor
        val night =
            (context.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        val ground = LoxyPrefs.ground(LoxyMaterial.SHADE)
        val color =
            ground.paint(
                com.loxy.common.LoxyIconColors.resolve(context, ground.color, true),
                com.loxy.common.LoxyColors.ramp(night).groupedBackground,
                LoxyTheme.accent(context),
                night,
            )
        // what should have been blurred and cannot be now (battery saver) is covered instead
        val cover =
            if (spec.needsBlur() && !blurSupported) max(spec.fillAlpha, ACRYLIC_FALLBACK_ALPHA) else spec.fillAlpha
        return ColorUtils.setAlphaComponent(color, cover)
    }

    /**
     * The neutral veil laid over a blurred backdrop (items 25 / 26): graphite on dark, frost on light, black in
     * "Ekstra koyu"; never the wallpaper hue, never the accent. [alpha] 0..255.
     */
    @JvmStatic
    fun neutralVeil(context: Context, alpha: Int): Int {
        val night =
            (context.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        val extraDark = LoxyPrefs.getBool(com.loxy.common.LoxyKeys.EXTRA_DARK_ACTIVE, false)
        val base =
            when {
                night && extraDark -> Color.BLACK
                night -> Color.rgb(28, 28, 30)
                else -> Color.rgb(242, 242, 247)
            }
        return ColorUtils.setAlphaComponent(base, alpha.coerceIn(0, 255))
    }

    /**
     * Item 215e (16 Dec): makes [v] system glass of the Loxy UI [place] ("widget", "ses_paneli", ...) when that place is
     * glass, or takes the glass off. Returns whether [v] is glass now. Give [v] its shaped background first: the glass
     * takes the view's outline, and a view without one would get the framework's own shape for good.
     */
    @JvmStatic
    fun systemGlass(v: android.view.View, place: String): Boolean {
        val on = com.android.internal.loxy.LoxyMaterial.Surface.isGlass(v.context, place)
        v.setLoxyGlassPlace(if (on) place else null)
        return on
    }

    /**
     * Scrim behind the shade panels: none over a ground that lets the screen show, so that its transparency is what the
     * user set and nothing darkens it besides (user, 13 Nov: "blurlar siyahımsı oluyor daha parlak olsun").
     */
    @JvmStatic
    fun shadeScrim(aospColor: Int): Int {
        val spec = LoxyPrefs.material(LoxyMaterial.SHADE) ?: return aospColor
        return if (spec.material == LoxyMaterial.OPAQUE) aospColor else ColorUtils.setAlphaComponent(aospColor, 0)
    }

    /**
     * Scales the window blur requested by the expanding shade. Non glass materials do not blur
     * (the wake-and-unlock blur is left untouched), glass maps the AOSP maximum onto the Loxy
     * radius.
     */
    @JvmStatic
    fun shadeBlur(blur: Int, aospMaxBlurPx: Float, isWakeAndUnlockBlur: Boolean): Int {
        if (blur <= 0 || isWakeAndUnlockBlur) return blur
        val spec = LoxyPrefs.material(LoxyMaterial.SHADE) ?: return blur
        if (spec.material != LoxyMaterial.GLASS || !spec.needsBlur()) return 0
        if (aospMaxBlurPx <= 0f) return blur
        val ratio = (blur / aospMaxBlurPx).coerceIn(0f, 1f)
        return (ratio * spec.blurRadiusPx).roundToInt()
    }

    /** Window dim amount (0..1) for full screen surfaces such as the power menu. */
    @JvmStatic
    fun dimAmount(surface: String, aospDim: Float): Float {
        val spec = LoxyPrefs.material(surface) ?: return aospDim
        return when (spec.material) {
            LoxyMaterial.OPAQUE -> 0.92f
            LoxyMaterial.TRANSPARENT -> 0f
            LoxyMaterial.TRANSLUCENT -> spec.fillAlpha / 255f
            else -> min(aospDim, max(0.25f, fillAlpha(surface) / 255f * 0.8f))
        }
    }
}

/**
 * Superellipse (G2) filled shape with the edge line every object has ([LoxyEdge]), used for Loxy's own surfaces.
 * Corners follow [LoxySquircle] (constitution Madde 19).
 */
class LoxySquircleDrawable(
    fillColor: Int,
    private var radiusPx: Float,
    private val exponent: Float = LoxySquircle.N_CARD,
) : Drawable() {
    private val fill =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = fillColor
        }
    private val path = Path()
    private val rect = RectF()
    private var alphaValue = 255

    fun setFillColor(color: Int) {
        fill.color = color
        invalidateSelf()
    }

    fun setRadius(radius: Float) {
        radiusPx = radius
        rebuild(bounds)
        invalidateSelf()
    }

    /**
     * Item 215e: the view under this drawable is system glass — the framework draws the body (backdrop, lens, tint)
     * and the edge strip; this drawable then only gives the view its outline.
     */
    var systemGlass: Boolean = false
        set(value) {
            field = value
            invalidateSelf()
        }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        rebuild(bounds)
    }

    private fun rebuild(b: Rect) {
        path.reset()
        if (b.isEmpty) return
        rect.set(b)
        LoxySquircle.addRect(path, rect, radiusPx, exponent)
    }

    override fun draw(canvas: Canvas) {
        if (path.isEmpty || systemGlass) return
        val baseAlpha = fill.alpha
        fill.alpha = baseAlpha * alphaValue / 255
        canvas.drawPath(path, fill)
        fill.alpha = baseAlpha
        // 15 Dec (main directive): every object carries the razor-thin line, glass on or off
        LoxyEdge.along(canvas, path, rect, fill.color or (0xFF shl 24), alphaValue / 255f, density(), 1f)
    }

    override fun setAlpha(alpha: Int) {
        alphaValue = alpha
        invalidateSelf()
    }

    override fun getAlpha(): Int = alphaValue

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getOutline(outline: android.graphics.Outline) {
        // A rounded rect, not the superellipse: see LoxySquircle.addClipRect.
        if (!rect.isEmpty) {
            LoxySquircle.setOutline(outline, rect, radiusPx, LoxySquircle.CORNER_ALL)
        }
    }
}

/** Pixels of a dp, for drawables that know no context. */
private fun density() = android.content.res.Resources.getSystem().displayMetrics.density

/**
 * The edge line every object has ([LoxyEdge]), as a foreground of something that is drawn by AOSP. The corners use the
 * given circular radii so it lines up with the background it decorates.
 */
class LoxyEdgeDrawable(private val radiusPx: Float) : Drawable() {
    private val rect = RectF()
    private var alphaValue = 255

    override fun draw(canvas: Canvas) {
        rect.set(bounds)
        val night = android.content.res.Resources.getSystem().configuration.isNightModeActive
        LoxyEdge.draw(canvas, rect, radiusPx, if (night) Color.BLACK else Color.WHITE, alphaValue / 255f, density())
    }

    override fun setAlpha(alpha: Int) {
        alphaValue = alpha
        invalidateSelf()
    }

    override fun getAlpha(): Int = alphaValue

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
