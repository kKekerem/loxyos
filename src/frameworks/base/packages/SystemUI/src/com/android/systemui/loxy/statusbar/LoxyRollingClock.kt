/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.statusbar

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.text.Spanned
import android.widget.TextView
import com.loxy.common.LoxyRollingText

/**
 * Item 308: when the minute changes, the figures of the status bar's clock roll like the lock screen's: the old one leaves
 * upwards, the new one comes from below. Only while the clock is on the screen; at rest the view draws itself as ever.
 */
class LoxyRollingClock(private val view: TextView) {
    private val roll = LoxyRollingText()
    private var changedAt = 0L

    /** Right end of the text in the view's parent when it was drawn last. */
    private var drawnRight = Float.NaN

    /** The clock is about to show [text]. Running [seconds] change without rolling: a line that never rests tires. */
    fun onText(text: CharSequence, seconds: Boolean) {
        val now = System.nanoTime()
        roll.setStillTail(if (seconds) SECONDS else 0)
        val plain = text !is Spanned || text.getSpans(0, text.length, Any::class.java).isEmpty()
        val seen = !drawnRight.isNaN() && view.isShown && view.windowVisibility == TextView.VISIBLE && view.alpha > 0f
        roll.setText(text.toString(), plain && seen && ValueAnimator.areAnimatorsEnabled(), now)
        changedAt = if (roll.isRolling) now else 0L
    }

    /** Draws the roll; false when there is none and the view draws its text itself. */
    fun draw(c: Canvas): Boolean {
        val layout = view.layout ?: return false
        val x = view.compoundPaddingLeft + layout.getLineLeft(0)
        val right = view.left + view.translationX + x + layout.getLineWidth(0)
        val before = drawnRight
        drawnRight = right
        if (!roll.isRolling) return false
        val now = System.nanoTime()
        if (changedAt != 0L) {
            // the bar was not drawn when the minute changed: nothing to show any more
            if (now - changedAt > LATE_NS) {
                roll.finish()
                changedAt = 0L
                return false
            }
            changedAt = 0L
            roll.holdAtStart(now)
            if (!before.isNaN()) roll.shiftFrom(before - right, now)
        }
        val p = view.paint
        p.color = view.currentTextColor
        p.drawableState = view.drawableState
        roll.draw(c, p, x, view.baseline.toFloat(), now)
        view.postInvalidateOnAnimation()
        return true
    }

    private companion object {
        /** ":59" */
        const val SECONDS = 3
        const val LATE_NS = 250_000_000L
    }
}
