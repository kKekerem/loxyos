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
    private val pool = ArrayList<RenderNode>()
    private var used = 0
    private var scene: RenderNode? = null
    private val shader by lazy { RuntimeShader(LoxyGlassShape.GLASS_BOX) }
    private val back = Matrix()

    /** A new frame: last frame's nodes may be recorded again. */
    fun frame() {
        used = 0
        scene = null
    }

    private fun node(): RenderNode {
        if (used == pool.size) pool += RenderNode("LoxyPickGlass")
        return pool[used++]
    }

    fun behind(c: Canvas, s: RectF, draw: (Canvas) -> Unit) {
        scene = null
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
        val blur = LoxyGlassShape.KIND_BLUR[kind] * unit
        val pad = 2f + 2f * blur
        val l = floor(r.left - pad).toInt()
        val t = floor(r.top - pad).toInt()
        val g = node()
        g.setRenderEffect(null)
        g.setPosition(l, t, ceil(r.right + pad).toInt(), ceil(r.bottom + pad).toInt())
        val rc = g.beginRecording()
        rc.translate(-l.toFloat(), -t.toFloat())
        if (toScene != null && toScene.invert(back)) rc.concat(back)
        rc.drawRenderNode(what)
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
            if (blur < 0.5f) lens
            else RenderEffect.createChainEffect(lens, RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)),
        )
        g.alpha = max(0f, min(1f, alpha))
        c.drawRenderNode(g)
        return true
    }

    companion object {
        /** A colour inside the glass, as strong as the system's coloured glass (LoxyButton). */
        fun inside(color: Int) = (color and 0xFFFFFF) or (0xB8 shl 24)

        val NEUTRAL = Color.TRANSPARENT
    }
}
