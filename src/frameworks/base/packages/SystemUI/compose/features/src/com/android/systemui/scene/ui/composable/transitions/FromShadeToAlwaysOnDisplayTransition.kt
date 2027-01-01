/*
 * Copyright (C) 2025 The Android Open Source Project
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
import com.android.systemui.notifications.ui.composable.Notifications
import com.android.systemui.qs.shared.ui.QuickSettings
import com.android.systemui.shade.ui.composable.Shade

fun TransitionBuilder.shadeToAlwaysOnDisplayTransition() {
    spec = LoxySceneSprings.Sleep

    sharedElement(Notifications.Elements.StackPlaceholder, enabled = false)

    // Fade out the shade elements first.
    fractionRange(end = 0.15f) {
        fade(Shade.Elements.ShadeHeader)
        fade(Shade.Elements.BackgroundScrim)
        fade(Notifications.Elements.StackPlaceholder)
        fade(QuickSettings.Elements.QuickQuickSettingsAndMedia)
        fade(QuickSettings.Elements.SplitShadeQuickSettings)
        fade(QuickSettings.Elements.FooterActions)
        fade(Notifications.Elements.NotificationScrim)
    }

    goneToAodEnterFromTop()
}
