/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyGlassShape
import com.loxy.drawing.key.KeyMotion
import com.loxy.drawing.key.KeyPainter

/**
 * Item 317.16: the side of the phone with a key; it goes in and the screen answers, drawn by the system's own
 * [KeyPainter].
 */
class KeyScene : PickScene() {
    override val columns = 3
    override val cellHeight = 118f
    override val stageHeight = 262f
    override val cycle = 2.8f
    private val painter = KeyPainter()
    private val box = RectF()
    private val screen = RectF()
    private val lens = RectF()

    override fun cell(c: Canvas, r: RectF, value: String, t: Float, k: PickKit) {
        box.set(r.left + k.dp(9f), r.top + k.dp(1f), r.right - k.dp(9f), r.bottom)
        k.framed(c, box, k.dp(21f)) { side(c, box, value, t, 0.9f, k) }
    }

    override fun stage(c: Canvas, r: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) = side(c, r, to, t % cycle, 1.7f, k)

    private fun side(c: Canvas, b: RectF, kind: String, t: Float, scale: Float, k: PickKit) = k.at(k.unit * scale) {
        val u = k.unit
        // the key stands well inside the picture, so that the screen's answer is in the middle of it
        val edge = b.right - b.width() * 0.24f
        val y = b.centerY()
        val h = k.screenHeight * u
        screen.set(edge - k.screenWidth * u, y - h * AT, edge, y + h * (1f - AT))
        k.fill.shader = null
        k.fill.color = k.ground
        c.drawRect(b, k.fill)
        val whole = c.save()
        c.clipRect(b.left, b.top, edge, b.bottom)
        k.behind(c, screen) {
            // mirrored past the edge: a lens that is half outside has something to bend there
            it.save()
            it.scale(-1f, 1f, edge, 0f)
            k.wall(it, screen)
            it.restore()
            k.wall(it, screen)
            Home.grid(it, screen, k)
        }
        val m = KeyMotion(kind)
        m.press(PRESS)
        val half = KeyPainter.half(true) * u
        val down = if (t < PRESS) 0f else 1f - PickKit.clamp((t - PRESS - 0.14f) / 0.12f)
        if (kind == KeyPainter.GLASS) {
            val out = m.out(t)
            if (out > 0.004f) {
                KeyPainter.lens(out, u, half, lens)
                lens.set(edge - lens.right, y - lens.bottom, edge - lens.left, y - lens.top)
                k.glass(c, lens, lens.width() / 2f, LoxyGlassShape.LIGHT)
            }
        } else if (kind != KeyPainter.OFF) {
            c.save()
            c.translate(edge, y)
            c.rotate(180f)
            painter.draw(c, kind, u, half, m, t, screen.bottom - y, y - screen.top, screen.width())
            c.restore()
        }
        c.restoreToCount(whole)
        // the frame and its key
        k.fill.shader = null
        k.fill.color = Color.BLACK
        c.drawRect(edge, b.top, edge + k.dp(5f), b.bottom, k.fill)
        k.fill.color = METAL
        c.drawRect(edge + k.dp(5f), b.top, edge + k.dp(9f), b.bottom, k.fill)
        val x = edge + k.dp(9f) - k.dp(2.4f) * down
        k.fill.color = LoxyDesign.tint(METAL, Color.WHITE, 0.28f)
        c.save()
        c.clipRect(edge + k.dp(9f), b.top, b.right, b.bottom)
        c.drawRoundRect(x - k.dp(4f), y - half, x + k.dp(4.4f), y + half, k.dp(3.4f), k.dp(3.4f), k.fill)
        c.restore()
    }

    private companion object {
        const val PRESS = 0.45f
        const val AT = 0.42f
        const val METAL = 0xFF55575E.toInt()
    }
}
