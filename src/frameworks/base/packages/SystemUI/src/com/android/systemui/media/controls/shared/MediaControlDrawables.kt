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

package com.android.systemui.media.controls.shared

import android.content.Context
import android.graphics.drawable.Drawable
import com.android.systemui.res.R
import com.loxy.parca.ParcaSembol

object MediaControlDrawables {

    // Prev button.
    private var prevIcon: Drawable? = null
    // Next button.
    private var nextIcon: Drawable? = null

    fun getNextIcon(context: Context): Drawable? {
        return nextIcon ?: context.getDrawable(R.drawable.ic_media_next).also { nextIcon = it }
    }

    fun getPrevIcon(context: Context): Drawable? {
        return prevIcon ?: context.getDrawable(R.drawable.ic_media_prev).also { prevIcon = it }
    }

    // Loxy 372: what the sound comes out of has one symbol everywhere (soundDeviceSymbol)

    fun getLeAudioSharing(context: Context): Drawable? = ParcaSembol.of(ParcaSembol.ANTEN)

    fun getGroupDevice(context: Context): Drawable? = ParcaSembol.of(ParcaSembol.HOPARLOR_3)

    fun getHomeDevices(context: Context): Drawable? = ParcaSembol.of(ParcaSembol.HOPARLOR_2)
}
