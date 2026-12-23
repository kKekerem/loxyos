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

    /**
     * The moment (seconds into the [cycle]) that tells [value] from the others best: a card whose turn it is not stands
     * still there. Only a few cards play at a time; ten small films at once are too much for the eye and for the phone.
     */
    open fun pose(value: String): Float = 0.4f * cycle

    /** False for small cheap cards that may all play at once. */
    open val turns = true

    /** Cards that play at the same time; one where a card is a whole screen of moving glass. */
    open val live = 2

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
    /** The chosen option; -1 = a colour of the user's own that has no card ([own]). */
    var selected = place(chosen)
        private set

    private var own = chosen

    private var from = selected
    private val swap = PickSpring(1f, 260f, 0.9f)
    private val marks = Array(options.size) { PickSpring(if (it == selected) 1f else 0f, 380f, 0.9f) }
    private val press = Array(options.size) { PickSpring(1f, 500f, 0.7f) }
    private val stage = RectF()
    private val cells = Array(options.size) { RectF() }
    private val inner = RectF()
    private val mark = RectF()
    private val check = Path()

    /** How long each card has been playing; [REST] = it stands still. */
    private val turn = FloatArray(options.size) { REST }
    private var next = 0
    private var wait = 0.6f
    private var top = 0f
    private var bottom = Float.MAX_VALUE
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

    /** A colour can be any; every other unknown value is the first option. */
    private fun place(value: String): Int {
        val i = options.indexOfFirst { it.value.equals(value, ignoreCase = true) }
        return if (i < 0 && !value.startsWith("#")) 0 else i
    }

    /** The value was changed somewhere else. */
    fun follow(value: String) {
        val i = place(value)
        own = value
        if (i == selected) return
        if (i >= 0) return select(i)
        selected = i
        from = i
        for (e in marks) e.target = 0f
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
        if (!scene.still && scene.turns) turns(dt)
        return moving || !scene.still
    }

    private fun seen(i: Int) = cells[i].bottom >= top && cells[i].top <= bottom

    /** The cards on screen play one after another, [PickScene.live] of them at a time. */
    private fun turns(dt: Float) {
        val length = scene.cycle + SOFT
        var live = 0
        for (i in turn.indices) {
            if (turn[i] < 0f) continue
            turn[i] += dt
            if (turn[i] >= length) turn[i] = REST else live++
        }
        wait -= dt
        if (live >= scene.live || wait > 0f) return
        for (n in cells.indices) {
            val i = (next + n) % cells.size
            if (turn[i] >= 0f || !seen(i)) continue
            turn[i] = 0f
            next = i + 1
            wait = length / scene.live
            return
        }
    }

    /** Where a card's film stands [e] seconds into its turn: it sets off from its pose and comes back to it, softly. */
    private fun film(e: Float): Float = when {
        e <= 0f -> 0f
        e < SOFT -> e * e / (2f * SOFT)
        e > scene.cycle -> scene.cycle - (scene.cycle + SOFT - e).let { it * it } / (2f * SOFT)
        else -> e - SOFT / 2f
    }

    /** [seen] = the part on screen (null = all of it): nothing outside it is drawn. */
    fun draw(c: Canvas, seen: android.graphics.Rect? = null) {
        k.frame()
        top = seen?.top?.toFloat() ?: 0f
        bottom = seen?.bottom?.toFloat() ?: height
        if (stage.bottom > top) k.clipped(c, stage, k.dp(34f)) {
            val a = options.getOrNull(from)?.value ?: own
            val b = options.getOrNull(selected)?.value ?: own
            k.ground = k.card
            scene.stage(c, stage, a, b, swap.value, clock - chosenAt, k)
        }
        if (stage.bottom > top && k.theme == LoxyDesign.THEME_LIGHT) {
            // a light wallpaper ends where the white page begins
            k.line.strokeWidth = k.dp(0.75f)
            k.line.color = LoxyDesign.withAlpha(k.ink, 0.12f)
            c.drawPath(k.outline(stage, k.dp(34f)), k.line)
        }
        val radius = k.dp(30f)
        for (i in cells.indices) {
            if (!seen(i)) continue
            scaled(c, i) {
                val r = cells[i]
                val on = clamp(marks[i].value)
                k.ground = LoxyDesign.tint(k.card, k.accent, 0.20f * on)
                k.body(c, r, radius, k.ground)
                inner.set(r.left, r.top + k.dp(8f), r.right, r.bottom - k.dp(LABEL))
                val value = options[i].value
                if (scene.still) {
                    scene.cell(c, inner, value, 0f, k)
                } else if (!scene.turns) {
                    scene.cell(c, inner, value, (clock + scene.cycle * (1f - i / max(1, cells.size).toFloat())) % scene.cycle, k)
                } else {
                    val t = (scene.pose(value) + film(turn[i])) % scene.cycle
                    // a card that stands still is one picture, drawn once (its ground changes while it is being chosen)
                    val rests = turn[i] < 0f && !marks[i].moving
                    if (!rests || !k.still(c, inner, "card $i ${k.ground} ${k.time} ${k.level}", 1f, NOTHING) { on, at -> scene.cell(on, at, value, t, k) }) {
                        scene.cell(c, inner, value, t, k)
                    }
                }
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
        k.hold(c)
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

        private const val SOFT = 0.4f
        private const val REST = -1f
        private val NOTHING = { _: Canvas, _: RectF -> }
    }
}
