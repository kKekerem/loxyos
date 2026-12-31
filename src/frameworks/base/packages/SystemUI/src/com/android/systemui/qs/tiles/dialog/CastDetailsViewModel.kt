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

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.android.systemui.plugins.qs.TileDetailsViewModel
import com.android.systemui.qs.tiles.base.domain.actions.QSTileIntentUserInputHandler
import com.android.systemui.res.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

/** The view model used for the cast details view in the Quick Settings */
class CastDetailsViewModel
@AssistedInject
constructor(
    private val qsTileIntentUserActionHandler: QSTileIntentUserInputHandler,
    @Assisted private val context: Context,
    @Assisted val routeTypes: Int,
) : TileDetailsViewModel {
    @AssistedFactory
    fun interface Factory {
        fun create(context: Context, routeTypes: Int): CastDetailsViewModel
    }

    override fun clickOnSettingsButton() {
        qsTileIntentUserActionHandler.handle(
            /* expandable= */ null,
            Intent(Settings.ACTION_CAST_SETTINGS),
        )
    }

    override val title: String = context.getString(R.string.quick_settings_cast_title)

    /** Loxy 384.9: the page itself says what is going on. */
    override val subTitle = ""

    companion object {
        const val VIEW_TEST_TAG = "CastView"
    }
}
