/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.loxy.notification

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import com.android.systemui.res.R
import com.loxy.common.LoxyRollingText
import com.loxy.common.LoxySpringValue
import com.loxy.common.LoxySprings

/**
 * "4 notifications" on the shelf of the lock screen ([LoxyLockNotifLook.COUNT]). The figure rolls when the number
 * changes and the pill follows its new width on a spring ([onWidth]); the shelf draws the glass under it.
 */
class LoxyShelfCount(context: Context, private val onWidth: Runnable) : View(context) {
    private val roll = LoxyRollingText()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pill = LoxySpringValue(0f, LoxySprings.BASELINE) { _, _, _ -> changed() }
    private var count = -1
    private var label = ""

    /** Middle of the pill in this view (px). */
    private var middle = 0f

    /** What the pill says, for those who hear it. */
    val spoken: String
        get() = "$count $label"

    val pillWidth: Float
        get() = pill.value()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        alpha = 0f
        refresh()
    }

    /** Text size, font and colour of the present configuration. */
    fun refresh() {
        paint.textSize =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TEXT_SP, resources.displayMetrics)
        paint.typeface =
            Typeface.create(
                Typeface.create(
                    resources.getString(com.android.internal.R.string.config_bodyFontFamily),
                    Typeface.NORMAL,
                ),
                500,
                false,
            )
        paint.color = context.getColor(com.android.internal.R.color.materialColorOnSurface)
        if (count >= 0) {
            label = resources.getQuantityString(R.plurals.loxy_lock_notifications, count)
            pill.snapTo(wanted())
        }
        invalidate()
    }

    /** [strength] 1 = shown, 0 = not there; [number] of notifications. */
    fun show(strength: Float, number: Int) {
        val seen = alpha > 0f && isShown && ValueAnimator.areAnimatorsEnabled()
        alpha = strength
        if (strength <= 0f || number == count) return
        count = number
        label = resources.getQuantityString(R.plurals.loxy_lock_notifications, number)
        roll.setText(number.toString(), seen, System.nanoTime())
        if (seen) pill.animateTo(wanted()) else pill.snapTo(wanted())
        invalidate()
    }

    fun setMiddle(x: Float) {
        if (middle == x) return
        middle = x
        invalidate()
    }

    private fun wanted(): Float =
        paint.measureText(count.toString()) + gap() + paint.measureText(label) + 2f * dp(SIDE_DP)

    private fun gap() = paint.measureText(" ")

    private fun changed() {
        invalidate()
        onWidth.run()
    }

    override fun onDraw(canvas: Canvas) {
        if (count < 0) return
        val half = pill.value() / 2f - dp(SIDE_DP)
        val m = paint.fontMetrics
        val baseline = (height - m.ascent - m.descent) / 2f
        roll.draw(canvas, paint, middle - half, baseline, System.nanoTime())
        canvas.drawText(label, middle + half - paint.measureText(label), baseline, paint)
        if (roll.isRolling) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        roll.finish()
        pill.stop()
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    private companion object {
        const val TEXT_SP = 15f
        const val SIDE_DP = 20f
    }
}
