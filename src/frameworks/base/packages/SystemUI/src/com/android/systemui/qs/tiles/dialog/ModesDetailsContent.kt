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

package com.android.systemui.qs.tiles.dialog

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.loxy.qs.LoxyModesPage
import com.android.systemui.loxy.qs.LoxyTilePageView
import com.android.systemui.statusbar.policy.ui.dialog.viewmodel.ModesDialogViewModel

private const val MODES_DETAILS_VIEW_TEST_TAG = "modes_details_view"

@Composable
fun ModesDetailsContent(viewModel: ModesDetailsViewModel) = LoxyModes(viewModel.viewModel)

/** The modes, in the panel and in the window of their own. */
@Composable
fun LoxyModes(viewModel: ModesDialogViewModel, modifier: Modifier = Modifier) {
    val modes by viewModel.tiles.collectAsStateWithLifecycle(initialValue = emptyList())
    // read here, so that the page hears of a change
    val now = modes
    LoxyTilePageView(
        make = ::LoxyModesPage,
        modifier = modifier.testTag(MODES_DETAILS_VIEW_TEST_TAG),
        update = { it.show(now) },
    )
}
