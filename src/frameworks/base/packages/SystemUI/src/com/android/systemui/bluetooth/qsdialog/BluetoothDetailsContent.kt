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

package com.android.systemui.bluetooth.qsdialog

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.android.systemui.bluetooth.ui.viewModel.BluetoothDetailsContentViewModel
import com.android.systemui.loxy.qs.LoxyBluetoothPage
import com.android.systemui.loxy.qs.LoxyTilePageView

/**
 * Displays the content for the Bluetooth details dialog.
 *
 * @param detailsContentViewModel The ViewModel managing the state and view binding for this
 *   content.
 * @param onContentReady Callback invoked when the content is initially updated and ready to be
 *   displayed.
 */
@Composable
fun BluetoothDetailsContent(
    detailsContentViewModel: BluetoothDetailsContentViewModel,
    onContentReady: () -> Unit,
) {
    val onContentReadyCallback by rememberUpdatedState(onContentReady)
    var isContentReady by remember { mutableStateOf(false) }

    LoxyTilePageView(
        make = { context ->
            LoxyBluetoothPage(context).also { page ->
                detailsContentViewModel.bindDetailsView(
                    page,
                    object : BluetoothDetailsContentManager.Listener {
                        override fun onContentUpdated() {
                            // Mark the content as ready upon the first update.
                            isContentReady = true
                            onContentReadyCallback()
                            detailsContentViewModel.contentManager.removeListener(this)
                        }
                    },
                )
            }
        },
        settled = isContentReady,
        gone = { detailsContentViewModel.unbindDetailsView() },
    )
}
