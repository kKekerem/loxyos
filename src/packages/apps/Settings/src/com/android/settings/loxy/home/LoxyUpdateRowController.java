/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.home;

import android.content.Context;
import android.os.UserManager;
import android.provider.Settings;

import androidx.preference.Preference;

import com.android.settings.R;
import com.android.settings.core.BasePreferenceController;
import com.android.settings.widget.HomepagePreference;

/** "Yazılım güncellemesi" on the first page (item 406): the way to Loxy's update page, with the number of what waits there. */
public class LoxyUpdateRowController extends BasePreferenceController {

    /** Kept by LoxyServices (GuncellemeYoneticisi): updates on offer that are not installed yet. */
    private static final String WAITING = "loxy_guncelleme_bekleyen";

    public LoxyUpdateRowController(Context context, String key) {
        super(context, key);
    }

    @Override
    public int getAvailabilityStatus() {
        UserManager users = mContext.getSystemService(UserManager.class);
        return users == null || users.isAdminUser() ? AVAILABLE : DISABLED_FOR_USER;
    }

    private int waiting() {
        return Math.max(0, Settings.Secure.getInt(mContext.getContentResolver(), WAITING, 0));
    }

    @Override
    public void updateState(Preference preference) {
        super.updateState(preference);
        if (preference instanceof HomepagePreference) ((HomepagePreference) preference).setAlert(waiting());
    }

    @Override
    public CharSequence getSummary() {
        int n = waiting();
        return n == 0 ? mContext.getString(R.string.loxy_update_none)
                : mContext.getResources().getQuantityString(R.plurals.loxy_update_waiting, n, n);
    }
}
