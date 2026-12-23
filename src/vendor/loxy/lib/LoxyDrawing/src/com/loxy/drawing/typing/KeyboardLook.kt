/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.typing

import com.loxy.common.LoxyDesign

/** The colours of the Loxy keyboard for a theme and the user's own colours; the keyboard and the choice pages share them. */
class KeyboardLook {
    /** The ground, and its lower end when it runs into the accent colour. */
    @JvmField var ground = 0
    @JvmField var groundEnd = 0
    @JvmField var key = 0
    @JvmField var keyPressed = 0
    @JvmField var function = 0
    @JvmField var functionPressed = 0
    @JvmField var action = 0
    @JvmField var actionPressed = 0
    @JvmField var stickyOn = 0
    @JvmField var ink = 0
    @JvmField var ink2 = 0

    companion object {
        /** Values of loxy_kb_theme ([AUTO] follows the system, [STOCK] = Android's own look). */
        const val AUTO = "auto"
        const val GLASS = "loxy_glass"
        const val DARK = "dark"
        const val LIGHT = "light"
        const val AMOLED = "amoled"
        const val ACCENT = "accent"
        const val STOCK = "aosp"

        /** Values of loxy_kb_bg. */
        const val BG_THEME = "theme"
        const val BG_SOLID = "solid"
        const val BG_GRADIENT = "gradient"

        /** Glass keys let the ground through. */
        private const val GLASS_KEY = 0.70f
        private const val GLASS_KEY_PRESSED = 0.85f

        /** [system]: the system's theme, LoxyDesign.THEME_* (for [AUTO]). [ownGround], [ownKey], [ownInk]: the user's colours, 0 = none. */
        @JvmStatic
        fun of(theme: String, system: Int, accent: Int, bg: String, ownGround: Int, ownKey: Int, ownInk: Int): KeyboardLook {
            val style = if (theme != AUTO) theme else when (system) {
                LoxyDesign.THEME_LIGHT -> LIGHT
                LoxyDesign.THEME_EXTRA_DARK -> AMOLED
                else -> DARK
            }
            val o = KeyboardLook()
            if (style == STOCK) {
                // Android's own keyboard ("Material Dark") has no plates
                o.ground = 0xFF263238.toInt()
                o.groundEnd = o.ground
                o.keyPressed = 0xFF37474F.toInt()
                o.functionPressed = o.keyPressed
                o.action = 0xFF80CBC4.toInt()
                o.actionPressed = o.action
                o.ink = 0xFFFFFFFF.toInt()
                o.ink2 = 0x99FFFFFF.toInt()
                return o
            }
            val t = if (style == LIGHT) LoxyDesign.THEME_LIGHT else LoxyDesign.THEME_DARK
            val tint = LoxyDesign.SURFACE_TINT[t]
            // neutral surfaces take a little of the accent
            o.ground = LoxyDesign.tint(LoxyDesign.BG[t], accent, tint * 0.5f)
            o.key = LoxyDesign.tint(LoxyDesign.CARD[t], accent, tint)
            o.keyPressed = LoxyDesign.tint(LoxyDesign.CARD_PRESSED[t], accent, tint)
            o.ink = LoxyDesign.TEXT_PRIMARY[t]
            o.ink2 = LoxyDesign.withAlpha(o.ink, LoxyDesign.TEXT_SECONDARY_ALPHA[t])
            if (style == GLASS) {
                o.key = LoxyDesign.withAlpha(o.key, GLASS_KEY)
                o.keyPressed = LoxyDesign.withAlpha(o.keyPressed, GLASS_KEY_PRESSED)
            }
            // functional keys sit one step off the letter keys
            o.function = o.keyPressed
            o.functionPressed = LoxyDesign.tint(o.keyPressed, o.ink, 0.10f)
            if (style == AMOLED) {
                val x = LoxyDesign.THEME_EXTRA_DARK
                o.ground = LoxyDesign.BG[x]
                // letters a lighter tone, function keys a darker one, all over true black
                o.key = 0x2EFFFFFF
                o.keyPressed = 0x57FFFFFF
                o.function = 0x17FFFFFF
                o.functionPressed = 0x3DFFFFFF
                o.ink = LoxyDesign.TEXT_PRIMARY[x]
                o.ink2 = LoxyDesign.withAlpha(o.ink, LoxyDesign.TEXT_SECONDARY_ALPHA[x])
            } else if (t == LoxyDesign.THEME_DARK && style != GLASS) {
                o.key = LoxyDesign.tint(0xFF2E2E30.toInt(), accent, tint)
                o.keyPressed = LoxyDesign.tint(0xFF555558.toInt(), accent, tint)
                o.function = LoxyDesign.tint(0xFF19191A.toInt(), accent, tint)
                o.functionPressed = LoxyDesign.tint(0xFF3C3C3F.toInt(), accent, tint)
            }
            if (style == ACCENT) {
                o.action = accent
                o.actionPressed = LoxyDesign.withAlpha(accent, 0.78f)
                o.stickyOn = accent
            } else {
                o.action = o.function
                o.actionPressed = o.functionPressed
                o.stickyOn = o.functionPressed
            }
            if (ownGround != 0 && bg != BG_THEME) o.ground = ownGround
            if (ownKey != 0) {
                o.key = ownKey
                o.keyPressed = LoxyDesign.tint(ownKey, o.ink, 0.12f)
                o.function = LoxyDesign.tint(ownKey, o.ink, 0.08f)
                o.functionPressed = LoxyDesign.tint(ownKey, o.ink, 0.18f)
            }
            if (ownInk != 0) {
                o.ink = ownInk
                o.ink2 = LoxyDesign.withAlpha(ownInk, 0.6f)
            }
            o.groundEnd = if (bg == BG_GRADIENT) LoxyDesign.tint(o.ground, accent, 0.35f) else o.ground
            return o
        }
    }
}
