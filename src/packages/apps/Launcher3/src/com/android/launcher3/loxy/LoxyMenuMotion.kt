/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import com.android.launcher3.BubbleTextView
import com.android.launcher3.Utilities
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.popup.IconViewController
import com.android.launcher3.views.BaseDragLayer
import com.loxy.common.LoxySpringValue
import com.loxy.drawing.Springs.clamp
import com.loxy.drawing.Springs.lerp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Item 338: the menu of a held icon (or of the bare home screen). It grows out of what it belongs to and goes back into
 * it on one spring, with the numbers of the system's own menus (LoxyMenu): turned round half way it goes on from where
 * it is, as fast as it was. While it is open the held icon stands out: a little larger, without its name, and the rest
 * of the home screen steps back into the dark. No blur, no arrow.
 */
class LoxyMenuMotion(private val menu: View, private val host: BaseDragLayer<*>) {
    /** 0 = in the icon, 1 = open; a little more while it swings. */
    private val grow = LoxySpringValue(0f, OPEN) { value, _, settled -> moved(value, settled) }
    private val rows = LoxySpringValue(0f, ROWS_IN) { value, _, _ -> onRows?.invoke(value) }

    /** Told how much of the menu's rows is there: they come once the glass is wide enough to read them. */
    var onRows: ((Float) -> Unit)? = null

    private val from = RectF()
    private var held: View? = null
    private var shade: Shade? = null
    private var at = 0f
    private var begun = false
    private var rowsShown = false
    private var closing = false
    private var over = false
    private var opened: Runnable? = null
    private var closed: Runnable? = null

    /** On its way back into the icon. */
    val isClosing
        get() = closing && !over

    /**
     * The menu stands at its place (measured, not laid out yet). [anchor]: what it comes out of, in the drag layer.
     * [icon]: the icon that is held up while the menu is open, if it belongs to one.
     */
    fun open(anchor: Rect, icon: View?, onOpen: Runnable) {
        from.set(anchor)
        opened = onOpen
        menu.alpha = 0f
        rows.snapTo(0f)
        if (icon != null) {
            held = icon
            shade = Shade(icon, host).also {
                it.alpha = 0f
                host.addView(it, host.indexOfChild(menu).coerceAtLeast(0), full())
            }
            hold(icon, HELD)
        }
        // the first frame has the menu's real size and place
        menu.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (!over && !closing && menu.width == 0 && menu.isAttachedToWindow) return true
                    menu.viewTreeObserver.removeOnPreDrawListener(this)
                    if (over || closing) return true
                    begun = true
                    place()
                    grow.animateTo(1f)
                    return true
                }
            }
        )
    }

    /** Back into the icon from wherever it is; [onClosed] takes the menu away. */
    fun close(onClosed: Runnable) {
        if (over || closing) return
        closing = true
        closed = onClosed
        held?.let { hold(it, 1f) }
        if (!begun || at <= 0f) {
            finish()
            return
        }
        rows.setSpring(ROWS_OUT)
        rows.animateTo(0f)
        grow.setSpring(SHUT)
        grow.animateTo(0f)
    }

    /** The menu is gone (or is taken away without motion): everything as it was. */
    fun stop() {
        if (over) return
        over = true
        grow.stop()
        rows.stop()
        shade?.let { host.removeView(it) }
        shade = null
        held?.let {
            name(1f)
            hold(it, 1f)
        }
        held = null
    }

    private fun finish() {
        val run = closed
        closed = null
        stop()
        run?.run()
    }

    private fun moved(value: Float, settled: Boolean) {
        if (over) return
        at = value
        place()
        if (closing) {
            if (settled || value < GONE) finish()
            return
        }
        if (!rowsShown && value > ROWS_FROM) {
            rowsShown = true
            rows.animateTo(1f)
        }
        if (settled) {
            val run = opened
            opened = null
            run?.run()
        }
    }

    private fun place() {
        val w = menu.width.toFloat()
        val h = menu.height.toFloat()
        if (w <= 0f || h <= 0f) return
        // as large as the icon while it is in it, so its glass is a drop of the icon's size
        val small = (from.width() / w).coerceIn(SMALLEST, LARGEST)
        val x = from.centerX() - menu.left - menu.translationX
        val y = from.centerY() - menu.top - menu.translationY
        // the point that keeps still when a menu centred on the icon grows to the one at its place
        menu.pivotX = (x - small * w / 2f) / (1f - small)
        menu.pivotY = (y - small * h / 2f) / (1f - small)
        val s = lerp(small, 1f, at)
        menu.scaleX = s
        menu.scaleY = s
        menu.alpha = clamp(at / SHOWN)
        shade?.alpha = clamp(at)
        name(1f - clamp(at / NAME_GONE))
    }

    private fun name(alpha: Float) {
        (held as? IconViewController)?.getFloatingViewTextAlpha()?.value = alpha
    }

    private fun full() =
        BaseDragLayer.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            ignoreInsets = true
        }

    /** The dark over everything but the held icon. */
    @SuppressLint("ViewConstructor")
    private class Shade(private val icon: View, private val host: BaseDragLayer<*>) :
        View(host.context), ViewTreeObserver.OnPreDrawListener {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val body = Rect()
        private val centre = FloatArray(2)
        private val shape: Path?
        private val side: Int

        /** The icon where it is in this frame: centre and scale. Scale 0: it is not there (it is in the hand). */
        private var x = 0f
        private var y = 0f
        private var scale = 0f
        private val box = Rect()
        private val cut = Path()
        private val m = Matrix()

        init {
            paint.color = Color.argb(((if (Utilities.isDarkTheme(context)) DARK else LIGHT) * 255f).roundToInt(), 0, 0, 0)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            side = if (bodyOf(icon, body)) minOf(body.width(), body.height()) else 0
            shape = if (side > 0) LoxyIconGlass.bodyPath(context, icon is FolderIcon, side) else null
        }

        override fun hasOverlappingRendering() = false

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            viewTreeObserver.addOnPreDrawListener(this)
        }

        override fun onDetachedFromWindow() {
            viewTreeObserver.removeOnPreDrawListener(this)
            super.onDetachedFromWindow()
        }

        override fun onPreDraw(): Boolean {
            var s = 0f
            if (shape != null && icon.isAttachedToWindow && icon.visibility == VISIBLE && shown(icon)) {
                centre[0] = body.exactCenterX()
                centre[1] = body.exactCenterY()
                s = host.getDescendantCoordRelativeToSelf(icon, centre)
            }
            if (s != scale || (s > 0f && (centre[0] != x || centre[1] != y))) {
                scale = s
                x = centre[0]
                y = centre[1]
                hole()
                invalidate()
            }
            return true
        }

        private fun shown(v: View) =
            when (v) {
                is BubbleTextView -> v.isLoxyIconVisible
                is FolderIcon -> v.iconVisible
                else -> true
            }

        /** Whole pixels around the icon, minus the icon: a small shape, however large the screen is. */
        private fun hole() {
            cut.rewind()
            if (scale <= 0f || shape == null) {
                box.setEmpty()
                return
            }
            val half = side * scale / 2f + 2f
            box.set(floor(x - half).toInt(), floor(y - half).toInt(), ceil(x + half).toInt(), ceil(y + half).toInt())
            cut.fillType = Path.FillType.EVEN_ODD
            cut.addRect(RectF(box), Path.Direction.CW)
            m.setScale(scale, scale)
            m.postTranslate(x, y)
            cut.addPath(shape, m)
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (box.isEmpty) {
                c.drawRect(0f, 0f, w, h, paint)
                return
            }
            val l = box.left.toFloat()
            val t = box.top.toFloat()
            val r = box.right.toFloat()
            val b = box.bottom.toFloat()
            c.drawRect(0f, 0f, w, t, paint)
            c.drawRect(0f, t, l, b, paint)
            c.drawRect(r, t, w, b, paint)
            c.drawRect(0f, b, w, h, paint)
            c.drawPath(cut, paint)
        }
    }

    companion object {
        /** The system menus' springs (LoxyMenu). */
        private val OPEN = floatArrayOf(273f, 0.78f)
        private val SHUT = floatArrayOf(520f, 1f)
        private val ROWS_IN = floatArrayOf(420f, 1f)
        private val ROWS_OUT = floatArrayOf(1500f, 1f)
        private const val ROWS_FROM = 0.45f

        /** How much larger a held icon is; the same under the finger and after it. */
        const val HELD = 1.08f

        private const val SMALLEST = 0.14f
        private const val LARGEST = 0.6f
        private const val SHOWN = 0.10f
        private const val GONE = 0.006f
        private const val NAME_GONE = 0.4f

        /** How dark the rest gets on a dark and on a light theme. */
        private const val DARK = 0.42f
        private const val LIGHT = 0.26f

        private fun hold(icon: View, scale: Float) {
            when (icon) {
                is BubbleTextView -> icon.setLoxyHeld(scale)
                is FolderIcon -> icon.setLoxyHeld(scale)
            }
        }

        /** The icon itself in [v] (no name, no empty edge). */
        private fun bodyOf(v: View, out: Rect): Boolean {
            when (v) {
                is BubbleTextView -> {
                    v.getIconBounds(out)
                    val w = (out.width() * LoxyGlassIconRenderer.AREA).roundToInt()
                    val h = (out.height() * LoxyGlassIconRenderer.AREA).roundToInt()
                    val x = out.exactCenterX()
                    val y = out.exactCenterY()
                    out.set((x - w / 2f).roundToInt(), (y - h / 2f).roundToInt(), 0, 0)
                    out.right = out.left + w
                    out.bottom = out.top + h
                }
                is FolderIcon -> {
                    val p = FloatArray(4)
                    v.folderBackground.getLoxyPlace(p)
                    out.set(
                        (p[0] - p[3] / 2f).roundToInt(),
                        (p[1] - p[3] / 2f).roundToInt(),
                        (p[0] + p[3] / 2f).roundToInt(),
                        (p[1] + p[3] / 2f).roundToInt(),
                    )
                }
                else -> return false
            }
            return !out.isEmpty
        }

        /** Where the icon of [v] is in [host], as large as it is at rest (not as the finger pressed it). */
        @JvmStatic
        fun anchorOf(host: BaseDragLayer<*>, v: View, out: Rect): Boolean {
            val r = Rect()
            if (!bodyOf(v, r)) return false
            val p = floatArrayOf(r.exactCenterX(), r.exactCenterY())
            val s = host.getDescendantCoordRelativeToSelf(v, p) / (if (v.scaleX > 0f) v.scaleX else 1f)
            val w = r.width() * s / 2f
            val h = r.height() * s / 2f
            out.set((p[0] - w).roundToInt(), (p[1] - h).roundToInt(), (p[0] + w).roundToInt(), (p[1] + h).roundToInt())
            return true
        }
    }
}
