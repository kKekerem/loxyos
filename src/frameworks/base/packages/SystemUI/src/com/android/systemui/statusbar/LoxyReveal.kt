/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.statusbar

import android.content.Context
import android.graphics.Canvas
import android.provider.Settings
import com.android.systemui.loxy.LoxyPrefs
import com.android.systemui.res.R
import com.loxy.drawing.screen.CurtainPainter

/**
 * Loxy OS screen on / off reveal styles (Settings > Loxy UI), keys `loxy_screen_off_anim` / `loxy_screen_on_anim`.
 * amount 1 = screen fully visible, 0 = fully dark; the amount itself is driven by the keyguard / screen off animators.
 * What is drawn is [CurtainPainter]'s, the same as on the choice page (items 317.10, 317.11).
 */
object LoxyReveal {
    private const val KEY_OFF = "loxy_screen_off_anim"
    private const val KEY_ON = "loxy_screen_on_anim"
    private const val DEFAULT = "fade"
    private val effects = HashMap<String, ShaderReveal>()

    /** Effect for turning the screen on, or null to keep the AOSP effect. */
    fun forScreenOn(context: Context): LightRevealEffect? = byName(read(context, KEY_ON))

    /** Effect for turning the screen off, or null to keep the AOSP effect. */
    fun forScreenOff(context: Context): LightRevealEffect? = byName(read(context, KEY_OFF))

    /**
     * Screen-off effect from the [LoxyPrefs] cache (no Binder call), for the keyguard transitions to AOD / dozing; null
     * keeps the AOSP effect.
     */
    fun forScreenOff(): LightRevealEffect? = byName(LoxyPrefs.getString(KEY_OFF, DEFAULT))

    /** Only the light goes down, everywhere alike (item 404.7). */
    fun plain(): LightRevealEffect? = byName(DEFAULT)

    private fun read(context: Context, key: String) =
        Settings.Secure.getString(context.contentResolver, key) ?: DEFAULT

    @Synchronized
    private fun byName(name: String): LightRevealEffect? =
        if (name == "off" || !CurtainPainter.has(name)) null else effects.getOrPut(name) { ShaderReveal(name) }

    /** A reveal that draws the dark itself ([LightRevealScrim.onDraw] calls [draw]). */
    class ShaderReveal(private val kind: String) : LightRevealEffect {
        private val painter = CurtainPainter()
        private var amount = 1f

        /** Opening and closing both leave at once and come to rest; the way is chosen where it starts, at either end. */
        private var opening = false

        override fun setRevealAmountOnScrim(amount: Float, scrim: LightRevealScrim) {
            if (this.amount <= 0.001f && amount > 0.001f) opening = true
            if (this.amount >= 0.999f && amount < 0.999f) opening = false
            this.amount = amount
            // the plain fade, for a phone whose GPU refuses the shader; it also keeps the gradient's bounds above 0
            scrim.interpolatedRevealAmount = amount
            scrim.startColorAlpha = 0f
            scrim.revealGradientEndColorAlpha = 1f - amount
            val cx = scrim.viewWidth / 2f
            val cy = scrim.viewHeight / 2f
            scrim.setRevealGradientBounds(cx - 1f, cy - 1f, cx + 1f, cy + 1f)
        }

        /** Returns false when it cannot be drawn (the scrim then draws the fade). */
        fun draw(canvas: Canvas, scrim: LightRevealScrim): Boolean {
            val w = scrim.width.toFloat()
            val h = scrim.height.toFloat()
            if (w <= 0f || h <= 0f) return false
            val cut = scrim.rootWindowInsets?.displayCutout?.boundingRectTop?.takeUnless { it.isEmpty }
            val dp = scrim.resources.displayMetrics.density
            val closed = if (opening) 1f - CurtainPainter.settle(amount) else CurtainPainter.settle(1f - amount)
            return painter.draw(
                canvas, w, h, dp, kind, closed, cut?.exactCenterX() ?: (w / 2f), cut?.exactCenterY() ?: (14f * dp), w,
                scrim.resources.getDimension(R.dimen.physical_power_button_center_screen_location_y),
                scrim.revealGradientEndColor,
            )
        }
    }
}
