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
    public static final int STYLE_GLASS = 1;
    public static final int STYLE_DARK = 2;
    public static final int STYLE_LIGHT = 3;
    public static final int STYLE_AMOLED = 4;
    public static final int STYLE_ACCENT = 5;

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

    // ------------------------------------------------------------------ colours
    /** Pressed functional key = card pressed mixed with this much primary text colour. */
    public static final float FUNCTIONAL_PRESSED_TEXT_MIX = 0.10f;
    /** Pressed accent (action key in the accent theme) keeps this alpha. */
    public static final float ACCENT_PRESSED_ALPHA = 0.78f;
    /** AMOLED: pure black background, extra dark card keys. */
    public static final int AMOLED_BG = LoxyDesign.BG[LoxyDesign.THEME_EXTRA_DARK];
    // Item 244a: the letter keys were pure black on black (invisible) while only the function keys showed as
    // grey boxes. Now every key is visible and one family: letters a lighter tone, function keys a darker one
    // (as on Apple's dark keyboard), all over the true-black background.
    public static final int AMOLED_KEY = 0x2EFFFFFF;
    public static final int AMOLED_KEY_PRESSED = 0x57FFFFFF;
    public static final int AMOLED_FUNCTIONAL = 0x17FFFFFF;
    public static final int AMOLED_FUNCTIONAL_PRESSED = 0x3DFFFFFF;
    /** Glass: dark card keys at ~70 % alpha with a 1 px light edge. */
    public static final float GLASS_KEY_ALPHA = 0.70f;
    public static final float GLASS_KEY_PRESSED_ALPHA = 0.85f;
    public static final int GLASS_EDGE_COLOR = 0x33FFFFFF;
    public static final float GLASS_EDGE_WIDTH_PX = 1f;

    // ------------------------------------------------------------------ typing effects
    /** Alpha (0..255) applied to the accent for the pop key cap. */
    public static final int POP_FILL_ALPHA = 0x40;
    /** Extra scale of the pop cap at full press (1 + gain). */
    public static final float POP_SCALE_GAIN = 0.14f;
    /** Press feedback spring (LTD). */
    public static final float[] POP_PRESS_SPRING = LoxyDesign.SPRING_PRESS;
    /** Release settles on the LTD baseline spring. */
    public static final float[] POP_RELEASE_SPRING = LoxyDesign.SPRING;

    /** Ripple radius relative to max(key width, key height). */
    public static final float RIPPLE_RADIUS_FACTOR = 0.9f;
    public static final float RIPPLE_STROKE_DP = 2f;
    public static final int RIPPLE_ALPHA = 0xB3;
    /** Effect fades are (near) critically damped springs, no durations. */
    public static final float[] RIPPLE_SPRING = {140f, 1.0f};

    public static final int PARTICLE_COUNT = 7;
    /** Particle count when quality tier >= 2 (weak GPU). */
    public static final int PARTICLE_COUNT_LOW = 3;
    public static final float PARTICLE_RADIUS_DP = 2.5f;
    /** Travel distance relative to max(key width, key height). */
    public static final float PARTICLE_DISTANCE_FACTOR = 0.75f;
    public static final int PARTICLE_ALPHA = 0xE6;
    public static final float[] PARTICLE_SPRING = {110f, 0.9f};

    /** Spring progress at which ripple/particle effects are considered finished. */
    public static final float EFFECT_FINISH = 0.97f;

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
