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
import com.loxy.parca.ParcaAyarSimgesi;
import com.loxy.parca.ParcaIkonKutusu;
import com.loxy.parca.ParcaSatir;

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
        int symbol = "aosp".equals(mode) ? ParcaAyarSimgesi.YOK : ParcaAyarSimgesi.sembol(p.getKey());
        if (symbol != ParcaAyarSimgesi.YOK) {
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

    /** The colour of a page's subject, the same as on its tile. */
    public static int color(Context c, @Nullable String key) {
        return LoxyColors.pick(ParcaAyarSimgesi.renk(key), LoxyDesign.theme(c) != LoxyDesign.THEME_LIGHT);
    }
}
