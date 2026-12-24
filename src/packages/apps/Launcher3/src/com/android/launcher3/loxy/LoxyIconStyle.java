/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.loxy.common.LoxyColors;

import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyGlassShader;
import com.loxy.common.LoxyIconColors;
import com.loxy.common.LoxyIconTones;
import com.loxy.common.LoxyKeys;

import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Immutable snapshot of the Loxy icon appearance (loxy_icon_mode, the colour roles and the
 * glass parameters of LOXY_SIMGE_VE_ANIMASYON_SARTNAMESI.md §1). Read by
 * {@link LoxyLauncherSettings}; {@link #resolve} turns it into concrete colours for the
 * current palette and light / dark theme.
 */
public final class LoxyIconStyle {

    /** Every key that changes the icon appearance. */
    public static final String[] KEYS = {
            LoxyKeys.ICON_MODE,
            LoxyKeys.ICON_SHADE,
            LoxyKeys.ICON_STRENGTH,
            LoxyKeys.ICON_COLOR_BG,
            LoxyKeys.ICON_COLOR_GLYPH,
            LoxyKeys.ICON_COLOR_DETAIL,
            LoxyKeys.ICON_APP_COLORS,
            LoxyKeys.ICON_GLASS,
            LoxyKeys.ICON_SPECULAR,
            LoxyKeys.ICON_HL_TOP,
            LoxyKeys.ICON_HL_BOTTOM,
            LoxyKeys.ICON_EDGE_DEF,
            LoxyKeys.ICON_REFRACTION,
            LoxyKeys.ICON_REFR_HEIGHT,
            LoxyKeys.ICON_DISPERSION,
            LoxyKeys.ICON_TRANSLUCENCY,
            LoxyKeys.ICON_FROST,
            LoxyKeys.ICON_SHADOW,
            LoxyKeys.ICON_SHADOW_AMT,
            LoxyKeys.ICON_DEPTH,
            LoxyKeys.ICON_LIGHT_ANGLE,
            LoxyKeys.ICON_TILT,
            LoxyKeys.GLASS_LIQUID,
            LoxyKeys.ICON_RECOLOR,
            LoxyKeys.QUALITY_TIER,
    };

    /** Everything at the defaults of the specification. */
    public static final LoxyIconStyle DEFAULT =
            new LoxyIconStyle(new LoxyGlassShader.Params(), null, null, null, null);

    @NonNull
    public final LoxyGlassShader.Params params;
    /** Raw colour roles ("accent1_600" or "#RRGGBB"), null = mode default. */
    @Nullable
    public final String colorBg;
    @Nullable
    public final String colorGlyph;
    @Nullable
    public final String colorDetail;
    /** Raw per-app colours (JSON, Loxy İkon Stüdyosu), null = none. */
    @Nullable
    public final String appColors;

    private LoxyIconStyle(@NonNull LoxyGlassShader.Params params, @Nullable String colorBg,
            @Nullable String colorGlyph, @Nullable String colorDetail,
            @Nullable String appColors) {
        this.params = params;
        this.colorBg = colorBg;
        this.colorGlyph = colorGlyph;
        this.colorDetail = colorDetail;
        this.appColors = appColors;
    }

    @NonNull
    public static LoxyIconStyle read(@NonNull ContentResolver cr) {
        return new LoxyIconStyle(LoxyGlassShader.Params.read(cr),
                role(cr, LoxyKeys.ICON_COLOR_BG),
                role(cr, LoxyKeys.ICON_COLOR_GLYPH),
                role(cr, LoxyKeys.ICON_COLOR_DETAIL),
                role(cr, LoxyKeys.ICON_APP_COLORS));
    }

    @Nullable
    private static String role(ContentResolver cr, String key) {
        try {
            String v = LoxyKeys.getString(cr, key, "").trim();
            return v.isEmpty() ? null : v;
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static boolean isStyleKey(@Nullable String key) {
        if (key == null) {
            return false;
        }
        for (String k : KEYS) {
            if (k.equals(key)) {
                return true;
            }
        }
        return false;
    }

    @NonNull
    public String mode() {
        return params.mode;
    }

    /**
     * True when the Loxy icon renderer replaces the icons. The default mode only needs it for
     * the glass coat or the tilt; when the user picked the AOSP themed icons
     * ({@code aospThemeOn}) the default mode leaves the icons to that theme.
     */
    public boolean isActive(boolean aospThemeOn) {
        if (!LoxyGlassShader.MODE_DEFAULT.equals(params.mode)) {
            return true;
        }
        return !aospThemeOn && (params.glass || params.tiltEffective() > 0f);
    }

    /** True when the icons are drawn live (clear modes sample the wallpaper, tilt moves). */
    public boolean isDrawTime() {
        return params.isClearMode() || params.tiltEffective() > 0f;
    }

    // ------------------------------------------------------------------ colours

    /** Concrete colours of a style for the current palette and theme. */
    public static final class Resolved {
        @NonNull public final LoxyIconStyle style;
        public final boolean night;
        /** Plate / background colour (dark, tinted, duo, trio, pixel). */
        public final int bg;
        /** Glyph colour (tinted, duo, trio, pixel). */
        public final int glyph;
        /** Detail / edge colour (trio). */
        public final int detail;
        /** Clear modes: tint mixed over the blurred wallpaper. */
        public final int clearTint;
        /** Clear modes: share of {@link #clearTint} in the plate, after translucency. */
        public final float clearTintAmount;
        /** Clear modes: the glyph on the wallpaper; dark on a light one, as the names under the icons are. */
        public final int clearInk;

        Resolved(@NonNull LoxyIconStyle style, boolean night, int bg, int glyph, int detail,
                int clearTint, float clearTintAmount, int clearInk) {
            this.style = style;
            this.night = night;
            this.bg = bg;
            this.glyph = glyph;
            this.detail = detail;
            this.clearTint = clearTint;
            this.clearTintAmount = clearTintAmount;
            this.clearInk = clearInk;
        }

        /**
         * Part of the icon cache key: every value baked into the icons. The live (draw time)
         * glass values of the clear / tilt modes are left out on purpose, they apply without
         * rebuilding the cache.
         */
        @NonNull
        public String bakeKey() {
            LoxyGlassShader.Params p = style.params;
            String colors = String.format(Locale.ROOT, "%08x.%08x.%08x", bg, glyph, detail);
            if (style.isDrawTime()) {
                return "live:" + p.mode + (LoxyGlassShader.MODE_TONES.equals(p.mode) ? "@" + p.strength : "")
                        + ":" + colors + ":" + (night ? 1 : 0);
            }
            // v3 (11 Nov): flat modes are drawn without any effect; icons baked before must
            // be redrawn.
            // v4 (16 Dec): flat icons carry the system edge strip; icons baked before must be redrawn.
            return "bake4:" + p.hash() + ":" + colors + ":" + (night ? 1 : 0);
        }

        /** This look with an app's own plate / glyph colour (0 keeps the style's colour). */
        @NonNull
        Resolved withColors(int plate, int glyphColor) {
            if (LoxyGlassShader.MODE_TONES.equals(style.params.mode)) {
                // the app's own colour, as deep or pale as the others; its shades follow from it
                if (plate == 0) return this;
                int own = LoxyIconTones.plate(plate, style.params.shade);
                return new Resolved(style, night, own, LoxyIconTones.ink(own), softInk(own), clearTint,
                        clearTintAmount, clearInk);
            }
            return new Resolved(style, night, plate != 0 ? plate : bg,
                    glyphColor != 0 ? glyphColor : glyph, detail, clearTint, clearTintAmount, clearInk);
        }
    }

    @NonNull
    public Resolved resolve(@NonNull Context context) {
        boolean night = isNight(context);
        if ("auto".equals(params.mode)) {
            // Loxy 140 (16 Dec): "Otomatik" = the app's own colours in the light theme, the dark look in the dark
            // theme. The resolved style carries the concrete mode, so every renderer below sees default / dark;
            // night is in the bake key, both looks are cached apart.
            LoxyGlassShader.Params p = params.copy();
            p.mode = night ? LoxyGlassShader.MODE_DARK : LoxyGlassShader.MODE_DEFAULT;
            return new LoxyIconStyle(p, colorBg, colorGlyph, colorDetail, appColors).resolve(context);
        }
        String mode = params.mode;
        int bg;
        int glyph;
        int detail;
        switch (mode) {
            case LoxyGlassShader.MODE_TONES:
                // Item 366: one colour and all its shades; the ground, the ink and a tone between the two
                bg = LoxyIconTones.plate(iconColor(context, colorBg, LoxyIconColors.DEFAULT_BG, true),
                        params.shade);
                glyph = LoxyIconTones.ink(bg);
                detail = softInk(bg);
                break;
            case LoxyGlassShader.MODE_DARK:
                bg = sys(context, "neutral1_900", LoxyColors.CELL_DARK);
                glyph = 0;
                detail = 0;
                break;
            case LoxyGlassShader.MODE_TINTED:
                bg = color(context, colorBg,
                        sys(context, night ? "neutral1_900" : "neutral1_10",
                                night ? LoxyColors.CELL_DARK : Color.WHITE));
                glyph = color(context, colorGlyph,
                        sys(context, night ? "accent1_200" : "accent1_600",
                                LoxyDesign.ACCENT_DEFAULT));
                detail = 0;
                break;
            case LoxyGlassShader.MODE_PIXEL:
                // The accent's secondary tone 40 (a calm, slightly grey accent) and white.
                bg = color(context, colorBg, sys(context, "accent2_600", LoxyDesign.ACCENT_DEFAULT));
                glyph = color(context, colorGlyph, 0xFFFFFFFF);
                detail = 0;
                break;
            case LoxyGlassShader.MODE_DUO:
            case LoxyGlassShader.MODE_TRIO:
                // Flat squircles in two / three colours: the user's colours or the wallpaper's
                // (default: wallpaper plate, white glyph, second wallpaper colour as detail).
                bg = iconColor(context, colorBg, LoxyIconColors.DEFAULT_BG, true);
                glyph = iconColor(context, colorGlyph, LoxyIconColors.DEFAULT_GLYPH, false);
                detail = LoxyGlassShader.MODE_TRIO.equals(mode)
                        ? iconColor(context, colorDetail, LoxyIconColors.DEFAULT_DETAIL, false)
                        : 0;
                break;
            default:
                bg = 0;
                glyph = 0xFFFFFFFF;
                detail = 0;
                break;
        }
        int clearTint = 0;
        int clearInk = Color.WHITE;
        float clearAmount = 0f;
        float clarity = 1f - params.translucency;
        if (LoxyGlassShader.MODE_CLEAR_LIGHT.equals(mode)) {
            // Light glass: dyed a little away from the glyph, so that it reads. 336.2: a white glyph was lost on a light
            // wallpaper; there it is dark on a lighter glass.
            boolean light = onLightWallpaper(context);
            clearInk = light ? CLEAR_INK_DARK : Color.WHITE;
            clearTint = light ? Color.WHITE : Color.BLACK;
            clearAmount = 0.08f + 0.27f * clarity;
        } else if (LoxyGlassShader.MODE_CLEAR_DARK.equals(mode)) {
            // Dark glass: dark tone with a hint of the accent.
            int dark = sys(context, "neutral1_900", LoxyColors.CELL_DARK);
            int accent = sys(context, "accent1_500", LoxyDesign.ACCENT_DEFAULT);
            clearTint = LoxyDesign.tint(dark, accent, 0.18f);
            clearAmount = 0.32f + 0.48f * clarity;
        }
        return new Resolved(this, night, bg, glyph, detail, clearTint, clearAmount, clearInk);
    }

    /** The second tone on a plate of the colour filter (a second hand, a small line of text). */
    private static int softInk(int plate) {
        return LoxyIconTones.at(plate, 0.74f, LoxyIconTones.lightInk(plate));
    }

    /** The dark glyph of a clear icon. */
    static final int CLEAR_INK_DARK = com.loxy.common.LoxyColors.INK;

    /** Whether the names on the home screen are dark: the wallpaper is light. */
    private static boolean onLightWallpaper(Context context) {
        try {
            return (com.android.launcher3.util.WallpaperColorHints.get(context).getHints()
                    & android.app.WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Per-app colours of the flat modes (Loxy İkon Stüdyosu): package to {plate, glyph}, 0 for
     * the style's own colour. Empty outside the flat modes or without overrides.
     */
    @NonNull
    public java.util.Map<String, int[]> appColors(@NonNull Context context) {
        java.util.Map<String, int[]> out = new java.util.HashMap<>();
        if (TextUtils.isEmpty(appColors) || !params.flat()) {
            return out;
        }
        try {
            org.json.JSONObject json = new org.json.JSONObject(appColors);
            java.util.Iterator<String> it = json.keys();
            while (it.hasNext()) {
                String pkg = it.next();
                org.json.JSONObject o = json.optJSONObject(pkg);
                if (o == null) {
                    continue;
                }
                int plate = colorOrZero(context, o.optString("bg", ""), true);
                int glyphColor = colorOrZero(context, o.optString("glyph", ""), false);
                if (plate != 0 || glyphColor != 0) {
                    out.put(pkg, new int[] {plate, glyphColor});
                }
            }
        } catch (org.json.JSONException e) {
            // Malformed: no per-app colours.
        }
        return out;
    }

    private static int colorOrZero(Context context, @Nullable String value, boolean plate) {
        if (TextUtils.isEmpty(value)) {
            return 0;
        }
        String v = value.trim();
        if (LoxyIconColors.isWallpaperRole(v)) {
            return LoxyIconColors.wallpaper(context, v, plate);
        }
        return color(context, v, 0);
    }

    /**
     * A duo / trio colour: {@code value} ("#RRGGBB", Monet role or wallpaper role), else
     * {@code def}. {@code plate}: the wallpaper roles take the plate tone.
     */
    private static int iconColor(Context context, @Nullable String value, String def,
            boolean plate) {
        String v = TextUtils.isEmpty(value) ? def : value.trim();
        if (LoxyIconColors.isWallpaperRole(v)) {
            return LoxyIconColors.wallpaper(context, v, plate);
        }
        int c = color(context, v, 0);
        if (c != 0) {
            return c;
        }
        return LoxyIconColors.isWallpaperRole(def)
                ? LoxyIconColors.wallpaper(context, def, plate)
                : color(context, def, LoxyDesign.ACCENT_DEFAULT);
    }

    static boolean isNight(Context context) {
        return (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private static final ConcurrentHashMap<String, Integer> sRoleIds = new ConcurrentHashMap<>();

    /** Monet role like "accent1_600" / "neutral2_100" -> colour, else {@code def}. */
    static int sys(Context context, String role, int def) {
        Integer id = sRoleIds.get(role);
        if (id == null) {
            id = Resources.getSystem().getIdentifier("system_" + role, "color", "android");
            sRoleIds.put(role, id);
        }
        if (id == 0) {
            return def;
        }
        try {
            return context.getColor(id);
        } catch (Resources.NotFoundException e) {
            return def;
        }
    }

    /**
     * A colour role value: "#RRGGBB" / "#AARRGGBB", a Monet role ("accent1_600", palettes
     * accent1..3 and neutral1..2, tones 0..1000) or null / malformed for {@code def}.
     */
    static int color(Context context, @Nullable String value, int def) {
        if (TextUtils.isEmpty(value)) {
            return def;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (v.startsWith("#")) {
            try {
                return Color.parseColor(v) | 0xFF000000;
            } catch (IllegalArgumentException e) {
                return def;
            }
        }
        if (v.startsWith("system_")) {
            v = v.substring("system_".length());
        }
        if (!v.matches("(accent[123]|neutral[12]|neutral_variant[12]?)_\\d{1,4}")) {
            return def;
        }
        return sys(context, v, def);
    }
}
