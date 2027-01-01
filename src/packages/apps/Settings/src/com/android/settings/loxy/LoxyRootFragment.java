/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.settings.SettingsEnums;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Process;
import android.os.UserHandle;
import android.text.format.DateUtils;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.android.settings.password.ChooseLockSettingsHelper;
import com.android.settingslib.core.lifecycle.HideNonSystemOverlayMixin;
import com.android.settingslib.utils.ThreadUtils;
import com.loxy.common.LoxyRoot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Developer options > Root (item 291): the main switch, off at first, and one switch per app. An app without root
 * cannot tell that the others have it. The first change of a visit asks for the screen lock.
 */
public class LoxyRootFragment extends SettingsPreferenceFragment {
    private static final int REQ_CONFIRM = 71;
    private static final String KEY_CONFIRMED = "confirmed";
    private static final String KEY_WAITING = "waiting";

    private SwitchPreferenceCompat mMain;
    private PreferenceCategory mGranted;
    private PreferenceCategory mOthers;
    private boolean mConfirmed;
    /** What to do once the screen lock is entered: "" = turn root on, else the package that gets it. */
    private String mWaiting;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public void onCreatePreferences(Bundle saved, String rootKey) {
        Context ctx = getPrefContext();
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(ctx);
        setPreferenceScreen(screen);
        if (saved != null) {
            mConfirmed = saved.getBoolean(KEY_CONFIRMED);
            mWaiting = saved.getString(KEY_WAITING);
        }
        mMain = new SwitchPreferenceCompat(ctx);
        mMain.setKey("loxy_root");
        mMain.setPersistent(false);
        mMain.setTitle(R.string.loxy_root_use);
        mMain.setOnPreferenceChangeListener((p, value) -> {
            if ((Boolean) value) ask(""); else turn(false);
            return false;
        });
        screen.addPreference(mMain);
        mGranted = category(ctx, R.string.loxy_root_granted);
        mOthers = category(ctx, R.string.loxy_root_others);
    }

    private PreferenceCategory category(Context ctx, int title) {
        PreferenceCategory c = new PreferenceCategory(ctx);
        c.setTitle(title);
        c.setVisible(false);
        getPreferenceScreen().addPreference(c);
        return c;
    }

    @Override
    public void onCreate(Bundle saved) {
        super.onCreate(saved);
        // nothing may be drawn over these switches
        getLifecycle().addObserver(new HideNonSystemOverlayMixin(getActivity()));
    }

    @Override
    public void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean(KEY_CONFIRMED, mConfirmed);
        out.putString(KEY_WAITING, mWaiting);
    }

    @Override
    public void onResume() {
        super.onResume();
        show();
    }

    // ------------------------------------------------------------------ list

    private void show() {
        Context app = getPrefContext().getApplicationContext();
        ThreadUtils.postOnBackgroundThread(() -> {
            LoxyRoot root = LoxyRoot.read();
            Map<Integer, Long> uses = LoxyRoot.uses();
            List<LoxyAppList> apps = root.on ? apps(app) : new ArrayList<>();
            ThreadUtils.postOnMainThread(() -> {
                if (getActivity() != null) show(root, uses, apps);
            });
        });
    }

    private static List<LoxyAppList> apps(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        return LoxyAppList.load(ctx, 0, i -> Process.isApplicationUid(i.uid)
                && ((i.flags & ApplicationInfo.FLAG_SYSTEM) == 0
                        || pm.getLaunchIntentForPackage(i.packageName) != null));
    }

    private void show(LoxyRoot root, Map<Integer, Long> uses, List<LoxyAppList> apps) {
        Context ctx = getPrefContext();
        mMain.setChecked(root.on);
        mMain.setSummary(root.on ? R.string.loxy_root_on_s : R.string.loxy_root_off_s);
        mGranted.removeAll();
        mOthers.removeAll();
        for (LoxyAppList a : apps) {
            boolean has = root.apps.containsKey(a.uid);
            SwitchPreferenceCompat p = new SwitchPreferenceCompat(ctx);
            p.setPersistent(false);
            p.setKey(a.pkg);
            p.setTitle(a.label);
            p.setIcon(a.icon);
            p.setChecked(has);
            Long last = uses.get(a.uid);
            if (has) {
                p.setSummary(last == null ? ctx.getString(R.string.loxy_root_never)
                        : ctx.getString(R.string.loxy_root_last, DateUtils.getRelativeTimeSpanString(last,
                                System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)));
            }
            p.setOnPreferenceChangeListener((pref, value) -> {
                if ((Boolean) value) warn(a.pkg, a.label); else give(a.pkg, false);
                return false;
            });
            (has ? mGranted : mOthers).addPreference(p);
        }
        mGranted.setVisible(mGranted.getPreferenceCount() > 0);
        mOthers.setVisible(mOthers.getPreferenceCount() > 0);
    }

    // ------------------------------------------------------------------ changes

    private void warn(String pkg, CharSequence label) {
        if (LoxyMoneyApps.has(getContext(), pkg, label)) {
            warnMoney(pkg, label);
            return;
        }
        new AlertDialog.Builder(getContext())
                .setTitle(getString(R.string.loxy_root_give, label))
                .setMessage(R.string.loxy_root_give_s)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.loxy_root_give_yes, (d, w) -> ask(pkg))
                .show();
    }

    /** A bank or a wallet: first what it does to the app, then what it does to the money, each with a no of its own. */
    private void warnMoney(String pkg, CharSequence label) {
        new AlertDialog.Builder(getContext())
                .setTitle(getString(R.string.loxy_root_money, label))
                .setMessage(getString(R.string.loxy_root_money_s, label))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.loxy_root_money_next, (d, w) -> new AlertDialog.Builder(getContext())
                        .setTitle(R.string.loxy_root_money_sure)
                        .setMessage(getString(R.string.loxy_root_money_sure_s, label))
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.loxy_root_money_yes, (d2, w2) -> ask(pkg))
                        .show())
                .show();
    }

    /** Runs {@link #confirmed} after the screen lock, which is asked once per visit. */
    private void ask(String what) {
        mWaiting = what;
        if (!mConfirmed && new ChooseLockSettingsHelper.Builder(getActivity(), this)
                .setRequestCode(REQ_CONFIRM)
                .setTitle(getString(R.string.loxy_root_t))
                .show()) {
            return;
        }
        confirmed();
    }

    @Override
    public void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQ_CONFIRM) return;
        if (result == Activity.RESULT_OK) {
            mConfirmed = true;
            confirmed();
        } else {
            mWaiting = null;
        }
    }

    private void confirmed() {
        String what = mWaiting;
        mWaiting = null;
        if (what == null) return;
        if (what.isEmpty()) turn(true); else give(what, true);
    }

    private void turn(boolean on) {
        LoxyRoot root = LoxyRoot.read();
        root.on = on;
        if (root.write()) for (Map.Entry<Integer, String> e : root.apps.entrySet()) restart(e.getValue(), e.getKey());
        show();
    }

    private void give(String pkg, boolean on) {
        try {
            int uid = getContext().getPackageManager().getPackageUid(pkg, 0);
            LoxyRoot root = LoxyRoot.read();
            if (on) root.apps.put(uid, pkg); else root.apps.remove(uid);
            if (root.write()) restart(pkg, uid);
        } catch (PackageManager.NameNotFoundException e) {
            // removed while the page was open: the new list does not have it
        }
        show();
    }

    /** An app gets its view of the system when it starts, and what it started as root ends with it. */
    private void restart(String pkg, int uid) {
        getContext().getSystemService(ActivityManager.class).forceStopPackageAsUser(pkg, UserHandle.getUserId(uid));
    }
}
