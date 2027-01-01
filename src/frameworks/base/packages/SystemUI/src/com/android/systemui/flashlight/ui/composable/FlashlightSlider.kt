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

package com.android.systemui.flashlight.ui.composable

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.flashlight.ui.viewmodel.FlashlightSliderViewModel
import com.android.systemui.loxy.ui.LoxyColumnSlider
import com.android.systemui.res.R
import kotlin.math.roundToInt

/**
 * How bright the torch is. Loxy (372): the same column brightness and volume have in the panel, in the place of Android's
 * blurred beam.
 */
@Composable
fun FlashlightSliderContainer(viewModel: FlashlightSliderViewModel, modifier: Modifier = Modifier) {
    val currentState = viewModel.currentFlashlightLevel ?: return
    val max = currentState.max.coerceAtLeast(1)
    // flashlight off: 0, even if the "level" has been reset to "default" on the backend
    val level = if (currentState.enabled) currentState.level else 0
    var sent by remember { mutableIntStateOf(-1) }

    Box(modifier.fillMaxWidth().sysuiResTag("flashlight_slider"), Alignment.Center) {
        LoxyColumnSlider(
            value = level.toFloat() / max,
            enabled = viewModel.isFlashlightAdjustable,
            onValueChange = {
                // the torch has few steps: each is asked for once
                val step = (it * max).roundToInt()
                if (step != sent) {
                    sent = step
                    viewModel.setFlashlightLevelTemporary(step)
                }
            },
            onValueChangeFinished = {
                sent = -1
                viewModel.setFlashlightLevel((it * max).roundToInt())
            },
            contentDescription = stringResource(R.string.flashlight_dialog_title),
            modifier = Modifier.size(76.dp, 190.dp),
        ) { tint ->
            Icon(
                painterResource(if (level > 0) R.drawable.qs_flashlight_icon_on else R.drawable.qs_flashlight_icon_off),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}
