/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.systemui.toast

import android.animation.ObjectAnimator
import android.view.View
import android.animation.AnimatorSet
import com.android.app.animation.Interpolators

class ToastDefaultAnimation {
    /**
     * sum of the in and out animation durations cannot exceed
     * [com.android.server.policy.PhoneWindowManager.TOAST_WINDOW_ANIM_BUFFER] to prevent the toast
     * window from being removed before animations are completed
     */
    companion object {
        // total duration shouldn't exceed NotificationManagerService's delay for "in" animation
        fun toastIn(view: View): AnimatorSet? {
            val icon: View? = view.findViewById(com.android.systemui.res.R.id.icon)
            val text: View? = view.findViewById(com.android.systemui.res.R.id.text)
            if (icon == null || text == null) {
                return null
            }
            // Loxy 400: the small notice comes as one piece on one spring (it was a box first and its words 50 ms later)
            return together(view, 0.86f, 1f, 0f, 1f, 330)
        }

        fun toastOut(view: View): AnimatorSet? {
            // total duration shouldn't exceed NotificationManagerService's delay for "out" anim
            val icon: View? = view.findViewById(com.android.systemui.res.R.id.icon)
            val text: View? = view.findViewById(com.android.systemui.res.R.id.text)
            if (icon == null || text == null) {
                return null
            }
            return together(view, 1f, 0.86f, 1f, 0f, 240)
        }

        private fun together(view: View, from: Float, to: Float, seen: Float, seenTo: Float, ms: Long): AnimatorSet {
            view.alpha = seen
            return AnimatorSet().apply {
                playTogether(
                    ObjectAnimator.ofFloat(view, View.SCALE_X, from, to),
                    ObjectAnimator.ofFloat(view, View.SCALE_Y, from, to),
                    ObjectAnimator.ofFloat(view, View.ALPHA, seen, seenTo),
                )
                duration = ms
                interpolator = Interpolators.STANDARD
            }
        }
    }
}
