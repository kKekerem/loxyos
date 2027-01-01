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

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.loxy.qs.LoxyPageHead
import com.android.systemui.loxy.ui.LoxySettle
import com.android.systemui.loxy.ui.LoxySquircleShape
import com.android.systemui.loxy.ui.loxyEdge
import com.android.systemui.res.R
import com.android.systemui.screencapture.common.domain.model.ScreenCaptureRecentTask
import com.android.systemui.screencapture.common.ui.viewmodel.RecentTaskViewModel
import com.android.systemui.screencapture.record.smallscreen.ui.viewmodel.RecordDetailsAppSelectorViewModel
import com.loxy.common.LoxyDesign
import com.loxy.kit.rememberInk
import kotlinx.coroutines.launch

@Composable
fun RecordDetailsAppSelector(
    viewModel: RecordDetailsAppSelectorViewModel,
    onBackPressed: () -> Unit,
    onTaskSelected: (ScreenCaptureRecentTask) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.padding(bottom = 24.dp),
    ) {
        LoxyPageHead(
            title = stringResource(R.string.screen_record_capture_target_choose_app),
            closes = false,
            backSays = stringResource(R.string.accessibility_back),
            settingsSays = "",
            onBack = onBackPressed,
            onSettings = null,
        )
        val coroutineScope = rememberCoroutineScope()
        val tasks = viewModel.recentTasks.takeUnless { it.isNullOrEmpty() } ?: return@Column
        val pagerState: PagerState = rememberPagerState { tasks.size }
        HorizontalPager(
            state = pagerState,
            pageSpacing = 22.dp,
            snapPosition = SnapPosition.Center,
            contentPadding = PaddingValues(horizontal = 68.dp),
            modifier = Modifier.fillMaxWidth().semantics { role = Role.Carousel },
        ) { index ->
            val task = tasks[index]
            val taskViewModel =
                rememberViewModel("RecordDetailsAppSelector#taskViewModel_$index") {
                    viewModel.createTaskViewModel(task)
                }
            val currentIndex = pagerState.settledPage
            val description =
                if (index == currentIndex) {
                    taskViewModel.label?.getOrNull()?.toString() ?: ""
                } else {
                    if (index > currentIndex) {
                        stringResource(R.string.screen_record_accessibility_label_show_next)
                    } else {
                        stringResource(R.string.screen_record_accessibility_label_show_previous)
                    }
                }
            AppPreview(
                viewModel = taskViewModel,
                modifier =
                    Modifier.fillMaxWidth()
                        .clickable(
                            onClick = {
                                if (index == currentIndex) {
                                    onTaskSelected(task)
                                } else {
                                    coroutineScope.launch {
                                        pagerState.animateScrollToPage(
                                            index,
                                            animationSpec = LoxySettle.soft(),
                                        )
                                    }
                                }
                            }
                        )
                        .semantics(true) {
                            focused = index == currentIndex
                            contentDescription = description
                        },
            )
        }
    }
}

/** An app as it looked when it was left: its page with the edge line, its icon and its name under it. */
@Composable
private fun AppPreview(viewModel: RecentTaskViewModel, modifier: Modifier = Modifier) {
    val ink = rememberInk()
    val shape = remember { LoxySquircleShape(30.dp) }
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier,
    ) {
        Box(
            Modifier.aspectRatio(
                    with(LocalResources.current.displayMetrics) {
                        widthPixels / heightPixels.toFloat()
                    }
                )
                .clip(shape)
                .background(ink.plate)
                .loxyEdge(shape, ink.card)
        ) {
            AnimatedContent(
                targetState = viewModel.thumbnail?.getOrNull(),
                transitionSpec = {
                    fadeIn(LoxySettle.soft()) togetherWith fadeOut(LoxySettle.soft())
                },
                modifier = Modifier.fillMaxSize(),
            ) { thumbnail ->
                if (thumbnail != null) {
                    Image(thumbnail.asImageBitmap(), null, Modifier.fillMaxSize())
                }
            }
        }
        Row(
            Modifier.heightIn(min = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            viewModel.icon?.getOrNull()?.let {
                Image(it.asImageBitmap(), null, Modifier.size(28.dp))
            }
            Text(
                viewModel.label?.getOrNull()?.toString().orEmpty(),
                color = ink.text,
                fontSize = LoxyDesign.TYPE_BODY.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
