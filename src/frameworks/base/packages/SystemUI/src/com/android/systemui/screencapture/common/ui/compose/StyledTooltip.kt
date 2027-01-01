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

package com.android.systemui.screencapture.common.ui.compose

import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox // parca: yalnız yerini bulur, balonu Hint çizer
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import com.loxy.kit.material.Hint

@Composable
fun StyledTooltip(tooltipText: String, content: @Composable () -> Unit) {
    if (tooltipText.isNotBlank()) {
        val tooltipState = rememberTooltipState(isPersistent = false)
        TooltipBox(
            positionProvider =
                TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
            tooltip = { Hint(tooltipText) },
            state = tooltipState,
            focusable = false,
            enableUserInput = true,
            content = content,
        )
    } else {
        content()
    }
}
