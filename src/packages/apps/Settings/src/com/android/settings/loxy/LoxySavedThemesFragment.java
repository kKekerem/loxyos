/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.AlertDialog;
import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.content.Context;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.android.settings.loxy.ltd.LoxyCardDrawable;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxyThemes;
import com.loxy.parca.ParcaSoru;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;


/**
 * "Temalarım": saves the current look under a name, applies and deletes saved ones. What a look is:
 * {@link LoxyThemes}.
 */
public class LoxySavedThemesFragment extends SettingsPreferenceFragment {
    private static final int MAX_THEMES = 20;
    private static final int MAX_NAME = 40;

    private PreferenceCategory mList;

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        Context ctx = getPrefContext();
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(ctx);
        setPreferenceScreen(screen);
        LoxyPreviewPreference preview = new LoxyPreviewPreference(ctx, null);
        preview.setKey("loxy_preview");
        preview.setPage("loxy_cat_look");
        screen.addPreference(preview);

        Preference save = new Preference(ctx);
        save.setKey("loxy_theme_save");
        save.setTitle(R.string.loxy_gl_theme_save);
        save.setSummary(R.string.loxy_gl_theme_save_summary);
        save.setIcon(R.drawable.ic_add_24dp);
        save.setOnPreferenceClickListener(p -> {
            askName();
            return true;
        });
        screen.addPreference(save);

        mList = new PreferenceCategory(ctx);
        mList.setTitle(R.string.loxy_gl_theme_group);
        screen.addPreference(mList);
        rebuild();
    }

    private void rebuild() {
        Context ctx = getPrefContext();
        mList.removeAll();
        JSONArray themes = read(ctx.getContentResolver());
        if (themes.length() == 0) {
            Preference empty = new Preference(ctx);
            empty.setSelectable(false);
            empty.setTitle(R.string.loxy_gl_theme_empty);
            empty.setSummary(R.string.loxy_gl_theme_empty_summary);
            mList.addPreference(empty);
            return;
        }
        for (int i = 0; i < themes.length(); i++) {
            JSONObject t = themes.optJSONObject(i);
            if (t == null) continue;
            final int index = i;
            final String name = t.optString("name");
            JSONObject keys = t.optJSONObject("keys");
            Preference p = new Preference(ctx);
            p.setKey("loxy_theme_" + i);
            p.setTitle(name);
            p.setSummary(getString(R.string.loxy_gl_theme_count,
                    keys != null ? keys.length() : 0));
            p.setOnPreferenceClickListener(x -> {
                themeActions(index, name);
                return true;
            });
            mList.addPreference(p);
        }
    }

    private void askName() {
        new ParcaSoru(getPrefContext(), getString(R.string.loxy_gl_theme_save))
                .text(getString(R.string.loxy_gl_theme_name), null, MAX_NAME, getString(R.string.loxy_gl_theme_name_error))
                .show(getString(R.string.loxy_gl_save), (name, choice) -> {
                    boolean saved = saveCurrent(getPrefContext().getContentResolver(), name);
                    Toast.makeText(getPrefContext(), saved ? R.string.loxy_gl_theme_saved : R.string.loxy_gl_theme_full,
                            Toast.LENGTH_SHORT).show();
                    rebuild();
                });
    }

    private void themeActions(int index, String name) {
        CharSequence[] items = {getString(R.string.loxy_gl_theme_apply),
                getString(R.string.loxy_gl_theme_overwrite), getString(R.string.loxy_gl_delete)};
        new AlertDialog.Builder(getPrefContext())
                .setTitle(name)
                .setItems(items, (d, which) -> {
                    ContentResolver cr = getPrefContext().getContentResolver();
                    if (which == 0) {
                        apply(cr, index);
                        LoxyCardDrawable.resetColorCache();
                        Toast.makeText(getPrefContext(), R.string.loxy_preset_applied,
                                Toast.LENGTH_SHORT).show();
                        // Component variants and colours are activity theme overlays.
                        if (getActivity() != null) getActivity().recreate();
                    } else if (which == 1) {
                        overwrite(cr, index);
                        rebuild();
                    } else {
                        delete(cr, index);
                        rebuild();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ------------------------------------------------------------------ data
    static JSONArray read(ContentResolver cr) {
        String raw = Settings.Secure.getString(cr, LoxyKeys.SAVED_THEMES);
        try {
            return TextUtils.isEmpty(raw) ? new JSONArray() : new JSONArray(raw);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private static void write(ContentResolver cr, JSONArray arr) {
        Settings.Secure.putString(cr, LoxyKeys.SAVED_THEMES,
                arr.length() == 0 ? null : arr.toString());
    }

    static boolean saveCurrent(ContentResolver cr, String name) {
        JSONArray arr = read(cr);
        // Same name: replace it.
        for (int i = 0; i < arr.length(); i++) {
            JSONObject t = arr.optJSONObject(i);
            if (t != null && name.equals(t.optString("name"))) {
                try {
                    t.put("keys", LoxyThemes.current(cr));
                } catch (JSONException e) {
                    return false;
                }
                write(cr, arr);
                return true;
            }
        }
        if (arr.length() >= MAX_THEMES) return false;
        try {
            arr.put(new JSONObject().put("name", name).put("keys", LoxyThemes.current(cr)));
        } catch (JSONException e) {
            return false;
        }
        write(cr, arr);
        return true;
    }

    private static void overwrite(ContentResolver cr, int index) {
        JSONArray arr = read(cr);
        JSONObject t = arr.optJSONObject(index);
        if (t == null) return;
        try {
            t.put("keys", LoxyThemes.current(cr));
        } catch (JSONException e) {
            return;
        }
        write(cr, arr);
    }

    private static void delete(ContentResolver cr, int index) {
        JSONArray arr = read(cr);
        if (index < 0 || index >= arr.length()) return;
        arr.remove(index);
        write(cr, arr);
    }

    static void apply(ContentResolver cr, int index) {
        JSONObject t = read(cr).optJSONObject(index);
        JSONObject keys = t != null ? t.optJSONObject("keys") : null;
        if (keys != null) LoxyThemes.apply(cr, keys);
    }
}
