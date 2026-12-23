/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.preference.Preference
import com.android.settings.R
import com.android.settings.core.BasePreferenceController
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyKeys

/**
 * Android's page for the notifications of the lock screen says which look they have (item 285) and leads to the one
 * place where it is chosen, the lock screen's editor.
 */
class LoxyLockNotifLookController(context: Context, key: String) : BasePreferenceController(context, key) {
    override fun getAvailabilityStatus(): Int =
        if (Settings.Secure.getInt(mContext.contentResolver, Settings.Secure.LOCK_SCREEN_SHOW_NOTIFICATIONS, 1) == 1) {
            AVAILABLE
        } else {
            CONDITIONALLY_UNAVAILABLE
        }

    override fun getSummary(): CharSequence {
        val mode = LoxyKeys.getString(mContext.contentResolver, LoxyKeys.LOCK_NOTIF_MODE, "list")
        val id = if (mode == "compact") "icons" else mode
        return (NOTIF_MODES.firstOrNull { it.second == id } ?: NOTIF_MODES[0]).first
    }

    override fun handlePreferenceTreeClick(preference: Preference): Boolean {
        if (preference.key != preferenceKey) return false
        mContext.startActivity(
            Intent(mContext, LoxyCanvasEditorActivity::class.java)
                .putExtra(EXTRA_TYPE, LoxyCanvasLayout.NOTIFICATIONS)
        )
        return true
    }
}
