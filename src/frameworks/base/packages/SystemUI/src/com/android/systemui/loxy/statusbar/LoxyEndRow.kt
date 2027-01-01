/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.loxy.statusbar

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp

/**
 * The end of the status bar (359). As the island grows, the [speed] goes first and only as a whole, then the [icons]
 * fold into their dot, and the [battery] stays. The speed comes back softly once it fits again.
 */
@Composable
fun LoxyEndRow(
    gap: Dp,
    modifier: Modifier = Modifier,
    speed: @Composable () -> Unit,
    icons: @Composable () -> Unit,
    battery: @Composable () -> Unit,
) {
    var fits by remember { mutableStateOf(false) }
    val light by animateFloatAsState(if (fits) 1f else 0f, spring(1f, 520f), label = "speed")
    Layout(contents = listOf(speed, icons, battery), modifier = modifier) { (s, i, b), constraints ->
        val g = gap.roundToPx()
        val max = constraints.maxWidth
        val free = constraints.copy(minWidth = 0, minHeight = 0)
        val end = b.map { it.measure(free) }
        val endWidth = end.sumOf { it.width }
        val left = (max - endWidth - if (endWidth > 0) g else 0).coerceAtLeast(0)
        val middle = i.map { it.measure(free.copy(maxWidth = left)) }
        val middleWidth = middle.sumOf { it.width }
        val rest = left - middleWidth - if (middleWidth > 0) g else 0
        val start = s.map { it.measure(free.copy(maxWidth = androidx.compose.ui.unit.Constraints.Infinity)) }
        val startWidth = start.sumOf { it.width }
        val shown = startWidth in 1..rest.coerceAtLeast(0)
        if (fits != shown) fits = shown

        val parts = listOf(if (shown) start else emptyList(), middle, end)
        val widths = parts.map { p -> p.sumOf { it.width } }
        val width = widths.sum() + g * (widths.count { it > 0 } - 1).coerceAtLeast(0)
        val height = parts.maxOf { p -> p.maxOfOrNull { it.height } ?: 0 }
        layout(width.coerceIn(constraints.minWidth, max), height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            var x = 0
            for ((n, p) in parts.withIndex()) {
                for (c in p) {
                    val y = (height - c.height) / 2
                    if (n == 0) c.placeRelativeWithLayer(x, y) { alpha = light } else c.placeRelative(x, y)
                    x += c.width
                }
                if (widths[n] > 0) x += g
            }
        }
    }
}
