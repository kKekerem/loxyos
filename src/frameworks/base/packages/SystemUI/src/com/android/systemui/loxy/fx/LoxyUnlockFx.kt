/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.fx

import android.content.Context
import android.util.Log
import android.view.Choreographer
import android.view.View
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.Edge
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.shared.model.TransitionState
import com.android.systemui.keyguard.shared.model.TransitionStep
import com.android.systemui.loxy.LoxyPrefs
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.statusbar.NotificationShadeWindowController
import com.loxy.common.LoxyKeys
import com.loxy.drawing.screen.UnlockEffect
import javax.inject.Inject
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/**
 * Lock screen unlock effects ([LoxyKeys.UNLOCK_EFFECT], item 317.12): while the keyguard goes away (lock screen or
 * bouncer -> gone) [UnlockEffect] bends the notification shade window, which holds the lock screen's clock,
 * notifications and buttons. The wallpaper is a window of its own and stays; the home screen shows behind.
 *
 * The effect follows the keyguard transition with a stiff spring (no clock of its own), so a
 * finger driven swipe drives it directly. Home screen side motion ([LoxyKeys.UNLOCK_ANIM], zoom /
 * slide) is played by Launcher3.
 */
@SysUISingleton
class LoxyUnlockFx
@Inject
constructor(
    private val context: Context,
    private val transitionInteractor: KeyguardTransitionInteractor,
    private val shadeWindowController: NotificationShadeWindowController,
    @Application private val scope: CoroutineScope,
) : Choreographer.FrameCallback {
    private var target: View? = null
    private var effect: UnlockEffect? = null
    private var unit = 1f
    private var variant = NONE
    private val spring = FxSpring(0f, 1200f, 1f)
    private var ticking = false
    private var lastNanos = 0L
    private var finishing = false

    fun start() {
        val lockscreenToGone =
            transitionInteractor.transition(
                edge = Edge.create(from = KeyguardState.LOCKSCREEN, to = Scenes.Gone),
                edgeWithoutSceneContainer =
                    Edge.create(from = KeyguardState.LOCKSCREEN, to = KeyguardState.GONE),
            )
        val bouncerToGone =
            if (SceneContainerFlag.isEnabled) {
                emptyFlow() // the bouncer is an overlay: lock screen -> gone covers it
            } else {
                transitionInteractor.transition(
                    Edge.create(from = KeyguardState.PRIMARY_BOUNCER, to = KeyguardState.GONE)
                )
            }
        scope.launch { merge(lockscreenToGone, bouncerToGone).collect { onStep(it) } }
    }

    private fun onStep(step: TransitionStep) {
        when (step.transitionState) {
            TransitionState.STARTED -> begin()
            TransitionState.RUNNING -> {
                if (variant == NONE) return // "none", or the effect could not start
                spring.target = step.value.coerceIn(0f, 1f)
                tick()
            }
            TransitionState.FINISHED -> end(immediately = true)
            TransitionState.CANCELED -> {
                // Swipe released early: spring back to the intact lock screen, then clear.
                spring.target = 0f
                finishing = true
                tick()
            }
        }
    }

    private fun begin(): Boolean {
        end(immediately = true)
        val id = LoxyPrefs.getString(context, LoxyKeys.UNLOCK_EFFECT, AKIS)
        if (id == AKIS) {
            // Item 260 (ColorOS "One Take"): the lock screen's own views move, so the system glass on it (its
            // SurfaceFlinger layers follow the views' render nodes) goes along; a shader would leave it behind
            val view = shadeWindowController.windowRootView ?: return false
            if (view.width <= 0 || view.height <= 0) return false
            view.pivotX = view.width / 2f
            view.pivotY = view.height * UnlockEffect.AKIS_PIVOT
            variant = AKIS
            target = view
            effect = null
            spring.snap(0f)
            finishing = false
            apply(0f)
            return true
        }
        if (!UnlockEffect.has(id)) return false
        if (LoxyPrefs.getInt(context, LoxyKeys.QUALITY_TIER, 0) >= 3) return false
        val view = shadeWindowController.windowRootView ?: return false
        if (view.width <= 0 || view.height <= 0) return false
        val e = UnlockEffect.of(id) ?: return false
        unit = context.resources.displayMetrics.density
        variant = id
        effect = e
        target = view
        spring.snap(0f)
        finishing = false
        apply(0f)
        return true
    }

    private fun tick() {
        if (ticking) return
        ticking = true
        lastNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!ticking) return
        val dt =
            if (lastNanos == 0L) 1f / 60f else min(1f / 30f, (frameTimeNanos - lastNanos) / 1e9f)
        lastNanos = frameTimeNanos
        spring.step(dt)
        apply(spring.value.coerceIn(0f, 1f))
        if (spring.settled(0.002f)) {
            ticking = false
            if (finishing && spring.target == 0f) end(immediately = true)
        } else {
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun apply(p: Float) {
        val v = target ?: return
        if (variant == AKIS) {
            // shrinks towards the clock and rises; AOSP fades the lock screen out meanwhile
            val k = 1f - UnlockEffect.AKIS_SHRINK * p
            v.scaleX = k
            v.scaleY = k
            v.translationY = -UnlockEffect.AKIS_RISE * v.height * p
            return
        }
        val e = effect ?: return
        try {
            v.setRenderEffect(e.at(p, v.width.toFloat(), v.height.toFloat(), unit))
        } catch (e: RuntimeException) {
            Log.w(TAG, "unlock effect $variant failed", e)
            end(immediately = true)
        }
    }

    /** Removes the effect; the keyguard is either gone or fully back at this point. */
    private fun end(immediately: Boolean) {
        if (immediately) {
            ticking = false
            Choreographer.getInstance().removeFrameCallback(this)
        }
        if (variant == AKIS) {
            target?.let {
                it.scaleX = 1f
                it.scaleY = 1f
                it.translationY = 0f
            }
        }
        target?.setRenderEffect(null)
        target = null
        effect = null
        variant = NONE
        finishing = false
    }

    companion object {
        private const val TAG = "LoxyUnlockFx"

        const val NONE = "none"
        /** Item 260: ColorOS "One Take" (the default). */
        const val AKIS = UnlockEffect.AKIS
    }
}
