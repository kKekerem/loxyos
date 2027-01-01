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

package com.android.systemui.qs.ui.composable

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.lifecycle.compose.LifecycleStartEffect
import com.android.compose.animation.scene.ContentScope
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.loxy.qs.LoxyControlBoard
import com.android.systemui.qs.composefragment.ui.GridAnchor
import com.android.systemui.qs.shared.ui.QuickSettings.Elements
import com.android.systemui.qs.ui.viewmodel.QuickSettingsContainerViewModel
import com.android.systemui.res.R

/**
 * Loxy 340.4: the control board, the same one as in the split panel (QuickSettingsShadeOverlay). It lays itself out for
 * a wide screen, so the media row of the stock layout ([mediaInRow]) has no work here.
 */
@Composable
fun ContentScope.QuickSettingsContent(
    viewModel: QuickSettingsContainerViewModel,
    @Suppress("UNUSED_PARAMETER") mediaInRow: Boolean,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") mediaSquishiness: () -> Float = { 1f },
) {
    var listening by remember { mutableStateOf(false) }
    LifecycleStartEffect(Unit) {
        listening = true

        onStopOrDispose { listening = false }
    }
    Box(
        modifier
            .element(Elements.QuickSettingsContent)
            .padding(horizontal = dimensionResource(id = R.dimen.qs_horizontal_margin))
            .sysuiResTag("quick_settings_panel")
    ) {
        GridAnchor()
        LoxyControlBoard(
            viewModel,
            listening = { listening },
            modifier = Modifier.element(Elements.QuickSettingsTiles),
            // the scene fades the board as one picture; its glass lies outside of it and has to be told
            strength = { Elements.QuickSettingsContent.currentAlpha() ?: 1f },
        )
    }
}
