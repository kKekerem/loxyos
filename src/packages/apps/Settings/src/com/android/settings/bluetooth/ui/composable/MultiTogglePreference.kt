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

package com.android.settings.bluetooth.ui.composable

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.android.settings.bluetooth.ui.model.DeviceSettingPreferenceModel
import com.loxy.parca.ParcaSegment

/**
 * Loxy (417.7): a headset's sound modes are named segments, the same part as everywhere else: the pill slides to the
 * chosen name on its spring. The maker's pictures are not drawn (420), TalkBack reads the names from the part itself.
 */
@Composable
fun MultiTogglePreference(pref: DeviceSettingPreferenceModel.MultiTogglePreference) {
    val current by rememberUpdatedState(pref)
    AndroidView(
        factory = { context ->
            ParcaSegment(context).apply {
                setDinleyici { _, index, byUser -> if (byUser) current.onSelectedChange(index) }
            }
        },
        update = { segment ->
            val names = pref.toggles.map { it.label }
            if (segment.tag != names) {
                segment.tag = names
                segment.setOgeler(*names.toTypedArray())
            }
            segment.secili = pref.selectedIndex
            // after the choice: a segment that is off cannot be chosen from here either
            for (i in names.indices) segment.setEtkin(i, pref.isAllowedChangingState)
        },
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth(),
    )
}
