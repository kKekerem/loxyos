/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.RectF
import com.loxy.drawing.pick.PickKit.Companion.clamp
import com.loxy.drawing.pick.PickKit.Companion.lerp

/** How app icons look: the phone's own apps in the mode, shape, light or shadow of the option ([key]). */
class IconScene(private val key: String, private val many: Boolean) : PickScene() {
    override val columns = if (many) 4 else 3
    override val cellHeight = if (many) 66f else 100f
    override val stageHeight = 236f
    override val still = true
    private val r = RectF()
    private val box = RectF()

    override fun cell(c: Canvas, r: RectF, value: String, t: Float, k: PickKit) {
        if (many) {
            one(c, r.centerX(), r.centerY(), k.dp(54f), 1, value, 1f, k)
            return
        }
        box.set(r.left + k.dp(9f), r.top + k.dp(1f), r.right - k.dp(9f), r.bottom)
        k.clipped(c, box, k.dp(21f)) {
            k.wall(c, box, 2.2f)
            val s = box.height() * 0.36f
            for (i in 0..3) {
                val x = box.centerX() + (if (i % 2 == 0) -0.62f else 0.62f) * s
                val y = box.centerY() + (if (i < 2) -0.62f else 0.62f) * s
                one(c, x, y, s, i, value, 1f, k)
            }
        }
    }

    override fun stage(c: Canvas, r: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        k.wall(c, r, 1.15f)
        val s = k.dp(64f)
        val cw = r.width() / 4f
        for (i in 0..7) {
            val x = r.left + cw * (i % 4 + 0.5f)
            val y = r.top + k.dp(if (i < 4) 58f else 160f)
            // the icons change one after the other, each in its place
            val q = if (from == to) 1f else clamp(p * 1.7f - i * 0.1f)
            if (q < 1f) one(c, x, y, s, i, from, 1f - q, k)
            if (q > 0f) one(c, x, y, s * lerp(0.94f, 1f, q), i, to, q, k)
            Home.label(c, x, y + s / 2f + k.dp(5f), cw - k.dp(8f), i, k)
        }
    }

    private fun one(c: Canvas, x: Float, y: Float, s: Float, i: Int, value: String, alpha: Float, k: PickKit) {
        if (k.icons.isEmpty()) return
        r.set(x - s / 2f, y - s / 2f, x + s / 2f, y + s / 2f)
        k.icon(c, r, i % k.icons.size, key, value, alpha)
    }
}
