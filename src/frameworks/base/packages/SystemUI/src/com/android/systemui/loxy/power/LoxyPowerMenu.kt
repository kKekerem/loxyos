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

package com.android.systemui.loxy.power

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.SystemProperties
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import com.android.systemui.loxy.LoxyMaterials
import com.android.systemui.res.R
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxyMaterial
import com.loxy.common.LoxySpringValue
import com.loxy.drawing.Springs
import com.loxy.drawing.power.PowerPainter
import com.loxy.drawing.power.PowerPlan
import com.loxy.drawing.power.PowerPose
import com.loxy.drawing.power.PowerSlot
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min

/**
 * Loxy power menu (item 317.15) for the styles of [com.loxy.common.LoxyKeys.POWER_MENU_STYLE] that are ours; "pills"
 * keeps the AOSP GlobalActionsDialogLite.
 *
 * Where everything stands, how it comes out of the power key and goes back into it is [PowerPlan]'s, what is drawn on it
 * [PowerPainter]'s; the choice page in Settings shows the same two. Every object is a view of its own: a body of the
 * system's glass (the place "menu", matte where that is off), pressed, dragged and read out by itself. Springs only: the
 * menu can be closed while it still comes.
 */
class LoxyPowerMenu(
    private val context: Context,
    private val style: String,
    entries: List<Entry>,
    private val onDismissed: Runnable,
) {
    /** One power menu action. [kind] is one of the KIND_* constants. */
    class Entry(
        @JvmField val icon: Drawable?,
        @JvmField val label: CharSequence,
        @JvmField val kind: Int,
        @JvmField val action: Runnable,
    )

    private val density = context.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val entries: List<Entry> = entries.sortedBy { ORDER[it.kind.coerceIn(0, 2)] }
    private val icons = this.entries.map { it.icon?.constantState?.newDrawable(context.resources)?.mutate() ?: it.icon?.mutate() }
    private val dialog = Dialog(context, R.style.Theme_SystemUI_Dialog_GlobalActionsLite)
    private val painter =
        PowerPainter { w -> Typeface.create(Typeface.create(LoxyDesign.FONT_FAMILY, Typeface.NORMAL), w, false) }
            .apply {
                picture = { c, item, r, color ->
                    icons.getOrNull(item)?.let {
                        it.setTint(color or (0xFF shl 24))
                        it.alpha = Color.alpha(color)
                        it.setBounds(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt())
                        it.draw(c)
                    }
                }
            }
    private val stage = Stage()
    private var leaving = false

    val isShowing: Boolean
        get() = dialog.isShowing && !leaving

    fun show() {
        stage.setOnClickListener { if (stage.asked != null) stage.ask(null) else dismiss() }
        dialog.setContentView(stage)
        dialog.setOnDismissListener { onDismissed.run() }
        dialog.setOnKeyListener { _, code, event ->
            if (code == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) dismiss()
            code == android.view.KeyEvent.KEYCODE_BACK
        }
        configureWindow()
        dialog.show()
    }

    fun dismiss() = leave(null, false)

    /** Everything goes back into the key; [then] runs at once ([now]) or when the menu is off the screen. */
    private fun leave(then: Runnable?, now: Boolean) {
        if (leaving || !dialog.isShowing) return
        leaving = true
        if (now) handler.post { then?.run() }
        dialog.window?.let { window ->
            val attrs = window.attributes
            attrs.dimAmount = 0f
            attrs.flags = attrs.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            window.attributes = attrs
            com.android.internal.loxy.LoxyMaterial.setWindowBlur(window.decorView, 0)
        }
        val gone = Runnable {
            if (dialog.isShowing) {
                dialog.dismiss()
                if (!now) handler.post { then?.run() }
            }
        }
        stage.go(gone)
        // never left standing behind an animation (the screen may go dark in the middle of it)
        handler.postDelayed(gone, LONGEST_MS)
    }

    private fun configureWindow() {
        val window = dialog.window ?: return
        window.setType(WindowManager.LayoutParams.TYPE_STATUS_BAR_SUB_PANEL)
        window.addPrivateFlags(WindowManager.LayoutParams.SYSTEM_FLAG_SHOW_FOR_ALL_USERS)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
        )
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val attrs = window.attributes
        attrs.title = "LoxyPowerMenu"
        attrs.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        // the dark is under the window, so the glass bends the darkened screen
        attrs.dimAmount = LoxyMaterials.dimAmount(LoxyMaterial.POWER, PowerPlan.DIM)
        window.attributes = attrs
        // 215e-3 (16 Dec): the blur is the window's lowest child layer, not FLAG_BLUR_BEHIND, so the system
        // glass of the pills (one layer above it) bends the blurred scene instead of being frosted by it.
        com.android.internal.loxy.LoxyMaterial.setWindowBlur(
            window.decorView,
            if (LoxyMaterials.wantsBackdropBlur(LoxyMaterial.POWER)) {
                LoxyMaterials.blurRadiusPx(LoxyMaterial.POWER, 0)
            } else {
                0
            },
        )
    }

    private fun run(item: Int) {
        val e = entries.getOrNull(item) ?: return
        // power off and restart go on into their own animation; the rest (a screenshot!) wants the menu gone first
        leave(e.action, e.kind != KIND_OTHER)
    }

    // ------------------------------------------------------------------------------------ the screen

    /** All objects, placed by the plan; laid out anew when the screen turns. */
    private inner class Stage : FrameLayout(context) {
        private val things = ArrayList<Thing>()
        private var keyX = 0f
        private var keyY = 0f
        private var wide = 0f
        private var high = 0f
        private var whenGone: Runnable? = null

        /** The large circle that waits for its second tap. */
        var asked: Thing? = null
            private set

        private val asking = LoxySpringValue(0f, ASK) { _, _, _ -> place() }

        init {
            clipChildren = false
            isFocusable = true
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            // views cannot be added in the middle of a layout pass
            post { build(w / density, h / density) }
        }

        private fun build(w: Float, h: Float) {
            if (w == wide && h == high || leaving) return
            wide = w
            high = h
            for (t in things) removeView(t)
            things.clear()
            asked = null
            asking.snapTo(0f)
            key(w, h)
            val plan =
                PowerPlan.of(style, IntArray(entries.size) { entries[it].kind }, w, h, if (keyY in 1f..(h - 1f)) keyY else h / 2f) {
                    painter.rowWidth(entries[it].label.toString())
                }
            plan.forEachIndexed { i, slot ->
                val t = Thing(slot, i)
                things += t
                addView(t, LayoutParams(t.bodyW + 2 * t.sideRoom, t.bodyH + t.nameRoom))
                t.come()
            }
            place()
        }

        /** Where the power key is on the screen as it is held now (item 52). */
        private fun key(w: Float, h: Float) {
            val along =
                LoxyKeys.keyPos(context.contentResolver, "power", SystemProperties.get(LoxyKeys.KEY_POS_PROP, ""), 0.42f)
                    .coerceIn(0.05f, 0.95f)
            when (context.display?.rotation ?: Surface.ROTATION_0) {
                Surface.ROTATION_90 -> { keyX = along * w; keyY = -OUT }
                Surface.ROTATION_180 -> { keyX = -OUT; keyY = (1f - along) * h }
                Surface.ROTATION_270 -> { keyX = (1f - along) * w; keyY = h + OUT }
                else -> { keyX = w + OUT; keyY = along * h }
            }
        }

        fun place() {
            val a = asking.value()
            for (t in things) t.place(keyX, keyY, wide, high, a, t === asked)
        }

        /** The first tap on a large circle: it comes to the middle alone and asks for the second ([t] null = never mind). */
        fun ask(t: Thing?) {
            if (t != null) asked = t
            for (x in things) x.isEnabled = t == null || x === t
            asking.animateTo(if (t != null) 1f else 0f)
            if (t == null) handler.postDelayed({ if (asking.value() < 0.05f) asked = null }, 500L) else t.announce()
        }

        fun go(gone: Runnable) {
            whenGone = gone
            if (things.isEmpty()) gone.run() else for (t in things) t.go()
        }

        fun left() {
            if (things.all { it.isOut }) whenGone?.run()
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            asking.stop()
        }
    }

    // ------------------------------------------------------------------------------------ one object

    private inner class Thing(val slot: PowerSlot, order: Int) : FrameLayout(context) {
        val bodyW = ceil(slot.w * density).toInt()
        val bodyH = ceil(slot.h * density).toInt()
        private val nameWide =
            when (slot.role) {
                PowerPlan.SMALL -> 88f * density
                PowerPlan.LARGE -> 190f * density
                else -> 0f
            }

        /** What the name below needs beyond the body. */
        val sideRoom = ((nameWide - bodyW) / 2f).coerceAtLeast(0f).toInt()
        val nameRoom =
            when (slot.role) {
                PowerPlan.SMALL -> ((PowerPlan.NAME_SMALL + 6f) * density).toInt()
                PowerPlan.LARGE -> ((PowerPlan.NAME_LARGE + 22f) * density).toInt()
                else -> 0
            }
        private val entry = entries.getOrNull(slot.item)
        private val words = entry?.label?.toString() ?: context.getString(R.string.loxy_power_cancel)
        private val body = RectF()

        /** The body of glass; what stands on it is drawn after it, and the name below it is not cut off by its shape. */
        private val under = View(context)
        private val pose = PowerPose()
        private val glass: Boolean
        private val track = slot.role == PowerPlan.TRACK || slot.role == PowerPlan.UPRIGHT
        private val born = SystemClock.uptimeMillis()
        private val restart = if (slot.role == PowerPlan.UPRIGHT) entries.indexOfFirst { it.kind == KIND_RESTART } else -1
        private var askedNow = 0f

        private val show =
            LoxySpringValue(0f, PowerPlan.coming(order)) { v, _, settled ->
                stage.place()
                if (settled && v < 0.01f && leaving) stage.left()
            }
        private val open = LoxySpringValue(0f, PowerPlan.OPENING) { _, _, _ -> shape() }
        private val press = LoxySpringValue(1f, PowerPlan.PRESS) { _, _, _ -> stage.place() }

        /** The knob: 0 = home, 1 = at the end (the upright one: -1 = up). */
        private val knob = LoxySpringValue(0f, PowerPlan.BACK) { _, _, _ -> invalidate() }
        private var held = false
        private var heldFrom = 0f
        private var knobFrom = 0f
        private var past = false
        private var done = false

        val isOut: Boolean
            get() = show.value() < 0.01f

        init {
            pivotX = sideRoom + bodyW / 2f
            pivotY = bodyH / 2f
            isClickable = true
            isFocusable = true
            contentDescription = words
            clipChildren = false
            setWillNotDraw(false)
            addView(under, LayoutParams(bodyW, bodyH).apply { leftMargin = sideRoom })
            shape()
            under.outlineProvider =
                object : ViewOutlineProvider() {
                    override fun getOutline(view: View, o: Outline) {
                        if (body.width() < 1f || body.height() < 1f) {
                            o.setEmpty()
                            return
                        }
                        o.setRoundRect(
                            body.left.toInt() - sideRoom, body.top.toInt(), body.right.toInt() - sideRoom, body.bottom.toInt(),
                            min(body.width(), body.height()) / 2f,
                        )
                    }
                }
            glass = LoxyMaterials.systemGlass(under, GLASS_PLACE)
            setOnClickListener { tapped() }
            // it stays out of sight until its spring moves
            alpha = 0f
        }

        fun come() {
            show.animateTo(1f)
            open.animateTo(1f)
        }

        fun go() {
            show.setSpring(PowerPlan.GOING)
            show.animateTo(0f)
        }

        private fun shape() {
            val o = Springs.clamp(open.value())
            val w = if (slot.role == PowerPlan.TRACK) Springs.lerp(bodyH.toFloat(), bodyW.toFloat(), o) else bodyW.toFloat()
            val h = if (slot.role == PowerPlan.UPRIGHT) Springs.lerp(bodyW.toFloat(), bodyH.toFloat(), o) else bodyH.toFloat()
            val cx = sideRoom + bodyW / 2f
            body.set(cx - w / 2f, (bodyH - h) / 2f, cx + w / 2f, (bodyH + h) / 2f)
            under.invalidateOutline()
            invalidate()
        }

        fun place(keyX: Float, keyY: Float, w: Float, h: Float, ask: Float, isAsked: Boolean) {
            PowerPlan.pose(slot, show.value(), h, keyX, keyY, pose)
            var size = pose.scale * press.value()
            var a = pose.alpha
            var y = pose.y
            var x = pose.x
            if (ask > 0.001f) {
                if (isAsked) {
                    x = Springs.lerp(x, w / 2f, ask)
                    y = Springs.lerp(y, h * 0.42f, ask)
                    size *= 1f + 0.2f * ask
                } else {
                    a *= 1f - Springs.clamp(ask * 1.6f)
                    size *= 1f - 0.2f * Springs.clamp(ask)
                }
            }
            if (isAsked && askedNow != ask) {
                askedNow = ask
                invalidate()
            }
            translationX = x * density - pivotX
            translationY = y * density - pivotY
            scaleX = size
            scaleY = size
            alpha = a
            visibility = if (a <= 0.01f) INVISIBLE else VISIBLE
        }

        override fun dispatchDraw(c: Canvas) {
            super.dispatchDraw(c)
            val t = (SystemClock.uptimeMillis() - born) / 1000f
            if (!glass) painter.matte(c, body, PowerPainter.MATTE, 1f, density)
            val cx = body.centerX()
            when (slot.role) {
                PowerPlan.TRACK -> {
                    painter.track(c, body, density, knob.value(), open.value(), t, context.getString(R.string.loxy_power_slide_to_power_off), slot.item, 1f)
                    postInvalidateOnAnimation()
                }
                PowerPlan.UPRIGHT -> {
                    painter.upright(c, body, density, knob.value(), open.value(), t, slot.item, restart, 1f)
                    postInvalidateOnAnimation()
                }
                PowerPlan.LARGE -> {
                    painter.circle(c, body, slot.item, PowerPainter.ink(entry?.kind ?: 0), 1f)
                    val swap = Springs.clamp(askedNow * 2f)
                    val top = body.bottom + 10f * density
                    if (swap < 1f) painter.name(c, words, cx, top, nameWide, 16f * density, 500, 1f - swap)
                    if (swap > 0f) painter.name(c, again(), cx, top, nameWide, 16f * density, 500, swap)
                }
                PowerPlan.SMALL -> {
                    painter.circle(c, body, slot.item, Color.WHITE, 1f)
                    painter.name(c, words, cx, body.bottom + 7f * density, nameWide, 12.5f * density, 500, 0.86f)
                }
                PowerPlan.ROW -> painter.row(c, body, density, words, slot.item, PowerPainter.ink(entry?.kind ?: 0), 1f)
                else -> painter.words(c, words, cx, body.centerY(), 16.5f * density, 500, Paint.Align.CENTER, 1f)
            }
        }

        private fun again() =
            context.getString(if (entry?.kind == KIND_RESTART) R.string.loxy_power_again_restart else R.string.loxy_power_again_off)

        fun announce() {
            contentDescription = again()
            sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED)
        }

        private fun tapped() {
            if (leaving || done) return
            when {
                slot.role == PowerPlan.CANCEL -> dismiss()
                slot.role == PowerPlan.LARGE && stage.asked !== this -> {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    stage.ask(this)
                }
                // a track is dragged; a click reaches it only from accessibility or a keyboard
                else -> {
                    done = true
                    performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    run(slot.item)
                }
            }
        }

        // ---- the finger

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (leaving || done || !isEnabled) return true
            if (track) return drag(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> press.animateTo(PowerPlan.PRESS_SCALE)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> press.animateTo(1f)
            }
            return super.onTouchEvent(e)
        }

        private fun drag(e: MotionEvent): Boolean {
            val upright = slot.role == PowerPlan.UPRIGHT
            // the finger in the stage's space: this view itself may still be moving
            val at = if (upright) e.rawY else e.rawX
            val room =
                if (upright) (bodyH - bodyW) / 2f else (bodyW - bodyH).toFloat()
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val d = min(bodyW, bodyH) * 0.75f
                    val home = if (upright) body.centerY() + room * knob.value() else body.left + bodyH / 2f + room * knob.value()
                    held = abs((if (upright) e.y else e.x) - home) < d
                    if (held) {
                        knob.stop()
                        heldFrom = at
                        knobFrom = knob.value()
                        past = false
                        press.animateTo(1.03f)
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
                MotionEvent.ACTION_MOVE -> if (held) {
                    val lowest = if (upright && restart >= 0) -1f else 0f
                    var v = knobFrom + (at - heldFrom) / room
                    // past an end the track gives a little, like rubber
                    if (v > 1f) v = 1f + (v - 1f) * 0.12f
                    if (v < lowest) v = lowest + (v - lowest) * 0.12f
                    knob.snapTo(v)
                    invalidate()
                    val now = abs(v) >= PowerPlan.ENOUGH
                    if (now != past) {
                        past = now
                        performHapticFeedback(if (now) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE else HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (held) {
                    held = false
                    press.animateTo(1f)
                    if (past && e.actionMasked == MotionEvent.ACTION_UP) {
                        done = true
                        val up = knob.value() < 0f
                        knob.animateTo(if (up) -1f else 1f)
                        performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                        run(if (up) restart else slot.item)
                    } else {
                        knob.animateTo(0f)
                    }
                }
            }
            return true
        }

        override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            show.stop()
            open.stop()
            press.stop()
            knob.stop()
        }
    }

    companion object {
        /** The glass place of the power menu (LoxyMaterial.PLACES): names are read on it, so the frosted kind. */
        private const val GLASS_PLACE = "menu"

        /** How far outside the screen the key is, dp. */
        private const val OUT = 26f
        private const val LONGEST_MS = 450L
        private val ASK = floatArrayOf(260f, 0.8f)

        /** The order of the kinds: power off, restart, the rest. */
        private val ORDER = intArrayOf(2, 0, 1)

        const val STYLE_PILLS = PowerPlan.PILLS
        const val STYLE_SLIDE = PowerPlan.SLIDE
        const val STYLE_SIDE = PowerPlan.SIDE

        const val KIND_OTHER = PowerPlan.KIND_OTHER
        const val KIND_POWER_OFF = PowerPlan.KIND_POWER_OFF
        const val KIND_RESTART = PowerPlan.KIND_RESTART

        @JvmStatic
        fun isCustomStyle(style: String?): Boolean =
            style == PowerPlan.SLIDE || style == PowerPlan.PULL || style == PowerPlan.CIRCLES || style == PowerPlan.SIDE
    }
}
