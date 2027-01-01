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

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.android.settingslib.spa.widget.scaffold

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.android.settingslib.spa.framework.theme.SettingsDimension
import com.android.settingslib.spa.framework.theme.SettingsSpace
import com.android.settingslib.spa.framework.theme.isSpaExpressiveEnabled
import com.android.settingslib.spa.framework.theme.settingsBackground
import com.android.settingslib.spa.widget.ui.SettingsIntro
import com.android.settingslib.spa.widget.ui.SystemButton

data class BottomAppBarButton(
    val text: String,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

@Composable
fun GlifScaffold(
    @Suppress("UNUSED_PARAMETER") imageVector: ImageVector,
    title: String,
    description: String = "",
    actionButton: BottomAppBarButton? = null,
    dismissButton: BottomAppBarButton? = null,
    content: @Composable () -> Unit,
) {
    ActivityTitle(title)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.settingsBackground,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        BoxWithConstraints(
            Modifier.padding(innerPadding).padding(top = SettingsSpace.extraSmall4)
        ) {
            val movableContent = remember(content) { movableContentOf { content() } }
            // Use single column layout in portrait, two columns in landscape.
            val useSingleColumn = maxWidth < maxHeight
            if (useSingleColumn) {
                Column {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        Header(title, description)
                        movableContent()
                    }
                    BottomBar(actionButton, dismissButton)
                }
            } else {
                Column(Modifier.padding(horizontal = SettingsSpace.extraSmall4)) {
                    Row((Modifier.weight(1f))) {
                        Box(Modifier.weight(1f)) { Header(title, description) }
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            movableContent()
                        }
                    }
                    BottomBar(actionButton, dismissButton)
                }
            }
        }
    }
}

@Composable
private fun Header(title: String, description: String) {
    if (isSpaExpressiveEnabled) {
        HeaderExpressive(title, description)
    } else {
        HeaderLegacy(title, description)
    }
}

@Composable
private fun HeaderExpressive(title: String, description: String) {
    Column(
        modifier =
            Modifier.padding(horizontal = SettingsSpace.small3, vertical = SettingsSpace.small4),
        verticalArrangement = Arrangement.spacedBy(SettingsSpace.small1),
    ) {
        // Loxy (420): no symbol above the title
        NavigateBack()
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.headlineMediumEmphasized,
        )
        if (description.isNotEmpty()) {
            SettingsIntro(description)
        }
    }
}

@Composable
private fun HeaderLegacy(title: String, description: String) {
    Column(
        modifier =
            Modifier.padding(
                start = SettingsDimension.itemPaddingStart,
                top = SettingsDimension.itemPaddingVertical,
                end = SettingsDimension.itemPaddingEnd,
                bottom = SettingsDimension.paddingExtraLarge,
            ),
        verticalArrangement = Arrangement.spacedBy(SettingsDimension.itemPaddingVertical),
    ) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.headlineMediumEmphasized,
        )
        if (description.isNotEmpty()) {
            SettingsIntro(description)
        }
    }
}

@Composable
private fun BottomBar(actionButton: BottomAppBarButton?, dismissButton: BottomAppBarButton?) {
    if (isSpaExpressiveEnabled) {
        BottomBarExpressive(actionButton, dismissButton)
    } else {
        BottomBarLegacy(actionButton, dismissButton)
    }
}

@Composable
private fun BottomBarExpressive(
    actionButton: BottomAppBarButton?,
    dismissButton: BottomAppBarButton?,
) {
    Row(
        modifier =
            Modifier.padding(
                start = SettingsSpace.small4,
                top = SettingsSpace.extraSmall4,
                end = SettingsSpace.small4,
                bottom = SettingsSpace.extraSmall1,
            ),
        horizontalArrangement = Arrangement.spacedBy(SettingsSpace.extraSmall4),
    ) {
        // Loxy (417.7): the system's buttons
        dismissButton?.apply {
            SystemButton(text, onClick, Modifier.weight(1f), enabled = enabled)
        }
        actionButton?.apply {
            SystemButton(text, onClick, Modifier.weight(1f), primary = true, enabled = enabled)
        }
    }
}

@Composable
private fun BottomBarLegacy(actionButton: BottomAppBarButton?, dismissButton: BottomAppBarButton?) {
    Row(
        Modifier.padding(
            start = SettingsDimension.itemPaddingEnd,
            top = SettingsDimension.paddingExtraLarge,
            end = SettingsDimension.itemPaddingEnd,
            bottom = SettingsDimension.itemPaddingVertical,
        )
    ) {
        dismissButton?.apply { SystemButton(text, onClick, enabled = enabled) }
        Spacer(modifier = Modifier.weight(1f))
        actionButton?.apply { SystemButton(text, onClick, primary = true, enabled = enabled) }
    }
}
