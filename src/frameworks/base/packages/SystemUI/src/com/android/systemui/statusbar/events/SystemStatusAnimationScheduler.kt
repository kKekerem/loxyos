/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.systemui.statusbar.events

import androidx.annotation.MainThread
import androidx.core.animation.Animator
import androidx.core.animation.AnimatorSet
import androidx.core.animation.Interpolator
import com.android.systemui.Dumpable
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent
import com.android.systemui.privacy.PrivacyItem
import com.android.systemui.statusbar.events.shared.model.SystemEventAnimationState
import com.android.systemui.statusbar.policy.CallbackController
import com.loxy.common.LoxyWay
import kotlinx.coroutines.flow.StateFlow

interface SystemStatusAnimationScheduler :
    CallbackController<SystemStatusAnimationCallback>,
    Dumpable,
    SystemUIDisplaySubcomponent.LifecycleListener {

    /**
     * The current state of the animation. This can be used from compose functions to coordinate
     * their animations with the chip
     */
    val animationState: StateFlow<SystemEventAnimationState>

    @MainThread fun onStatusEvent(event: StatusEvent)

    @MainThread fun removePersistentDot()
}

/**
 * The general idea here is that this scheduler will run two value animators, and provide
 * animator-like callbacks for each kind of animation. The SystemChrome animation is expected to
 * create space for the chip animation to display. This means hiding the system elements in the
 * status bar and keyguard.
 *
 * The value animators themselves are simple animators from 0.0 to 1.0. Listeners can apply any
 * interpolation they choose but realistically these are most likely to be simple alpha transitions
 */
interface SystemStatusAnimationCallback {
    /** Implement this method to return an [Animator] or [AnimatorSet] that presents the chip */
    fun onSystemEventAnimationBegin(): Animator? {
        return null
    }

    /** Implement this method to return an [Animator] or [AnimatorSet] that hides the chip */
    fun onSystemEventAnimationFinish(hasPersistentDot: Boolean): Animator? {
        return null
    }

    // Best method name, change my mind
    fun onSystemStatusAnimationTransitionToPersistentDot(
        contentDescription: String?,
        privacyItems: List<PrivacyItem>?,
    ): Animator? {
        return null
    }

    fun onHidePersistentDot(): Animator? {
        return null
    }
}

/**
 * Loxy OS (item 400): the chip, the dot it becomes and the icons that make room for it all move on one spring, and from the
 * first frame: nothing in the status bar waits for another part. An animator with this has to run for [STATUS_BAR_MOVE_MS].
 */
private val STATUS_BAR_WAY = LoxyWay().set(floatArrayOf(380f, 1f), 1f)
@JvmField val STATUS_BAR_MOVE = Interpolator { STATUS_BAR_WAY.getInterpolation(it) }
@JvmField val STATUS_BAR_MOVE_MS = STATUS_BAR_WAY.ms

internal const val DEBOUNCE_DELAY = 100L

/**
 * The total time spent on the chip animation is 1500ms, broken up into 3 sections:
 * - 500ms to animate the chip in (including animating system icons away)
 * - 500ms holding the chip on screen
 * - 500ms to animate the chip away (and system icons back)
 */
internal const val APPEAR_ANIMATION_DURATION = 500L
internal const val DISPLAY_LENGTH = 3000L
internal const val DISAPPEAR_ANIMATION_DURATION = 500L

internal const val MIN_UPTIME: Long = 5 * 1000
