/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.inputmethod.keyboard.loxy;

import android.content.ContentResolver;
import android.content.Context;
import android.util.Log;

import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyIconColors;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxyMaterial;

/**
 * Snapshot of the Loxy keyboard settings (Settings.Secure, contract in {@link LoxyKeys}).
 * Refreshed every time the keyboard is shown (KeyboardTheme.getKeyboardTheme is called from
 * LatinIME#onStartInputView), so a change applies on the next keyboard show at the latest.
 * Any failure falls back to stock AOSP behaviour.
 *
 * Defaults (user decisions, LOXY_TASARIM_DILI.md 8b): theme "auto" follows the system theme
 * (light / dark / AMOLED when extra dark is active), key animation "particles".
 */
public final class LoxyKbSettings {
    private static final String TAG = "LoxyKbSettings";

    private LoxyKbSettings() {}

    public static final String THEME_AUTO = "auto";
    public static final String THEME_AOSP = "aosp";
    public static final String THEME_GLASS = "loxy_glass";
    public static final String THEME_DARK = "dark";
    public static final String THEME_LIGHT = "light";
    public static final String THEME_AMOLED = "amoled";
    public static final String THEME_ACCENT = "accent";
    public static final String THEME_DEFAULT = THEME_AUTO;

    public static final int ANIM_NONE = 0;
    public static final int ANIM_POP = 1;
    public static final int ANIM_RIPPLE = 2;
    public static final int ANIM_PARTICLES = 3;
    public static final String ANIM_DEFAULT = "particles";

    private static volatile String sTheme = THEME_AOSP;
    private static volatile int sSystemTheme = LoxyDesign.THEME_DARK;
    private static volatile int sAnim = ANIM_NONE;
    private static volatile boolean sTrail = false;
    private static volatile boolean sEmojiAnim = true;
    private static volatile int sAccent = LoxyDesign.ACCENT_FALLBACK;
    private static volatile int sTier = 0;
    private static volatile int sKbMaterial = LoxyMaterial.OPAQUE;
    /** Keyboard height factor (loxy_kb_height / 100). */
    private static volatile float sHeight = 1f;
    /** Background: "theme", "solid" (sBgColor) or "gradient" (sBgColor into the accent). */
    private static volatile String sBg = BG_THEME;
    /** Custom colours, 0 = the theme's. */
    private static volatile int sBgColor;
    private static volatile int sKeyColor;
    private static volatile int sTextColor;
    private static volatile String sKeyMapRaw = "";
    private static volatile LoxyKeyOverrides.KeyMap sKeyMap = new LoxyKeyOverrides.KeyMap();

    public static final String BG_THEME = "theme";
    public static final String BG_SOLID = "solid";
    public static final String BG_GRADIENT = "gradient";
    private static volatile int sKbFillAlpha = 255;

    /** Re-reads all keys. Cheap: Settings.Secure is cached client side. */
    public static void refresh(final Context context) {
        try {
            final ContentResolver cr = context.getContentResolver();
            sTheme = LoxyKeys.getString(cr, LoxyKeys.KB_THEME, THEME_DEFAULT);
            sAnim = parseAnim(LoxyKeys.getString(cr, LoxyKeys.KB_ANIM, ANIM_DEFAULT));
            sTrail = LoxyKeys.getBool(cr, LoxyKeys.KB_TRAIL, false);
            sEmojiAnim = LoxyKeys.getBool(cr, LoxyKeys.KB_EMOJI_ANIM, true);
            sTier = LoxyKeys.getInt(cr, LoxyKeys.QUALITY_TIER, 0);
            sSystemTheme = LoxyDesign.theme(context);
            sAccent = LoxyDesign.accent(context);
            final LoxyMaterial.Spec spec = LoxyMaterial.resolve(cr, LoxyMaterial.KEYBOARD,
                    context.getResources().getDisplayMetrics().density);
            sKbMaterial = spec.material;
            sKbFillAlpha = spec.fillAlpha;
            sHeight = Math.max(60, Math.min(140, LoxyKeys.getInt(cr, LoxyKeys.KB_HEIGHT, 100)))
                    / 100f;
            sBg = LoxyKeys.getString(cr, LoxyKeys.KB_BG, BG_THEME);
            // "#RRGGBB", Monet or wallpaper roles (Settings colour picker).
            sBgColor = LoxyIconColors.resolve(context,
                    LoxyKeys.getString(cr, LoxyKeys.KB_BG_COLOR, ""), true);
            sKeyColor = LoxyIconColors.resolve(context,
                    LoxyKeys.getString(cr, LoxyKeys.KB_KEY_COLOR, ""), true);
            sTextColor = LoxyIconColors.resolve(context,
                    LoxyKeys.getString(cr, LoxyKeys.KB_TEXT_COLOR, ""), false);
            final String raw = LoxyKeys.getString(cr, LoxyKeys.KB_KEYMAP, "");
            if (!raw.equals(sKeyMapRaw)) {
                sKeyMap = LoxyKeyOverrides.parse(raw);
                sKeyMapRaw = raw;
            }
        } catch (Throwable t) {
            Log.w(TAG, "Cannot read Loxy keyboard settings, using AOSP keyboard", t);
            sTheme = THEME_AOSP;
            sAnim = ANIM_NONE;
            sTrail = false;
            sEmojiAnim = true;
            sAccent = LoxyDesign.ACCENT_FALLBACK;
            sTier = 0;
            sKbMaterial = LoxyMaterial.OPAQUE;
            sKbFillAlpha = 255;
        }
    }

    private static int parseAnim(final String value) {
        switch (value) {
            case "pop": return ANIM_POP;
            case "ripple": return ANIM_RIPPLE;
            case "particles": return ANIM_PARTICLES;
            default: return ANIM_NONE;
        }
    }

    /**
     * Loxy theme style id ({@link LoxyKbTokens#STYLE_GLASS}...) or STYLE_NONE for the stock AOSP
     * keyboard. "auto" resolves to light / dark / AMOLED from the system theme.
     */
    public static int themeStyle() {
        switch (sTheme) {
            case THEME_AOSP: return LoxyKbTokens.STYLE_NONE;
            case THEME_GLASS: return LoxyKbTokens.STYLE_GLASS;
            case THEME_DARK: return LoxyKbTokens.STYLE_DARK;
            case THEME_LIGHT: return LoxyKbTokens.STYLE_LIGHT;
            case THEME_AMOLED: return LoxyKbTokens.STYLE_AMOLED;
            case THEME_ACCENT: return LoxyKbTokens.STYLE_ACCENT;
            case THEME_AUTO:
            default:
                switch (sSystemTheme) {
                    case LoxyDesign.THEME_LIGHT: return LoxyKbTokens.STYLE_LIGHT;
                    case LoxyDesign.THEME_EXTRA_DARK: return LoxyKbTokens.STYLE_AMOLED;
                    default: return LoxyKbTokens.STYLE_DARK;
                }
        }
    }

    /**
     * Changes of this string require re-inflating the keyboard views (theme context): values
     * baked into drawables (resolved style, accent tint, GPU tier, keyboard material).
     */
    public static String styleSignature() {
        final int style = themeStyle();
        // Height, colours and the key map change the layout or the drawables too.
        final String loxy = "|" + sHeight + "|" + sBg + "|" + sBgColor + "|" + sKeyColor + "|"
                + sTextColor + "|" + sKeyMapRaw.hashCode();
        if (style == LoxyKbTokens.STYLE_NONE) return THEME_AOSP + loxy;
        return style + "|" + sAccent + "|" + sTier + "|" + sKbMaterial + "|" + sKbFillAlpha
                + loxy;
    }

    /** Keyboard height factor, 1 = stock. */
    public static float heightScale() {
        return sHeight;
    }

    public static String background() {
        return sBg;
    }

    /** Custom keyboard background colour, 0 = the theme's. */
    public static int backgroundColor() {
        return sBgColor;
    }

    /** Custom letter key colour, 0 = the theme's. */
    public static int keyColor() {
        return sKeyColor;
    }

    /** Custom key text colour, 0 = the theme's. */
    public static int textColor() {
        return sTextColor;
    }

    static LoxyKeyOverrides.KeyMap keyMap() {
        return sKeyMap;
    }

    public static int anim() {
        return sAnim;
    }

    public static boolean isTrailEnabled() {
        return sTrail;
    }

    public static boolean isEmojiAnimEnabled() {
        return sEmojiAnim;
    }

    /** Quality tier >= 2 means a weak GPU: effects are reduced. */
    public static boolean isWeakGpu() {
        return sTier >= 2;
    }

    /** LTD accent: user colour, else Monet, else Loxy cyan. */
    public static int accentColor() {
        return sAccent | 0xFF000000;
    }

    /** Colour of typing effects and the gesture trail (= accent). */
    public static int effectColor() {
        return accentColor();
    }

    /** LoxyMaterial of the keyboard surface (used by the glass theme). */
    public static int keyboardMaterial() {
        return sKbMaterial;
    }

    public static int keyboardFillAlpha() {
        return sKbFillAlpha;
    }
}
