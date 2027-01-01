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

package com.android.compose.dialog

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The content of an AlertDialog which can be used together with
 * [SystemUIDialogFactory.create][com.android.systemui.statusbar.phone.create] to create an alert
 * dialog in Compose.
 *
 * @see com.android.systemui.statusbar.phone.create
 */
@Composable
fun AlertDialogContent(
    title: @Composable () -> Unit,
    content: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    positiveButton: (@Composable () -> Unit)? = null,
    negativeButton: (@Composable () -> Unit)? = null,
    neutralButton: (@Composable () -> Unit)? = null,
    // Loxy 384: Stüdyo's alert card (uyarı v2), the same measures as every alert's (LoxyAlert.dress)
    contentTopPadding: Dp = 6.dp,
    contentBottomPadding: Dp = 18.dp,
) {
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(DialogPaddings),
        horizontalAlignment = Alignment.Start,
    ) {
        // Icon.
        if (icon != null) {
            val defaultSize = 32.dp
            Box(
                Modifier.defaultMinSize(minWidth = defaultSize, minHeight = defaultSize),
                propagateMinConstraints = true,
            ) {
                val iconColor = MaterialTheme.colorScheme.primary
                CompositionLocalProvider(LocalContentColor provides iconColor) { icon() }
            }

            Spacer(Modifier.height(16.dp))
        }

        // Title.
        val titleColor = MaterialTheme.colorScheme.onSurface
        CompositionLocalProvider(LocalContentColor provides titleColor) {
            ProvideTextStyle(
                MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.sp,
                    textAlign = TextAlign.Start,
                )
            ) {
                title()
            }
        }
        Spacer(Modifier.height(contentTopPadding))

        // Content.
        val contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        Box {
            CompositionLocalProvider(LocalContentColor provides contentColor) {
                ProvideTextStyle(
                    MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        letterSpacing = 0.sp,
                        textAlign = TextAlign.Start,
                    )
                ) {
                    content()
                }
            }
        }
        Spacer(Modifier.height(contentBottomPadding))

        // Buttons.
        if (positiveButton != null || negativeButton != null || neutralButton != null) {
            AlertDialogButtons(
                positiveButton = positiveButton,
                negativeButton = negativeButton,
                neutralButton = neutralButton,
            )
        }
    }
}

@Composable
private fun AlertDialogButtons(
    positiveButton: (@Composable () -> Unit)?,
    negativeButton: (@Composable () -> Unit)?,
    neutralButton: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    // Loxy 384: capsules of one width side by side when both words fit, else one under the other (the action on top,
    // the way out last), as LoxyAlert.Row does it for the alerts made of Views.
    Layout(
        content = {
            positiveButton?.let {
                Box(Modifier.layoutId("positive"), propagateMinConstraints = true) { it() }
            }
            neutralButton?.let {
                Box(Modifier.layoutId("neutral"), propagateMinConstraints = true) { it() }
            }
            negativeButton?.let {
                Box(Modifier.layoutId("negative"), propagateMinConstraints = true) { it() }
            }
        },
        modifier,
    ) { measurables, constraints ->
        check(constraints.hasBoundedWidth) {
            "AlertDialogButtons should not be composed in an horizontally scrollable layout"
        }
        val width = constraints.maxWidth
        val height = 48.dp.roundToPx()
        val gap = 8.dp.roundToPx()
        val count = measurables.size
        val cell = (width - gap * (count - 1)) / count
        val side = count <= 2 && measurables.all { it.maxIntrinsicWidth(height) <= cell }
        val each = Constraints.fixed(if (side) cell else width, height)
        val placed = measurables.map { it.measure(each) }
        layout(width, if (side) height else height * count + gap * (count - 1)) {
            placed.forEachIndexed { i, button ->
                // side by side the action stands at the end, stacked it stands on top
                if (side) button.placeRelative((count - 1 - i) * (cell + gap), 0)
                else button.placeRelative(0, i * (height + gap))
            }
        }
    }
}

private val DialogPaddings = PaddingValues(20.dp)
