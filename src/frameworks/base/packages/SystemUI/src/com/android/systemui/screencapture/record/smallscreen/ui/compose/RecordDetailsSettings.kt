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

package com.android.systemui.screencapture.record.smallscreen.ui.compose

import android.widget.Toast
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.android.systemui.common.ui.compose.load
import com.android.systemui.loxy.capture.LoxyRecordChoices
import com.android.systemui.loxy.capture.LoxyRecordPage
import com.android.systemui.loxy.capture.LoxyRecordTarget
import com.android.systemui.loxy.qs.LoxyTilePageView
import com.android.systemui.res.R
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.RecordDetailsTargetViewModel
import com.android.systemui.screencapture.record.ui.viewmodel.ScreenCaptureRecordParametersViewModel

/** Loxy (372): what is recorded and with what, on the page of Loxy parts ([LoxyRecordPage]). */
@Composable
fun RecordDetailsSettings(
    parametersViewModel: ScreenCaptureRecordParametersViewModel,
    targetViewModel: RecordDetailsTargetViewModel,
    onAppSelectorClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    LaunchedEffect(parametersViewModel.shouldShowHint) {
        if (parametersViewModel.shouldShowHint) {
            Toast.makeText(context, R.string.screen_record_selfie_hint, Toast.LENGTH_SHORT).show()
            parametersViewModel.onCameraHintShown()
        }
    }

    val oneApp = stringResource(R.string.screen_record_single_app)
    val targets =
        targetViewModel.items.map { target ->
            val name = target.label.load().orEmpty()
            // what cannot be chosen says so only when it is tried
            if (target.isSelectable) LoxyRecordTarget(name) else LoxyRecordTarget(oneApp, name)
        }
    val choices =
        LoxyRecordChoices(
            targets = if (targetViewModel.canChangeTarget) targets else emptyList(),
            chosen = targetViewModel.selectedIndex,
            oneApp = targetViewModel.shouldShowAppSelector,
            app = targetViewModel.selectedAppLabel?.toString(),
            deviceSound = parametersViewModel.shouldRecordDevice,
            microphone = parametersViewModel.shouldRecordMicrophone,
            soundOpen = parametersViewModel.canChangeAudioSource,
            camera =
                parametersViewModel.shouldShowFrontCamera.takeIf {
                    parametersViewModel.canUseFrontCamera
                },
            touches = parametersViewModel.shouldShowTaps.takeIf { targetViewModel.canShowTouches },
            warning = stringResource(targetViewModel.warningMessageRes),
        )
    LoxyTilePageView(
        make = ::LoxyRecordPage,
        modifier = modifier.verticalScroll(rememberScrollState()),
        update = { page ->
            page.choose = targetViewModel::select
            page.chooseApp = onAppSelectorClicked
            page.deviceSound = { parametersViewModel.shouldRecordDevice = it }
            page.microphone = { parametersViewModel.shouldRecordMicrophone = it }
            page.camera = { parametersViewModel.shouldShowFrontCamera = it }
            page.touches = { parametersViewModel.shouldShowTaps = it }
            page.show(choices)
        },
    )
}
