/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.taskbar;

import android.content.Context;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;

import com.android.launcher3.R;
import com.android.launcher3.loxy.LoxyLauncherSettings;

/**
 * Loxy: glyph sets of the 3-button navigation bar (loxy_nav_buttons). Only the drawables change;
 * the buttons keep their AOSP content descriptions, tint (dark intensity) and ripple. Every glyph
 * is a white vector on the AOSP 20dp grid so the ImageView tint recolours it like the stock icons.
 *
 * <ul>
 *   <li>aosp: AOSP glyphs (default)</li>
 *   <li>loxy: rounded line glyphs (chevron, squircle, two stacked lines)</li>
 *   <li>dots: three dots of different sizes</li>
 *   <li>lines: three short strokes</li>
 * </ul>
 */
public final class LoxyNavStyle {

    private LoxyNavStyle() { }

    /** Back glyph; the layoutters wrap it in the AOSP RotateDrawable (IME dismiss). */
    @DrawableRes
    public static int backGlyph(@NonNull Context context) {
        switch (style(context)) {
            case LoxyLauncherSettings.NAV_BUTTONS_LOXY:
                return R.drawable.loxy_nav_back_loxy;
            case LoxyLauncherSettings.NAV_BUTTONS_DOTS:
                return R.drawable.loxy_nav_back_dots;
            case LoxyLauncherSettings.NAV_BUTTONS_LINES:
                return R.drawable.loxy_nav_back_lines;
            default:
                return R.drawable.ic_sysbar_back;
        }
    }

    @DrawableRes
    public static int homeGlyph(@NonNull Context context) {
        switch (style(context)) {
            case LoxyLauncherSettings.NAV_BUTTONS_LOXY:
                return R.drawable.loxy_nav_home_loxy;
            case LoxyLauncherSettings.NAV_BUTTONS_DOTS:
                return R.drawable.loxy_nav_home_dots;
            case LoxyLauncherSettings.NAV_BUTTONS_LINES:
                return R.drawable.loxy_nav_home_lines;
            default:
                return R.drawable.ic_sysbar_home;
        }
    }

    @DrawableRes
    public static int recentsGlyph(@NonNull Context context) {
        switch (style(context)) {
            case LoxyLauncherSettings.NAV_BUTTONS_LOXY:
                return R.drawable.loxy_nav_recent_loxy;
            case LoxyLauncherSettings.NAV_BUTTONS_DOTS:
                return R.drawable.loxy_nav_recent_dots;
            case LoxyLauncherSettings.NAV_BUTTONS_LINES:
                return R.drawable.loxy_nav_recent_lines;
            default:
                return R.drawable.ic_sysbar_recent;
        }
    }

    @NonNull
    private static String style(@NonNull Context context) {
        try {
            return LoxyLauncherSettings.get(context).getNavButtons();
        } catch (RuntimeException e) {
            // Never let a settings problem take the navigation buttons down.
            return LoxyLauncherSettings.NAV_BUTTONS_AOSP;
        }
    }
}
