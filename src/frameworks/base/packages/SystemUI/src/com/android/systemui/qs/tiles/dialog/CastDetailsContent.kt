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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.android.systemui.loxy.qs.LoxyCastPage
import com.android.systemui.loxy.qs.LoxyTilePageView

/** The screens the phone can be shown on; the one in use stands first, with its volume and the way to stop. */
@Composable
fun CastDetailsContent(castDetailsViewModel: CastDetailsViewModel) {
    LoxyTilePageView(
        make = { LoxyCastPage(it, castDetailsViewModel.routeTypes) },
        modifier = Modifier.testTag(CastDetailsViewModel.VIEW_TEST_TAG),
    )
}
