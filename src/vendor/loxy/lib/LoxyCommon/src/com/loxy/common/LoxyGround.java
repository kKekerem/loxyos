/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.common;

import android.content.ContentResolver;
import android.graphics.Color;
import android.provider.Settings;
import android.text.TextUtils;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * What lies behind the pulled down panel and behind the app drawer (item 340.7a): one of the three kinds of the system's
 * glass or none, a colour of its own, and how much of the screen behind shows through. The panel, the launcher and the
 * picture in Settings all read it here, so they cannot differ.
 */
public final class LoxyGround {
    /** {@code loxy_ground_shade}, {@code loxy_ground_drawer}: the kind, 0..3. */
    public static final String PREFIX = "loxy_ground_";
    public static final String COLOR = "_color";
    /** Percent that shows through: of glass, and of a ground without glass (each keeps its own). */
    public static final String THROUGH = "_through";
    public static final String THROUGH_SOLID = "_through_solid";

    public static final int NONE = 0;
    public static final int CLEAR = 1;
    public static final int LIGHT = 2;
    public static final int HEAVY = 3;

    public static final int THROUGH_SOLID_DEFAULT = 0;

    /**
     * What the user has not chosen (item 382). The panel is full of glass itself, and glass on a ground that is already
     * frosted shows nothing: light glass behind it leaves the wallpaper to be bent and frosted by the tiles and cards.
     * The drawer holds icons and names only; they read best on the heavy one.
     */
    public static int kindDefault(String surface) {
        return LoxyMaterial.SHADE.equals(surface) ? LIGHT : HEAVY;
    }

    /** Percent that shows through a glass ground when nothing is chosen. */
    public static int throughDefault(String surface) {
        return LoxyMaterial.SHADE.equals(surface) ? 55 : 65;
    }

    /** Item 45 (user: "çok hafif %5 felan vurgu rengi"): the accent in a ground that has no colour of its own. */
    private static final float ACCENT_WASH = 0.05f;

    /** Where the values come from: the phone's settings, or a choice that is being tried. */
    public interface Values {
        String get(String key);
    }

    /** One of {@link #NONE}, {@link #CLEAR}, {@link #LIGHT}, {@link #HEAVY}. */
    public final int kind;
    /** 0..1, how much of the ground's colour lies over what is behind. */
    public final float cover;
    /** "" = the phone's own ground, otherwise a colour value (LoxyIconColors). */
    public final String color;

    private LoxyGround(int kind, float cover, String color) {
        this.kind = kind;
        this.cover = cover;
        this.color = color;
    }

    /** [surface]: {@link LoxyMaterial#SHADE} or {@link LoxyMaterial#DRAWER}. */
    public static LoxyGround read(Values v, String surface) {
        int kind = number(v, PREFIX + surface, kindDefault(surface), HEAVY);
        int through = kind == NONE ? number(v, PREFIX + surface + THROUGH_SOLID, THROUGH_SOLID_DEFAULT, 100)
                : number(v, PREFIX + surface + THROUGH, throughDefault(surface), 100);
        String color = v.get(PREFIX + surface + COLOR);
        return new LoxyGround(kind, 1f - through / 100f, color == null ? "" : color.trim());
    }

    public static LoxyGround read(ContentResolver cr, String surface) {
        return read(key -> LoxyKeys.getString(cr, key, ""), surface);
    }

    /** Nothing behind it can be seen. */
    public boolean isOpaque() {
        return kind == NONE && cover >= 0.995f;
    }

    /**
     * The ground's colour without its transparency. [own] = {@link #color} resolved, 0 without one; [plain] = the phone's
     * own ground. A colour of the user's is kept as far from the text on it (white in the dark theme, black in the light
     * one) as reading needs; the more shows through, the less the colour decides that.
     */
    public int paint(int own, int plain, int accent, boolean dark) {
        if (own == 0) return cover >= 0.995f ? plain | 0xFF000000 : LoxyColors.mix(plain | 0xFF000000, accent | 0xFF000000, ACCENT_WASH);
        int c = own | 0xFF000000;
        float weight = Math.max(0f, Math.min(1f, (cover - 0.3f) / 0.5f));
        float limit = dark ? 1f - weight * (1f - DARK_LIMIT) : weight * LIGHT_LIMIT;
        int to = dark ? 0xFF000000 : 0xFFFFFFFF;
        for (int i = 1; i <= 20; i++) {
            float l = Color.luminance(c);
            if (dark ? l <= limit : l >= limit) break;
            c = LoxyColors.mix(own | 0xFF000000, to, i / 20f);
        }
        return c;
    }

    /** The luminance up to which white text has a contrast of 4, and from which on black text has one of 7. */
    private static final float DARK_LIMIT = 0.21f;
    private static final float LIGHT_LIMIT = 0.30f;

    private static int number(Values v, String key, int def, int max) {
        String s = v.get(key);
        if (s == null || s.trim().isEmpty()) return def;
        try {
            return Math.max(0, Math.min(max, Math.round(Float.parseFloat(s.trim()))));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    // ------------------------------------------------------------------ the settings before this one

    private static final String[] OLD = {LoxyKeys.MATERIAL_PREFIX + LoxyMaterial.SHADE,
            LoxyKeys.MATERIAL_PREFIX + LoxyMaterial.DRAWER, LoxyKeys.GLASS_BLUR_RADIUS, LoxyKeys.GLASS_TINT_ALPHA,
            LoxyKeys.TRANSLUCENT_ALPHA};
    private static final String[] SURFACES = {LoxyMaterial.SHADE, LoxyMaterial.DRAWER};

    /** Brings a phone that was set with the older rows (material, density, blur, tint) over to these, once. */
    public static void adopt(ContentResolver cr) {
        boolean any = false;
        for (String key : OLD) any |= !TextUtils.isEmpty(Settings.Secure.getString(cr, key));
        if (!any) return;
        for (String surface : SURFACES) {
            if (!TextUtils.isEmpty(Settings.Secure.getString(cr, PREFIX + surface))) continue;
            String[] now = fromOld(key -> Settings.Secure.getString(cr, key), surface);
            Settings.Secure.putString(cr, PREFIX + surface, now[0]);
            if (now[1] != null) {
                Settings.Secure.putString(cr, PREFIX + surface + ("0".equals(now[0]) ? THROUGH_SOLID : THROUGH), now[1]);
            }
        }
        for (String key : OLD) Settings.Secure.putString(cr, key, null);
    }

    /** The same for a saved theme. */
    static void adopt(JSONObject keys) throws JSONException {
        boolean any = false;
        for (String key : OLD) any |= keys.has(key);
        if (!any) return;
        for (String surface : SURFACES) {
            if (keys.has(PREFIX + surface)) continue;
            String[] now = fromOld(key -> keys.optString(key, null), surface);
            keys.put(PREFIX + surface, now[0]);
            if (now[1] != null) keys.put(PREFIX + surface + ("0".equals(now[0]) ? THROUGH_SOLID : THROUGH), now[1]);
        }
        for (String key : OLD) keys.remove(key);
    }

    /** Kind and percent that shows through (null = the default) of the look the older rows gave. */
    private static String[] fromOld(Values v, String surface) {
        int material = number(v, LoxyKeys.MATERIAL_PREFIX + surface, LoxyMaterial.GLASS, LoxyMaterial.GLASS);
        switch (material) {
            case LoxyMaterial.OPAQUE:
                return new String[] {"0", null};
            case LoxyMaterial.TRANSLUCENT:
                return new String[] {"0", String.valueOf(100 - number(v, LoxyKeys.TRANSLUCENT_ALPHA, 72, 100))};
            case LoxyMaterial.TRANSPARENT:
                return new String[] {"1", "100"};
            default:
                String tint = v.get(LoxyKeys.GLASS_TINT_ALPHA);
                String density = v.get(LoxyKeys.GLASS_LIQUID);
                if (TextUtils.isEmpty(tint) && TextUtils.isEmpty(density)) {
                    return new String[] {String.valueOf(kindDefault(surface)), null};
                }
                float cover = Math.min(1f, number(v, LoxyKeys.GLASS_TINT_ALPHA, 45, 100) / 100f
                        * number(v, LoxyKeys.GLASS_LIQUID, 70, 100) / 70f);
                // the panel used to have a grey veil of 26 % under its colour
                if (LoxyMaterial.SHADE.equals(surface)) cover = 1f - (1f - cover) * (1f - 0.17f);
                return new String[] {"3", String.valueOf(Math.round(100f * (1f - cover)))};
        }
    }
}
