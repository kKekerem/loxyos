/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.scene.ui.composable.transitions

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.dp
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.TransitionBuilder
import com.android.compose.animation.scene.UserActionDistance
import com.android.compose.animation.scene.reveal.ContainerRevealHaptics
import com.android.compose.animation.scene.reveal.verticalContainerReveal
import com.android.mechanics.behavior.VerticalExpandContainerSpec
import com.android.systemui.loxy.LoxyPanelMotion
import com.android.systemui.notifications.ui.composable.Notifications
import com.loxy.drawing.panel.PanelPlan

/**
 * How the notification and control panels open and close (loxy_shade_anim; items 227b, 317.5). The places of the parts are
 * [PanelPlan]'s, the same as in the choice in Settings; here is what the scene framework has to know: the spring the
 * panel settles on when nobody holds it, the finger's way, and what fades. Springs only (Anayasa Madde 24).
 *
 * SceneContainer sets [style] right before it builds the transitions and builds them again when the setting changes.
 */
object LoxyShadeMotion {
    const val KEY = PanelPlan.KEY
    const val CURTAIN = PanelPlan.CURTAIN

    @Volatile var style: String = CURTAIN

    /** The spring of the style; [durationScale] < 1 (the "slightly faster" keys) makes it stiffer the same way. */
    fun spec(durationScale: Double, damping: Float = PanelPlan.damping(style)): AnimationSpec<Float> =
        spring(damping, PanelPlan.stiffness(style) / (durationScale * durationScale).toFloat())

    /** The panel itself: its edge runs with the finger, or it is there as a whole and its parts come. */
    fun TransitionBuilder.loxyPanel(
        panel: ElementKey,
        motionSpec: VerticalExpandContainerSpec,
        haptics: ContainerRevealHaptics,
    ) {
        if (PanelPlan.follows(style)) {
            verticalContainerReveal(container = panel, motionSpec = motionSpec, haptics = haptics, useMechanics = true)
        } else {
            // the finger's way is the panel's height, as in the reveal
            distance = UserActionDistance { fromContent, toContent, _ ->
                (panel.targetSize(toContent) ?: panel.targetSize(fromContent))?.height?.toFloat() ?: 0f
            }
        }
    }

    /** The notifications are drawn by their own view: they follow the place they are given. */
    fun TransitionBuilder.loxyNotifications() {
        when (PanelPlan.known(style)) {
            PanelPlan.BOUNCY -> translate(Notifications.Elements.StackPlaceholder, y = (-72).dp)
            PanelPlan.CORNER -> translate(Notifications.Elements.StackPlaceholder, x = (-48).dp, y = (-56).dp)
            PanelPlan.QUICK -> {}
            else -> translate(Notifications.Elements.StackPlaceholder, y = (-40).dp)
        }
    }

    /** The motion of the panel that [scope] draws: 1 at rest, its way there and back in between. */
    fun of(scope: ContentScope, style: String, side: Int): LoxyPanelMotion =
        LoxyPanelMotion(PanelPlan.known(style), side) {
            val t = scope.layoutState.currentTransition
            if (t != null && t.isTransitioningFromOrTo(scope.contentKey)) t.progressTo(scope.contentKey) else 1f
        }
}
