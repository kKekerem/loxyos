/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import com.loxy.common.LoxyGlassShape
import com.loxy.common.LoxySquircle
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Item 318: the system's glass in the scenes. What lies behind is recorded once ([behind]) and every glass bends that
 * very picture: the wallpaper, the icons, whatever the scene drew there. The shader and the numbers are the system's
 * (LoxyMaterial, through LoxyGlassShape): one of the three kinds and the thin line, nothing else.
 */
internal class PickGlass {
    private var pool = ArrayList<RenderNode>()
    private var used = 0
    private val kept = LinkedHashMap<String, RenderNode>(16, 0.75f, true)
    private var scene: RenderNode? = null

    /** [scene] as each kind of glass blurs it, made at the first glass that asks and shared by the others. */
    private var soft = arrayOfNulls<RenderNode>(LoxyGlassShape.KIND_BLUR.size)

    /** [scene] as the inside of each kind of glass shows it: blurred, saturated, tinted; what is too small to bend is cut out of it. */
    private var flat = arrayOfNulls<RenderNode>(2 * LoxyGlassShape.KIND_BLUR.size)
    private val cut = Path()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val light = LinearGradient(0f, 0f, 1f, 1f, intArrayOf(rim(LoxyGlassShape.EDGE_GAIN), rim(0f), rim(0f), rim(LoxyGlassShape.EDGE_BACK)), floatArrayOf(0f, 0.35f, 0.65f, 1f), Shader.TileMode.CLAMP)
    private val place = Matrix()
    private val inner = RectF()
    private var pieces = 0
    private var many = false
    private val shader by lazy { RuntimeShader(LoxyGlassShape.GLASS_BOX) }
    private val back = Matrix()
    private val seen = Rect()

    /** A new frame: last frame's nodes may be recorded again. */
    fun frame() {
        used = 0
        many = pieces >= MANY
        pieces = 0
        ground(null)
    }

    private fun ground(n: RenderNode?) {
        scene = n
        soft.fill(null)
        flat.fill(null)
    }

    private fun softened(what: RenderNode, kind: Int, blur: Float): RenderNode = soft[kind] ?: node().also {
        it.setPosition(what.left, what.top, what.right, what.bottom)
        it.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP))
        it.alpha = 1f
        val rc = it.beginRecording()
        rc.translate(-what.left.toFloat(), -what.top.toFloat())
        rc.drawRenderNode(what)
        it.endRecording()
        soft[kind] = it
    }

    private fun inside(what: RenderNode, kind: Int, unit: Float, dark: Boolean): RenderNode {
        val at = 2 * kind + if (dark) 1 else 0
        return flat[at] ?: node().also {
            it.setPosition(what.left, what.top, what.right, what.bottom)
            // the system's own shader, its edges far outside the picture
            val far = 80f + 60f * unit
            val s = shader
            s.setFloatUniform("uOx", -far)
            s.setFloatUniform("uOy", -far)
            s.setFloatUniform("uW", what.width + 2f * far)
            s.setFloatUniform("uH", what.height + 2f * far)
            s.setFloatUniform("uRadius", 1f)
            s.setFloatUniform("uN", 2f)
            LoxyGlassShape.numbers(s, unit, 30f * unit, kind, dark, 0)
            val glass = RenderEffect.createRuntimeShaderEffect(s, "backdrop")
            val blur = LoxyGlassShape.KIND_BLUR[kind] * unit
            it.setRenderEffect(if (blur < 0.3f) glass else RenderEffect.createChainEffect(glass, RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)))
            it.alpha = 1f
            val rc = it.beginRecording()
            rc.translate(-what.left.toFloat(), -what.top.toFloat())
            rc.drawRenderNode(what)
            it.endRecording()
            flat[at] = it
        }
    }

    /**
     * A piece so small that the glass would bend by less than a pixel (a panel on a card): cut out of the shared inside,
     * with the thin line around it. One layer for all of them instead of one each.
     */
    private fun small(
        c: Canvas, r: RectF, radius: Float, kind: Int, unit: Float, dark: Boolean, tint: Int, alpha: Float,
        toScene: Matrix?, what: RenderNode,
    ) {
        val ground = inside(what, kind, unit, dark)
        val g = node()
        g.setRenderEffect(null)
        g.setPosition(what.left, what.top, what.right, what.bottom)
        g.setHasOverlappingRendering(false)
        g.alpha = alpha
        val rc = g.beginRecording()
        rc.translate(-what.left.toFloat(), -what.top.toFloat())
        rc.drawRenderNode(ground)
        g.endRecording()
        cut.rewind()
        cut.addRoundRect(r, radius, radius, Path.Direction.CW) // parca: camın kendisi
        val n = c.save()
        c.clipPath(cut)
        if (toScene != null && toScene.invert(back)) c.concat(back)
        c.drawRenderNode(g)
        c.restoreToCount(n)
        if (tint != 0) {
            body.color = (tint and 0xFFFFFF) or ((0.72f * Color.alpha(tint) * alpha).toInt() shl 24)
            c.drawRoundRect(r, radius, radius, body) // parca: camın kendisi
        }
        inner.set(r)
        inner.inset(0.5f, 0.5f)
        if (dark) {
            place.setRectToRect(UNIT, inner, Matrix.ScaleToFit.FILL)
            light.setLocalMatrix(place)
            line.shader = light
        } else {
            line.shader = null
            line.color = Color.BLACK
        }
        line.alpha = ((if (dark) 1f else LoxyGlassShape.EDGE_SHIFT) * 255 * alpha).toInt()
        c.drawRoundRect(inner, max(0f, radius - 0.5f), max(0f, radius - 0.5f), line) // parca: camın kendisi
    }

    private fun rim(gain: Float) = ((LoxyGlassShape.EDGE_SHIFT + gain) * 255).toInt() shl 24 or 0xFFFFFF

    private fun node(): RenderNode {
        if (used == pool.size) pool += RenderNode("LoxyPickGlass")
        return pool[used++].also { it.setHasOverlappingRendering(true) }
    }

    /** What was drawn once ([still]) is drawn anew. */
    fun forget() = kept.clear()

    /**
     * Something that stays as it is while [id] and its size do, glass included: drawn once into a layer of its own, then
     * only placed at [s] with [alpha]. [under] paints what its glass bends (it is not shown); [draw] gets the rectangle.
     */
    fun still(c: Canvas, s: RectF, id: String, alpha: Float, under: (Canvas, RectF) -> Unit, draw: (Canvas, RectF) -> Unit): Boolean {
        if (!c.isHardwareAccelerated) return false
        val w = ceil(s.width()).toInt()
        val h = ceil(s.height()).toInt()
        val key = "$id $w $h"
        // a node that was out of the window for a frame has lost its picture
        if (kept[key]?.hasDisplayList() == false) kept.remove(key)
        val n = kept.getOrPut(key) {
            val at = RectF(0f, 0f, s.width(), s.height())
            val shared = pool
            val count = used
            val before = scene
            val softBefore = soft
            val flatBefore = flat
            val manyBefore = many
            // the nodes of the glass inside belong to this picture, the next frame must not record them again
            pool = ArrayList()
            used = 0
            val ground = RenderNode("LoxyPickUnder")
            ground.setPosition(0, 0, w, h)
            under(ground.beginRecording(), at)
            ground.endRecording()
            soft = arrayOfNulls(softBefore.size)
            flat = arrayOfNulls(flatBefore.size)
            scene = ground
            many = true
            RenderNode("LoxyPickStill").also {
                it.setPosition(0, 0, w, h)
                it.setUseCompositingLayer(true, null)
                draw(it.beginRecording(), at)
                it.endRecording()
                pool = shared
                used = count
                scene = before
                soft = softBefore
                flat = flatBefore
                many = manyBefore
            }
        }
        if (kept.size > KEEPS) kept.remove(kept.keys.first())
        val put = node()
        put.setRenderEffect(null)
        put.setPosition(0, 0, w, h)
        put.setHasOverlappingRendering(false)
        put.alpha = max(0f, min(1f, alpha))
        put.beginRecording().drawRenderNode(n)
        put.endRecording()
        val back = c.save()
        c.translate(Math.round(s.left).toFloat(), Math.round(s.top).toFloat())
        c.drawRenderNode(put)
        c.restoreToCount(back)
        return true
    }

    /** Keeps what was drawn once alive: a node that no frame draws is emptied by the system. */
    fun hold(c: Canvas) {
        if (kept.isEmpty() || !c.isHardwareAccelerated) return
        val back = c.save()
        c.clipRect(0f, 0f, 0f, 0f)
        for (n in kept.values) if (n.hasDisplayList()) c.drawRenderNode(n)
        c.restoreToCount(back)
    }

    fun behind(c: Canvas, s: RectF, draw: (Canvas) -> Unit) {
        ground(null)
        if (!c.isHardwareAccelerated) return draw(c)
        val n = node()
        val l = floor(s.left).toInt()
        val t = floor(s.top).toInt()
        n.setPosition(l, t, ceil(s.right).toInt(), ceil(s.bottom).toInt())
        n.setRenderEffect(null)
        n.alpha = 1f
        val rc = n.beginRecording()
        rc.translate(-l.toFloat(), -t.toFloat())
        draw(rc)
        n.endRecording()
        c.drawRenderNode(n)
        // [draw] may have had a ground of its own
        ground(n)
    }

    /** Draws [draw] as one layer with [effect] on it; false when this canvas cannot. */
    fun layer(c: Canvas, s: RectF, effect: RenderEffect, draw: (Canvas) -> Unit): Boolean {
        if (!c.isHardwareAccelerated) return false
        val n = node()
        n.setPosition(floor(s.left).toInt(), floor(s.top).toInt(), ceil(s.right).toInt(), ceil(s.bottom).toInt())
        n.alpha = 1f
        n.setRenderEffect(effect)
        val rc = n.beginRecording()
        rc.translate(-floor(s.left), -floor(s.top))
        draw(rc)
        n.endRecording()
        c.drawRenderNode(n)
        return true
    }

    /** False when this canvas shows no glass (the caller paints a plain body). [toScene]: from [c]'s space to the scene's. */
    fun draw(
        c: Canvas, r: RectF, radius: Float, kind: Int, unit: Float, dark: Boolean, tint: Int, alpha: Float, n: Float,
        toScene: Matrix?,
    ): Boolean {
        val what = scene ?: return false
        if (!c.isHardwareAccelerated || r.width() < 2f || r.height() < 2f) return false
        if (min(r.width(), r.height()) < SMALL) {
            small(c, r, min(radius, min(r.width(), r.height()) / 2f), kind, unit, dark, tint, max(0f, min(1f, alpha)), toScene, what)
            return true
        }
        pieces++
        val blur = LoxyGlassShape.KIND_BLUR[kind] * unit
        val shared = many && blur >= 0.5f
        val pad = if (shared) 2f else 2f + 2f * blur
        val ground = if (shared) softened(what, kind, blur) else what
        val l = floor(r.left - pad).toInt()
        val t = floor(r.top - pad).toInt()
        val g = node()
        g.setRenderEffect(null)
        g.setPosition(l, t, ceil(r.right + pad).toInt(), ceil(r.bottom + pad).toInt())
        val rc = g.beginRecording()
        rc.translate(-l.toFloat(), -t.toFloat())
        if (toScene != null && toScene.invert(back)) rc.concat(back)
        rc.drawRenderNode(ground)
        g.endRecording()
        val half = min(r.width(), r.height()) / 2f
        val round = min(radius, half)
        // LoxySquircle's corner: a longer curve than the circle's, a capsule keeps its half circles
        val reach = min(LoxySquircle.extent(round, n), half)
        val s = shader
        s.setFloatUniform("uOx", r.left - l)
        s.setFloatUniform("uOy", r.top - t)
        s.setFloatUniform("uW", r.width())
        s.setFloatUniform("uH", r.height())
        s.setFloatUniform("uRadius", reach)
        s.setFloatUniform("uN", LoxySquircle.exponent(round, reach, n))
        LoxyGlassShape.numbers(s, unit, half, kind, dark, tint)
        // half outside the stage: what the glass bends in from there is the last row that is still seen, not black
        if (c.getClipBounds(seen)) {
            s.setFloatUniform("uSeen", seen.left - l + 1f, seen.top - t + 1f, seen.right - l - 1f, seen.bottom - t - 1f)
        }
        val lens = RenderEffect.createRuntimeShaderEffect(s, "backdrop")
        g.setRenderEffect(
            if (shared || blur < 0.5f) lens
            else RenderEffect.createChainEffect(lens, RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)),
        )
        g.alpha = max(0f, min(1f, alpha))
        c.drawRenderNode(g)
        return true
    }

    companion object {
        private const val KEEPS = 24

        /** From this many pieces of glass a frame on, one blurred picture for all costs less than one each. */
        private const val MANY = 3

        /** Pixels: lower than this a piece shows no bending. */
        private const val SMALL = 30f
        private val UNIT = RectF(0f, 0f, 1f, 1f)

        /** A colour inside the glass, as strong as the system's coloured glass (LoxyButton). */
        fun inside(color: Int) = (color and 0xFFFFFF) or (0xB8 shl 24)

        val NEUTRAL = Color.TRANSPARENT
    }
}
