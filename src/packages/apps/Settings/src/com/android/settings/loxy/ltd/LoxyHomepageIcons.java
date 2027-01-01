/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ShapeDrawable;

import com.android.settings.loxy.home.LoxyHomeRow;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;

/**
 * Loxy Tasarım Dili Settings icons (loxy_settings_icon_tint). Always
 * no background at all, only the coloured glyph (user decision 10 Nov). The choices strip the coloured backgrounds
 * (LayerDrawable, AdaptiveIconDrawable, InsetDrawable) and tint the bare glyph: one colour per
 * settings category ("category", default), the accent, black / white ("mono") or grey; "aosp"
 * keeps the stock icons with their backgrounds.
 */
public final class LoxyHomepageIcons {
    private LoxyHomepageIcons() {}

    /** Default of loxy_settings_icon_tint: every page's symbol in its own colour (the board the user chose, 23 Dec). */
    public static final String DEFAULT_MODE = "category";

    /** Current choice; the homepage re-binds its icons when it changes. */
    public static String mode(Context context) {
        try {
            return LoxyKeys.getString(context.getContentResolver(),
                    LoxyKeys.SETTINGS_ICON_TINT, DEFAULT_MODE);
        } catch (RuntimeException e) {
            return DEFAULT_MODE;
        }
    }

    public static Drawable restyle(Context context, Drawable icon) {
        return restyle(context, icon, null);
    }

    public static Drawable restyle(Context context, Drawable icon, String key) {
        if (icon == null || context == null) return icon;
        try {
            String mode = mode(context);
            if ("aosp".equals(mode)) return icon;
            Drawable glyph = extractForegroundGlyph(icon);
            if (glyph == null) glyph = icon;

            Drawable.ConstantState cs = glyph.getConstantState();
            Drawable clean = (cs != null
                    ? cs.newDrawable(context.getResources()) : glyph).mutate();

            clean.setTintList(ColorStateList.valueOf(tint(context, mode, key)));
            return clean;
        } catch (RuntimeException e) {
            return icon;
        }
    }

    /** The one colour a page's symbol has in [mode]. */
    public static int tint(Context context, String mode, String key) {
        switch (mode) {
            case "gray":
                return LoxyDesign.icon(context);
            case "accent":
                return LoxyDesign.accent(context);
            case "mono":
                return LoxyDesign.textPrimary(context);
            default:
                return LoxyHomeRow.color(context, key);
        }
    }

    private static Drawable extractForegroundGlyph(Drawable d) {
        int guard = 0;
        Drawable cur = d;
        while (cur != null && guard++ < 8) {
            if (cur instanceof AdaptiveIconDrawable) {
                Drawable fg = ((AdaptiveIconDrawable) cur).getForeground();
                if (fg != null) {
                    cur = fg;
                    continue;
                }
                break;
            }
            if (cur instanceof LayerDrawable) {
                LayerDrawable ld = (LayerDrawable) cur;
                int n = ld.getNumberOfLayers();
                if (n == 1 && ld.getDrawable(0) != null) {
                    cur = ld.getDrawable(0);
                    continue;
                }
                if (n >= 2) {
                    Drawable last = ld.getDrawable(n - 1);
                    if (last != null) {
                        cur = last;
                        continue;
                    }
                }
                break;
            }
            if (cur instanceof InsetDrawable) {
                Drawable inner = ((InsetDrawable) cur).getDrawable();
                if (inner != null) {
                    cur = inner;
                    continue;
                }
                break;
            }
            if (cur instanceof DrawableWrapper) {
                Drawable inner = ((DrawableWrapper) cur).getDrawable();
                if (inner != null) {
                    cur = inner;
                    continue;
                }
                break;
            }
            break;
        }
        return cur;
    }
}
