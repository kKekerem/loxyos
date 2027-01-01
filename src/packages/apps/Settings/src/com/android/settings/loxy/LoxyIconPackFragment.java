/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;

import androidx.preference.PreferenceScreen;
import com.android.settingslib.widget.SelectorWithWidgetPreference;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.loxy.common.LoxyKeys;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Icon pack picker. Lists packages exposing the common launcher theme intents
 * (ADW / Nova / Lawnchair / Apex appfilter.xml packs). Launcher3 applies it. Lawnicons
 * (app.lawnchair.lawnicons, Apache-2.0) ships with Loxy and is listed first. Without a pack every
 * app keeps its own icon; the system draws none itself (item 415.1).
 */
public class LoxyIconPackFragment extends SettingsPreferenceFragment {
    static final String LAWNICONS = "app.lawnchair.lawnicons";
    private static final String[] PACK_ACTIONS = {
        "org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.anddoes.launcher.THEME",
        "app.lawnchair.icons.THEMED_ICON", "com.gau.go.launcherex.theme",
    };

    private final List<SelectorWithWidgetPreference> mItems = new ArrayList<>();
    /** The icons as they look now, with the chosen pack. */
    private LoxyPickTop mPicture;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        Context ctx = getPrefContext();
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(ctx);
        setPreferenceScreen(screen);
        mPicture = new LoxyPickTop(getContext());
        mPicture.room(List.of(LoxyKeys.ICON_MODE));
        mPicture.show(LoxyKeys.ICON_MODE, null, null);
        ContentResolver cr = ctx.getContentResolver();
        String stored = LoxyKeys.getString(cr, LoxyKeys.ICON_PACK, "");
        // "loxy" was a set of icons the system drew itself; it is gone, the apps' own are shown
        String current = "loxy".equals(stored) ? "" : stored;
        PackageManager pm = ctx.getPackageManager();
        Map<String, CharSequence> packs = new LinkedHashMap<>();
        Map<String, Drawable> icons = new LinkedHashMap<>();
        packs.put("", getString(R.string.loxy_icon_pack_none));
        // The bundled pack first (only when it is really installed).
        try {
            packs.put(LAWNICONS, pm.getApplicationInfo(LAWNICONS, 0).loadLabel(pm));
            icons.put(LAWNICONS, pm.getApplicationIcon(LAWNICONS));
        } catch (PackageManager.NameNotFoundException e) {
            // not in this build
        }
        for (String action : PACK_ACTIONS) {
            for (ResolveInfo ri : pm.queryIntentActivities(new Intent(action), 0)) {
                String pkg = ri.activityInfo.packageName;
                if (packs.putIfAbsent(pkg, ri.loadLabel(pm)) == null) {
                    icons.put(pkg, ri.loadIcon(pm));
                }
            }
        }
        for (Map.Entry<String, CharSequence> e : packs.entrySet()) {
            SelectorWithWidgetPreference p = new SelectorWithWidgetPreference(ctx);
            p.setPersistent(false);
            p.setKey("pack_" + e.getKey());
            p.setTitle(e.getValue());
            Drawable icon = icons.get(e.getKey());
            if (icon != null) p.setIcon(icon);
            if (LAWNICONS.equals(e.getKey())) {
                p.setSummary(R.string.loxy_gl_pack_bundled);
            } else if (icon != null) {
                p.setSummary(R.string.loxy_gl_pack_installed);
            }
            p.setChecked(e.getKey().equals(current));
            p.setOnClickListener(pref -> {
                Settings.Secure.putString(cr, LoxyKeys.ICON_PACK, e.getKey());
                for (SelectorWithWidgetPreference other : mItems) other.setChecked(other == pref);
                mPicture.refresh();
            });
            mItems.add(p);
            screen.addPreference(p);
        }
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        // the page can get a new view while it keeps its picture
        if (mPicture.getParent() instanceof ViewGroup) ((ViewGroup) mPicture.getParent()).removeView(mPicture);
        setPinnedHeaderView(mPicture);
    }
}
