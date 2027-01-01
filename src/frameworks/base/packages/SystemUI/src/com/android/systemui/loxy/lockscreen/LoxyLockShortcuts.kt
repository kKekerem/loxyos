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

package com.android.systemui.loxy.lockscreen

import android.content.Context
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.keyguard.data.quickaffordance.BuiltInKeyguardQuickAffordanceKeys as Keys
import com.android.systemui.keyguard.data.quickaffordance.KeyguardQuickAffordanceConfig
import com.android.systemui.shade.ShadeDisplayAware
import com.loxy.common.LoxyCanvasLayout.Element
import javax.inject.Inject

/**
 * What the shortcuts the user places on the lock screen do (item 285): the very ones Android has for its two bottom
 * buttons (their icon, their state, their launch), or an app.
 */
@SysUISingleton
class LoxyLockShortcuts
@Inject
constructor(
    @ShadeDisplayAware private val context: Context,
    private val configs: Set<@JvmSuppressWildcards KeyguardQuickAffordanceConfig>,
) {
    /** null: nothing on this phone does it. */
    fun of(e: Element): KeyguardQuickAffordanceConfig? {
        val action = e.props.optString("action", "flashlight")
        if (action == "app") {
            val app = e.props.optString("target", "")
            return if (app.isEmpty()) null else LoxyAppShortcut(context, "app", "") { app }
        }
        // the action is Android's own name of it; "silent" is from documents written before that
        val key = if (action == "silent") Keys.MUTE else action
        return configs.firstOrNull { it.key == key }
    }
}
