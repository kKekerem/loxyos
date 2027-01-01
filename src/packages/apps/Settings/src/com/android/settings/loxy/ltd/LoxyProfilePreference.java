/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.AttributeSet;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;
import com.android.settings.loxy.home.LoxyHomeRow;
import com.loxy.parca.ParcaSatir;

/**
 * The first row of the Settings homepage: the user's photo (or initials) and name with "accounts, users and backup"
 * below, on the Stüdyo's list row; opens the accounts page. Sits in the homepage's first group, so the grouped-list
 * adapter gives it the Loxy card.
 */
public class LoxyProfilePreference extends Preference {

    public LoxyProfilePreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.homepage_preference_loxy);
        setSummary(R.string.loxy_profile_summary);
        setIntent(new Intent(Settings.ACTION_SYNC_SETTINGS));
    }

    public LoxyProfilePreference(Context context) {
        this(context, null);
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        ParcaSatir row = LoxyHomeRow.of(holder);
        if (row == null) return;
        Context ctx = getContext();
        UserManager um = ctx.getSystemService(UserManager.class);
        String name = null;
        Bitmap photo = null;
        try {
            if (um != null) {
                name = um.getUserName();
                photo = um.getUserIcon(UserHandle.myUserId());
            }
        } catch (RuntimeException ignored) {
            // permission or user state issue: the row shows initials
        }
        if (TextUtils.isEmpty(name)) name = ctx.getString(R.string.loxy_profile_default_name);
        String summary = String.valueOf(getSummary());
        row.kartta(true);
        row.avatar(photo, name).baslik(name).alt(summary).aksesuar(ParcaSatir.Aksesuar.OK);
        holder.itemView.setContentDescription(name + ", " + summary);
    }
}
