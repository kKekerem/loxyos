/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.settings.SettingsEnums;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;

import androidx.preference.Preference;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.android.settings.core.SubSettingLauncher;
import com.android.settingslib.utils.ThreadUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The apps whose notifications can look different from all others; a row opens the app's own page
 * ({@link LoxyAppStyleFragment}) and says what was changed there.
 */
public class LoxyAppStylesFragment extends SettingsPreferenceFragment {
    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public void onCreatePreferences(Bundle saved, String rootKey) {
        setPreferenceScreen(getPreferenceManager().createPreferenceScreen(getPrefContext()));
        Context app = getPrefContext().getApplicationContext();
        ThreadUtils.postOnBackgroundThread(() -> {
            Set<String> shown = new HashSet<>();
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo i : app.getPackageManager().queryIntentActivities(home, 0)) {
                shown.add(i.activityInfo.packageName);
            }
            List<LoxyAppList> apps = LoxyAppList.load(app, 0, i -> shown.contains(i.packageName));
            ThreadUtils.postOnMainThread(() -> {
                if (getActivity() != null) show(apps);
            });
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        summaries();
    }

    private void show(List<LoxyAppList> apps) {
        for (LoxyAppList a : apps) {
            Preference p = new Preference(getPrefContext());
            p.setPersistent(false);
            p.setKey(a.pkg);
            p.setTitle(a.label);
            p.setIcon(a.icon);
            p.setOnPreferenceClickListener(row -> {
                Bundle args = new Bundle();
                args.putString(LoxyAppStyleFragment.ARG_PACKAGE, a.pkg);
                new SubSettingLauncher(getContext())
                        .setDestination(LoxyAppStyleFragment.class.getName())
                        .setArguments(args)
                        .setTitleText(a.label)
                        .setSourceMetricsCategory(getMetricsCategory())
                        .launch();
                return true;
            });
            getPreferenceScreen().addPreference(p);
        }
        summaries();
    }

    private void summaries() {
        LoxyAppStyle.All all = LoxyAppStyle.all(getContext());
        for (int i = 0; i < getPreferenceScreen().getPreferenceCount(); i++) {
            Preference p = getPreferenceScreen().getPreference(i);
            p.setSummary(all.of(p.getKey()).summary(getContext()));
        }
    }
}
