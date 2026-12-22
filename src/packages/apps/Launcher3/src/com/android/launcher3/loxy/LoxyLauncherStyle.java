/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.graphics.Typeface;

import com.loxy.common.LoxyDesign;

/**
 * Launcher specific values of the Loxy Design Language (LTD). Colours, radii, type, spacing and
 * the press / baseline springs come from {@link LoxyDesign}; this class only adds the launcher
 * only amounts (transition amplitudes, grid sizes) and maps LTD tokens onto launcher surfaces so
 * that no other Loxy launcher file hard codes a colour, radius or font.
 */
public final class LoxyLauncherStyle {

    private LoxyLauncherStyle() { }

    // ------------------------------------------------------------------ geometry (G2 squircle)

    /** Superellipse exponent for icon sized shapes (LoxySquircle.N_ICON). */
    public static final float SQUIRCLE_N_ICON = 2.6f; // item 269: near-circle, as the icon mask
    /** Superellipse exponent for cards / widget stacks (LoxySquircle.N_CARD). */
    public static final float SQUIRCLE_N_CARD = 3.0f; // item 269
    /** Corner radius / size ratio of a G2 squircle icon. */
    public static final float ICON_RADIUS_RATIO = 0.5f; // item 269: the whole n 2.6 superellipse, as the mask

    // ------------------------------------------------------------------ app transitions

    /** Variant 3 "depth push": home content scale while an app is in front. */
    public static final float MOTION_DEPTH_HOME_SCALE = 0.80f;
    /** Variant 9 "massive zoom": home content scale while an app is in front. */
    public static final float MOTION_ZOOM_HOME_SCALE = 1.10f;
    /** Variant 9: the app window starts at this scale and zooms down to 1. */
    public static final float MOTION_ZOOM_WINDOW_START_SCALE = 1.32f;
    /** Variant 4: the app window starts at this scale of the screen centre square. */
    public static final float MOTION_MAGNETIC_START_SCALE = 0.14f;
    /** Variant 5: start scale of the rising sheet. */
    public static final float MOTION_SHEET_START_SCALE = 0.94f;
    /** Variant 5: start corner radius as a multiple of the display corner radius. */
    public static final float MOTION_SHEET_RADIUS_FACTOR = 2.2f;
    /** Variant 6: start scale of the sliding panel. */
    public static final float MOTION_SIDE_START_SCALE = 0.92f;
    /** Variant 6: start corner radius as a multiple of the display corner radius. */
    public static final float MOTION_SIDE_RADIUS_FACTOR = 1.6f;
    /** Variant 2: visible share of the spring overshoot (spring overshoot ~7 % -> ~3 %). */
    public static final float MOTION_OVERSHOOT_GAIN = 0.4f;
    /** Variant 7: number of grid columns of the block reveal. */
    public static final int MOTION_GRID_COLUMNS = 6;
    /** Variant 7: block corner radius as a share of the block size. */
    public static final float MOTION_GRID_BLOCK_RADIUS = 0.42f; // item 269: roundish blocks
    /** Variant 7 close: steps the closing window path is quantised into. */
    public static final int MOTION_GRID_CLOSE_STEPS = 14;

    // ------------------------------------------------------------------ press feedback

    /** LTD press feedback: spring to 0.97. */
    public static final float PRESS_SCALE = LoxyDesign.PRESS_SCALE;
    /** Spring of the press (towards {@link #PRESS_SCALE}). */
    public static final float[] PRESS_SPRING = LoxyDesign.SPRING_PRESS;
    /** Spring of the release (back to 1, Madde 24 baseline). */
    public static final float[] RELEASE_SPRING = LoxyDesign.SPRING;

    // ------------------------------------------------------------------ drawer section headers

    /** Section letter: LTD group header type. */
    public static float drawerHeaderTextSp() {
        return LoxyDesign.TYPE_GROUP_HEADER + 2f;
    }

    public static Typeface drawerHeaderTypeface() {
        Typeface base = Typeface.create(LoxyDesign.FONT_FAMILY, Typeface.NORMAL);
        return Typeface.create(base, LoxyDesign.WEIGHT_TITLE, false);
    }

    /** Section letters use the accent (LTD: active / highlighted text). */
    public static int drawerHeaderColor(Context context) {
        return LoxyDesign.accent(context);
    }

    /** Paged drawer indicator colours. */
    public static int pageDotActive(Context context) {
        return LoxyDesign.accent(context);
    }

    public static int pageDotInactive(Context context) {
        return LoxyDesign.textTertiary(context);
    }

    /** Paged drawer: dot size / gap (dp). */
    public static final float PAGE_DOT_DP = 6f;
    public static final float PAGE_DOT_GAP_DP = LoxyDesign.GROUP_HEADER_GAP + 2f;

    // ------------------------------------------------------------------ widget stack (mixer)

    /** Widget stack corner radius (dp): LTD large radius. */
    public static final float WIDGET_STACK_RADIUS_DP = LoxyDesign.RADIUS_L;
    /** Widget stack page indicator: dot size / gap / margin (dp). */
    public static final float WIDGET_STACK_DOT_DP = 4f;
    public static final float WIDGET_STACK_DOT_GAP_DP = 4f;
    public static final float WIDGET_STACK_INDICATOR_MARGIN_DP = LoxyDesign.GROUP_HEADER_GAP;
    /** Widget stack page switch spring (LTD baseline). */
    public static final float[] WIDGET_STACK_SPRING = LoxyDesign.SPRING;
    /** Widget stack auto rotate period. */
    public static final long WIDGET_STACK_ROTATE_MS = 12_000L;

    public static int stackDotActive(Context context) {
        return LoxyDesign.accent(context);
    }

    public static int stackDotInactive(Context context) {
        return LoxyDesign.textTertiary(context);
    }

    /** Mixer picker: selection outline = accent, stroke (dp). */
    public static int mixerPickColor(Context context) {
        return LoxyDesign.accent(context);
    }

    public static final float MIXER_PICK_STROKE_DP = 2f;
}
