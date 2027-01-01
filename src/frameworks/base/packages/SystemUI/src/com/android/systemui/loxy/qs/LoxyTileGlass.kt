/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.qs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import com.android.systemui.loxy.loxyGlassOfPart
import androidx.compose.ui.unit.Dp
import com.android.systemui.loxy.ui.LoxySquircleShape
import com.android.systemui.loxy.ui.loxyEdge
import com.loxy.common.LoxyColors
import kotlin.math.min
import kotlin.math.roundToInt

/** 215e-6c (16 Dec): the Loxy UI glass place of the Control Center (com.android.internal.loxy.LoxyMaterial.PLACES). */
private const val CC_GLASS_PLACE = "denetim_merkezi"

/** Whether the Control Center place is glass (read once per tile composition; Loxy UI changes recompose the panel). */
@Composable
fun rememberLoxyTileSystemGlass(): Boolean {
    val context = LocalContext.current
    return remember { com.android.internal.loxy.LoxyMaterial.Surface.isGlass(context, CC_GLASS_PLACE) }
}

/**
 * 215e-6c: THE system glass behind a tile's content — a real View in the Control Center place (lens, the real
 * backdrop every frame, the edge strip), shaped like the tile (a circle for round icon tiles). Compose has no
 * per-node glass flag, so the tile carries a plain View for it.
 */
@Composable
fun LoxyTileSystemGlass(circle: Boolean, radius: Dp, modifier: Modifier = Modifier) {
    val radiusPx = with(LocalDensity.current) { radius.toPx() }
    val glass = remember { arrayOfNulls<TileGlassView>(1) }
    AndroidView(
        factory = { ctx -> TileGlassView(ctx).apply { setLoxyGlassPlace(CC_GLASS_PLACE) }.also { glass[0] = it } },
        update = { v -> v.shape(circle, radiusPx) },
        modifier = modifier.loxyGlassOfPart { glass[0] },
    )
}

/** Whether [place] is glass in Loxy UI; the caller recomposes when that is changed there. */
@Composable
fun rememberLoxyPlaceSystemGlass(place: String): Boolean {
    val context = LocalContext.current
    val generation by com.android.systemui.loxy.rememberLoxyMaterialGeneration()
    return remember(place, generation) { com.android.internal.loxy.LoxyMaterial.Surface.isGlass(context, place) }
}

/**
 * 215e-6h: THE system glass of [place] behind Compose content (the media card's "medya_kontrol"): a plain View in
 * that place shaped as a rounded rect of [radius]; Compose has no per-node glass flag. [tint]: the colour inside the
 * glass (0 = none). [appHue]: the colour of what the card shows, for cards in the colour of their content (404.2).
 * [strength]: how much of it is there; a Compose layer's alpha does not reach the glass.
 */
@Composable
fun LoxyPlaceSystemGlass(
    place: String,
    radius: Dp,
    modifier: Modifier = Modifier,
    tint: Int = 0,
    appHue: Int = 0,
    strength: () -> Float = { 1f },
) {
    val radiusPx = with(LocalDensity.current) { radius.toPx() }
    val glass = remember { arrayOfNulls<TileGlassView>(1) }
    AndroidView(
        factory = { ctx -> TileGlassView(ctx).apply { setLoxyGlassPlace(place) }.also { glass[0] = it } },
        update = { v ->
            v.shape(false, radiusPx)
            v.setLoxyGlassTint(tint)
            v.setLoxyGlassAppHue(appHue, false)
        },
        modifier = modifier.loxyGlassOfPart(strength) { glass[0] },
    )
}

/**
 * A piece of the system that floats over whatever is on the screen: the glass of [place] or, where that is switched off
 * in Loxy UI, a solid card with the edge line. [there]: how much of it is there.
 */
@Composable
fun LoxyPlatter(
    place: String,
    radius: Dp,
    modifier: Modifier = Modifier,
    there: () -> Float = { 1f },
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier) {
        if (rememberLoxyPlaceSystemGlass(place)) {
            LoxyPlaceSystemGlass(place, radius, Modifier.matchParentSize(), strength = there)
        } else {
            val ground = Color(LoxyColors.ramp(LocalContext.current).raised)
            val shape = remember(radius) { LoxySquircleShape(radius) }
            Box(
                Modifier.matchParentSize()
                    .graphicsLayer { alpha = there() }
                    .background(ground, shape)
                    .loxyEdge(shape, ground)
            )
        }
        content()
    }
}

private class TileGlassView(context: android.content.Context) : android.view.View(context) {
    private var circle = false
    private var radiusPx = 0f

    init {
        outlineProvider =
            object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: android.view.View, outline: android.graphics.Outline) {
                    val w = view.width
                    val h = view.height
                    val half = min(w, h) / 2f
                    if (circle) {
                        // the circle of LoxyQsTiles.CenteredCircle
                        val l = (w / 2f - half).roundToInt()
                        val t = (h / 2f - half).roundToInt()
                        outline.setRoundRect(l, t, l + min(w, h), t + min(w, h), half)
                    } else {
                        outline.setRoundRect(0, 0, w, h, min(radiusPx, half))
                    }
                }
            }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun shape(circle: Boolean, radiusPx: Float) {
        if (circle == this.circle && radiusPx == this.radiusPx) return
        this.circle = circle
        this.radiusPx = radiusPx
        invalidateOutline()
    }
}
