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

package com.android.systemui.qs.panels.ui.compose.toolbar

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TooltipBox // parca: yalnız yerini bulur, balonu Hint çizer
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import com.android.compose.lifecycle.DisposableEffectWithLifecycle
import com.android.systemui.common.ui.icons.Edit
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.qs.panels.ui.compose.toolbar.EditModeButtonDefaults.SpacingBetweenTooltipAndAnchor
import com.android.systemui.qs.panels.ui.viewmodel.toolbar.EditModeButtonViewModel
import com.android.systemui.qs.ui.compose.borderOnFocus
import com.android.systemui.res.R
import com.loxy.kit.material.Hint
import com.loxy.kit.material.IconButton
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditModeButton(
    viewModel: EditModeButtonViewModel,
    modifier: Modifier = Modifier,
    isVisible: Boolean = true,
) {
    if (!viewModel.isEditButtonVisible) {
        return
    }
    CompositionLocalProvider(
        value = LocalContentColor provides MaterialTheme.colorScheme.onSurface
    ) {
        val tooltipState = rememberTooltipState(isPersistent = true)
        val showTooltip = isVisible && viewModel.showTooltip
        LaunchedEffect(showTooltip) { if (showTooltip) tooltipState.show() }

        // Make sure to dismiss the tooltip if it's still visible when it shouldn't be due to always
        // composing QS.
        LaunchedEffect(isVisible) {
            if (!isVisible && tooltipState.isVisible) tooltipState.dismiss()
        }

        val coroutineScope = rememberCoroutineScope()

        DisposableEffectWithLifecycle(Unit) { onDispose(viewModel::onTooltipDisposed) }

        TooltipBox(
            modifier = modifier,
            positionProvider = rememberTooltipPositionProvider(),
            state = tooltipState,
            focusable = false,
            onDismissRequest = {
                if (tooltipState.isVisible) {
                    coroutineScope.launch { tooltipState.dismiss() }
                }
                viewModel.onTooltipDisposed()
            },
            tooltip = { Hint(stringResource(R.string.qs_edit_mode_tooltip)) },
        ) {
            // Loxy (item 256): the edit button is a circle of the Control Center's system glass, as the others.
            val loxyGlass = com.android.systemui.loxy.qs.rememberLoxyTileSystemGlass()
            IconButton(
                onClick = viewModel::onButtonClick,
                shape = RoundedCornerShape(CornerSize(28.dp)),
                modifier =
                    Modifier.sysuiResTag("qs_edit_mode_button")
                        .borderOnFocus(
                            color = MaterialTheme.colorScheme.secondary,
                            cornerSize = CornerSize(24.dp),
                        ),
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier =
                        Modifier.size(IconButtonDimensions.ColoredBackgroundSize),
                    contentAlignment = androidx.compose.ui.Alignment.Center,
                ) {
                    if (loxyGlass) {
                        com.android.systemui.loxy.qs.LoxyTileSystemGlass(
                            circle = true,
                            radius = 1000.dp,
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                    Icon(
                        imageVector = Edit,
                        contentDescription =
                            stringResource(id = R.string.accessibility_quick_settings_edit),
                    )
                }
            }
        }
    }
}

/**
 * Variant of [TooltipDefaults.rememberTooltipPositionProvider] that favors placing the tooltip
 * below the anchor if there's enough space.
 *
 * @param spacingBetweenTooltipAndAnchor the padding between the tooltip and its target.
 */
@Composable
private fun rememberTooltipPositionProvider(
    spacingBetweenTooltipAndAnchor: Dp = SpacingBetweenTooltipAndAnchor
): PopupPositionProvider {
    val density = LocalDensity.current
    val tooltipAnchorSpacing = with(density) { spacingBetweenTooltipAndAnchor.roundToPx() }
    return remember(tooltipAnchorSpacing, density) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                // Horizontal alignment preference: middle -> start -> end
                // Vertical preference: below -> above

                // Tooltip prefers to be center aligned horizontally.
                var x = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2

                if (x < 0) {
                    // Make tooltip start aligned if colliding with the
                    // left side of the screen
                    x = anchorBounds.left
                } else if (x + popupContentSize.width > windowSize.width) {
                    // Make tooltip end aligned if colliding with the
                    // right side of the screen
                    x = anchorBounds.right - popupContentSize.width
                }

                // Tooltip prefers to be below the anchor,
                // but if this causes the tooltip to be outside the window
                // then we place it above the anchor
                var y = anchorBounds.bottom + tooltipAnchorSpacing
                if (y + popupContentSize.height > windowSize.height) {
                    y = anchorBounds.top - popupContentSize.height - tooltipAnchorSpacing
                }
                return IntOffset(x, y)
            }
        }
    }
}

private object EditModeButtonDefaults {
    val SpacingBetweenTooltipAndAnchor = 4.dp
}
