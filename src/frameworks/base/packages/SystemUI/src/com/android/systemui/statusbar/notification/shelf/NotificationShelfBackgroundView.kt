/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.shelf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.util.MathUtils.lerp
import androidx.annotation.VisibleForTesting
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.statusbar.notification.row.NotificationBackgroundView
import com.android.systemui.statusbar.notification.shared.NotificationMinimalism

/** The background view for the NotificationShelf. */
class NotificationShelfBackgroundView
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null) :
    NotificationBackgroundView(context, attrs) {

    /** Whether the notification shelf is aligned to end, need to keep persistent with the shelf. */
    var alignToEnd = false

    /** @return whether the alignment of the notification shelf is right. */
    @VisibleForTesting
    public override fun isAlignedToRight(): Boolean {
        if (!NotificationMinimalism.isEnabled) {
            return super.isAlignedToRight()
        }
        return alignToEnd xor isLayoutRtl
    }

    override fun toDumpString(): String {
        return super.toDumpString() + " alignToEnd=" + alignToEnd
    }

    // Loxy (item 285, "Yığın"): the cards that wait behind the lock screen's one card. Each is a card of its own
    // glass, a little narrower and lower than the one before it; what that one covers is not drawn.
    private var asCards = 0f
    private var waiting = 0
    private val front = RectF()
    private var frontShift = 0f
    private var frontRadius = 0f
    private val glass = arrayOfNulls<BackgroundBlurDrawable>(MAX_WAITING)
    private val plain = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val shape = Path()

    /**
     * [share] 1 = the [count] cards behind [card] (its place at rest, in this view; it stands [shift] px beside it while
     * it is swiped), 0 = the shelf's own body, in between one becomes the other.
     */
    fun setLoxyStack(share: Float, count: Int, card: RectF?, shift: Float, radius: Float) {
        val n = if (card == null || share <= 0f) 0 else count.coerceAtMost(MAX_WAITING)
        if (n == 0 && waiting == 0) return
        if (n == waiting && share == asCards && card == front && shift == frontShift && radius == frontRadius) return
        waiting = n
        asCards = share
        card?.let { front.set(it) }
        frontShift = shift
        frontRadius = radius
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (waiting == 0) {
            super.onDraw(canvas)
            return
        }
        val d = resources.displayMetrics.density
        canvas.save()
        box.set(front)
        box.offset(frontShift, 0f)
        cut(canvas, frontRadius)
        for (i in 0 until waiting) {
            val behind = i + 1
            val inset = INSET_DP * d * behind
            val lower = LOWER_DP * d * behind
            box.set(
                lerp(0f, front.left + inset, asCards),
                lerp(0f, front.top + lower, asCards),
                lerp(width.toFloat(), front.right - inset, asCards),
                lerp(height.toFloat(), front.bottom + lower, asCards),
            )
            if (box.isEmpty) break
            val radius = minOf(frontRadius, box.height() / 2f, box.width() / 2f)
            // the first one becomes the shelf, the others go into it
            piece(canvas, i, radius, if (i == 0) 255 else (255 * asCards).toInt())
            cut(canvas, radius)
        }
        canvas.restore()
    }

    private fun outline(radius: Float) {
        shape.reset()
        shape.addRoundRect(box, radius, radius, Path.Direction.CW)
    }

    /** Nothing is drawn inside [box] from here on. */
    private fun cut(canvas: Canvas, radius: Float) {
        outline(radius)
        canvas.clipOutPath(shape)
    }

    private fun piece(canvas: Canvas, i: Int, radius: Float, alpha: Int) {
        outline(radius)
        if (loxyBlurs()) {
            val g = glass[i] ?: loxyNewPiece().also { glass[i] = it }
            loxyDressPiece(g)
            g.setCornerRadius(radius)
            g.alpha = alpha
            g.setBounds(box.left.toInt(), box.top.toInt(), box.right.toInt(), box.bottom.toInt())
            g.draw(canvas)
        } else {
            glass[i] = null
            plain.color = loxyPieceColor()
            plain.alpha = plain.alpha * alpha / 255
            canvas.drawPath(shape, plain)
        }
        loxyEdgePiece(canvas, shape, box, radius, alpha)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        glass.fill(null) // they belong to the window that is left
    }

    private companion object {
        const val MAX_WAITING = 2
        const val INSET_DP = 13f
        const val LOWER_DP = 7f
    }
}
