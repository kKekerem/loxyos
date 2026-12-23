/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceViewHolder
import com.android.internal.loxy.LoxySegment
import com.android.settings.R
import com.android.settings.loxy.ltd.LoxySliderPreference
import com.loxy.common.LoxyHaptics
import com.loxy.common.LoxySpringValue
import com.loxy.drawing.pick.HomePiece
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Item 337.1: the system's glass itself, over the user's own home screen. A finger takes it anywhere on the stage, it lags
 * and stretches a little like a drop and glides on when let go; a tap gives it its next shape. Whatever a slider below
 * changes, it shows at once: it is the very object every menu and button is made of.
 */
class LoxyGlassStage(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    private class Shape(val w: Float, val h: Float, val r: Float)

    private val d = resources.displayMetrics.density
    private val thing = View(context)
    private var shape = 0

    private val x = LoxySpringValue(0f, GLIDE) { v, _, _ -> thing.translationX = v }
    private val y = LoxySpringValue(0f, GLIDE) { v, _, _ -> thing.translationY = v }
    private val w = LoxySpringValue(SHAPES[0].w, FORM) { _, _, _ -> thing.invalidateOutline() }
    private val h = LoxySpringValue(SHAPES[0].h, FORM) { _, _, _ -> thing.invalidateOutline() }
    private val r = LoxySpringValue(SHAPES[0].r, FORM) { _, _, _ -> thing.invalidateOutline() }
    private val swell = LoxySpringValue(1f, DROP) { _, _, _ -> stretched() }
    private val wide = LoxySpringValue(0f, DROP) { _, _, _ -> stretched() }
    private val tall = LoxySpringValue(0f, DROP) { _, _, _ -> stretched() }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var speed: VelocityTracker? = null
    private var held = false
    private var moved = false
    private var downX = 0f
    private var downY = 0f
    private var grabX = 0f
    private var grabY = 0f

    /** The kind of glass: 1 clear, 2 light, 3 heavy. */
    var kind = 0
        set(on) {
            if (field == on) return
            field = on
            thing.setLoxyGlassKind(on)
        }

    init {
        addView(HomeGround(context), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        thing.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) {
                val hw = w.value() * d / 2f
                val hh = h.value() * d / 2f
                val cx = v.width / 2f
                val cy = v.height / 2f
                o.setRoundRect((cx - hw).toInt(), (cy - hh).toInt(), (cx + hw).toInt(), (cy + hh).toInt(), min(r.value() * d, min(hw, hh)))
            }
        }
        val room = ROOM * d
        addView(thing, LayoutParams((SHAPES.maxOf { it.w } * d + room).toInt(), (SHAPES.maxOf { it.h } * d + room).toInt(), android.view.Gravity.CENTER))
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, CORNER * d)
        }
        clipToOutline = true
        isClickable = true
        contentDescription = "Cam örneği: sürüklenir, dokununca biçimi değişir"
    }

    private fun stretched() {
        thing.scaleX = swell.value() * (1f + wide.value())
        thing.scaleY = swell.value() * (1f + tall.value())
    }

    /** How far from the middle the glass may stay, so that all of it is on the stage. */
    private fun reachX() = max(0f, width / 2f - (SHAPES[shape].w / 2f + MARGIN) * d)
    private fun reachY() = max(0f, height / 2f - (SHAPES[shape].h / 2f + MARGIN) * d)

    /** Past its limit the glass follows the finger less and less. */
    private fun rubber(v: Float, reach: Float): Float {
        val over = abs(v) - reach
        if (over <= 0f) return v
        val give = SOFT * d
        return (reach + give * (1f - 1f / (over / give + 1f))) * if (v < 0f) -1f else 1f
    }

    private fun run(s: LoxySpringValue, to: Float) = if (ValueAnimator.areAnimatorsEnabled()) s.animateTo(to) else s.snapTo(to)

    private fun onThing(px: Float, py: Float): Boolean {
        val near = NEAR * d
        return abs(px - width / 2f - x.value()) < w.value() * d / 2f + near && abs(py - height / 2f - y.value()) < h.value() * d / 2f + near
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                moved = false
                held = onThing(e.x, e.y)
                speed?.recycle()
                speed = VelocityTracker.obtain().also { it.addMovement(e) }
                if (held) {
                    // a touch beside the glass still scrolls the page
                    parent?.requestDisallowInterceptTouchEvent(true)
                    grabX = e.x - x.value()
                    grabY = e.y - y.value()
                    run(swell, SWOLLEN)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                speed?.addMovement(e)
                if (!moved && hypot(e.x - downX, e.y - downY) > slop) moved = true
                if (held && moved) {
                    x.setSpring(FOLLOW)
                    y.setSpring(FOLLOW)
                    run(x, rubber(e.x - grabX, reachX()))
                    run(y, rubber(e.y - grabY, reachY()))
                    pull()
                }
            }
            MotionEvent.ACTION_UP -> {
                speed?.addMovement(e)
                if (!moved) {
                    if (held) performClick() else go(e.x - width / 2f, e.y - height / 2f)
                } else if (held) {
                    speed?.computeCurrentVelocity(1000)
                    go(x.value() + (speed?.xVelocity ?: 0f) * CARRY, y.value() + (speed?.yVelocity ?: 0f) * CARRY)
                }
                rest()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (held) go(x.value(), y.value())
                rest()
            }
        }
        return true
    }

    /** The drop is drawn out along its way and thinner across it. */
    private fun pull() {
        val v = speed ?: return
        v.computeCurrentVelocity(1000)
        val fast = hypot(v.xVelocity, v.yVelocity)
        if (fast < 1f) return
        val much = min(MOST, fast / d / FAST)
        val along = abs(v.xVelocity) / fast
        val across = abs(v.yVelocity) / fast
        run(wide, much * (along - 0.6f * across))
        run(tall, much * (across - 0.6f * along))
    }

    private fun rest() {
        held = false
        speed?.recycle()
        speed = null
        run(swell, 1f)
        run(wide, 0f)
        run(tall, 0f)
    }

    private fun go(toX: Float, toY: Float) {
        x.setSpring(GLIDE)
        y.setSpring(GLIDE)
        run(x, toX.coerceIn(-reachX(), reachX()))
        run(y, toY.coerceIn(-reachY(), reachY()))
    }

    /** The next shape: a capsule, a circle, a card. */
    override fun performClick(): Boolean {
        super.performClick()
        LoxyHaptics.tick(this)
        shape = (shape + 1) % SHAPES.size
        val to = SHAPES[shape]
        run(w, to.w)
        run(h, to.h)
        run(r, to.r)
        go(x.value(), y.value())
        return true
    }

    override fun onDetachedFromWindow() {
        for (s in arrayOf(x, y, w, h, r, swell, wide, tall)) s.stop()
        super.onDetachedFromWindow()
    }

    /** The home screen under the glass. */
    private class HomeGround(context: Context) : View(context) {
        private val source = LoxyPickSource(this)
        private val piece = HomePiece()
        private val r = RectF()

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            source.attach()
            source.refresh()
        }

        override fun onDetachedFromWindow() {
            source.detach()
            super.onDetachedFromWindow()
        }

        override fun onWindowFocusChanged(has: Boolean) {
            super.onWindowFocusChanged(has)
            if (has) source.refresh()
        }

        override fun onDraw(c: Canvas) {
            r.set(0f, 0f, width.toFloat(), height.toFloat())
            val k = source.kit
            k.frame()
            piece.draw(c, r, k)
            k.hold(c)
        }
    }

    private companion object {
        val SHAPES = arrayOf(Shape(212f, 84f, 42f), Shape(124f, 124f, 62f), Shape(224f, 140f, 58f))
        val GLIDE = floatArrayOf(170f, 0.78f)
        val FOLLOW = floatArrayOf(1400f, 0.86f)
        val FORM = floatArrayOf(360f, 0.72f)
        val DROP = floatArrayOf(420f, 0.6f)

        /** The stage's corner, that of the choice pages (dp). */
        const val CORNER = 34f
        const val MARGIN = 12f

        /** Room around the largest shape for the overshoot of its spring (dp). */
        const val ROOM = 40f
        const val SOFT = 40f
        const val NEAR = 10f
        const val SWOLLEN = 1.06f

        /** How far the glass runs on when let go (seconds of its speed). */
        const val CARRY = 0.16f

        /** The strongest stretch, and the speed (dp/s) it takes. */
        const val MOST = 0.16f
        const val FAST = 9000f
    }
}

/** The stage and, below it, what the sliders under it are about. */
class LoxyGlassStagePreference(context: Context, attrs: AttributeSet?) : Preference(context, attrs) {
    private var stage: LoxyGlassStage? = null

    /** Called when another part was picked. */
    var onPart: Runnable? = null

    init {
        layoutResource = R.layout.loxy_glass_stage
        isPersistent = false
        isSelectable = false
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        holder.isDividerAllowedAbove = false
        holder.isDividerAllowedBelow = false
        stage = holder.findViewById(R.id.loxy_glass_stage) as? LoxyGlassStage
        stage?.kind = LoxyGlassPage.kind
        val parts = holder.findViewById(R.id.loxy_glass_parts) as? LoxySegment ?: return
        val kinds = key == LoxyGlassPage.STAGE
        if (parts.itemCount == 0) {
            if (kinds) parts.setItems("Şeffaf", "Hafif", "Yoğun") else parts.setItems("Kenar çizgisi", "Mercek")
        }
        parts.setSelectedIndex(if (kinds) LoxyGlassPage.kind - 1 else LoxyGlassPage.part, false)
        parts.setOnSelectedListener { _, i ->
            if (kinds) {
                LoxyGlassPage.kind = i + 1
                stage?.kind = i + 1
            } else {
                LoxyGlassPage.part = i
            }
            onPart?.run()
        }
    }
}

/** Loxy UI > Cam: which rows speak of what is picked under the stage. */
object LoxyGlassPage {
    const val STAGE = "loxy_glass_stage"
    const val DETAIL = "loxy_glass_stage_detail"

    private class Kind(val name: String, val title: String, val blur: Int, val tone: Int)

    /** The three kinds with what they have as long as nobody changes it (LoxyMaterial.Params). */
    private val KINDS = arrayOf(Kind("seffaf", "Şeffaf cam", 0, 0), Kind("hafif", "Hafif cam", 11, 2), Kind("yogun", "Yoğun cam", 100, 10))
    private const val BLUR = "loxy_cam_bulaniklik_"
    private const val TONE = "loxy_cam_ton_"

    /** The group of rows that is about the picked kind, and the two groups of the detail page. */
    private const val OF_KIND = "lxcat_cam_tur"
    private val PARTS = arrayOf("lxcat_cam_serit", "lxcat_cam_mercek")

    /** The kind both pages show (1 clear, 2 light, 3 heavy) and the open part of the detail page; kept while Settings runs. */
    var kind = 2
    var part = 0

    /** After the page was built. */
    @JvmStatic
    fun attach(f: PreferenceFragmentCompat) {
        val stage = f.findPreference<Preference>(STAGE) ?: f.findPreference<Preference>(DETAIL)
        (stage as? LoxyGlassStagePreference)?.onPart = Runnable { follow(f, true) }
        follow(f, false)
    }

    private fun follow(f: PreferenceFragmentCompat, run: Boolean) {
        if (f.preferenceScreen == null) return
        val now = KINDS[kind - 1]
        row(f, BLUR)?.follow(BLUR + now.name, now.blur, run)
        row(f, TONE)?.follow(TONE + now.name, now.tone, run)
        f.findPreference<Preference>(OF_KIND)?.title = now.title
        for ((i, group) in PARTS.withIndex()) f.findPreference<Preference>(group)?.isVisible = i == part
    }

    /** The one row that stands for the setting of all three kinds. */
    private fun row(f: PreferenceFragmentCompat, group: String): LoxySliderPreference? =
        KINDS.firstNotNullOfOrNull { f.findPreference<Preference>(group + it.name) as? LoxySliderPreference }
}
