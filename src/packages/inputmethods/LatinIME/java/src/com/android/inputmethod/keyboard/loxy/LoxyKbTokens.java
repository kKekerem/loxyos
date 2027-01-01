/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.inputmethod.keyboard.loxy;

import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxySquircle;

/**
 * The single holder for every Loxy keyboard design value. Colours, radii and springs come from
 * the Loxy Design Language ({@link LoxyDesign}, spec LOXY_TASARIM_DILI.md); keyboard specific
 * sizes (gaps, effect sizes) live here. Nothing else in the keyboard hard-codes a Loxy look.
 */
public final class LoxyKbTokens {
    private LoxyKbTokens() {}

    // ------------------------------------------------------------------ theme style ids
    // Must match the "loxyKeyboardStyle" items in res/values/themes-loxy.xml.
    public static final int STYLE_NONE = 0;
    public static final int STYLE_DARK = 2;
    public static final int STYLE_LIGHT = 3;

    // ------------------------------------------------------------------ key geometry
    /** Key corners: G2 squircle, LTD radius "s" at least. */
    public static final float KEY_RADIUS_DP = LoxyDesign.RADIUS_S;
    /**
     * Item 244a (15 Dec): a fixed 12 dp corner on a 38 x 54 dp key read as a box ("kare"). The corner now
     * follows the key: 42 % of its short side (a soft pebble; never a rectangle, never a circular arc).
     */
    public static final float KEY_ROUNDNESS = 0.42f;
    public static final float KEY_SQUIRCLE_N = LoxySquircle.N_CARD;
    /** Visible gap between two keys (horizontal and vertical). */
    public static final float KEY_GAP_DP = 6f;
    /** Intrinsic size reported for keys that keep their aspect ratio (action popups). */
    public static final float KEY_INTRINSIC_DP = 48f;
    /** Key preview popup corners, LTD radius "m". */
    public static final float PREVIEW_RADIUS_DP = LoxyDesign.RADIUS_M;
    /** More-keys panel corners, LTD radius "m". */
    public static final float PANEL_RADIUS_DP = LoxyDesign.RADIUS_M;

    // ------------------------------------------------------------------ gesture trail
    /** Glow width relative to the trail core width. */
    public static final float TRAIL_GLOW_WIDTH_FACTOR = 2.4f;
    /** Glow alpha relative to the core alpha (0..255). */
    public static final int TRAIL_GLOW_ALPHA = 0x40;
    /** Spring that drives the trail fade (analytic step response, no durations). */
    public static final float[] TRAIL_FADE_SPRING = {90f, 0.85f};

    // ------------------------------------------------------------------ animated emoji
    /** Size of the animated emoji relative to min(key width, key height). */
    public static final float EMOJI_SIZE_RATIO = 0.86f;
    /** Asset folder of the bundled Noto animated emoji. */
    public static final String EMOJI_ASSET_DIR = "loxy_emoji";
}
