/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.home;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceViewHolder;
import androidx.preference.TwoStatePreference;

import com.android.settings.R;
import com.android.settings.SettingsActivity;
import com.android.settingslib.PrimarySwitchPreference;
import com.android.settingslib.widget.FooterPreference;
import com.android.settingslib.widget.GroupSectionDividerMixin;
import com.loxy.common.LoxyColors;
import com.loxy.common.LoxyDesign;
import com.loxy.parca.ParcaAyarSimgesi;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * The rows of every page behind the first one (item 395): no symbols, and the present value under the name in the one
 * colour the page has, the colour of its tile on the first page. A page opened from another keeps that page's colour.
 */
public final class LoxyPageRows {
    /** The top level key whose colour a page has; travels with the intent that opens it. */
    private static final String EXTRA_SUBJECT = "loxy_page_subject";
    private static final String PREFIX = "com.android.settings.";
    /** A summary longer than this explains, it does not tell a value. */
    private static final int LONGEST_VALUE = 44;

    private static final Map<String, String> SUBJECTS = Map.ofEntries(
            Map.entry("network.NetworkDashboardFragment", "top_level_network"),
            Map.entry("network.NetworkProviderSettings", "top_level_network"),
            Map.entry("network.tether.TetherSettings", "top_level_network"),
            Map.entry("connecteddevice.ConnectedDeviceDashboardFragment", "top_level_connected_devices"),
            Map.entry("applications.AppDashboardFragment", "top_level_apps"),
            Map.entry("notification.ConfigureNotificationSettings", "top_level_notifications"),
            Map.entry("notification.SoundSettings", "top_level_sound"),
            Map.entry("notification.modes.ZenModesListFragment", "top_level_priority_modes"),
            Map.entry("DisplaySettings", "top_level_display"),
            Map.entry("loxy.LoxyWallpaperFragment", "top_level_wallpaper"),
            Map.entry("loxy.LoxyDashboardFragment", "top_level_loxy"),
            Map.entry("deviceinfo.StorageDashboardFragment", "top_level_storage"),
            Map.entry("fuelgauge.batteryusage.PowerUsageSummary", "top_level_battery"),
            Map.entry("security.SecuritySettings", "top_level_security"),
            Map.entry("privacy.PrivacyDashboardFragment", "top_level_privacy"),
            Map.entry("location.LocationSettings", "top_level_location"),
            Map.entry("accounts.AccountDashboardFragment", "top_level_accounts"),
            Map.entry("emergency.EmergencyDashboardFragment", "top_level_emergency"),
            Map.entry("accessibility.AccessibilitySettings", "top_level_accessibility"));

    /** Rows that come from a page's own file, with the text they had there (their explanation). */
    private static final WeakHashMap<Preference, String> OWN = new WeakHashMap<>();

    private LoxyPageRows() {}

    /** Remembers the rows of [group] as the page's own; called before anything fills in their values. */
    public static void own(@Nullable PreferenceGroup group) {
        if (group == null) return;
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference p = group.getPreference(i);
            CharSequence words = p.getSummaryProvider() == null ? p.getSummary() : null;
            if (!OWN.containsKey(p)) OWN.put(p, words == null ? "" : words.toString());
            if (p instanceof PreferenceGroup) own((PreferenceGroup) p);
        }
    }

    /** Gives the page that [intent] opens the colour of its subject, or that of the page [from]. */
    public static void pass(Context from, Intent intent, @Nullable String fragment) {
        String subject = subject(fragment);
        if (subject == null) {
            Activity a = activity(from);
            subject = a == null ? null : subject(a);
        }
        if (subject != null) intent.putExtra(EXTRA_SUBJECT, subject);
    }

    /** The colour of the values on the page [f]; null = they stay grey (red would say that something is wrong). */
    @Nullable
    public static Integer color(Fragment f) {
        Context c = f.getContext();
        if (c == null) return null;
        String subject = subject(f.getClass().getName());
        if (subject == null && f.getActivity() != null) subject = subject(f.getActivity());
        int[] own = f instanceof PreferenceFragmentCompat
                ? LoxyPagePlan.color(((PreferenceFragmentCompat) f).getPreferenceScreen()) : null;
        int[] pair = own != null ? own : subject == null ? LoxyColors.BLUE : ParcaAyarSimgesi.renk(subject);
        if (pair == LoxyColors.RED || pair == LoxyColors.GRAY) return null;
        return LoxyColors.words(pair, LoxyDesign.theme(c) != LoxyDesign.THEME_LIGHT);
    }

    /** Dresses the row [p] after it was bound to [holder]. */
    public static void dress(PreferenceViewHolder holder, @Nullable Preference p, @Nullable Integer color) {
        if (p == null || LoxyHomeRow.of(holder) != null || p instanceof PreferenceCategory
                || p instanceof GroupSectionDividerMixin || p instanceof FooterPreference) {
            return;
        }
        String own = OWN.get(p);
        String key = p.getKey();
        boolean tile = key != null && key.startsWith("dashboard_tile_pref_");
        if (own != null || tile) {
            View frame = holder.findViewById(androidx.preference.R.id.icon_frame);
            if (frame == null) frame = holder.findViewById(android.R.id.icon_frame);
            if (frame != null) frame.setVisibility(View.GONE);
        }
        value(holder, p, own, color);
    }

    private static void value(PreferenceViewHolder holder, Preference p, @Nullable String own, @Nullable Integer color) {
        if (!(holder.findViewById(android.R.id.summary) instanceof TextView)) return;
        TextView t = (TextView) holder.findViewById(android.R.id.summary);
        Painted before = t.getTag(R.id.loxy_row) instanceof Painted ? (Painted) t.getTag(R.id.loxy_row) : null;
        if (before != null) {
            // the view served another row; what a row set itself since then stays
            if (t.getCurrentTextColor() == before.mine) t.setTextColor(before.was);
            t.setTag(R.id.loxy_row, null);
        }
        if (color == null || !p.isEnabled() || !isValue(t.getContext(), p, own)) return;
        // a warning keeps its own colour
        if (t.getCurrentTextColor() != grey(t)) return;
        t.setTag(R.id.loxy_row, new Painted(t.getTextColors(), color));
        t.setTextColor(color);
    }

    private static int grey(TextView t) {
        int[] state = t.getDrawableState();
        android.content.res.TypedArray a = t.getContext().obtainStyledAttributes(
                new int[] {android.R.attr.textColorSecondary});
        ColorStateList c = a.getColorStateList(0);
        a.recycle();
        return c == null ? 0 : c.getColorForState(state, c.getDefaultColor());
    }

    /** Whether what stands under the name tells how it is now, not what it is for. */
    private static boolean isValue(Context c, Preference p, @Nullable String own) {
        if (p instanceof TwoStatePreference || p instanceof PrimarySwitchPreference) return false;
        CharSequence s = p.getSummary();
        if (TextUtils.isEmpty(s) || s.length() > LONGEST_VALUE) return false;
        String words = s.toString().trim();
        if (words.isEmpty() || words.equals(own) || words.endsWith(".") || words.indexOf('\n') >= 0) return false;
        return !words.equalsIgnoreCase(c.getString(R.string.switch_off_text))
                && !words.equalsIgnoreCase(c.getString(R.string.gesture_setting_off));
    }

    @Nullable
    private static String subject(Activity a) {
        Intent i = a.getIntent();
        if (i == null) return null;
        String s = i.getStringExtra(EXTRA_SUBJECT);
        return s != null ? s : subject(i.getStringExtra(SettingsActivity.EXTRA_SHOW_FRAGMENT));
    }

    @Nullable
    private static String subject(@Nullable String fragment) {
        return fragment == null || !fragment.startsWith(PREFIX) ? null : SUBJECTS.get(fragment.substring(PREFIX.length()));
    }

    @Nullable
    private static Activity activity(Context c) {
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) return (Activity) c;
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    private static final class Painted {
        final ColorStateList was;
        final int mine;

        Painted(ColorStateList was, int mine) {
            this.was = was;
            this.mine = mine;
        }
    }
}
