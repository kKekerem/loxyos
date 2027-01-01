/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import com.android.launcher3.icons.BitmapInfo
import com.android.launcher3.icons.FastBitmapDrawable
import com.android.launcher3.icons.FastBitmapDrawableDelegate
import com.android.launcher3.icons.FastBitmapDrawableDelegate.DelegateFactory
import com.android.launcher3.icons.GraphicsUtils.resizeToContentSize
import com.android.launcher3.icons.IconShape
import com.loxy.common.LoxyDesign
import com.loxy.drawing.Springs
import com.loxy.drawing.icon.LiveIconPainter
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * The live clock and calendar as the icon itself (items 317.24, 66). The face used to be painted over the icon by the
 * view that showed it, so a closed folder, a dragged icon and the opening app showed another icon than the home screen.
 *
 * [plate] draws the icon look's own plate (its colour and edge, or its real glass), null = the face brings its own.
 */
class LoxyLiveIconFactory(
    private val context: Context,
    private val kind: Int,
    private val pkg: String?,
    private val plate: DelegateFactory?,
) : DelegateFactory {
    override fun newDelegate(
        bitmapInfo: BitmapInfo,
        iconShape: IconShape,
        paint: Paint,
        host: FastBitmapDrawable,
    ): FastBitmapDrawableDelegate =
        LoxyLiveIconDelegate(
            context, kind, pkg, plate?.newDelegate(bitmapInfo, iconShape, paint, host), host)

    companion object {
        /** [info] with the live face in the place of its picture. */
        @JvmStatic
        fun live(info: BitmapInfo, context: Context, kind: Int, pkg: String?, plate: DelegateFactory?): BitmapInfo =
            info.copy(
                themedBitmap = null,
                delegateFactory = LoxyLiveIconFactory(context.applicationContext ?: context, kind, pkg, plate),
            )
    }
}

class LoxyLiveIconDelegate(
    private val context: Context,
    private val kind: Int,
    private val pkg: String?,
    private val plate: FastBitmapDrawableDelegate?,
    private val host: FastBitmapDrawable,
) : FastBitmapDrawableDelegate, LoxyIconGlass.Body, Runnable {

    private val painter = LiveIconPainter().apply {
        typeface = Typeface.create(Typeface.create(LoxyDesign.FONT_FAMILY, Typeface.NORMAL), 700, false)
    }
    private var ink = LoxyLayeredIconDrawable.clearInk(host)
    private var look = LoxyLiveIcons.look(context, kind, pkg, plate != null, ink)
    private var generation = LoxyLiveIcons.generation()
    private val now = Calendar.getInstance()
    private val place = RectF()
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val layer = Paint()
    private var filter: ColorFilter? = null
    private var alpha = 255
    /** Uptime until which the second hand springs; after that it steps, which costs one frame a second. */
    private var livelyUntil = SystemClock.uptimeMillis() + LIVELY
    private var day = 0
    private var before = 0
    private var rolledAt = 0L

    override fun drawContent(info: BitmapInfo, iconShape: IconShape, canvas: Canvas, bounds: Rect, paint: Paint) {
        if (bounds.isEmpty) return
        val under = LoxyLayeredIconDrawable.clearInk(host)
        if (generation != LoxyLiveIcons.generation() || under != ink) {
            generation = LoxyLiveIcons.generation()
            ink = under
            look = LoxyLiveIcons.look(context, kind, pkg, plate != null, ink)
        }
        if (plate != null) {
            plate.drawContent(info, iconShape, canvas, bounds, paint)
        } else {
            canvas.drawBitmap(iconShape.shadowLayer, null, bounds, paint)
            body.color = look.plate
            body.alpha = alpha
            body.colorFilter = filter
            canvas.resizeToContentSize(bounds, iconShape.pathSize.toFloat()) { drawPath(iconShape.path, body) }
        }
        val inset = bounds.width() * (1f - LoxyGlassIconRenderer.AREA) / 2f
        place.set(bounds)
        place.inset(inset, inset)
        val n = if (filter != null) canvas.saveLayer(place, layer.also { it.colorFilter = filter }) else canvas.save()
        now.timeInMillis = System.currentTimeMillis()
        val uptime = SystemClock.uptimeMillis()
        if (kind == LoxyLiveIcons.KIND_CLOCK) clock(canvas, uptime) else calendar(canvas, uptime)
        canvas.restoreToCount(n)
    }

    private fun clock(c: Canvas, uptime: Long) {
        val whole = now.timeInMillis % 60_000L
        // too small for a second hand: a folder's preview
        val seconds = place.width() >= SMALL * context.resources.displayMetrics.density
        val lively = seconds && uptime < maxOf(livelyUntil, LoxyLiveIcons.touchedAt() + LIVELY)
        val minute = now.get(Calendar.MINUTE) + (if (seconds) now.get(Calendar.SECOND) / 60f else 0f)
        val second = when {
            !seconds -> -1f
            lively -> LiveIconPainter.second(whole)
            else -> now.get(Calendar.SECOND).toFloat()
        }
        painter.clock(c, place, look, now.get(Calendar.HOUR) + minute / 60f, minute, second, alpha / 255f)
        val into = whole % 1000L
        next(uptime, when {
            !seconds -> 60_000L - whole
            lively && into < LiveIconPainter.TICK -> 0L
            else -> 1000L - into
        })
    }

    private fun calendar(c: Canvas, uptime: Long) {
        val today = now.get(Calendar.DAY_OF_MONTH)
        if (today != day) {
            before = if (day == 0) today else day
            day = today
            rolledAt = uptime
        }
        val t = (uptime - rolledAt) / 1000f
        val p = if (before == day || t > ROLL) 1f else Springs.at(t, 210f, 0.72f)
        val name = SimpleDateFormat("EEE", Locale.getDefault()).format(now.time).uppercase(Locale.getDefault())
        painter.calendar(c, place, look, name, day, before, p, alpha / 255f)
        if (p == 1f) before = day
        next(uptime, if (p != 1f) 0L else 60_000L - now.timeInMillis % 60_000L)
    }

    /** Draws again after [delay] ms, 0 = with the next frame; not while the icon is out of sight. */
    private fun next(uptime: Long, delay: Long) {
        host.unscheduleSelf(this)
        if (host.isVisible) host.scheduleSelf(this, uptime + delay)
    }

    override fun run() {
        // the page is one picture while a window flies over it; the hand moves on when it has landed
        if (LoxyLiveIcons.isStill()) next(SystemClock.uptimeMillis(), 100L) else host.invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        plate?.onBoundsChange(bounds)
    }

    override fun setAlpha(alpha: Int) {
        this.alpha = alpha
        plate?.setAlpha(alpha)
    }

    override fun updateFilter(filter: ColorFilter?) {
        this.filter = filter
        plate?.updateFilter(filter)
    }

    override fun onVisibilityChanged(isVisible: Boolean) {
        plate?.onVisibilityChanged(isVisible)
        if (isVisible) {
            livelyUntil = SystemClock.uptimeMillis() + LIVELY
            host.invalidateSelf()
        } else {
            host.unscheduleSelf(this)
        }
    }

    override fun isThemed() = plate?.isThemed() ?: false

    override fun hasGlassBody() = (plate as? LoxyIconGlass.Body)?.hasGlassBody() ?: false

    override fun getIconColor(info: BitmapInfo): Int =
        if (Color.alpha(look.detail) != 0) look.detail else look.ink

    private companion object {
        const val LIVELY = 20_000L
        const val SMALL = 34f
        const val ROLL = 0.9f
    }
}
