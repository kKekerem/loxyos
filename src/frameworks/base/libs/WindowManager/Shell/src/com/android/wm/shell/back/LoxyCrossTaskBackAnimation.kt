/*
 * Copyright (C) 2026 Loxy OS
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
package com.android.wm.shell.back

import android.content.Context
import android.os.Handler
import android.view.SurfaceControl
import com.android.internal.jank.Cuj
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.bubbles.BubbleController
import com.android.wm.shell.shared.annotations.ShellMainThread
import java.util.Optional
import javax.inject.Inject

/** Loxy (339): back from an app to the app that opened it moves like back from page to page. */
class LoxyCrossTaskBackAnimation
@Inject
constructor(
    context: Context,
    background: BackAnimationBackground,
    rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
    @ShellMainThread handler: Handler,
    bubbleController: Optional<BubbleController>,
) :
    DefaultCrossActivityBackAnimation(
        context,
        background,
        rootTaskDisplayAreaOrganizer,
        handler,
        bubbleController,
        SurfaceControl.Transaction(),
        Cuj.CUJ_PREDICTIVE_BACK_CROSS_TASK,
    )
