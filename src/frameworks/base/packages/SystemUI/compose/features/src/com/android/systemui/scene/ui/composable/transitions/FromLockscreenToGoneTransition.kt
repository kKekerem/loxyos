/*
 * Copyright (C) 2026 The Android Open Source Project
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
package com.android.systemui.scene.ui.composable.transitions

import androidx.compose.ui.unit.dp
import com.android.compose.animation.Easings
import com.android.compose.animation.scene.TransitionBuilder
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys

fun TransitionBuilder.lockscreenToGoneWithAnimationOverLockscreenTransition() {
    spec = LoxySceneSprings.Unlock

    fractionRange(end = 0.3f, easing = Easings.PredictiveBack) {
        // Fade out all lock screen elements, except the status bar.
        fade(LockscreenElementKeys.LockIcon)
        fade(LockscreenElementKeys.AmbientIndicationArea)
        fade(LockscreenElementKeys.Region.Lower)
        fade(LockscreenElementKeys.SettingsMenu)

        fade(LockscreenElementKeys.BehindScrim)
    }

    // Loxy 404.6: the clock stands until its copy has left for the next screen's clock (LoxyClockTravel); without one it
    // goes right after the rest.
    fractionRange(start = 0.24f, end = 0.4f) { fade(LockscreenElementKeys.Region.Upper) }
}

fun TransitionBuilder.lockscreenToGoneTransition() {
    lockscreenToGoneWithAnimationOverLockscreenTransition()

    fractionRange(end = 0.3f, easing = Easings.PredictiveBack) {
        translate(LockscreenElementKeys.Region.Upper, y = (-48).dp)
        translate(LockscreenElementKeys.Notifications.Stack, y = (-72).dp)
    }
}

fun TransitionBuilder.aodToGoneTransition() {
    spec = LoxySceneSprings.Unlock

    // Loxy 404.6: two frames later than AOSP's, for the copy of the clock to take its place
    fractionRange(start = 0.08f, end = 0.28f) { fade(LockscreenElementKeys.Root) }
}
