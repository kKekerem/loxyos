/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyKeys
import com.loxy.drawing.pick.PickKit.Companion.clamp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * What the pulled down panel, or the app drawer, lays over the home screen: opaque, see-through, or the home screen
 * blurred as much as the settings of the ground say (LoxyMaterial.resolve, in the panel's and the launcher's colours).
 */
class GroundScene(private val drawer: Boolean) : ScreenScene(0f) {
    override val stageHeight = 330f
    private val panel = PanelPainter()
    private val list = DrawerScene()

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        val q = clamp(p)
        k.behind(c, s) {
            if (q < 1f) ground(it, s, from, k)
            if (q > 0.01f) {
                val n = if (q < 1f) it.saveLayerAlpha(s, (255 * q).roundToInt()) else it.save()
                ground(it, s, to, k)
                it.restoreToCount(n)
            }
        }
        if (drawer) {
            val layout = k.choice(LoxyKeys.DRAWER_LAYOUT, "vertical")
            return list.front(c, s, layout, layout, 1f, 0f, k)
        }
        val look = panel.look(k)
        panel.draw(c, s, look, look, 1f, k, top = 62f)
        k.label(c, k.time, s.left + k.dp(28f), s.top + k.dp(42f), 20f, 600, k.ink)
    }

    private fun ground(c: Canvas, s: RectF, value: String, k: PickKit) {
        val light = k.theme == LoxyDesign.THEME_LIGHT
        val plain = if (light) 0xFFF2F2F7.toInt() else if (k.theme == LoxyDesign.THEME_EXTRA_DARK) Color.BLACK else 0xFF1C1C1E.toInt()
        val veil = LoxyDesign.tint(plain, k.accent, WASH)
        val much = k.number("loxy_glass_liquid", AS_SET).coerceIn(0, 100) / AS_SET.toFloat()
        var cover = 0f
        when (value) {
            "0" -> cover = 1f
            "1" -> cover = k.number("loxy_translucent", 72) / 100f
            "2" -> Unit
            else -> cover = clamp(k.number("loxy_glass_tint", 45) / 100f * much)
        }
        if (cover < 1f) {
            val blur = if (value == "3") k.dp(max(LEAST, k.number("loxy_glass_blur", 28) * much)) else 0f
            if (blur <= 0f || !k.layer(c, s, RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)) { home(it, s, k) }) home(c, s, k)
            // the panel darkens what is behind it a little, the app drawer does not
            if (!drawer && !light) fill(c, s, LoxyDesign.withAlpha(0xFF404040.toInt(), if (value == "1") 0.4f else 0.26f), k)
        }
        fill(c, s, LoxyDesign.withAlpha(veil, cover), k)
    }

    private fun fill(c: Canvas, s: RectF, color: Int, k: PickKit) {
        if (Color.alpha(color) == 0) return
        k.fill.shader = null
        k.fill.color = color
        c.drawRect(s, k.fill)
    }

    private fun home(c: Canvas, s: RectF, k: PickKit) {
        k.wall(c, s)
        Home.grid(c, s, k)
    }

    companion object {
        /** "Yoğunluk" at which blur and colour are as set. */
        private const val AS_SET = 70

        /** The blur never goes below this (dp): what lies on the panel stays readable. */
        private const val LEAST = 8f
        private const val WASH = 0.05f
    }
}

/** The home screen as the user has it, from below its top on and as wide as the place it is given: ground for real glass. */
class HomePiece {
    private val screen = RectF()

    fun draw(c: Canvas, r: RectF, k: PickKit) {
        val u = r.width() / k.screenWidth
        val top = r.top - HIDDEN * u
        screen.set(r.left, top, r.right, top + k.screenHeight * u)
        k.at(u) {
            k.wall(c, screen)
            Home.grid(c, screen, k)
        }
    }

    private companion object {
        /** What of the screen's top is left out, in dp. */
        const val HIDDEN = 44f
    }
}
