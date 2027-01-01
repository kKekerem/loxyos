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
import com.android.systemui.keyguard.data.quickaffordance.KeyguardQuickAffordanceConfig
import com.android.systemui.loxy.LoxyPrefs
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import javax.inject.Inject

/**
 * An app of the user's choice in one of the two bottom slots of the lock screen ([setting]: the app). There are two, so
 * that each slot can hold another app; which slot shows what is Android's own choice (CustomizationProvider).
 */
private fun loxyApp(context: Context, key: String, setting: String, name: Int): KeyguardQuickAffordanceConfig =
    LoxyAppShortcut(
        context,
        key,
        context.getString(name),
        watch = { changed ->
            val listener = LoxyPrefs.Listener { if (it == setting) changed() }
            LoxyPrefs.addListener(listener)
            ({ LoxyPrefs.removeListener(listener) })
        },
    ) {
        LoxyPrefs.getString(context, setting, "")
    }

@SysUISingleton
class LoxyAppShortcut1QuickAffordanceConfig @Inject constructor(@ShadeDisplayAware context: Context) :
    KeyguardQuickAffordanceConfig by
        loxyApp(context, "loxy_app_1", "loxy_lock_app_1", R.string.loxy_lock_app_shortcut_1)

@SysUISingleton
class LoxyAppShortcut2QuickAffordanceConfig @Inject constructor(@ShadeDisplayAware context: Context) :
    KeyguardQuickAffordanceConfig by
        loxyApp(context, "loxy_app_2", "loxy_lock_app_2", R.string.loxy_lock_app_shortcut_2)
