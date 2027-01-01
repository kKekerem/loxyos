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

package com.android.systemui.screencapture.record.smallscreen.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MimeTypes
import com.android.compose.theme.PlatformTheme
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.loxy.capture.LoxyRecordedPage
import com.android.systemui.loxy.capture.LoxyVideoControls
import com.android.systemui.res.R
import com.android.systemui.screencapture.record.smallscreen.player.ui.compose.VideoPlayer
import com.android.systemui.screencapture.record.smallscreen.player.ui.viewmodel.VideoPlayerControlsViewModel
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.PostRecordingActionsViewModel
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.PostRecordingImmediateVideoViewModel
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.PostRecordingVideoViewModel
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.PostRecordingWaitingVideoViewModel
import com.android.systemui.screencapture.ui.postRecordingConfirmDeletion
import com.android.systemui.screenrecord.shared.model.ScreenRecording
import com.android.systemui.statusbar.phone.SystemUIDialogFactory
import com.loxy.common.LoxyDesign
import com.loxy.kit.Ink
import com.loxy.kit.RoundAction
import com.loxy.kit.material.Waiting
import com.loxy.kit.rememberInk
import com.loxy.parca.ParcaSembol
import javax.inject.Inject

class SmallScreenPostRecordingActivity
@Inject
constructor(
    private val videoPlayer: VideoPlayer,
    private val actionsViewModelFactory: PostRecordingActionsViewModel.Factory,
    private val waitingViewModelFactory: PostRecordingWaitingVideoViewModel.Factory,
    private val immediateViewModelFactory: PostRecordingImmediateVideoViewModel.Factory,
    private val postRecordSnackbarDialogs: PostRecordSnackbarDialogs,
    private val systemUIDialogFactory: SystemUIDialogFactory,
) : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.data ?: error("Data URI is missing")
        setContent { PlatformTheme { Content() } }
    }

    @Composable
    private fun Content() {
        val shouldShowVideoSaved = intent.shouldWaitForVideo()
        val videoViewModel: PostRecordingVideoViewModel = createVideoViewModel(intent)
        val actionsViewModel: PostRecordingActionsViewModel =
            rememberViewModel(
                "SmallScreenPostRecordingActivity#actionsViewModel",
                listOf(intent.data, displayId),
            ) {
                actionsViewModelFactory.create(intent.data!!, displayId)
            }

        val recording = videoViewModel.recording
        LaunchedEffect(shouldShowVideoSaved, recording) {
            if (shouldShowVideoSaved && recording is ScreenRecording.Saved) {
                intent.clearShouldWaitForVideo()
                postRecordSnackbarDialogs.showVideoSaved()
            }
        }
        var isShowingDeletionDialog: Boolean by rememberSaveable(Unit) { mutableStateOf(false) }
        LaunchedEffect(isShowingDeletionDialog, recording) {
            if (isShowingDeletionDialog && recording is ScreenRecording.Saved) {
                val shouldDeleteVideo =
                    postRecordingConfirmDeletion(
                        systemUIDialogFactory,
                        this@SmallScreenPostRecordingActivity,
                        actionsViewModel,
                    )
                if (shouldDeleteVideo) {
                    postRecordSnackbarDialogs.showVideoDeleted(
                        uri = recording.uri,
                        thumbnail = recording.thumbnail,
                        notificationId = videoViewModel.notificationId,
                    )
                    finishAndRemoveTask()
                }
                isShowingDeletionDialog = false
            }
        }

        val ink = rememberInk()
        val saved = recording as? ScreenRecording.Saved
        if (saved == null) {
            Page(ink, recording, actionsViewModel, onDelete = {})
        } else {
            videoPlayer.Content(saved.uri) { picture, controls ->
                Page(ink, recording, actionsViewModel, picture, controls) { isShowingDeletionDialog = true }
            }
        }
    }

    /** Loxy 372: one page for all states; what needs the video waits, dimmed, until it is there. */
    @Composable
    private fun Page(
        ink: Ink,
        recording: ScreenRecording,
        actionsViewModel: PostRecordingActionsViewModel,
        picture: (@Composable (Modifier) -> Unit)? = null,
        controls: VideoPlayerControlsViewModel? = null,
        onDelete: () -> Unit,
    ) {
        val there = recording is ScreenRecording.Saved
        LoxyRecordedPage(
            ink = ink,
            onClose = { finish() },
            video = { modifier ->
                if (picture != null) {
                    picture(modifier)
                } else {
                    Box(modifier, Alignment.Center) {
                        if (recording is ScreenRecording.NotSaved) {
                            Text(
                                text = stringResource(R.string.screenrecord_save_error),
                                color = ink.soft,
                                fontSize = LoxyDesign.TYPE_ROW.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 32.dp),
                            )
                        } else {
                            Waiting(Modifier.size(56.dp), ink.soft)
                        }
                    }
                }
            },
            controls = { modifier -> LoxyVideoControls(ink, controls, modifier) },
        ) {
            val part = Modifier.weight(1f)
            RoundAction(ink, ParcaSembol.KAYIT, stringResource(R.string.screen_record_take_another), true, part) {
                actionsViewModel.new()
                finish()
            }
            RoundAction(ink, ParcaSembol.KALEM, stringResource(R.string.screen_record_edit), there, part) {
                controls?.updatePlaying(false)
                actionsViewModel.edit()
            }
            RoundAction(ink, ParcaSembol.COP, stringResource(R.string.screen_record_delete), there, part) {
                controls?.updatePlaying(false)
                onDelete()
            }
            RoundAction(ink, ParcaSembol.PAYLAS, stringResource(R.string.screenrecord_share_label), there, part, strong = true) {
                controls?.updatePlaying(false)
                actionsViewModel.share()
            }
        }
    }

    @Composable
    private fun createVideoViewModel(intent: Intent): PostRecordingVideoViewModel {
        val shouldShowVideoSaved = intent.shouldWaitForVideo()
        return rememberViewModel(
            "SmallScreenPostRecordingActivity#videoViewModel",
            listOf(shouldShowVideoSaved, intent.data),
        ) {
            val notificationId = intent.getIntExtra(NOTIFICATION_ID, INVALID_NOTIFICATION_ID)
            if (shouldShowVideoSaved) {
                waitingViewModelFactory.create(intent.data!!, notificationId)
            } else {
                immediateViewModelFactory.create(intent.data!!, notificationId)
            }
        }
    }

    companion object {

        private const val SHOULD_WAIT_FOR_VIDEO = "should_show_video_saved"
        private const val NOTIFICATION_ID = "notification_id"
        private const val INVALID_NOTIFICATION_ID = 0

        /** Immediately shows the recording by the [videoUri] */
        fun showRecording(context: Context, videoUri: Uri, notificationId: Int): Intent =
            createIntent(context, videoUri) { putExtra(NOTIFICATION_ID, notificationId) }

        /**
         * Listens to the
         * [com.android.systemui.screenrecord.domain.interactor.ScreenRecordingServiceInteractor]
         * for the recording status identified by the [videoUri]
         */
        fun waitForRecording(context: Context, videoUri: Uri, notificationId: Int): Intent =
            createIntent(context, videoUri) {
                putExtra(SHOULD_WAIT_FOR_VIDEO, true)
                putExtra(NOTIFICATION_ID, notificationId)
            }

        private fun createIntent(
            context: Context,
            videoUri: Uri,
            setup: Intent.() -> Unit = {},
        ): Intent {
            return Intent(context, SmallScreenPostRecordingActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .setDataAndType(videoUri, MimeTypes.VIDEO_MP4)
                .apply(setup)
        }

        private fun Intent.shouldWaitForVideo(): Boolean =
            getBooleanExtra(SHOULD_WAIT_FOR_VIDEO, false)

        private fun Intent.clearShouldWaitForVideo() {
            removeExtra(SHOULD_WAIT_FOR_VIDEO)
        }
    }
}
