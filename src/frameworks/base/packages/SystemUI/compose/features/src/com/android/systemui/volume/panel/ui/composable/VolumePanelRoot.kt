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

package com.android.systemui.volume.panel.ui.composable

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.loxy.qs.LoxyPageHead
import com.android.systemui.loxy.qs.LoxyTilePageView
import com.android.systemui.loxy.volume.LoxySoundPage
import com.android.systemui.loxy.volume.LoxySoundPart
import com.android.systemui.res.R
import com.android.systemui.volume.panel.component.bottombar.ui.BottomBarComponent
import com.android.systemui.volume.panel.ui.viewmodel.VolumePanelViewModel

/** Same as android.platform.systemui_tapl.ui.VolumePanel#VolumePanelTestTag */
private const val VolumePanelTestTag = "VolumePanel"

/**
 * Loxy (384.10): the components say what they have ([ComposeVolumePanelUiComponent.sound]) and one page of Loxy parts
 * shows it; the sheet around it is the glass.
 */
@Composable
fun VolumePanelRoot(viewModel: VolumePanelViewModel, modifier: Modifier = Modifier) {
    val layout = viewModel.componentsLayout.collectAsStateWithLifecycle().value ?: return
    val parts = LinkedHashMap<String, LoxySoundPart>()
    for (state in layout.headerComponents + layout.contentComponents + layout.footerComponents) {
        if (!state.isVisible) continue
        key(state.key) {
            (state.component as? ComposeVolumePanelUiComponent)?.sound()?.let { parts[state.key] = it }
        }
    }
    // the sheet comes up when there is something on it
    if (parts.values.none { it is LoxySoundPart.Levels && it.levels.isNotEmpty() }) return

    val accessibilityTitle = stringResource(R.string.accessibility_volume_settings)
    val bottomBar = layout.bottomBarComponent.component as? BottomBarComponent
    val configuration = LocalConfiguration.current
    Column(modifier.sysuiResTag(VolumePanelTestTag).semantics { paneTitle = accessibilityTitle }) {
        LoxyPageHead(
            title = stringResource(R.string.loxy_sound_title),
            closes = true,
            backSays = stringResource(R.string.accessibility_desc_close),
            settingsSays = stringResource(R.string.accessibility_quick_settings_settings),
            onBack = viewModel::dismissPanel,
            onSettings = bottomBar?.let { it::openSettings },
        )
        // its measures and colours are read when it is made
        key(configuration.orientation, configuration.uiMode) {
            LoxyTilePageView(
                make = ::LoxySoundPage,
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                update = { it.show(parts) },
            )
        }
    }
}
