/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.app.settings.SettingsEnums;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SELinux;
import android.os.SystemProperties;
import android.os.storage.StorageManager;
import android.provider.Settings;
import android.text.format.DateUtils;

import androidx.preference.ListPreference;
import androidx.preference.Preference;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.android.settings.Utils;
import com.android.settings.core.SubSettingLauncher;
import com.android.settings.search.BaseSearchIndexProvider;
import com.android.settingslib.development.DevelopmentSettingsEnabler;
import com.android.settingslib.search.SearchIndexable;
import com.android.settingslib.utils.ThreadUtils;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxyRoot;

import java.text.DateFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Loxy Secure (item 290): how safe the phone is right now, read from the system each time the page opens, and the
 * protections Android itself has no switch for. What Android already has a page for stays there; a row only leads to it.
 */
@SearchIndexable
public class LoxySecureFragment extends SettingsPreferenceFragment
        implements Preference.OnPreferenceChangeListener {
    /** A security patch older than this is shown as something to look at. */
    private static final long OLD_PATCH = 180 * DateUtils.DAY_IN_MILLIS;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public void onCreatePreferences(Bundle saved, String rootKey) {
        getPreferenceManager().setPreferenceDataStore(new LoxySecureDataStore(getContext().getContentResolver()));
        addPreferencesFromResource(R.xml.loxy_secure);
        findPreference(LoxyKeys.SECURE_RESTART).setOnPreferenceChangeListener(this);
    }

    @Override
    public void onResume() {
        super.onResume();
        Context c = getContext();
        boolean lock = c.getSystemService(KeyguardManager.class).isDeviceSecure();

        state("loxy_state_lock", lock, lock ? R.string.loxy_state_lock_on : R.string.loxy_state_lock_off,
                new Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD).setPackage(c.getPackageName()));
        boolean encrypted = StorageManager.isFileEncrypted();
        state("loxy_state_data", encrypted && lock, !encrypted ? R.string.loxy_state_data_off
                : lock ? R.string.loxy_state_data_on : R.string.loxy_state_data_open, null);
        bootloader();
        boolean rules = SELinux.isSELinuxEnabled() && SELinux.isSELinuxEnforced();
        state("loxy_state_rules", rules, rules ? R.string.loxy_state_rules_on : R.string.loxy_state_rules_off, null);
        patch();
        boolean adb = Settings.Global.getInt(c.getContentResolver(), Settings.Global.ADB_ENABLED, 0) != 0
                || Settings.Global.getInt(c.getContentResolver(), Settings.Global.ADB_WIFI_ENABLED, 0) != 0;
        state("loxy_state_adb", !adb, adb ? R.string.loxy_state_adb_on : R.string.loxy_state_adb_off,
                DevelopmentSettingsEnabler.isDevelopmentSettingsEnabled(c)
                        ? new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).setPackage(c.getPackageName())
                        : null);
        root();

        // these only mean something on a phone that locks
        for (String key : new String[] {LoxyKeys.SECURE_POWER, LoxyKeys.SECURE_NETWORK, LoxyKeys.SECURE_PIN,
                LoxyKeys.SECURE_RESTART}) {
            findPreference(key).setEnabled(lock);
        }
        restart(((ListPreference) findPreference(LoxyKeys.SECURE_RESTART)).getValue());
        appLock();
    }

    private void state(String key, boolean good, int text, Intent page) {
        state(key, good, getString(text), page);
    }

    private void state(String key, boolean good, CharSequence text, Intent page) {
        Preference p = findPreference(key);
        Drawable icon = getContext().getDrawable(good ? R.drawable.ic_check_circle_filled_24dp
                : R.drawable.gs_error_vd_theme_24).mutate();
        icon.setTintList(Utils.getColorAttr(getContext(), good ? android.R.attr.colorAccent
                : android.R.attr.colorError));
        p.setIcon(icon);
        p.setSummary(text);
        p.setIntent(page);
        p.setSelectable(page != null);
    }

    private void bootloader() {
        String boot = SystemProperties.get("ro.boot.verifiedbootstate");
        String flash = SystemProperties.get("ro.boot.flash.locked");
        if (boot.isEmpty() && flash.isEmpty()) {
            state("loxy_state_boot", false, R.string.loxy_state_boot_unknown, null);
            return;
        }
        boolean locked = !"orange".equals(boot) && !"0".equals(flash);
        state("loxy_state_boot", locked, locked ? R.string.loxy_state_boot_on : R.string.loxy_state_boot_off, null);
    }

    private void patch() {
        CharSequence text = Build.VERSION.SECURITY_PATCH;
        boolean good = false;
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(Build.VERSION.SECURITY_PATCH);
            text = DateFormat.getDateInstance(DateFormat.LONG).format(d);
            good = System.currentTimeMillis() - d.getTime() < OLD_PATCH;
        } catch (ParseException e) {
            // shown as the system gives it
        }
        state("loxy_state_patch", good, text, null);
    }

    private void root() {
        findPreference("loxy_state_root").setVisible(LoxyRoot.available());
        if (!LoxyRoot.available()) return;
        LoxyRoot root = LoxyRoot.read();
        int n = root.on ? root.apps.size() : 0;
        CharSequence text = !root.on ? getString(R.string.loxy_root_off_s)
                : getResources().getQuantityString(R.plurals.loxy_state_root_on, n, n);
        state("loxy_state_root", !root.on, text, new SubSettingLauncher(getContext())
                .setDestination(LoxyRootFragment.class.getName())
                .setTitleRes(R.string.loxy_root_t)
                .setSourceMetricsCategory(getMetricsCategory())
                .toIntent());
    }

    private void appLock() {
        Preference p = findPreference("loxy_app_lock");
        p.setVisible(LoxyAppLockFragment.available());
        if (!p.isVisible()) return;
        Context app = getContext().getApplicationContext();
        ThreadUtils.postOnBackgroundThread(() -> {
            int n = 0;
            for (LoxyAppList a : LoxyAppLockFragment.apps(app)) if (a.locked) n++;
            int locked = n;
            ThreadUtils.postOnMainThread(() -> {
                if (getActivity() == null) return;
                p.setSummary(locked == 0 ? getString(R.string.loxy_app_lock_s)
                        : getResources().getQuantityString(R.plurals.loxy_app_lock_n, locked, locked));
            });
        });
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object value) {
        restart((String) value);
        return true;
    }

    private void restart(String value) {
        ListPreference p = findPreference(LoxyKeys.SECURE_RESTART);
        int i = p.findIndexOfValue(value);
        CharSequence chosen = p.getEntries()[Math.max(0, i)];
        p.setSummary(i <= 0 ? getString(R.string.loxy_secure_restart_s)
                : chosen + "\n" + getString(R.string.loxy_secure_restart_s));
    }

    public static final BaseSearchIndexProvider SEARCH_INDEX_DATA_PROVIDER =
            new BaseSearchIndexProvider(R.xml.loxy_secure);
}
