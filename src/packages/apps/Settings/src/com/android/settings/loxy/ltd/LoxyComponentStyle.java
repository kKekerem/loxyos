/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;

import com.android.settings.R;
import com.google.android.material.slider.Slider;
import com.loxy.common.LoxyKeys;

/**
 * Loxy component variants applied to the STOCK Material components (LOXY_TASARIM_DILI.md §6).
 * Switches are the system switch (android.widget.Switch drawn by LoxySwitch, item 273); its style is chosen
 * here and mirrored into properties ({@link #syncSwitchProps}). Sliders stay Material
 * {@link Slider} (inside SettingsLib's SliderPreference); every look but Android's own is drawn over them by
 * {@link LoxySliderLook}, the framework's slider.
 */
public final class LoxyComponentStyle {
    private LoxyComponentStyle() {}

    /** The approved Stüdyo slider (kaydırıcı v3) drawn over Material's Slider (LoxySliderLook); the default. */
    public static final String SLIDER_STYLE_LOXY = "loxy";

    // ---------------------------------------------------------------- activity theme
    /**
     * Applies the runtime theme overlays before any view is inflated: the switch variant
     * ("Hap" repoints ?attr/expressiveSwitchStyle). Extra dark needs nothing here: the system
     * colour palette itself is black / white / accent then (ThemeOverlayHelper).
     */
    public static void applyTheme(Activity activity) {
        // Switches: nothing to theme any more (the system switch reads its style from properties).
    }

    /**
     * The Loxy UI switch choice (Secure) into the properties every process' switch reads; LoxyServices does the
     * same when the setting changes elsewhere. Settings writes them at once so its preview is right immediately.
     */
    public static void syncSwitchProps(ContentResolver cr) {
        try {
            String style = switchStyle(cr);
            String prop = "etiketli".equals(style) || "cerceveli".equals(style) || "aosp".equals(style) ? style : "";
            String color = "vurgu".equals(LoxyKeys.getString(cr, LoxyKeys.SWITCH_COLOR, "yesil")) ? "vurgu" : "";
            if (!prop.equals(android.os.SystemProperties.get("persist.loxy.anahtar", ""))) {
                android.os.SystemProperties.set("persist.loxy.anahtar", prop);
            }
            if (!color.equals(android.os.SystemProperties.get("persist.loxy.anahtar_renk", ""))) {
                android.os.SystemProperties.set("persist.loxy.anahtar_renk", color);
            }
        } catch (RuntimeException e) {
            // properties not writable: the switches keep their style
        }
    }

    public static String switchStyle(ContentResolver cr) {
        return LoxyKeys.getString(cr, LoxyKeys.SWITCH_STYLE, "standart");
    }

    public static String sliderStyle(ContentResolver cr) {
        return LoxyKeys.getString(cr, LoxyKeys.SLIDER_STYLE, SLIDER_STYLE_LOXY);
    }

    // ---------------------------------------------------------------- slider
    /**
     * The expressive Material 3 sizes SettingsLib's SliderPreference applies to its Slider,
     * for a Slider that is not inside a SliderPreference (the Loxy UI preview).
     */
    public static void applyExpressive(Context ctx, Slider slider) {
        android.content.res.Resources res = ctx.getResources();
        // The dimens belong to SettingsLibSliderPreference: Settings' own R does not carry
        // library resources (resource processor), so use the library's R class.
        slider.setTrackHeight(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_track_height));
        slider.setTrackInsideCornerSize(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_track_inside_corner_size));
        slider.setTrackStopIndicatorSize(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_track_stop_indicator_size));
        slider.setThumbWidth(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_thumb_width));
        slider.setThumbHeight(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_thumb_height));
        slider.setThumbElevation(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_thumb_elevation));
        slider.setThumbStrokeWidth(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_thumb_stroke_width));
        slider.setThumbTrackGapSize(res.getDimensionPixelSize(
                com.android.settingslib.widget.preference.slider.R.dimen.settingslib_expressive_slider_thumb_track_gap_size));
        slider.setLabelBehavior(com.google.android.material.slider.LabelFormatter.LABEL_GONE);
    }
}
