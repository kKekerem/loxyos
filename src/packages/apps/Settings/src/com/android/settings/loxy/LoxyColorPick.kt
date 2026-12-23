/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.text.InputFilter
import android.text.InputType
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.EditText
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.android.settings.R
import com.loxy.common.LoxyDesign
import com.loxy.drawing.pick.ColorPainter
import java.util.Locale
import kotlin.math.abs

/** Item 287: the page of a colour, drawn by [ColorPainter]; it writes through the row [role] it stands for. */
class LoxyColorPickPreference(context: Context, private val role: LoxyColorRolePreference) : Preference(context) {
    private var view: LoxyColorPickView? = null

    init {
        key = "loxy_pick"
        layoutResource = R.layout.loxy_color_pick
        isPersistent = false
        isSelectable = false
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        holder.isDividerAllowedAbove = false
        holder.isDividerAllowedBelow = false
        val v = holder.findViewById(R.id.loxy_pick) as? LoxyColorPickView ?: return
        view = v
        v.show(role)
    }

    /** Another setting changed: the drawing follows. */
    fun refresh() {
        view?.refresh()
    }
}

/** Shows a [ColorPainter] and gives it touches, frames and names for TalkBack. */
class LoxyColorPickView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val source = LoxyPickSource(this)
    private var painter: ColorPainter? = null
    private var role: LoxyColorRolePreference? = null
    private var last = 0L
    private var down = -1
    private var dragging = false
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val touch = Parts()

    init {
        ViewCompat.setAccessibilityDelegate(this, touch)
    }

    fun show(role: LoxyColorRolePreference) {
        this.role = role
        source.lock = ColorPainter.lock(role.key)
        refresh()
        if (painter?.key == role.key) return
        painter = ColorPainter(source.kit, role.key, role.value) { role.colorOf(it) }.also { p ->
            p.onChange = { value, settled ->
                // the lock screen's clock lives in a document that stores itself when the changes pause
                if (settled || LoxyLockClockPick.owns(role.key)) role.setValue(value)
                source.stage(if (settled) emptyMap() else mapOf(role.key to value))
                touch.invalidateRoot()
            }
        }
        requestLayout()
    }

    fun refresh() = source.refresh()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        source.attach()
    }

    override fun onDetachedFromWindow() {
        source.detach()
        last = 0L
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(w, painter?.layout(w.toFloat())?.toInt() ?: 0)
    }

    override fun onDraw(c: Canvas) {
        val p = painter ?: return
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0f else (now - last) / 1000f
        last = now
        val moving = p.step(dt)
        p.draw(c)
        if (moving && isShown && hasWindowFocus()) postInvalidateOnAnimation() else last = 0L
    }

    override fun onWindowFocusChanged(has: Boolean) {
        super.onWindowFocusChanged(has)
        if (has) refresh()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val p = painter ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                down = p.hit(e.x, e.y)
                downX = e.x
                downY = e.y
                if (down < ColorPainter.TRACKS) p.press(down)
            }
            MotionEvent.ACTION_MOVE -> when {
                dragging -> p.drag(e.x)
                down < 0 -> Unit
                isTrack(down) -> if (abs(e.x - downX) > slop) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    p.hold(down, e.x)
                }
                abs(e.x - downX) > slop || abs(e.y - downY) > slop -> release()
            }
            MotionEvent.ACTION_UP -> {
                val i = down
                if (!dragging && i >= 0 && isTrack(i)) p.hold(i, e.x)
                release()
                if (i == ColorPainter.CODE) type() else if (i in 0 until ColorPainter.TRACKS) choose(i)
            }
            MotionEvent.ACTION_CANCEL -> release()
        }
        invalidate()
        return true
    }

    private fun isTrack(part: Int) = part >= ColorPainter.TRACKS && part < ColorPainter.CODE

    private fun release() {
        down = -1
        dragging = false
        painter?.press(-1)
        painter?.letGo()
    }

    private fun choose(part: Int) {
        val p = painter ?: return
        if (p.isChosen(part)) return
        performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
        p.choose(part)
        invalidate()
    }

    /** The colour as a code, typed. */
    private fun type() {
        val p = painter ?: return
        val field = EditText(context)
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        field.filters = arrayOf(InputFilter.LengthFilter(7))
        field.isSingleLine = true
        field.setText(p.codeText())
        field.setSelection(field.text.length)
        val box = FrameLayout(context)
        val m = LoxyDesign.dpi(context, 24f)
        box.setPadding(m, 0, m, 0)
        box.addView(field)
        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.loxy_color_code)
            .setView(box)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val typed = "#" + field.text.toString().trim().removePrefix("#").uppercase(Locale.ROOT)
                if (CODE.matches(typed)) {
                    p.put(typed)
                    invalidate()
                    dialog.dismiss()
                } else {
                    field.error = context.getString(R.string.loxy_gl_color_hex_error)
                }
            }
            field.requestFocus()
        }
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
    }

    override fun dispatchHoverEvent(e: MotionEvent) = touch.dispatchHoverEvent(e) || super.dispatchHoverEvent(e)

    private inner class Parts : ExploreByTouchHelper(this) {
        override fun getVirtualViewAt(x: Float, y: Float): Int = painter?.hit(x, y)?.takeIf { it >= 0 } ?: INVALID_ID

        override fun getVisibleVirtualViews(ids: MutableList<Int>) {
            val p = painter ?: return
            ids.addAll(p.swatches.indices)
            for (i in 0..2) ids += ColorPainter.TRACKS + i
            ids += ColorPainter.CODE
        }

        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            val p = painter ?: return
            val b = Rect()
            p.bounds(id).roundOut(b)
            node.setBoundsInParent(b)
            node.contentDescription = p.name(id)
            if (isTrack(id)) {
                node.className = "android.widget.SeekBar"
                node.setRangeInfo(AccessibilityNodeInfoCompat.RangeInfoCompat.obtain(AccessibilityNodeInfoCompat.RangeInfoCompat.RANGE_TYPE_PERCENT, 0f, 100f, p.percent(id).toFloat()))
                node.addAction(AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD)
                node.addAction(AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD)
                return
            }
            node.className = if (id == ColorPainter.CODE) "android.widget.Button" else "android.widget.RadioButton"
            if (id != ColorPainter.CODE) {
                node.isCheckable = true
                node.isChecked = p.isChosen(id)
            }
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, args: Bundle?): Boolean {
            val p = painter ?: return false
            when (action) {
                AccessibilityNodeInfoCompat.ACTION_CLICK -> if (id == ColorPainter.CODE) type() else if (!isTrack(id)) choose(id) else return false
                AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD -> p.nudge(id, 0.05f)
                AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD -> p.nudge(id, -0.05f)
                else -> return false
            }
            invalidateVirtualView(id)
            invalidate()
            return true
        }
    }

    private companion object {
        private val CODE = Regex("#[0-9A-F]{6}")
    }
}
