/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.RectF
import com.loxy.common.LoxyDesign
import com.loxy.drawing.pick.PickKit.Companion.clamp
import kotlin.math.max

class PickOption(val value: String, val label: String)

/** What one choice looks like: large on the stage, small on every option's card. */
abstract class PickScene {
    open val columns = 2

    /** dp */
    open val cellHeight = 92f
    open val stageHeight = 224f

    /** Seconds until the movement of a card or of the stage starts over. */
    open val cycle = 6f

    /** True when nothing in the scene moves by itself (only the choosing does). */
    open val still = false

    /** True when it shows the lock screen: over that one's wallpaper. */
    open val lock = false

    abstract fun cell(c: Canvas, r: RectF, value: String, t: Float, k: PickKit)

    /**
     * The stage, [p] of the way (may pass 1) from the option [from] to [to], [t] seconds after choosing.
     */
    abstract fun stage(c: Canvas, r: RectF, from: String, to: String, p: Float, t: Float, k: PickKit)
}

/**
 * A whole choice: the stage on top, a card for every option below. Choosing is quiet: the mark appears where the finger
 * was while the old one lets go, and only the stage tells the change.
 */
class PickPainter(val k: PickKit, val scene: PickScene, val options: List<PickOption>, chosen: String) {
    var selected = max(0, options.indexOfFirst { it.value == chosen })
        private set

    private var from = selected
    private val swap = PickSpring(1f, 260f, 0.9f)
    private val marks = Array(options.size) { PickSpring(if (it == selected) 1f else 0f, 380f, 0.9f) }
    private val press = Array(options.size) { PickSpring(1f, 500f, 0.7f) }
    private val stage = RectF()
    private val cells = Array(options.size) { RectF() }
    private val inner = RectF()
    private val mark = RectF()
    private val check = Path()
    private var clock = 0f
    private var chosenAt = 0f
    var height = 0f
        private set

    fun layout(width: Float): Float {
        val m = k.dp(LoxyDesign.PAGE_MARGIN)
        stage.set(m, k.dp(4f), width - m, k.dp(4f + scene.stageHeight))
        val gap = k.dp(10f)
        val n = scene.columns
        val w = (width - 2 * m - gap * (n - 1)) / n
        val h = k.dp(scene.cellHeight + LABEL)
        var top = stage.bottom + k.dp(14f)
        for (i in cells.indices) {
            val col = i % n
            val row = i / n
            val l = m + col * (w + gap)
            val t = top + row * (h + gap)
            cells[i].set(l, t, l + w, t + h)
        }
        height = (if (cells.isEmpty()) stage.bottom else cells.last().bottom) + k.dp(12f)
        return height
    }

    fun bounds(i: Int): RectF = cells[i]

    fun hit(x: Float, y: Float): Int = cells.indexOfFirst { it.contains(x, y) }

    fun press(i: Int) {
        for (j in press.indices) press[j].target = if (j == i) 0.965f else 1f
    }

    fun select(i: Int) {
        if (i == selected || i !in cells.indices) return
        from = selected
        selected = i
        swap.snap(0f)
        swap.target = 1f
        chosenAt = clock
        for (j in marks.indices) marks[j].target = if (j == i) 1f else 0f
    }

    /** One frame on; true while something still moves. */
    fun step(dt: Float): Boolean {
        clock += dt
        swap.step(dt)
        var moving = swap.moving
        for (e in marks) {
            e.step(dt)
            moving = moving || e.moving
        }
        for (s in press) {
            s.step(dt)
            moving = moving || s.moving
        }
        return moving || !scene.still
    }

    /** [seen] = the part on screen (null = all of it): nothing outside it is drawn. */
    fun draw(c: Canvas, seen: android.graphics.Rect? = null) {
        k.glass.frame()
        k.sheets.frame()
        val top = seen?.top?.toFloat() ?: 0f
        val bottom = seen?.bottom?.toFloat() ?: height
        if (stage.bottom > top) k.clipped(c, stage, k.dp(34f)) {
            val a = options.getOrNull(from)?.value ?: ""
            val b = options.getOrNull(selected)?.value ?: ""
            k.ground = k.card
            scene.stage(c, stage, a, b, swap.value, clock - chosenAt, k)
        }
        val radius = k.dp(30f)
        for (i in cells.indices) {
            if (cells[i].bottom < top || cells[i].top > bottom) continue
            scaled(c, i) {
                val r = cells[i]
                val on = clamp(marks[i].value)
                k.ground = LoxyDesign.tint(k.card, k.accent, 0.20f * on)
                k.body(c, r, radius, k.ground)
                inner.set(r.left, r.top + k.dp(8f), r.right, r.bottom - k.dp(LABEL))
                // the cards take turns, so that the eye can follow each of them
                val wait = i * scene.cycle / max(1, cells.size)
                val t = if (scene.still) 0f else (clock + scene.cycle - wait) % scene.cycle
                scene.cell(c, inner, options[i].value, t, k)
                if (on > 0.01f) {
                    val w = k.dp(2.5f)
                    mark.set(r)
                    mark.inset(w / 2f, w / 2f)
                    k.line.strokeWidth = w
                    k.line.color = LoxyDesign.withAlpha(k.accent, on)
                    c.drawPath(k.outline(mark, radius - w / 2f), k.line)
                }
                k.label(
                    c, options[i].label, r.centerX(), r.bottom - k.dp(15f), 14f, if (on > 0.5f) 600 else 500,
                    LoxyDesign.tint(k.ink, k.accent, on * if (k.theme == LoxyDesign.THEME_LIGHT) 1f else 0.55f),
                    maxWidth = r.width() - k.dp(20f),
                )
                if (on > 0.01f) tick(c, r, on)
            }
        }
        k.glass.hold(c)
    }

    private inline fun scaled(c: Canvas, i: Int, draw: () -> Unit) {
        val s = press[i].value
        val r = cells[i]
        c.save()
        c.scale(s, s, r.centerX(), r.centerY())
        draw()
        c.restore()
    }

    private fun tick(c: Canvas, r: RectF, on: Float) {
        val u = k.dp(11f) * (0.6f + 0.4f * on)
        val x = r.right - k.dp(20f)
        val y = r.top + k.dp(20f)
        k.fill.shader = null
        k.fill.color = LoxyDesign.withAlpha(k.accent, on)
        c.drawCircle(x, y, u, k.fill)
        check.rewind()
        check.moveTo(x - 0.42f * u, y + 0.04f * u)
        check.lineTo(x - 0.11f * u, y + 0.34f * u)
        check.lineTo(x + 0.44f * u, y - 0.30f * u)
        k.line.strokeWidth = 0.19f * u
        k.line.color = LoxyDesign.withAlpha(if (Color.luminance(k.accent) > 0.55f) Color.BLACK else Color.WHITE, on)
        c.drawPath(check, k.line)
    }

    companion object {
        /** dp under the drawing of a card for its name. */
        const val LABEL = 42f
    }
}
