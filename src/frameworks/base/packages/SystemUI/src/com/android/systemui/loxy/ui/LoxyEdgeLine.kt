/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.loxy.ui

import android.graphics.RectF
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.loxy.common.LoxyEdge

/**
 * The razor-thin lit line along the edge of a solid part of the system's surfaces (352): the same strip as the glass
 * beside it ([LoxyEdge]). Goes after the part's background; [ground] is that background's colour. A part that is the
 * system glass has the line already and does not take this.
 */
fun Modifier.loxyEdge(shape: Shape, ground: Color): Modifier = drawWithCache {
    android.app.ActivityThread.currentApplication()?.let { LoxyEdge.follow(it) }
    val inset = LoxyEdge.inset(density)
    val inner = Size(size.width - 2 * inset, size.height - 2 * inset)
    if (inner.minDimension <= 0f) return@drawWithCache onDrawWithContent { drawContent() }
    // the middle of the line lies half its width inside the part
    val outline = shape.createOutline(inner, layoutDirection, this)
    val middle = Path().apply { addOutline(outline) }.asAndroidPath().apply { offset(inset, inset) }
    val radius =
        when (outline) {
            is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x + inset
            else -> size.minDimension / 2
        }
    val box = RectF(0f, 0f, size.width, size.height)
    val color = ground.toArgb()
    onDrawWithContent {
        drawContent()
        LoxyEdge.draw(drawContext.canvas.nativeCanvas, middle, box, radius, color, 1f, density)
    }
}
