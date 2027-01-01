/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.quickstep.util

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ValueAnimator
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import android.util.Log
import android.view.SurfaceControl
import android.view.View
import android.view.animation.PathInterpolator
import androidx.core.graphics.transform
import androidx.core.view.isVisible
import com.android.app.animation.Animations
import com.android.app.animation.Interpolators
import com.android.app.animation.Interpolators.EMPHASIZED
import com.android.app.animation.Interpolators.LINEAR
import com.android.launcher3.loxy.LoxyHomeBehind
import com.android.launcher3.loxy.LoxyReturn
import com.android.launcher3.loxy.LoxyWindows
import com.android.launcher3.Flags
import com.android.launcher3.LauncherAnimUtils.HOTSEAT_SCALE_PROPERTY_FACTORY
import com.android.launcher3.LauncherAnimUtils.SCALE_INDEX_WORKSPACE_STATE
import com.android.launcher3.LauncherAnimUtils.VIEW_ALPHA
import com.android.launcher3.LauncherAnimUtils.WORKSPACE_SCALE_PROPERTY_FACTORY
import com.android.launcher3.LauncherState
import com.android.launcher3.R
import com.android.launcher3.anim.AnimatorListeners
import com.android.launcher3.anim.PendingAnimation
import com.android.launcher3.anim.PropertySetter
import com.android.launcher3.statehandlers.LauncherDepthController
import com.android.launcher3.states.StateAnimationConfig
import com.android.launcher3.states.StateAnimationConfig.SKIP_DEPTH_CONTROLLER
import com.android.launcher3.states.StateAnimationConfig.SKIP_OVERVIEW
import com.android.launcher3.states.StateAnimationConfig.SKIP_SCRIM
import com.android.launcher3.uioverrides.QuickstepLauncher
import com.android.quickstep.views.RecentsView

const val TAG = "ScalingWorkspaceRevealAnim"

/**
 * Creates an animation where the workspace and hotseat fade in while revealing from the center of
 * the screen outwards radially. This is used in conjunction with the swipe up to home animation.
 */
class ScalingWorkspaceRevealAnim(
    private val launcher: QuickstepLauncher,
    siblingAnimation: RectFSpringAnim?,
    windowTargetRect: RectF?,
    playAlphaReveal: Boolean = true,
    playBlur: Boolean = true,
) {
    companion object {
        private const val FADE_DURATION_MS = 200L
        private const val SCALE_DURATION_MS = 1000L
        private const val MAX_ALPHA = 1f
        private const val MIN_ALPHA = 0f
        internal const val MAX_SIZE = 1f
        internal const val MIN_SIZE = 0.85f

        /**
         * Custom interpolator for both the home and wallpaper scaling. Necessary because EMPHASIZED
         * is too aggressive, but EMPHASIZED_DECELERATE is too soft.
         */
        @JvmField
        val SCALE_INTERPOLATOR =
            PathInterpolator(
                Path().apply {
                    moveTo(0f, 0f)
                    cubicTo(0.045f, 0.0356f, 0.0975f, 0.2055f, 0.15f, 0.3952f)
                    cubicTo(0.235f, 0.6855f, 0.235f, 1f, 1f, 1f)
                }
            )

        val BLUR_INTERPOLATOR = Interpolators.clampToProgress(EMPHASIZED, 0f, 0.666f)
    }

    /** Loxy 309: the window that goes home moves the home screen too; null = the AOSP reveal on its own clock. */
    private val loxy: LoxyReturn? = siblingAnimation?.loxy
    private val loxyHome = loxy?.let { LoxyHomeBehind(launcher) }
    private val lengthMs = loxy?.let { (it.plan.length * 1000f).toLong() + 100L } ?: SCALE_DURATION_MS
    private val animation = PendingAnimation(lengthMs)
    private var blurLayer: SurfaceControl? = null
    private var surfaceTransactionApplier: SurfaceTransactionApplier =
        SurfaceTransactionApplier(launcher.dragLayer)

    init {
        // Interrupt the current animations, if any.
        cancelAnimations()

        val workspace = launcher.workspace
        val hotseat = launcher.hotseat

        // Make sure the starting state is right for the animation.
        val setupConfig = StateAnimationConfig()
        setupConfig.animFlags = SKIP_OVERVIEW.or(SKIP_DEPTH_CONTROLLER).or(SKIP_SCRIM)
        setupConfig.duration = 0
        launcher.stateManager
            .createAtomicAnimation(LauncherState.BACKGROUND_APP, LauncherState.NORMAL, setupConfig)
            .start()
        launcher
            .getOverviewPanel<RecentsView<QuickstepLauncher, LauncherState>>()
            .forceFinishScroller()
        workspace.stateTransitionAnimation.setScrim(
            PropertySetter.NO_ANIM_PROPERTY_SETTER,
            LauncherState.BACKGROUND_APP,
            setupConfig,
        )
        // Loxy: no blur in animations (user, 9 Dec)

        if (loxyHome != null) {
            loxyHome.begin()
            loxy?.home(loxyHome)
        } else {
            loxyReveal(playAlphaReveal)
        }

        val transitionConfig = StateAnimationConfig()
        transitionConfig.duration = lengthMs

        var depthController: LauncherDepthController? = null
        if (playBlur) {
            // Match the Wallpaper depth to the rest of the content.
            depthController = (launcher as? QuickstepLauncher)?.depthController
            transitionConfig.setInterpolator(StateAnimationConfig.ANIM_DEPTH, SCALE_INTERPOLATOR)
            depthController?.pauseBlursOnWindows(true) // Blurring is handled by the scrim layer.
            // Loxy 303: the wallpaper zooms on its own surface with the window, not through the window manager
            depthController?.stateDepth?.value = LauncherState.NORMAL.getDepth(launcher)

            // Make sure that the contrast scrim animates correctly (alongside the blur) if needed.
            transitionConfig.setInterpolator(
                StateAnimationConfig.ANIM_SCRIM_FADE,
                BLUR_INTERPOLATOR,
            )
            launcher.workspace.stateTransitionAnimation.setScrim(
                animation,
                LauncherState.NORMAL,
                transitionConfig,
            )
        }

        // Needed to avoid text artefacts during the scale animation.
        workspace.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        hotseat.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        animation.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    super.onAnimationCancel(animation)
                    Log.d(TAG, "onAnimationCancel")
                }

                override fun onAnimationPause(animation: Animator) {
                    super.onAnimationPause(animation)
                    Log.d(TAG, "onAnimationPause")
                }
            }
        )

        animation.addListener(
            AnimatorListeners.forEndCallback(
                Runnable {
                    Log.d(TAG, "onAnimationEnd, workspace and hotseat are visible")
                    // Ensure that the workspace and the hotseat are visible at the end
                    // of the animation regardless of what happens with this animation
                    // itself.
                    workspace.alpha = MAX_ALPHA
                    hotseat.alpha = MAX_ALPHA
                    if (!hotseat.isVisible || !workspace.isVisible) {
                        Log.e(
                            TAG,
                            "Unexpected invisibility after animation end:" +
                                " workspace.isVisible=${workspace.isVisible}" +
                                ", workspace.alpha=${workspace.alpha}" +
                                ", hotseat.isVisible=${hotseat.isVisible}" +
                                ", hotseat.alpha=${hotseat.alpha}",
                            Exception(),
                        )
                    }

                    workspace.setLayerType(View.LAYER_TYPE_NONE, null)
                    hotseat.setLayerType(View.LAYER_TYPE_NONE, null)

                    loxyHome?.let {
                        loxy?.home(null)
                        it.end()
                    }

                    // Reset the cached animations.
                    Animations.setOngoingAnimation(workspace, animation = null)
                    Animations.setOngoingAnimation(hotseat, animation = null)
                    removeBlurLayer()
                    depthController?.pauseBlursOnWindows(false)
                }
            )
        )
    }

    /** Home comes forward on its own: no window goes into it. A spring, like everything else. */
    private fun loxyReveal(fade: Boolean) {
        val workspace = launcher.workspace
        val hotseat = launcher.hotseat
        val plan = LoxyWindows.plan(launcher, false)
        val seconds = lengthMs / 1000f
        val spring = android.animation.TimeInterpolator { if (it >= 1f) 1f else plan.sizeSpring.at(it * seconds) }
        val fromSize = if (workspace.scaleX != MAX_SIZE) workspace.scaleX else LoxyWindows.tuning(launcher).home
        // Scale the Workspace and Hotseat around the same pivot.
        workspace.setPivotToScaleWithSelf(hotseat)
        animation.addFloat(
            workspace,
            WORKSPACE_SCALE_PROPERTY_FACTORY[SCALE_INDEX_WORKSPACE_STATE],
            fromSize,
            MAX_SIZE,
            spring,
        )
        animation.addFloat(
            hotseat,
            HOTSEAT_SCALE_PROPERTY_FACTORY[SCALE_INDEX_WORKSPACE_STATE],
            fromSize,
            MAX_SIZE,
            spring,
        )
        if (!fade) return
        // Fade in quickly at the beginning of the animation, so the content doesn't look like
        // it's popping into existence out of nowhere.
        val fadeClamp = FADE_DURATION_MS.toFloat() / lengthMs
        workspace.alpha = MIN_ALPHA
        animation.setFloat(workspace, VIEW_ALPHA, MAX_ALPHA, Interpolators.clampToProgress(LINEAR, 0f, fadeClamp))
        hotseat.alpha = MIN_ALPHA
        // This needs to use setViewAlpha instead of setFloat (like workspace).
        // This is because hotseat visibility can also be changed based off of alpha in
        // WorkspaceRevealAnim which also calls setViewAlpha.
        animation.setViewAlpha(hotseat, MAX_ALPHA, Interpolators.clampToProgress(LINEAR, 0f, fadeClamp))
    }

    fun getAnimators(): AnimatorSet {
        return animation.buildAnim()
    }

    fun start() {
        val animators = getAnimators()
        // Make sure to cache the current animation, so it can be properly interrupted.
        // TODO(b/367591368): ideally these animations would be refactored to be controlled
        //  centrally so each instances doesn't need to care about this coordination.
        Animations.setOngoingAnimation(launcher.workspace, animators)
        Animations.setOngoingAnimation(launcher.hotseat, animators)
        launcher.stateManager.setCurrentAnimation(animators, LauncherState.NORMAL)
        animators.start()
    }

    /** Interrupt the currently running animation, if any. */
    fun cancelAnimations() {
        Animations.cancelOngoingAnimation(launcher.workspace)
        Animations.cancelOngoingAnimation(launcher.hotseat)
    }

    private fun addBlurLayer() {
        if (!Flags.blurredHomeAnimation()) {
            return
        }
        val parent = launcher.dragLayer.viewRootImpl?.surfaceControl ?: return
        if (!parent.isValid) {
            Log.e(TAG, "Parent surface is not ready at the moment. Can't apply blur.")
            return
        }
        val blurLayer =
            SurfaceControl.Builder()
                .setName("Home to launcher blur layer")
                .setCallsite("ScalingWorkspaceRevealAnim")
                .setParent(parent)
                .setOpaque(false)
                .setHidden(false)
                .build()

        // Schedule the initial setup of the blur layer.
        val setupTransaction = SurfaceTransaction()
        setupTransaction.forSurface(blurLayer).setAlpha(0f).setShow()
        surfaceTransactionApplier.scheduleApply(setupTransaction)

        this.blurLayer = blurLayer
    }

    private fun removeBlurLayer() {
        blurLayer?.let {
            if (it.isValid) {
                // Schedule the removal of the blur layer.
                val removalTransaction = SurfaceTransaction()
                removalTransaction.forSurface(it).setRemove()
                surfaceTransactionApplier.scheduleApply(removalTransaction)
            }
        }
        blurLayer = null
    }

    private fun applyBlur(blurRadius: Float) {
        blurLayer?.let {
            if (it.isValid) {
                // Schedule the blur update.
                val blurUpdateTransaction = SurfaceTransaction()
                blurUpdateTransaction.forSurface(it).setBackgroundBlurRadius(blurRadius.toInt())
                surfaceTransactionApplier.scheduleApply(blurUpdateTransaction)
            }
        }
    }
}
