/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.provider.Settings;

import com.android.settings.R;
import com.android.settings.core.TogglePreferenceController;

/** Item 299: two taps on the lock screen or on the empty part of the home screen turn the screen off. */
public class LoxyTapToSleepController extends TogglePreferenceController {
    public LoxyTapToSleepController(Context context, String key) {
        super(context, key);
    }

    @Override
    public int getAvailabilityStatus() {
        return mContext.getResources().getBoolean(com.android.internal.R.bool.config_supportDoubleTapSleep)
                ? AVAILABLE : UNSUPPORTED_ON_DEVICE;
    }

    @Override
    public boolean isChecked() {
        return Settings.Secure.getInt(mContext.getContentResolver(), Settings.Secure.DOUBLE_TAP_TO_SLEEP, 0) == 1;
    }

    @Override
    public boolean setChecked(boolean on) {
        return Settings.Secure.putInt(mContext.getContentResolver(), Settings.Secure.DOUBLE_TAP_TO_SLEEP, on ? 1 : 0);
    }

    @Override
    public int getSliceHighlightMenuRes() {
        return R.string.menu_key_display;
    }
}
