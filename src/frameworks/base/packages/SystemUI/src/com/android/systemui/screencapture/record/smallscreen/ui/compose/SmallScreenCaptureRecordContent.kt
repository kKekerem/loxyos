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

import android.annotation.StringRes
import android.graphics.Region
import android.view.ViewTreeObserver.InternalInsetsInfo
import android.view.Window
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.android.compose.modifiers.thenIf
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.loxy.qs.LoxyPlatter
import com.android.systemui.loxy.ui.LoxySettle
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.ScreenCaptureUi
import com.android.systemui.screencapture.common.ScreenCaptureUiScope
import com.android.systemui.screencapture.common.ui.compose.ScreenCaptureContent
import com.android.systemui.screencapture.record.smallscreen.shared.model.RecordDetailsPopupType
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.SmallScreenCaptureRecordViewModel
import com.android.systemui.util.view.listenToComputeInternalInsets
import com.loxy.kit.ColorDot
import com.loxy.kit.Ink
import com.loxy.kit.LoxyGlassButton
import com.loxy.kit.RoundIcon
import com.loxy.kit.RoundToggle
import com.loxy.kit.Sign
import com.loxy.kit.rememberInk
import com.loxy.parca.ParcaSembol
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val toolbarHeight = 64.dp
private val DETAILS_CORNER = 34.dp

@ScreenCaptureUiScope
class SmallScreenCaptureRecordContent
@Inject
constructor(
    @ScreenCaptureUi private val window: Window?,
    @ScreenCaptureUi private val visibilityTransition: Transition<Boolean>,
    private val viewModelFactory: SmallScreenCaptureRecordViewModel.Factory,
) : ScreenCaptureContent {

    @Composable
    override fun Content() {
        val viewModel =
            rememberViewModel("SmallScreenCaptureRecordContent#viewModel") {
                viewModelFactory.create()
            }
        val dims = visibilityTransition.targetState && viewModel.shouldShowDim
        SetupWindow(viewModel.detailsPopup.contentDescriptionRes, dims)

        val viewTreeObserver = window?.decorView?.viewTreeObserver
        val toolbarBounds = remember { Region.obtain() }
        val settingsBounds = remember { Region.obtain() }
        val dimBounds = remember { Region.obtain() }
        LaunchedEffect(viewTreeObserver) {
            viewTreeObserver?.listenToComputeInternalInsets {
                if (viewModel.shouldShowDim) {
                    touchableRegion.op(dimBounds, Region.Op.UNION)
                } else {
                    setTouchableInsets(InternalInsetsInfo.TOUCHABLE_INSETS_REGION)
                    touchableRegion.op(toolbarBounds, Region.Op.UNION)
                    touchableRegion.op(settingsBounds, Region.Op.UNION)
                }
            }
        }

        Box(
            contentAlignment = Alignment.TopCenter,
            modifier =
                Modifier.outside(
                    isVisible = dims,
                    region = dimBounds,
                    onClick = { viewModel.dismiss() },
                ),
        ) {
            val toolbarYAnimationOffset =
                with(LocalDensity.current) {
                    toolbarHeight.roundToPx() + WindowInsets.safeContent.getTop(this)
                }
            visibilityTransition.AnimatedVisibility(
                visible = { it },
                enter =
                    slideInVertically(
                        animationSpec = LoxySettle.soft(),
                        initialOffsetY = { -toolbarYAnimationOffset },
                    ),
                exit =
                    slideOutVertically(
                        targetOffsetY = { -toolbarYAnimationOffset },
                        animationSpec = LoxySettle.soft(),
                    ),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier =
                        Modifier.fillMaxSize()
                            .windowInsetsPadding(
                                WindowInsets.safeContent.only(
                                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                                )
                            )
                            .padding(horizontal = 16.dp),
                ) {
                    val ink = rememberInk()
                    val calm by animateFloatAsState(if (viewModel.isTransient) CALM else 1f, LoxySettle.soft())
                    val words by animateFloatAsState(if (viewModel.isTransient) 0f else 1f, LoxySettle.soft())
                    LoxyPlatter(
                        "popover",
                        toolbarHeight / 2,
                        Modifier.fillBoundsInWindowIf(
                            region = toolbarBounds,
                            condition = viewTreeObserver != null,
                        ),
                        there = { calm },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier =
                                Modifier.height(toolbarHeight)
                                    .padding(horizontal = 10.dp)
                                    .horizontalScroll(state = rememberScrollState())
                                    .graphicsLayer { alpha = words },
                        ) {
                            RoundIcon(
                                ink,
                                ParcaSembol.KAPAT,
                                stringResource(R.string.underlay_close_button_content_description),
                            ) {
                                viewModel.dismiss()
                            }
                            Tool(
                                visible = viewModel.shouldShowSettingsButton,
                                on = viewModel.detailsPopup == RecordDetailsPopupType.Settings,
                                says = stringResource(R.string.screen_record_settings),
                                ink = ink,
                                onChange = {
                                    if (it) viewModel.showSettings() else viewModel.resetDetailsPopup()
                                },
                            ) {
                                Sign(ParcaSembol.AYARLAR, 24.dp, it)
                            }
                            Tool(
                                visible = viewModel.shouldShowMarkupButton,
                                on = viewModel.markupEnabled == true,
                                says = stringResource(R.string.screen_record_markup),
                                ink = ink,
                                onChange = { viewModel.setMarkupEnabled(it) },
                            ) {
                                Sign(ParcaSembol.KALEM, 24.dp, it)
                            }
                            Tool(
                                visible = viewModel.shouldShowColorPickerButton,
                                on = viewModel.detailsPopup == RecordDetailsPopupType.ColorSelector,
                                says = stringResource(R.string.screen_record_color_picker),
                                ink = ink,
                                onChange = {
                                    if (it) viewModel.showCameraColorSelector()
                                    else viewModel.resetDetailsPopup()
                                },
                            ) {
                                val color = viewModel.recordDetailsColorPickerViewModel.cameraColor
                                if (color == android.graphics.Color.TRANSPARENT) {
                                    Sign(ParcaSembol.PALET, 24.dp, it)
                                } else {
                                    ColorDot(Color(color), 24.dp)
                                }
                            }
                            Spacer(Modifier.width(10.dp))

                            val coroutineScope = rememberCoroutineScope()
                            var buttonJob: Job? by remember { mutableStateOf(null) }
                            val recording = viewModel.isRecording
                            LoxyGlassButton(
                                text =
                                    stringResource(
                                        if (recording) R.string.screenrecord_stop_label
                                        else R.string.screenrecord_continue
                                    ),
                                onClick = {
                                    if (buttonJob == null) {
                                        buttonJob =
                                            coroutineScope.launch {
                                                viewModel.onPrimaryButtonTapped()
                                                buttonJob = null
                                            }
                                    }
                                },
                                modifier = Modifier.height(44.dp),
                                primary = !recording,
                                danger = recording,
                                symbol = if (recording) ParcaSembol.DUR else ParcaSembol.KAYIT,
                                says =
                                    stringResource(
                                        if (recording) R.string.screenrecord_stop_description
                                        else R.string.screenrecord_start_description
                                    ),
                            )
                        }
                    }

                    val detailsSurfaceVisible =
                        visibilityTransition.targetState &&
                            viewModel.detailsPopup != RecordDetailsPopupType.Invisible
                    val sight by
                        animateFloatAsState(if (detailsSurfaceVisible) 1f else 0f, LoxySettle.soft())
                    LoxyPlatter(
                        "popover",
                        DETAILS_CORNER,
                        Modifier.weight(1f, fill = false)
                            .fillBoundsInWindowIf(
                                region = settingsBounds,
                                condition = viewTreeObserver != null,
                            ),
                        there = { sight * calm },
                    ) {
                        AnimatedContent(
                            targetState = viewModel.detailsPopup,
                            contentAlignment = Alignment.TopCenter,
                            transitionSpec = {
                                fadeIn(LoxySettle.soft()) togetherWith
                                    fadeOut(LoxySettle.soft()) using
                                    SizeTransform { _, _ -> LoxySettle.size() }
                            },
                            modifier =
                                Modifier.widthIn(max = 400.dp)
                                    .clip(RoundedCornerShape(DETAILS_CORNER))
                                    .graphicsLayer { alpha = sight * words },
                        ) { detailsPopup ->
                            val contentModifier = Modifier.fillMaxWidth()
                            when (detailsPopup) {
                                RecordDetailsPopupType.Settings -> {
                                    RecordDetailsSettings(
                                        parametersViewModel =
                                            viewModel.recordDetailsParametersViewModel,
                                        targetViewModel = viewModel.recordDetailsTargetViewModel,
                                        onAppSelectorClicked = { viewModel.showAppSelector() },
                                        modifier = contentModifier,
                                    )
                                }

                                RecordDetailsPopupType.AppSelector -> {
                                    RecordDetailsAppSelector(
                                        viewModel = viewModel.recordDetailsAppSelectorViewModel,
                                        onBackPressed = { viewModel.showSettings() },
                                        onTaskSelected = {
                                            viewModel.recordDetailsTargetViewModel.selectTask(it)
                                            viewModel.showSettings()
                                        },
                                        modifier = contentModifier,
                                    )
                                }

                                RecordDetailsPopupType.ColorSelector ->
                                    RecordDetailsColorPicker(
                                        viewModel = viewModel.recordDetailsColorPickerViewModel,
                                        modifier = contentModifier,
                                    )

                                RecordDetailsPopupType.Invisible -> {
                                    /* do nothing */
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun SetupWindow(@StringRes contentDescriptionRes: Int?, dims: Boolean) {
        val title = stringResource(R.string.screenrecord_title)
        val windowTitle =
            if (contentDescriptionRes == null) {
                title
            } else {
                "$title. ${stringResource(contentDescriptionRes)}"
            }
        DisposableEffect(window, windowTitle) {
            if (window != null) {
                window.addFlags(WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
                window.setTitle(windowTitle)
            }
            onDispose { /* do nothing */ }
        }
        // Loxy (372): dimmed by the window, behind its glass; drawn in the window it lay over the glass
        LaunchedEffect(window, dims) {
            if (window == null) return@LaunchedEffect
            if (dims) {
                window.setDimAmount(DIM)
                window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            }
        }
    }

    private companion object {
        /** As behind the system's alerts. */
        const val DIM = 0.2f
        /** What stays of the glass while the camera's picture is moved with the fingers. */
        const val CALM = 0.35f
    }
}

/** A round button of the bar that stays on; it makes its own room when it comes. */
@Composable
private fun Tool(
    visible: Boolean,
    on: Boolean,
    says: String,
    ink: Ink,
    onChange: (Boolean) -> Unit,
    sign: @Composable (Color) -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = expandHorizontally(LoxySettle.size(), Alignment.Start) + fadeIn(LoxySettle.soft()),
        exit = shrinkHorizontally(LoxySettle.size(), Alignment.Start) + fadeOut(LoxySettle.soft()),
    ) {
        Box(Modifier.padding(start = 8.dp)) {
            RoundToggle(ink, on, says, onChange = onChange, sign = sign)
        }
    }
}

/** A tap beside the bar and its page closes them while nothing is being recorded. */
@Composable
private fun Modifier.outside(isVisible: Boolean, onClick: () -> Unit, region: Region): Modifier =
    clickable(
            enabled = isVisible,
            interactionSource = null,
            indication = null,
            onClick = onClick,
        )
        .fillBoundsInWindowIf(region = region, condition = isVisible)

@Composable
private fun Modifier.fillBoundsInWindowIf(region: Region, condition: Boolean): Modifier =
    thenIf(condition) {
        Modifier.onGloballyPositioned { layoutCoordinates ->
            with(layoutCoordinates.boundsInWindow()) {
                region.set(
                    left.roundToInt(),
                    top.roundToInt(),
                    right.roundToInt(),
                    bottom.roundToInt(),
                )
            }
        }
    }
