package com.android.systemui.scene.ui.composable.transitions

import com.android.compose.animation.scene.TransitionBuilder
import com.android.systemui.bouncer.ui.composable.Bouncer

fun TransitionBuilder.bouncerToGoneTransition() {
    spec = LoxySceneSprings.PadOut

    fromBouncerTransition(translateUpwards = true)

    fade(Bouncer.Elements.Root)
}
