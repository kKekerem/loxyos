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

import com.android.compose.animation.Easings
import com.android.compose.animation.scene.TransitionBuilder
import com.android.systemui.loxy.lockscreen.LoxyAodDirect
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys

/** The way to the always-on display from anywhere but the lock screen. */
fun TransitionBuilder.goneToAodEnterFromTop() {
    if (LoxyAodDirect.on()) {
        // Item 404.7: the clock is there from the first moment, the app leaves behind it.
        spec = LoxySceneSprings.Direct
        fractionRange(end = 0.55f) { fade(LockscreenElementKeys.Root) }
        return
    }
    spec = LoxySceneSprings.Sleep

    // Translation, which accounts for both burn-in movement and the "enter from top" movement,
    // happens in both [GoneToAodTransitionViewModel] and [AodBurnInViewModel]. They should
    // eventually move here.

    fractionRange(start = 0.62f) { fade(LockscreenElementKeys.Root) }
}
