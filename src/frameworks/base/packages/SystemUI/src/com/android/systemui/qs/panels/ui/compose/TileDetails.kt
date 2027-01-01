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

package com.android.systemui.qs.panels.ui.compose

import android.os.Trace
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.trace
import com.android.systemui.bluetooth.qsdialog.BluetoothDetailsContent
import com.android.systemui.bluetooth.ui.viewModel.BluetoothDetailsViewModel
import com.android.systemui.loxy.qs.LoxyPageHead
import com.android.systemui.loxy.qs.LoxyPlaceSystemGlass
import com.android.systemui.loxy.ui.LoxySettle
import com.android.systemui.plugins.qs.TileDetailsViewModel
import com.android.systemui.qs.flags.QsDetailedView
import com.android.systemui.qs.panels.ui.viewmodel.DetailsViewModel
import com.android.systemui.qs.tiles.dialog.AudioDetailsContent
import com.android.systemui.qs.tiles.dialog.AudioDetailsViewModel
import com.android.systemui.qs.tiles.dialog.CastDetailsContent
import com.android.systemui.qs.tiles.dialog.CastDetailsViewModel
import com.android.systemui.qs.tiles.dialog.InternetDetailsContent
import com.android.systemui.qs.tiles.dialog.InternetDetailsViewModel
import com.android.systemui.qs.tiles.dialog.ModesDetailsContent
import com.android.systemui.qs.tiles.dialog.ModesDetailsViewModel
import com.android.systemui.res.R

private val TileDetailsViewModel.traceName
    get() =
        ((this::class.simpleName ?: "TileDetailsViewModel") + "#title#" + title).takeLast(
            Trace.MAX_SECTION_NAME_LEN
        )

/**
 * Renders the detailed view for a Quick Settings tile.
 *
 * This composable displays the title, subtitle, and specific content for the currently active tile.
 * It also provides navigation buttons to close the details view or open the corresponding settings
 * page.
 *
 * @param modifier Modifier to be applied to the layout.
 * @param detailsViewModel ViewModel managing the state of the tile details view.
 * @param initialHeight Optional initial height for the detailed view.
 */
@Composable
fun TileDetails(
    modifier: Modifier = Modifier,
    detailsViewModel: DetailsViewModel,
    initialHeight: () -> Int? = { null },
) {

    if (!QsDetailedView.isEnabled) {
        throw IllegalStateException("QsDetailedView should be enabled")
    }

    val tileDetailedViewModel = detailsViewModel.activeTileDetails ?: return

    // State to track if the detailed content has finished loading.
    // If the tile requires async loading, it starts as false and should be set to true
    // once the content is ready; Otherwise, it is always true.
    var isContentReady by
        remember(tileDetailedViewModel) {
            mutableStateOf(!tileDetailedViewModel.requiresAsyncLoading)
        }

    trace(tileDetailedViewModel.traceName) {
        DisposableEffect(Unit) { onDispose { detailsViewModel.closeDetailedView() } }

        // Loxy 384.9: ONE glass platter that stands still while the page scrolls in it. It has the size the page has
        // reached at this moment, so it grows and shrinks with it on the same spring.
        Box(modifier.fillMaxWidth().padding(horizontal = TileDetailsDefaults.Side)) {
            LoxyPlaceSystemGlass(
                "denetim_merkezi",
                TileDetailsDefaults.Corner,
                Modifier.matchParentSize(),
            )
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(TileDetailsDefaults.Corner))
                    .animateContentSize(LoxySettle.size())
                    .then(
                        // Keep the detailed view at its initial height while async content loads.
                        // This prevents the view from briefly collapsing before the content is
                        // fully rendered.
                        if (tileDetailedViewModel.requiresAsyncLoading) {
                            initialHeight()?.let { height ->
                                Modifier.lockHeightUntilLoaded(
                                    targetHeight = height,
                                    isLoaded = isContentReady,
                                )
                            } ?: Modifier
                        } else {
                            Modifier
                        }
                    )
                    .heightIn(
                        min = TileDetailsDefaults.DetailsMinHeight,
                        max = TileDetailsDefaults.DetailsMaxHeight,
                    )
            ) {
                LoxyPageHead(
                    title = tileDetailedViewModel.title,
                    closes = false,
                    backSays = stringResource(R.string.accessibility_back),
                    settingsSays = stringResource(R.string.accessibility_long_click_tile),
                    onBack = { detailsViewModel.closeDetailedView() },
                    onSettings = {
                        tileDetailedViewModel.clickOnSettingsButton()
                        detailsViewModel.logOnSettingsClicked()
                    },
                )
                Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    MapTileDetailsContent(tileDetailedViewModel) { isContentReady = true }
                }
            }
        }
    }
}

@Composable
private fun MapTileDetailsContent(
    tileDetailsViewModel: TileDetailsViewModel,
    onContentReady: () -> Unit,
) {
    when (tileDetailsViewModel) {
        is InternetDetailsViewModel -> InternetDetailsContent(tileDetailsViewModel, onContentReady)
        is BluetoothDetailsViewModel ->
            BluetoothDetailsContent(tileDetailsViewModel.detailsContentViewModel, onContentReady)

        is ModesDetailsViewModel -> ModesDetailsContent(tileDetailsViewModel)
        is CastDetailsViewModel -> CastDetailsContent(tileDetailsViewModel)
        is AudioDetailsViewModel -> AudioDetailsContent(tileDetailsViewModel)
    }
}

/**
 * A [Modifier] that locks the layout to a specific [targetHeight] until [isLoaded] becomes true.
 *
 * This is useful for maintaining a consistent size while asynchronous content (like an inflated
 * AndroidView) is loading, preventing the UI from jumping or flickering. Once [isLoaded] is true,
 * it allows the layout to size itself normally based on its content.
 */
private fun Modifier.lockHeightUntilLoaded(targetHeight: Int, isLoaded: Boolean): Modifier =
    this.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)

        val lockedHeight =
            if (!isLoaded) {
                // If we have a target height and we aren't loaded yet, force the height.
                // We respect constraints.maxHeight (from heightIn) to avoid breaking the layout
                // rules.
                targetHeight.coerceAtMost(constraints.maxHeight)
            } else {
                placeable.height
            }

        layout(placeable.width, lockedHeight) { placeable.place(0, 0) }
    }

private object TileDetailsDefaults {
    /** As far from the edges as the board the page takes the place of, and as round. */
    val Side = 16.dp
    val Corner = 39.dp
    val DetailsMaxHeight = 680.dp
    val DetailsMinHeight = 120.dp
}
