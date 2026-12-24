/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.app.settings.SettingsEnums;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;

import androidx.preference.PreferenceCategory;
import androidx.preference.SwitchPreferenceCompat;

import com.android.internal.content.PackageMonitor;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.android.settingslib.core.lifecycle.HideNonSystemOverlayMixin;
import com.android.settingslib.utils.ThreadUtils;

import java.util.List;

/**
 * Loxy Secure > app lock: the list Android's own app lock does not have (it only offers the entry in the menu of an
 * icon). Locking and unlocking go through the system's page, which asks for the screen lock.
 */
public class LoxyAppLockFragment extends SettingsPreferenceFragment {
    private LoxySecureHero mHero;
    private int mCount = -1;
    private PreferenceCategory mLocked;
    private PreferenceCategory mOthers;
    private final PackageMonitor mChanged = new PackageMonitor() {
        @Override
        public void onPackageAppLockEnabled(String pkg) {
            show();
        }

        @Override
        public void onPackageAppLockDisabled(String pkg) {
            show();
        }
    };

    static boolean available() {
        return android.security.Flags.appLockApis() && android.security.Flags.appLockCore();
    }

    static List<LoxyAppList> apps(Context context) {
        return LoxyAppList.load(context, PackageManager.GET_APP_LOCK_INFO, i -> i.isAppLockSupported);
    }

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public void onCreatePreferences(Bundle saved, String rootKey) {
        setPreferenceScreen(getPreferenceManager().createPreferenceScreen(getPrefContext()));
        mHero = new LoxySecureHero(getPrefContext());
        mHero.setVisible(false);
        getPreferenceScreen().addPreference(mHero);
        mLocked = category(R.string.loxy_lock_locked);
        mOthers = category(R.string.loxy_lock_others);
    }

    private PreferenceCategory category(int title) {
        PreferenceCategory c = new PreferenceCategory(getPrefContext());
        c.setTitle(title);
        c.setVisible(false);
        getPreferenceScreen().addPreference(c);
        return c;
    }

    @Override
    public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getLifecycle().addObserver(new HideNonSystemOverlayMixin(getActivity()));
    }

    @Override
    public void onResume() {
        super.onResume();
        mChanged.register(getContext(), getContext().getMainLooper(), getContext().getUser(), false);
        show();
    }

    @Override
    public void onPause() {
        mChanged.unregister();
        super.onPause();
    }

    private void show() {
        Context app = getPrefContext().getApplicationContext();
        ThreadUtils.postOnBackgroundThread(() -> {
            List<LoxyAppList> apps = apps(app);
            ThreadUtils.postOnMainThread(() -> {
                if (getActivity() != null) show(apps);
            });
        });
    }

    private void show(List<LoxyAppList> apps) {
        mLocked.removeAll();
        mOthers.removeAll();
        for (LoxyAppList a : apps) {
            SwitchPreferenceCompat p = new SwitchPreferenceCompat(getPrefContext());
            p.setPersistent(false);
            p.setKey(a.pkg);
            p.setTitle(a.label);
            p.setIcon(a.icon);
            p.setChecked(a.locked);
            p.setOnPreferenceChangeListener((pref, value) -> {
                ask(a.pkg, (Boolean) value);
                return false;
            });
            (a.locked ? mLocked : mOthers).addPreference(p);
        }
        final int n = mLocked.getPreferenceCount();
        mHero.show(n > 0, n > 0 ? getResources().getQuantityString(R.plurals.loxy_app_lock_n, n, n)
                : getString(R.string.loxy_app_lock_none), getString(R.string.loxy_app_lock_s));
        mHero.setVisible(true);
        if (mCount >= 0 && mCount != n) mHero.answer(n > mCount);
        mCount = n;
        mLocked.setVisible(n > 0);
        mOthers.setVisible(mOthers.getPreferenceCount() > 0);
    }

    private void ask(String pkg, boolean lock) {
        PendingIntent page = getContext().getPackageManager().getEnableAppLockIntentForPackage(pkg, lock);
        if (page == null) return;
        try {
            ActivityOptions o = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
            page.send(getContext(), 0, null, null, null, null, o.toBundle());
        } catch (PendingIntent.CanceledException e) {
            Log.w("LoxyAppLock", "Lock page of " + pkg + " did not open", e);
        }
    }
}
