/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.scene.ui.composable.transitions

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring

/**
 * The springs the scenes settle on when nobody holds them (Anayasa Madde 24, item 317.5b). A fixed time takes the same
 * road whatever the finger did before; a spring goes on from its speed and turns round without a jolt when the way back
 * is asked for in between.
 *
 * None of them swings past its place: a scene that is there is there. The panels have springs of their own
 * ([LoxyShadeMotion]).
 */
object LoxySceneSprings {
    /** The lock screen gives way to what is behind it. */
    val Unlock: AnimationSpec<Float> = of(170f)

    /** The PIN pad comes. */
    val PadIn: AnimationSpec<Float> = of(380f)

    /** ... and goes: opened, or back to the lock screen. */
    val PadOut: AnimationSpec<Float> = of(210f)

    /** An app over the lock screen (a call, the camera). */
    val Cover: AnimationSpec<Float> = of(110f)

    /** The screen goes to sleep: the light leaves first, then the clock is there. */
    val Sleep: AnimationSpec<Float> = of(30f)

    /** ... or straight to the always-on display, where nothing goes dark first (item 404.7). */
    val Direct: AnimationSpec<Float> = of(150f)

    /** Dreams and the hub, which nobody waits for. */
    val Calm: AnimationSpec<Float> = of(42f)

    /** [stiffness] at the usual pace; [durationScale] < 1 (the "slightly faster" keys) makes it stiffer the same way. */
    fun of(stiffness: Float, durationScale: Double = 1.0): AnimationSpec<Float> =
        spring(Spring.DampingRatioNoBouncy, stiffness / (durationScale * durationScale).toFloat())
}
