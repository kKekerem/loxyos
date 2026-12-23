/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.wm.shell.loxy

import android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN
import android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED
import android.content.Context
import android.graphics.Color
import android.graphics.Point
import android.graphics.Rect
import android.os.SystemClock
import android.os.SystemProperties
import android.provider.Settings
import android.util.ArrayMap
import android.view.SurfaceControl
import android.view.View
import android.view.WindowManager.TRANSIT_CLOSE
import android.view.WindowManager.TRANSIT_OPEN
import android.view.WindowManager.TRANSIT_TO_BACK
import android.view.WindowManager.TRANSIT_TO_FRONT
import android.view.animation.Animation
import android.view.animation.LinearInterpolator
import android.view.animation.Transformation
import android.window.TransitionInfo
import android.window.TransitionInfo.FLAG_IN_TASK_WITH_EMBEDDED_ACTIVITY
import android.window.TransitionInfo.FLAG_TRANSLUCENT
import android.window.WindowContainerToken
import com.android.wm.shell.shared.TransitionUtil
import com.loxy.drawing.window.BackPlan
import com.loxy.drawing.window.Curve
import com.loxy.drawing.window.PageFrame
import com.loxy.drawing.window.PagePlan
import com.loxy.drawing.window.WindowTuning

/**
 * Item 339: how one page takes the place of another when no finger moves it: a new page of an app, an app opened by another
 * app, the way back with a button. The look is the one chosen for the back gesture. An app's own animation stays the app's.
 */
object LoxyPages {
    /** What a page did when its motion was taken over by the next one. */
    internal class Carried(val frame: PageFrame, val vx: Float, val vScale: Float, val vAlpha: Float, val at: Long)

    private const val CARRY_MS = 200L
    private const val FRAMEWORK = 0x01000000
    private val carried = ArrayMap<WindowContainerToken, Carried>()

    @JvmStatic
    fun plan(context: Context): PagePlan = PagePlan(value(context, BackPlan.KEY))

    @JvmStatic
    fun tuning(context: Context) = WindowTuning { value(context, it) }

    /** 1 = pages come from the right, -1 = from the left, as the language is read. */
    @JvmStatic
    fun way(context: Context) = if (context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1

    /** persist.loxy.pages=aosp: Android's own page changes. */
    @JvmStatic
    fun on() = SystemProperties.get("persist.loxy.pages") != "aosp"

    private fun value(context: Context, key: String): String? = try {
        Settings.Secure.getString(context.contentResolver, key)
    } catch (e: RuntimeException) {
        null
    }

    /**
     * The motion of [change] in a page change of [type], or null when this is not a plain page change: something small, half
     * transparent, embedded, turned, or with an animation of the app's own.
     *
     * @param screen the display the change is on
     */
    @JvmStatic
    fun load(context: Context, type: Int, info: TransitionInfo, change: TransitionInfo.Change, screen: Rect?): Animation? {
        if (screen == null || screen.isEmpty || !on() || !isPageChange(type)) return null
        val opening = type == TRANSIT_OPEN || type == TRANSIT_TO_FRONT
        val enter = TransitionUtil.isOpeningType(change.mode)
        if (!enter && !TransitionUtil.isClosingType(change.mode)) return null
        if (change.hasFlags(FLAG_TRANSLUCENT or FLAG_IN_TASK_WITH_EMBEDDED_ACTIVITY)) return null
        if (change.startRotation != change.endRotation && !enter) return null
        val bounds = if (enter) change.endAbsBounds else change.startAbsBounds
        if (bounds != screen) return null
        val mode = change.taskInfo?.windowingMode ?: WINDOWING_MODE_UNDEFINED
        if (mode != WINDOWING_MODE_UNDEFINED && mode != WINDOWING_MODE_FULLSCREEN) return null
        if (change.taskInfo == null && hasOwnAnimation(change, opening)) return null
        val token = change.container
        val before = if (token != null) carried.remove(token) else null
        val fresh = before?.takeIf { SystemClock.uptimeMillis() - it.at < CARRY_MS }
        return LoxyPageAnimation(plan(context), PagePlan.curve(tuning(context)), enter == opening, opening, way(context), bounds, fresh)
    }

    private fun isPageChange(type: Int) = type == TRANSIT_OPEN || type == TRANSIT_CLOSE || type == TRANSIT_TO_FRONT || type == TRANSIT_TO_BACK

    /** An animation the app gave itself, in code or in its theme; Android's own style is not one. */
    private fun hasOwnAnimation(change: TransitionInfo.Change, opening: Boolean): Boolean {
        val o = change.animationOptions ?: return false
        if (o.getCustomActivityTransition(opening) != null) return true
        return o.animations != 0 && (o.animations and 0xff000000.toInt()) != FRAMEWORK
    }

    /**
     * [next] comes while the page [token] still moves. When it moves the same page, the page stays as it is now, and the next
     * motion starts there with the speed it had.
     */
    @JvmStatic
    fun hand(token: WindowContainerToken?, animation: Animation?, playedMs: Long, next: TransitionInfo) {
        if (token == null || animation !is LoxyPageAnimation || !isPageChange(next.type)) return
        if (next.changes.any { it.container == token }) carried[token] = animation.leave(playedMs)
    }
}

/**
 * One page on its spring. The transition's clock only asks where the spring is; what was left of an earlier motion of the
 * same page fades out on a spring of its own, so a page called back in the middle turns round where it is.
 */
class LoxyPageAnimation internal constructor(
    private val plan: PagePlan,
    private val curve: Curve,
    private val top: Boolean,
    private val opening: Boolean,
    private val way: Int,
    private val bounds: Rect,
    before: LoxyPages.Carried?,
) : Animation() {
    private val seconds = curve.rest(PagePlan.STILL) + if (before != null) 0.06f else 0f
    private val frame = PageFrame()
    private val probe = PageFrame()
    private val matrix = FloatArray(9)
    private val restX: Float
    private val restScale: Float
    private val restAlpha: Float
    private val vx: Float
    private val vScale: Float
    private val vAlpha: Float

    /** Set when the page has been handed to the next change: it no longer moves. */
    @Volatile private var held = -1f

    init {
        duration = (seconds * 1000f).toLong()
        interpolator = LinearInterpolator()
        fillBefore = true
        fillAfter = true
        setHasRoundedCorners(true)
        setShowBackdrop(true)
        setBackdropColor(Color.BLACK)
        if (before != null) {
            ideal(0f, frame)
            restX = before.frame.x - frame.x
            restScale = before.frame.scale - frame.scale
            restAlpha = seen(before.frame) - seen(frame)
        } else {
            restX = 0f
            restScale = 0f
            restAlpha = 0f
        }
        vx = before?.vx ?: 0f
        vScale = before?.vScale ?: 0f
        vAlpha = before?.vAlpha ?: 0f
    }

    /** Where the plan has the page [t] seconds in. */
    private fun ideal(t: Float, out: PageFrame) {
        val e = if (t >= seconds) 1f else curve.at(t)
        val p = if (opening) e else 1f - e
        if (top) plan.top(p, way, bounds.width().toFloat(), out) else plan.under(p, way, bounds.width().toFloat(), out)
    }

    /** Where it is, with what is left of the motion before. */
    private fun place(t: Float, out: PageFrame) {
        ideal(t, out)
        if (t >= seconds) return
        if (restX != 0f || vx != 0f) out.x += curve.from(t, restX, 0f, vx)
        if (restScale != 0f || vScale != 0f) out.scale += curve.from(t, restScale, 0f, vScale)
        out.alpha = (seen(out) + if (restAlpha != 0f || vAlpha != 0f) curve.from(t, restAlpha, 0f, vAlpha) else 0f).coerceIn(0f, 1f)
        out.dim = 0f
    }

    /** Dark is a page that lets the black behind it through. */
    private fun seen(f: PageFrame) = f.alpha * (1f - f.dim)

    override fun applyTransformation(interpolatedTime: Float, t: Transformation) {
        val at = if (held >= 0f) held else interpolatedTime
        place(at * seconds, frame)
        val w = bounds.width() * frame.scale
        val h = bounds.height() * frame.scale
        t.matrix.setScale(frame.scale, frame.scale)
        t.matrix.postTranslate((bounds.width() - w) / 2f + frame.x, (bounds.height() - h) / 2f + frame.y)
        t.alpha = seen(frame).coerceIn(0f, 1f)
    }

    internal fun leave(playedMs: Long): LoxyPages.Carried {
        val at = (playedMs.toFloat() / duration.coerceAtLeast(1L)).coerceIn(0f, 1f)
        held = at
        val t = at * seconds
        val now = PageFrame()
        place(t, now)
        now.alpha = seen(now)
        now.dim = 0f
        val from = (t - STEP).coerceAtLeast(0f)
        place(from, probe)
        val per = if (t > from) 1f / (t - from) else 0f
        return LoxyPages.Carried(now, (now.x - probe.x) * per, (now.scale - probe.scale) * per, (now.alpha - seen(probe)) * per,
            SystemClock.uptimeMillis())
    }

    /** The first frame goes with the transaction that starts the change, so nothing shows before the page moves. */
    fun prime(t: SurfaceControl.Transaction, leash: SurfaceControl, offset: Point, cornerRadius: Float, crop: Rect) {
        val first = Transformation()
        applyTransformation(0f, first)
        first.matrix.postTranslate(offset.x.toFloat(), offset.y.toFloat())
        t.setMatrix(leash, first.matrix, matrix)
        t.setAlpha(leash, first.alpha)
        t.setCornerRadius(leash, cornerRadius)
        t.setWindowCrop(leash, crop)
    }

    private companion object {
        const val STEP = 0.008f
    }
}
