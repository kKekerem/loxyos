/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.spa.widget.editor

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Loxy (417.7): a field is one flat plate with round corners; its name stands inside and nothing is framed. */
internal val FieldShape = RoundedCornerShape(24.dp)

/** One tone in every state; what is wrong is said by the words, which turn red, not by a red frame. */
@Composable
internal fun fieldColors(): TextFieldColors {
    val plate = MaterialTheme.colorScheme.surfaceContainerHigh
    return TextFieldDefaults.colors(
        focusedContainerColor = plate,
        unfocusedContainerColor = plate,
        disabledContainerColor = plate,
        errorContainerColor = plate,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
        errorIndicatorColor = Color.Transparent,
    )
}
