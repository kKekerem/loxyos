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
import com.loxy.drawing.typing.KeyboardLook;
import com.loxy.drawing.typing.TypingPainter;

/**
 * Snapshot of the Loxy keyboard settings (Settings.Secure, contract in {@link LoxyKeys}).
 * Refreshed every time the keyboard is shown (KeyboardTheme.getKeyboardTheme is called from
 * LatinIME#onStartInputView), so a change applies on the next keyboard show at the latest.
 * Any failure falls back to stock AOSP behaviour.
 *
 * Defaults (user decisions, LOXY_TASARIM_DILI.md 8b): theme "auto" follows the system theme
 * (light / dark / AMOLED when extra dark is active), key animation "particles". Whether the
 * keyboard is glass is not a theme: it is the glass place "klavye" in Loxy UI (item 322).
 */
public final class LoxyKbSettings {
    private static final String TAG = "LoxyKbSettings";

    private LoxyKbSettings() {}

    public static final String ANIM_DEFAULT = TypingPainter.SPARKS;

    private static volatile String sTheme = KeyboardLook.STOCK;
    /** The colours, null for Android's own keyboard. */
    private static volatile KeyboardLook sLook;
    private static volatile int sSystemTheme = LoxyDesign.THEME_DARK;
    private static volatile String sAnim = TypingPainter.NONE;
    private static volatile boolean sTrail = false;
    private static volatile boolean sEmojiAnim = true;
    private static volatile int sAccent = LoxyDesign.ACCENT_FALLBACK;
    private static volatile int sTier = 0;
    /** Keyboard height factor (loxy_kb_height / 100). */
    private static volatile float sHeight = 1f;
    /** Background: "theme", "solid" (sBgColor) or "gradient" (sBgColor into the accent). */
    private static volatile String sBg = KeyboardLook.BG_THEME;
    /** Custom colours, 0 = the theme's. */
    private static volatile int sBgColor;
    private static volatile int sKeyColor;
    private static volatile int sTextColor;
    private static volatile String sKeyMapRaw = "";
    private static volatile LoxyKeyOverrides.KeyMap sKeyMap = new LoxyKeyOverrides.KeyMap();

    /** Re-reads all keys. Cheap: Settings.Secure is cached client side. */
    public static void refresh(final Context context) {
        try {
            final ContentResolver cr = context.getContentResolver();
            sTheme = LoxyKeys.getString(cr, LoxyKeys.KB_THEME, KeyboardLook.AUTO);
            sAnim = LoxyKeys.getString(cr, LoxyKeys.KB_ANIM, ANIM_DEFAULT);
            sTrail = LoxyKeys.getBool(cr, LoxyKeys.KB_TRAIL, false);
            sEmojiAnim = LoxyKeys.getBool(cr, LoxyKeys.KB_EMOJI_ANIM, true);
            sTier = LoxyKeys.getInt(cr, LoxyKeys.QUALITY_TIER, 0);
            sSystemTheme = LoxyDesign.theme(context);
            sAccent = LoxyDesign.accent(context);
            sHeight = Math.max(60, Math.min(140, LoxyKeys.getInt(cr, LoxyKeys.KB_HEIGHT, 100)))
                    / 100f;
            sBg = LoxyKeys.getString(cr, LoxyKeys.KB_BG, KeyboardLook.BG_THEME);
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
            sLook = KeyboardLook.STOCK.equals(sTheme) ? null
                    : KeyboardLook.of(sTheme, sSystemTheme, accentColor(), sBg, sBgColor, sKeyColor,
                            sTextColor, LoxyKeyGlass.placed(context));
        } catch (Throwable t) {
            Log.w(TAG, "Cannot read Loxy keyboard settings, using AOSP keyboard", t);
            sTheme = KeyboardLook.STOCK;
            sLook = null;
            sAnim = TypingPainter.NONE;
            sTrail = false;
            sEmojiAnim = true;
            sAccent = LoxyDesign.ACCENT_FALLBACK;
            sTier = 0;
        }
    }

    /** The keyboard's colours, null for Android's own keyboard. */
    public static KeyboardLook look() {
        return sLook;
    }

    /** The theme the views are inflated with ({@link LoxyKbTokens}#STYLE_*): it brings the signs of the keys. */
    public static int themeStyle() {
        final KeyboardLook look = sLook;
        if (look == null) return LoxyKbTokens.STYLE_NONE;
        return look.night ? LoxyKbTokens.STYLE_DARK : LoxyKbTokens.STYLE_LIGHT;
    }

    /** Changes of this string require re-inflating the keyboard views: what drawables and views were built with. */
    public static String styleSignature() {
        final KeyboardLook look = sLook;
        return sTheme + "|" + sSystemTheme + "|" + sAccent + "|" + sBg + "|" + sBgColor + "|" + sKeyColor + "|" + sTextColor
                + "|" + (look != null && look.glass) + "|" + sHeight + "|" + sKeyMapRaw.hashCode();
    }

    /** Keyboard height factor, 1 = stock. */
    public static float heightScale() {
        return sHeight;
    }

    static LoxyKeyOverrides.KeyMap keyMap() {
        return sKeyMap;
    }

    /** What a pressed key does: a value of {@link TypingPainter}. */
    public static String anim() {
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

}
