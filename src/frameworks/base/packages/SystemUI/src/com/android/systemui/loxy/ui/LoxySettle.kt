/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.loxy.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.IntSize
import com.loxy.parca.ParcaYay

/**
 * Springs for the small things Android moved by the clock: parts that fold and unfold, words that change places, a
 * button that answers (Anayasa Madde 24). None of them swings past its place, except where that is the point.
 */
object LoxySettle {
    /** A part of a page comes or goes. */
    fun <T> soft(stiffness: Float = 380f): SpringSpec<T> = spring(Spring.DampingRatioNoBouncy, stiffness)

    /** The same for a size, which has arrived when it is within a pixel. */
    fun size(stiffness: Float = 380f): SpringSpec<IntSize> =
        spring(Spring.DampingRatioNoBouncy, stiffness, IntSize.VisibilityThreshold)

    /** Something small that must not be waited for. */
    fun <T> quick(): SpringSpec<T> = spring(Spring.DampingRatioNoBouncy, 2000f)

    /** "No": pushed aside at [NO_KICK], it swings back and forth and comes to rest where it was. */
    fun no(): SpringSpec<Float> = spring(ParcaYay.SARSINTI[1], ParcaYay.SARSINTI[0])

    /** In dp per second; the first swing goes about 14 dp far. */
    const val NO_KICK = 740f
}
