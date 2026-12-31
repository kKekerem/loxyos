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
import com.android.internal.loxy.LoxyMaterial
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
    private val boxes = FloatArray((MAX_WAITING + 1) * LoxyMaterial.BOX_FLOATS)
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
        // the card in front only covers: it has its own glass
        box.set(front)
        box.offset(frontShift, 0f)
        loxyBox(boxes, 0, box.left, box.top, box.right, box.bottom, frontRadius, frontRadius, 0f)
        var n = 1
        for (i in 0 until waiting) {
            val radius = place(i)
            if (box.isEmpty) break
            loxyBox(boxes, n++, box.left, box.top, box.right, box.bottom, radius, radius, strength(i))
        }
        if (loxyGlassBoxes(boxes, n)) return
        canvas.save()
        box.set(front)
        box.offset(frontShift, 0f)
        cut(canvas, frontRadius)
        for (i in 0 until waiting) {
            val radius = place(i)
            if (box.isEmpty) break
            outline(radius)
            val alpha = (255 * strength(i)).toInt()
            plain.color = loxyPieceColor()
            plain.alpha = plain.alpha * alpha / 255
            canvas.drawPath(shape, plain)
            loxyEdgePiece(canvas, box, radius, alpha)
            cut(canvas, radius)
        }
        canvas.restore()
    }

    /** The [i]th waiting card, into [box]; its corner radius. */
    private fun place(i: Int): Float {
        val d = resources.displayMetrics.density
        val inset = INSET_DP * d * (i + 1)
        val lower = LOWER_DP * d * (i + 1)
        box.set(
            lerp(0f, front.left + inset, asCards),
            lerp(0f, front.top + lower, asCards),
            lerp(width.toFloat(), front.right - inset, asCards),
            lerp(height.toFloat(), front.bottom + lower, asCards),
        )
        return minOf(frontRadius, box.height() / 2f, box.width() / 2f)
    }

    /** The first one becomes the shelf, the others go into it. */
    private fun strength(i: Int): Float = if (i == 0) 1f else asCards

    private fun outline(radius: Float) {
        shape.reset()
        shape.addRoundRect(box, radius, radius, Path.Direction.CW)
    }

    /** Nothing is drawn inside [box] from here on. */
    private fun cut(canvas: Canvas, radius: Float) {
        outline(radius)
        canvas.clipOutPath(shape)
    }

    private companion object {
        const val MAX_WAITING = 2
        const val INSET_DP = 13f
        const val LOWER_DP = 7f
    }
}
