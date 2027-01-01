/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy

import android.content.Context
import android.graphics.Outline
import android.view.View
import android.view.ViewOutlineProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.min

/**
 * Item 215e-6d (16 Dec): the Loxy system glass for the launcher's Compose surfaces. Compose has no per-node glass
 * flag, so a glass surface carries a plain View behind its content (the system's glass: lens, the real backdrop
 * every frame, the edge strip); the Compose surfaces over it turn see-through.
 */
val LocalLoxyGlassSurface = staticCompositionLocalOf { false }

/** Whether [place] (com.android.internal.loxy.LoxyMaterial.PLACES) is glass here (read once per composition). */
@Composable
fun rememberLoxyPlaceGlass(place: String): Boolean {
    val view = LocalView.current
    return remember(place) { LoxySystemGlass.supported() && LoxySystemGlass.placeOn(view, place) }
}

/** THE glass behind a Compose surface: a View in [place], a rounded rect of [cornerRadius] (a capsule at most). */
@Composable
fun LoxyGlassBackground(place: String, cornerRadius: Dp, modifier: Modifier = Modifier) {
    val radiusPx = with(LocalDensity.current) { cornerRadius.toPx() }
    AndroidView(
        factory = { ctx -> GlassBackView(ctx).also { LoxySystemGlass.setPlace(it, place) } },
        update = { it.radius(radiusPx) },
        modifier = modifier,
    )
}

/** A surface's colour inside a glass surface: see-through (a light veil while hovered), else [opaque]. */
@Composable
fun loxySurfaceColor(opaque: Color, hovered: Boolean): Color =
    if (!LocalLoxyGlassSurface.current) opaque
    else if (hovered) opaque.copy(alpha = 0.35f)
    else Color.Transparent

private class GlassBackView(context: Context) : View(context) {
    private var radiusPx = 0f

    init {
        outlineProvider =
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val w = view.width
                    val h = view.height
                    outline.setRoundRect(0, 0, w, h, min(radiusPx, min(w, h) / 2f))
                }
            }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun radius(r: Float) {
        if (r == radiusPx) return
        radiusPx = r
        invalidateOutline()
    }
}
