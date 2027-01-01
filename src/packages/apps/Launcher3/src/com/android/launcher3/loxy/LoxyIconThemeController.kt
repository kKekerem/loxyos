/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.loxy

import android.annotation.TargetApi
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import com.android.launcher3.BadgeProvider
import com.android.launcher3.icons.BaseIconFactory
import com.android.launcher3.icons.BitmapInfo
import com.android.launcher3.icons.ClockDrawableWrapper.ClockAnimationInfo
import com.android.launcher3.icons.FastBitmapDrawable
import com.android.launcher3.icons.FastBitmapDrawableDelegate
import com.android.launcher3.icons.FastBitmapDrawableDelegate.DelegateFactory
import com.android.launcher3.icons.GraphicsUtils
import com.android.launcher3.icons.IconNormalizer
import com.android.launcher3.icons.IconShape
import com.android.launcher3.icons.IconThemeController
import com.android.launcher3.icons.MonochromeIconFactory
import com.android.launcher3.icons.SourceHint
import com.android.launcher3.icons.ThemedBitmap
import com.android.launcher3.icons.mono.ColorList
import com.android.launcher3.icons.mono.MonoIconThemeController
import com.android.launcher3.icons.mono.MonoThemedBitmap
import java.nio.ByteBuffer

/**
 * Loxy icon recolour (loxy_icon_recolor). Works like the AOSP themed icons but is forced for every
 * app: when an app has no monochrome layer one is generated from its luminance.
 * - mono: single accent tint on a neutral background
 * - duotone: accent foreground on an accent container background
 * - glass: white glyph at 85% on a translucent tinted squircle with a specular edge
 */
@TargetApi(Build.VERSION_CODES.TIRAMISU)
class LoxyIconThemeController private constructor(private val mode: String) :
    IconThemeController {

    private val colorProvider: (Context) -> ColorList = { ctx -> colorsFor(ctx, mode) }

    private val monoController =
        MonoIconThemeController(shouldForceThemeIcon = false, colorProvider = colorProvider)

    override val themeID = "loxy-$mode"

    override val badgeProvider: BadgeProvider = BadgeProvider.ColoredBadgeProvider(colorProvider)

    override fun createThemedBitmap(
        icon: AdaptiveIconDrawable,
        info: BitmapInfo,
        factory: BaseIconFactory,
        sourceHint: SourceHint?,
    ): ThemedBitmap {
        val base = monoController.createThemedBitmap(icon, info, factory, sourceHint)
        if (base !== ThemedBitmap.NOT_SUPPORTED) {
            return if (isGlass() && base is MonoThemedBitmap) {
                LoxyGlassThemedBitmap(base.mono, colorProvider)
            } else {
                base
            }
        }
        // Animated clock without monochrome layer: keep the original icon.
        if (info.delegateFactory is ClockAnimationInfo) return base

        // Force a monochrome layer from the icon luminance.
        return try {
            val monoFactory = MonochromeIconFactory(info.icon.width)
            val alpha = monoFactory.wrap(icon).toAlphaBitmap(factory.iconBitmapSize)
            if (isGlass()) LoxyGlassThemedBitmap(alpha, colorProvider)
            else MonoThemedBitmap(alpha, colorProvider)
        } catch (e: RuntimeException) {
            ThemedBitmap.NOT_SUPPORTED
        }
    }

    override fun decode(
        bytes: ByteArray,
        info: BitmapInfo,
        factory: BaseIconFactory,
        sourceHint: SourceHint,
    ): ThemedBitmap {
        val decoded = monoController.decode(bytes, info, factory, sourceHint)
        return if (isGlass() && decoded is MonoThemedBitmap) {
            LoxyGlassThemedBitmap(decoded.mono, colorProvider)
        } else {
            decoded
        }
    }

    override fun createThemedAdaptiveIcon(
        context: Context,
        originalIcon: AdaptiveIconDrawable,
        info: BitmapInfo?,
    ): AdaptiveIconDrawable? = monoController.createThemedAdaptiveIcon(context, originalIcon, info)

    private fun isGlass() = mode == LoxyLauncherSettings.RECOLOR_GLASS

    private fun Drawable.toAlphaBitmap(size: Int): Bitmap {
        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8)
        setBounds(0, 0, size, size)
        draw(Canvas(result))
        return result
    }

    companion object {

        private val CONTROLLERS = HashMap<String, LoxyIconThemeController>()

        /** Returns a shared controller for the mode, or null for "off" / unknown modes. */
        @JvmStatic
        @Synchronized
        fun forMode(mode: String): LoxyIconThemeController? {
            if (
                mode != LoxyLauncherSettings.RECOLOR_MONO &&
                    mode != LoxyLauncherSettings.RECOLOR_DUOTONE &&
                    mode != LoxyLauncherSettings.RECOLOR_GLASS
            ) {
                return null
            }
            return CONTROLLERS.getOrPut(mode) { LoxyIconThemeController(mode) }
        }

        private fun isNight(ctx: Context) =
            (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES

        /** Palette for each recolour mode, from the dynamic system palette. */
        @JvmStatic
        fun colorsFor(ctx: Context, mode: String): ColorList {
            val night = isNight(ctx)
            fun c(id: Int) = ctx.getColor(id)
            val bg: Int
            val fg: Int
            when (mode) {
                LoxyLauncherSettings.RECOLOR_DUOTONE -> {
                    bg =
                        c(
                            if (night) android.R.color.system_accent1_800
                            else android.R.color.system_accent1_100
                        )
                    fg =
                        c(
                            if (night) android.R.color.system_accent1_200
                            else android.R.color.system_accent1_700
                        )
                }
                LoxyLauncherSettings.RECOLOR_GLASS -> {
                    val tint =
                        c(
                            if (night) android.R.color.system_neutral1_900
                            else android.R.color.system_neutral1_500
                        )
                    // ~45% tinted glass, white glyph at 85%.
                    bg = (tint and 0x00FFFFFF) or (0x73 shl 24)
                    fg = 0xD9FFFFFF.toInt()
                }
                else -> {
                    bg =
                        c(
                            if (night) android.R.color.system_neutral1_900
                            else android.R.color.system_neutral1_10
                        )
                    fg =
                        c(
                            if (night) android.R.color.system_accent1_100
                            else android.R.color.system_accent1_600
                        )
                }
            }
            val opaqueBg = bg or (0xFF shl 24)
            return ColorList(
                iconBackgroundColor = bg,
                iconForegroundColor = fg,
                iconAdaptiveBackgroundColor = opaqueBg,
                badgeBackgroundColor = opaqueBg,
                badgeForegroundColor = fg or (0xFF shl 24),
            )
        }
    }
}

/** Themed bitmap for the glass recolour. Serialised exactly like [MonoThemedBitmap]. */
class LoxyGlassThemedBitmap(val mono: Bitmap, private val colorProvider: (Context) -> ColorList) :
    ThemedBitmap {

    override fun newDelegateFactory(info: BitmapInfo, context: Context): DelegateFactory =
        colorProvider(context).let {
            LoxyGlassIconInfo(mono, it.iconBackgroundColor, it.iconForegroundColor)
        }

    override fun serialize(): ByteArray =
        ByteArray(mono.width * mono.height).apply { mono.copyPixelsToBuffer(ByteBuffer.wrap(this)) }
}

class LoxyGlassIconInfo(val mono: Bitmap, val colorBg: Int, val colorFg: Int) : DelegateFactory {

    override fun newDelegate(
        bitmapInfo: BitmapInfo,
        iconShape: IconShape,
        paint: Paint,
        host: FastBitmapDrawable,
    ): FastBitmapDrawableDelegate = LoxyGlassIconDelegate(this, bitmapInfo, paint)
}

/** Draws a translucent tinted shape, a white glyph and a top-lit specular edge. */
class LoxyGlassIconDelegate(info: LoxyGlassIconInfo, bitmapInfo: BitmapInfo, paint: Paint) :
    FastBitmapDrawableDelegate {

    private val colorFg = info.colorFg
    private val monoIcon = info.mono
    private val monoPaint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = GraphicsUtils.getColorMultipliedFilter(colorFg, paint.colorFilter)
        }
    private val edgePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0x66FFFFFF
        }
    private val shapeBounds = Rect(0, 0, bitmapInfo.icon.width, bitmapInfo.icon.height)

    init {
        paint.color = info.colorBg
    }

    override fun drawContent(
        info: BitmapInfo,
        iconShape: IconShape,
        canvas: Canvas,
        bounds: Rect,
        paint: Paint,
    ) {
        val size = iconShape.pathSize.toFloat()
        if (size <= 0f || bounds.isEmpty) return
        val save = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / size, bounds.height() / size)
        val f = IconNormalizer.ICON_VISIBLE_AREA_FACTOR
        canvas.scale(f, f, size / 2, size / 2)
        canvas.clipPath(iconShape.path)
        canvas.drawPaint(paint)
        canvas.drawBitmap(monoIcon, null, shapeBounds, monoPaint)
        edgePaint.strokeWidth = size / 48f
        canvas.drawPath(iconShape.path, edgePaint)
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) {
        monoPaint.alpha = alpha
        edgePaint.alpha = (alpha * 0x66) / 255
    }

    override fun updateFilter(filter: ColorFilter?) {
        monoPaint.colorFilter = GraphicsUtils.getColorMultipliedFilter(colorFg, filter)
    }

    override fun isThemed() = true

    override fun getIconColor(info: BitmapInfo) = colorFg
}
