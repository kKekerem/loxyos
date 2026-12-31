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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.android.systemui.loxy.qs.LoxyInternetPage
import com.android.systemui.loxy.qs.LoxyTilePageView

/**
 * Displays the content for the Internet details dialog.
 *
 * @param viewModel The ViewModel managing the state and view binding for this content.
 * @param onContentReady Callback invoked when the content is initially updated and ready to be
 *   displayed.
 */
@Composable
fun InternetDetailsContent(viewModel: InternetDetailsViewModel, onContentReady: () -> Unit) {
    val coroutineScope = rememberCoroutineScope()
    val onContentReadyCallback by rememberUpdatedState(onContentReady)
    var isContentReady by remember { mutableStateOf(false) }
    val manager = viewModel.internetDetailsContentManager

    LoxyTilePageView(
        make = { context ->
            val page = LoxyInternetPage(context)
            manager.addListener(
                object : InternetDetailsContentManager.Listener {
                    override fun onContentDataUpdated() {
                        // Mark the content as ready upon the first content update.
                        isContentReady = true
                        onContentReadyCallback()
                        manager.removeListener(this)
                    }
                }
            )
            manager.bind(page, dialog = null, coroutineScope)
            page
        },
        settled = isContentReady,
        gone = { manager.unBind() },
    )
}
