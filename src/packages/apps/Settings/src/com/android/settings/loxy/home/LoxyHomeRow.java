/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.home;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;
import com.android.settings.loxy.ltd.LoxyHomepageIcons;
import com.loxy.common.LoxyColors;
import com.loxy.common.LoxyDesign;
import com.loxy.parca.ParcaIkonKutusu;
import com.loxy.parca.ParcaSatir;
import com.loxy.parca.ParcaSembol;

/**
 * A row of the first page of Settings (item 353.1): the Stüdyo's list row in the card the list draws. A bare symbol in
 * the colour of its subject, the name, an arrow; what the page holds is told to screen readers, not written small under
 * every name.
 */
public final class LoxyHomeRow {
    private static final String ACCOUNTS = "top_level_account_category";

    private LoxyHomeRow() {}

    /** The row in [holder], or null when this layout has none. */
    @Nullable
    public static ParcaSatir of(PreferenceViewHolder holder) {
        android.view.View v = holder.findViewById(R.id.loxy_row);
        return v instanceof ParcaSatir ? (ParcaSatir) v : null;
    }

    /** Puts [p] on its row. */
    public static void bind(ParcaSatir row, PreferenceViewHolder holder, Preference p, boolean icon, int alert) {
        CharSequence title = p.getTitle();
        row.kartta(true);
        row.baslik(title == null ? "" : title.toString());
        row.setAlpha(p.isEnabled() ? 1f : 0.38f);
        icon(row, p, icon);
        alert(row, alert);
        CharSequence summary = p.getSummary();
        holder.itemView.setContentDescription(TextUtils.isEmpty(summary) ? title : title + ", " + summary);
    }

    /** The number of things waiting behind the row, or the arrow. */
    public static void alert(ParcaSatir row, int n) {
        if (n > 0) {
            row.rozet(n);
        } else {
            row.aksesuar(ParcaSatir.Aksesuar.OK);
        }
    }

    public static void icon(ParcaSatir row, Preference p, boolean show) {
        row.simge(null);
        row.kutu(null);
        if (!show) return;
        Context c = row.getContext();
        String mode = LoxyHomepageIcons.mode(c);
        int symbol = "aosp".equals(mode) ? 0 : symbol(p.getKey());
        if (symbol != 0) {
            int tint = LoxyHomepageIcons.tint(c, mode, p.getKey());
            row.kutu(new ParcaIkonKutusu(symbol, new int[] {tint, tint}).setStil(ParcaIkonKutusu.Stil.YALIN));
            return;
        }
        Drawable d = p.getIcon();
        if (d == null) return;
        // the picture of an account is a photo, not a glyph to colour
        boolean photo = p.getParent() != null && ACCOUNTS.equals(p.getParent().getKey());
        row.simge(photo ? d : LoxyHomepageIcons.restyle(c, d, p.getKey()));
    }

    /** The symbol of a page of Android's own or of Loxy's; 0 = the page of another app, it brings its icon. */
    private static int symbol(String key) {
        if (key == null) return 0;
        switch (key) {
            case "top_level_network": return ParcaSembol.WIFI;
            case "top_level_connected_devices": return ParcaSembol.BAGLI_CIHAZLAR;
            case "top_level_apps": return ParcaSembol.IZGARA;
            case "top_level_notifications": return ParcaSembol.ZIL;
            case "top_level_sound": return ParcaSembol.HOPARLOR_2;
            case "top_level_priority_modes": return ParcaSembol.AY;
            case "top_level_display": return ParcaSembol.GUNES;
            case "top_level_wallpaper": return ParcaSembol.FOTO;
            case "top_level_loxy": return ParcaSembol.FIRCA;
            case "top_level_storage": return ParcaSembol.DEPOLAMA;
            case "top_level_battery": return ParcaSembol.PIL;
            case "top_level_system": return ParcaSembol.AYARLAR;
            case "top_level_about_device": return ParcaSembol.HAKKINDA;
            case "top_level_safety_center": return ParcaSembol.KALKAN;
            case "top_level_security": return ParcaSembol.KILIT;
            case "top_level_privacy": return ParcaSembol.GIZLILIK;
            case "top_level_location": return ParcaSembol.KONUM;
            case "top_level_accounts": return ParcaSembol.KISILER;
            case "top_level_accounts_and_backup": return ParcaSembol.KISILER;
            case "top_level_supervision": return ParcaSembol.AILE;
            case "top_level_emergency": return ParcaSembol.UYARI;
            case "top_level_accessibility": return ParcaSembol.ERISILEBILIRLIK;
            case "top_level_support": return ParcaSembol.BILGI;
            default: return 0;
        }
    }

    /** The colour of a page's subject, the same as on its tile. */
    public static int color(Context c, @Nullable String key) {
        return LoxyColors.pick(pair(key), LoxyDesign.theme(c) != LoxyDesign.THEME_LIGHT);
    }

    private static int[] pair(@Nullable String key) {
        if (key == null) return LoxyColors.GRAY;
        switch (key) {
            case "top_level_network":
            case "top_level_apps":
            case "top_level_location":
            case "top_level_privacy":
            case "top_level_support":
                return LoxyColors.BLUE;
            case "top_level_connected_devices":
            case "top_level_wallpaper":
                return LoxyColors.CYAN;
            case "top_level_notifications":
            case "top_level_emergency":
                return LoxyColors.RED;
            case "top_level_sound":
                return LoxyColors.PINK;
            case "top_level_display":
            case "top_level_supervision":
                return LoxyColors.ORANGE;
            case "top_level_priority_modes":
            case "top_level_loxy":
            case "top_level_accessibility":
                return LoxyColors.INDIGO;
            case "top_level_loxy_ai":
            case "top_level_communal":
                return LoxyColors.PURPLE;
            case "top_level_storage":
                return LoxyColors.TEAL;
            case "top_level_battery":
            case "top_level_safety_center":
            case "top_level_security":
            case "top_level_accounts":
            case "top_level_accounts_and_backup":
                return LoxyColors.GREEN;
            default:
                return LoxyColors.GRAY;
        }
    }
}
