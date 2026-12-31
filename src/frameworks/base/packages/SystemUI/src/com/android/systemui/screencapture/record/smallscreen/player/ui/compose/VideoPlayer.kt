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

package com.android.systemui.screencapture.record.smallscreen.player.ui.compose

import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.AndroidExternalSurface
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.loxy.ui.LoxySettle
import com.android.systemui.loxy.ui.LoxySquircleShape
import com.android.systemui.loxy.ui.loxyEdge
import com.android.systemui.screencapture.record.smallscreen.player.ui.viewmodel.VideoPlayerControlsViewModel
import com.android.systemui.screencapture.record.smallscreen.player.ui.viewmodel.VideoPlayerViewModel
import com.loxy.common.LoxyDesign
import com.loxy.kit.rememberInk
import javax.inject.Inject

class VideoPlayer
@Inject
constructor(
    private val videoPlayerViewModelFactory: VideoPlayerViewModel.Factory,
    private val videoPlayerControlsViewModelFactory: VideoPlayerControlsViewModel.Factory,
) {
    /**
     * Loxy 372: [place] puts the picture (rounded, with the edge line, a tap stops and starts it) and what steers it,
     * which is null until there is a video to steer.
     */
    @Composable
    fun Content(
        uri: Uri,
        place:
            @Composable
            (
                picture: @Composable (Modifier) -> Unit,
                controls: VideoPlayerControlsViewModel?,
            ) -> Unit,
    ) {
        val playerViewModel =
            rememberViewModel(traceName = "VideoPlayer#viewModel", key = uri) {
                videoPlayerViewModelFactory.create(uri)
            }
        val player = playerViewModel.player
        val controls =
            if (player == null) null
            else
                rememberViewModel(traceName = "VideoPlayer#controlsViewModel", key = player) {
                    videoPlayerControlsViewModelFactory.create(player)
                }
        place({ modifier -> Picture(playerViewModel, controls, modifier) }, controls)
    }

    @Composable
    private fun Picture(
        playerViewModel: VideoPlayerViewModel,
        controls: VideoPlayerControlsViewModel?,
        modifier: Modifier,
    ) {
        val player = playerViewModel.player
        val ground = rememberInk().ground
        val there by animateFloatAsState(if (player == null) 0f else 1f, LoxySettle.soft())
        Box(contentAlignment = Alignment.Center, modifier = modifier) {
            val shape = LoxySquircleShape(LoxyDesign.RADIUS_L.dp)
            Box(
                (playerViewModel.videoAspectRatio?.let { Modifier.aspectRatio(it) } ?: Modifier)
                    .clip(shape)
                    .clickable(interactionSource = null, indication = null, enabled = controls != null) {
                        controls?.run { updatePlaying(!playing) }
                    }
            ) {
                AndroidExternalSurface(
                    surfaceSize = player.videoSize,
                    isOpaque = false,
                    onInit = {
                        onSurface { surface, _, _ ->
                            playerViewModel.onSurfaceCreated(surface)
                            surface.onDestroyed { playerViewModel.onSurfaceDestroyed() }
                        }
                    },
                )
                // until the first picture there is nothing to see: the page itself lies over the empty surface
                Box(Modifier.matchParentSize().drawBehind { drawRect(ground, alpha = 1f - there) })
                if (player != null) Box(Modifier.matchParentSize().loxyEdge(shape, Color.Black))
            }
        }
    }
}

private val MediaPlayer?.videoSize: IntSize
    get() = this?.run { IntSize(width = videoWidth, height = videoHeight) } ?: IntSize.Zero
