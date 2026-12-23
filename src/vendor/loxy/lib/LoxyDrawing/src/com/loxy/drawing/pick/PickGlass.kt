/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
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
    private var pieces = 0
    private var many = false
    private val shader by lazy { RuntimeShader(LoxyGlassShape.GLASS_BOX) }
    private val back = Matrix()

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
            val manyBefore = many
            // the nodes of the glass inside belong to this picture, the next frame must not record them again
            pool = ArrayList()
            used = 0
            val ground = RenderNode("LoxyPickUnder")
            ground.setPosition(0, 0, w, h)
            under(ground.beginRecording(), at)
            ground.endRecording()
            soft = arrayOfNulls(softBefore.size)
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
        scene = n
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

        /** A colour inside the glass, as strong as the system's coloured glass (LoxyButton). */
        fun inside(color: Int) = (color and 0xFFFFFF) or (0xB8 shl 24)

        val NEUTRAL = Color.TRANSPARENT
    }
}
