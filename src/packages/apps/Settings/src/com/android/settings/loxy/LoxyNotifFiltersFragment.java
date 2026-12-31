/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.content.Context;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.loxy.common.LoxyKeys;
import com.loxy.parca.ParcaSoru;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * NotiStar keyword filters: loxy_notif_filters = [{"kw": "...", "action": "hide"|"highlight"}].
 * LoxyServices applies them to posted notifications (title and text, case-insensitive). This
 * page only edits the list: add, change, delete.
 */
public class LoxyNotifFiltersFragment extends SettingsPreferenceFragment {
    private static final String TAG = "LoxyNotifFilters";
    static final String HIDE = "hide";
    static final String HIGHLIGHT = "highlight";
    private static final int MAX_KEYWORD = 60;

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
        preview.setPage("loxy_page_notifications");
        screen.addPreference(preview);

        Preference add = new Preference(ctx);
        add.setKey("loxy_filter_add");
        add.setTitle(R.string.loxy_gl_filter_add);
        add.setSummary(R.string.loxy_gl_filter_add_summary);
        add.setIcon(R.drawable.ic_add_24dp);
        add.setOnPreferenceClickListener(p -> {
            edit(-1, null);
            return true;
        });
        screen.addPreference(add);

        mList = new PreferenceCategory(ctx);
        mList.setTitle(R.string.loxy_gl_filter_group);
        screen.addPreference(mList);
        rebuild();
    }

    private void rebuild() {
        Context ctx = getPrefContext();
        mList.removeAll();
        JSONArray arr = read(ctx.getContentResolver());
        if (arr.length() == 0) {
            Preference empty = new Preference(ctx);
            empty.setSelectable(false);
            empty.setTitle(R.string.loxy_gl_filter_empty);
            empty.setSummary(R.string.loxy_gl_filter_empty_summary);
            mList.addPreference(empty);
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            final int index = i;
            Preference p = new Preference(ctx);
            p.setKey("loxy_filter_" + i);
            p.setTitle(o.optString("kw"));
            p.setSummary(HIGHLIGHT.equals(o.optString("action"))
                    ? R.string.loxy_gl_filter_highlight : R.string.loxy_gl_filter_hide);
            p.setOnPreferenceClickListener(x -> {
                edit(index, o);
                return true;
            });
            mList.addPreference(p);
        }
    }

    /** Add (index -1) or change / delete one filter. */
    private void edit(int index, JSONObject current) {
        ContentResolver cr = getPrefContext().getContentResolver();
        ParcaSoru ask = new ParcaSoru(getPrefContext(),
                getString(index < 0 ? R.string.loxy_gl_filter_add : R.string.loxy_gl_filter_edit))
                .text(getString(R.string.loxy_gl_filter_keyword), current != null ? current.optString("kw") : null,
                        MAX_KEYWORD, getString(R.string.loxy_gl_filter_keyword_error))
                .choice(current != null && HIGHLIGHT.equals(current.optString("action")) ? 1 : 0,
                        getString(R.string.loxy_gl_filter_hide), getString(R.string.loxy_gl_filter_highlight));
        if (index >= 0) {
            ask.remove(getString(R.string.loxy_gl_delete), () -> {
                remove(cr, index);
                rebuild();
            });
        }
        ask.show(getString(R.string.loxy_gl_save), (text, choice) -> {
            put(cr, index, text, choice == 1 ? HIGHLIGHT : HIDE);
            rebuild();
        });
    }

    static JSONArray read(ContentResolver cr) {
        String raw = Settings.Secure.getString(cr, LoxyKeys.NOTIF_FILTERS);
        try {
            return TextUtils.isEmpty(raw) ? new JSONArray() : new JSONArray(raw);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private static void put(ContentResolver cr, int index, String kw, String action) {
        JSONArray arr = read(cr);
        try {
            JSONObject o = new JSONObject().put("kw", kw).put("action", action);
            if (index >= 0 && index < arr.length()) arr.put(index, o); else arr.put(o);
        } catch (JSONException e) {
            Log.w(TAG, "filters json", e);
            return;
        }
        Settings.Secure.putString(cr, LoxyKeys.NOTIF_FILTERS, arr.toString());
    }

    private static void remove(ContentResolver cr, int index) {
        JSONArray arr = read(cr);
        if (index < 0 || index >= arr.length()) return;
        arr.remove(index);
        Settings.Secure.putString(cr, LoxyKeys.NOTIF_FILTERS,
                arr.length() == 0 ? null : arr.toString());
    }
}
