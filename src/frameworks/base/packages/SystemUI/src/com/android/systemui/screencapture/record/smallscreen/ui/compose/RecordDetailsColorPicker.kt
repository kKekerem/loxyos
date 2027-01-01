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

package com.android.systemui.screencapture.record.smallscreen.ui.compose

import android.graphics.Color.TRANSPARENT
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.android.systemui.res.R
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.RecordDetailsColorPickerViewModel
import com.loxy.kit.ColorChoice
import com.loxy.kit.RoundIcon
import com.loxy.kit.rememberInk
import com.loxy.parca.ParcaSembol

/** Loxy (372): the ground behind the front camera's picture, in the system's own colour buttons. */
@Composable
fun RecordDetailsColorPicker(
    viewModel: RecordDetailsColorPickerViewModel,
    modifier: Modifier = Modifier,
) {
    val name = stringResource(R.string.screen_record_color_picker)
    Row(
        modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIcon(
            rememberInk(),
            ParcaSembol.KAPAT,
            stringResource(R.string.loxy_record_no_color),
            size = 36.dp,
            enabled = viewModel.cameraColor != TRANSPARENT,
        ) {
            // a tap on the chosen colour takes it away
            viewModel.onCameraColorClicked(viewModel.cameraColor)
        }
        viewModel.availableCameraColors.forEachIndexed { i, color ->
            ColorChoice(Color(color), "$name ${i + 1}", color == viewModel.cameraColor) {
                viewModel.onCameraColorClicked(color)
            }
        }
    }
}
