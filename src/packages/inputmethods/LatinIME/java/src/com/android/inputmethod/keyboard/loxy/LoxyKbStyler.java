/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.inputmethod.keyboard.loxy;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.util.TypedValue;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;

import com.android.inputmethod.keyboard.internal.KeyDrawParams;
import com.android.inputmethod.latin.R;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyMaterial;
import com.loxy.common.LoxySquircleDrawable;

/**
 * Applies the Loxy keyboard themes (Loxy Design Language tokens) to LatinIME views. The active
 * Loxy style is a theme attribute ({@code loxyKeyboardStyle}) of the keyboard theme context, so
 * it always matches the {@link com.android.inputmethod.keyboard.KeyboardTheme} the views were
 * inflated with.
 */
public final class LoxyKbStyler {
    private static final String TAG = "LoxyKbStyler";

    private LoxyKbStyler() {}

    /** Resolved colours of one Loxy keyboard theme. */
    public static final class Palette {
        public int keyboardBg;
        public int stripBg;
        public int panelBg;
        public int keyFill;
        public int keyPressed;
        public int functionalFill;
        public int functionalPressed;
        public int actionFill;
        public int actionPressed;
        public int stickyOnFill;
        /** Specular edge colour, 0 = no edge. */
        public int edge;
        public int textPrimary;
        public int textSecondary;
    }

    /** Everything a KeyboardView needs to draw a Loxy theme. */
    public static final class ViewStyle {
        public final Drawable normal;
        public final Drawable functional;
        public final Drawable spacebar;
        /** Visible key gap in px. */
        public final int keyGapPx;
        private final int mTextPrimary;
        private final int mTextSecondary;

        ViewStyle(Drawable normal, Drawable functional, Drawable spacebar, int keyGapPx,
                int textPrimary, int textSecondary) {
            this.normal = normal;
            this.functional = functional;
            this.spacebar = spacebar;
            this.keyGapPx = keyGapPx;
            mTextPrimary = textPrimary;
            mTextSecondary = textSecondary;
        }

        /** Key text colours: LTD text (primary) and text2 (secondary alpha). */
        public void applyTextColors(final KeyDrawParams p) {
            p.mTextColor = mTextPrimary;
            p.mFunctionalTextColor = mTextPrimary;
            p.mTextInactivatedColor = mTextSecondary;
            p.mHintLetterColor = mTextSecondary;
            p.mHintLabelColor = mTextSecondary;
            p.mShiftedLetterHintInactivatedColor = mTextSecondary;
            p.mShiftedLetterHintActivatedColor = mTextPrimary;
            p.mPreviewTextColor = mTextPrimary;
        }
    }

    /** Loxy style id of the theme {@code context} was created with, STYLE_NONE for AOSP. */
    public static int styleOf(final Context context) {
        try {
            final TypedValue tv = new TypedValue();
            if (context.getTheme().resolveAttribute(R.attr.loxyKeyboardStyle, tv, true)
                    && tv.type >= TypedValue.TYPE_FIRST_INT
                    && tv.type <= TypedValue.TYPE_LAST_INT) {
                return tv.data;
            }
        } catch (Throwable t) {
            Log.w(TAG, "Cannot resolve loxyKeyboardStyle", t);
        }
        return LoxyKbTokens.STYLE_NONE;
    }

    /** Builds the palette of {@code style} from the LTD tokens, null for AOSP. */
    public static Palette paletteFor(final int style) {
        if (style == LoxyKbTokens.STYLE_NONE) return null;
        final int accent = LoxyKbSettings.accentColor();
        final Palette p = new Palette();
        final int t = (style == LoxyKbTokens.STYLE_LIGHT)
                ? LoxyDesign.THEME_LIGHT : LoxyDesign.THEME_DARK;
        // Neutral surfaces take 6-8 % of the accent (LTD).
        final float tintAmount = LoxyDesign.SURFACE_TINT[t];
        p.keyboardBg = LoxyDesign.tint(LoxyDesign.BG[t], accent, tintAmount * 0.5f);
        p.keyFill = LoxyDesign.tint(LoxyDesign.CARD[t], accent, tintAmount);
        p.keyPressed = LoxyDesign.tint(LoxyDesign.CARD_PRESSED[t], accent, tintAmount);
        p.textPrimary = LoxyDesign.TEXT_PRIMARY[t];
        p.textSecondary = LoxyDesign.withAlpha(LoxyDesign.TEXT_PRIMARY[t],
                LoxyDesign.TEXT_SECONDARY_ALPHA[t]);
        p.edge = 0;
        switch (style) {
            case LoxyKbTokens.STYLE_AMOLED: {
                final int x = LoxyDesign.THEME_EXTRA_DARK;
                p.keyboardBg = LoxyKbTokens.AMOLED_BG;
                p.keyFill = LoxyKbTokens.AMOLED_KEY;
                p.keyPressed = LoxyKbTokens.AMOLED_KEY_PRESSED;
                p.textPrimary = LoxyDesign.TEXT_PRIMARY[x];
                p.textSecondary = LoxyDesign.withAlpha(LoxyDesign.TEXT_PRIMARY[x],
                        LoxyDesign.TEXT_SECONDARY_ALPHA[x]);
                break;
            }
            case LoxyKbTokens.STYLE_GLASS:
                p.keyboardBg = glassBackground(p.keyboardBg);
                p.keyFill = LoxyDesign.withAlpha(p.keyFill, LoxyKbTokens.GLASS_KEY_ALPHA);
                p.keyPressed = LoxyDesign.withAlpha(p.keyPressed,
                        LoxyKbTokens.GLASS_KEY_PRESSED_ALPHA);
                p.edge = LoxyKbTokens.GLASS_EDGE_COLOR;
                break;
            default:
                break;
        }
        // Functional keys sit one step off the letter keys: the card pressed tone.
        p.functionalFill = p.keyPressed;
        p.functionalPressed = LoxyDesign.tint(p.keyPressed, p.textPrimary,
                LoxyKbTokens.FUNCTIONAL_PRESSED_TEXT_MIX);
        if (style == LoxyKbTokens.STYLE_AMOLED) {
            p.functionalFill = LoxyKbTokens.AMOLED_FUNCTIONAL;
            p.functionalPressed = LoxyKbTokens.AMOLED_FUNCTIONAL_PRESSED;
        } else if (t == LoxyDesign.THEME_DARK && style != LoxyKbTokens.STYLE_GLASS) {
            // 244a: #0F0F0F letter keys on black were invisible; same family as AMOLED, a touch of accent
            p.keyFill = LoxyDesign.tint(0xFF2E2E30, accent, tintAmount);
            p.keyPressed = LoxyDesign.tint(0xFF555558, accent, tintAmount);
            p.functionalFill = LoxyDesign.tint(0xFF19191A, accent, tintAmount);
            p.functionalPressed = LoxyDesign.tint(0xFF3C3C3F, accent, tintAmount);
        }
        if (style == LoxyKbTokens.STYLE_ACCENT) {
            p.actionFill = accent;
            p.actionPressed = LoxyDesign.withAlpha(accent, LoxyKbTokens.ACCENT_PRESSED_ALPHA);
            p.stickyOnFill = accent;
        } else {
            p.actionFill = p.functionalFill;
            p.actionPressed = p.functionalPressed;
            p.stickyOnFill = p.functionalPressed;
        }
        // The user's own colours (Settings > Klavye > Renkler) over the theme.
        final int bg = LoxyKbSettings.backgroundColor();
        final int key = LoxyKbSettings.keyColor();
        final int text = LoxyKbSettings.textColor();
        if (bg != 0 && !LoxyKbSettings.BG_THEME.equals(LoxyKbSettings.background())) {
            p.keyboardBg = bg;
        }
        if (key != 0) {
            p.keyFill = key;
            p.keyPressed = LoxyDesign.tint(key, p.textPrimary, 0.12f);
            p.functionalFill = LoxyDesign.tint(key, p.textPrimary, 0.08f);
            p.functionalPressed = LoxyDesign.tint(key, p.textPrimary, 0.18f);
        }
        if (text != 0) {
            p.textPrimary = text;
            p.textSecondary = LoxyDesign.withAlpha(text, 0.6f);
        }
        p.panelBg = (style == LoxyKbTokens.STYLE_GLASS)
                ? (p.keyboardBg | 0xFF000000) : p.keyFill;
        p.stripBg = 0; // the keyboard background shows through the suggestion strip
        return p;
    }

    /**
     * Glass background from LoxyMaterial.KEYBOARD. A real backdrop blur is not possible here:
     * LatinIME's IME window is full height (room for key previews), so a window background blur
     * would blur the whole app. Glass therefore falls back to opaque acrylic (constitution: weak
     * GPU / no blur fallback); a user selected translucent or transparent material is honoured.
     */
    private static int glassBackground(final int darkBg) {
        switch (LoxyKbSettings.keyboardMaterial()) {
            case LoxyMaterial.TRANSLUCENT:
            case LoxyMaterial.TRANSPARENT:
                return LoxyDesign.withAlpha(darkBg, LoxyKbSettings.keyboardFillAlpha() / 255f);
            default:
                return darkBg | 0xFF000000;
        }
    }

    /**
     * Returns the Loxy style for a keyboard view created with {@code context}, or null when the
     * theme is not a Loxy theme (stock AOSP drawables are used then).
     *
     * @param panel true for popup panels (more keys): keys are transparent until pressed.
     */
    public static ViewStyle viewStyleFor(final Context context, final boolean panel) {
        try {
            final Palette p = paletteFor(styleOf(context));
            if (p == null) return null;
            final float d = context.getResources().getDisplayMetrics().density;
            final float radius = LoxyKbTokens.KEY_RADIUS_DP * d;
            final float n = LoxyKbTokens.KEY_SQUIRCLE_N;
            final float edgeW = LoxyKbTokens.GLASS_EDGE_WIDTH_PX;
            final int intrinsic = Math.round(LoxyKbTokens.KEY_INTRINSIC_DP * d);
            // Stüdyo klavye B (floating glass): no key plates on the glass panel; the pressed key turns into glass
            final boolean floatingGlass = !panel && LoxyKeyGlass.on(context);
            final int edge = panel || floatingGlass ? 0 : p.edge;
            final int normalFill = panel || floatingGlass ? 0 : p.keyFill;
            final int functionalFill = panel || floatingGlass ? 0 : p.functionalFill;
            final Drawable normal = new LoxyKeyDrawable(normalFill, p.keyPressed, p.actionFill,
                    p.actionPressed, p.stickyOnFill, edge, radius, n, edgeW, intrinsic);
            final Drawable functional = new LoxyKeyDrawable(functionalFill, p.functionalPressed,
                    p.actionFill, p.actionPressed, p.stickyOnFill, edge, radius, n, edgeW,
                    intrinsic);
            final Drawable spacebar = new LoxyKeyDrawable(normalFill, p.keyPressed, p.actionFill,
                    p.actionPressed, p.stickyOnFill, edge, radius, n, edgeW, intrinsic);
            final int gap = panel ? -1 : Math.round(LoxyKbTokens.KEY_GAP_DP * d);
            return new ViewStyle(normal, functional, spacebar, gap, p.textPrimary,
                    p.textSecondary);
        } catch (Throwable t) {
            Log.w(TAG, "Loxy key style failed, using AOSP", t);
            return null;
        }
    }

    /** Opaque keyboard colour for the IME navigation bar, {@code fallback} for AOSP. */
    public static int navigationBarColor(final int fallback) {
        return navigationBarColor(null, fallback);
    }

    /** As above; the floating glass keyboard (Stüdyo B) leaves the bar see-through under the floating panel. */
    public static int navigationBarColor(final Context context, final int fallback) {
        if (context != null && LoxyKeyGlass.on(context)) return android.graphics.Color.TRANSPARENT;
        try {
            final Palette p = paletteFor(LoxyKbSettings.themeStyle());
            return p == null ? fallback : (p.keyboardBg | 0xFF000000);
        } catch (Throwable t) {
            return fallback;
        }
    }

    /** Dark navigation buttons over the light Loxy keyboard. */
    public static void applyNavigationBarAppearance(final Window window, final boolean visible) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || window == null) return;
        try {
            final WindowInsetsController controller = window.getInsetsController();
            if (controller == null) return;
            final boolean light = visible
                    && LoxyKbSettings.themeStyle() == LoxyKbTokens.STYLE_LIGHT;
            controller.setSystemBarsAppearance(
                    light ? WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS : 0,
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        } catch (Throwable t) {
            Log.w(TAG, "Cannot set navigation bar appearance", t);
        }
    }

    /** Main keyboard / emoji palette container background. */
    public static void applyKeyboardBackground(final View view) {
        final Palette p = paletteFor(styleOf(view.getContext()));
        if (p == null) return;
        // Stüdyo klavye B: the floating glass panel behind (the frame) shows through
        if (LoxyKeyGlass.on(view.getContext())) {
            view.setBackground(null);
            return;
        }
        if (LoxyKbSettings.BG_GRADIENT.equals(LoxyKbSettings.background())) {
            // From the background colour at the top into a deep tone of the accent at the bottom.
            final int bottom = LoxyDesign.tint(p.keyboardBg, LoxyKbSettings.accentColor(), 0.35f);
            view.setBackground(new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[] {p.keyboardBg, bottom}));
            return;
        }
        view.setBackground(new ColorDrawable(p.keyboardBg));
    }

    /** Suggestion strip background (transparent: the keyboard background shows through). */
    public static void applyStripBackground(final View view) {
        final Palette p = paletteFor(styleOf(view.getContext()));
        if (p == null) return;
        view.setBackground(p.stripBg == 0 ? null : new ColorDrawable(p.stripBg));
    }

    /** Popup panel (more keys) background; transparent panels (action popups) stay as is. */
    public static void applyPanelBackground(final View view) {
        final Palette p = paletteFor(styleOf(view.getContext()));
        if (p == null) return;
        final Drawable current = view.getBackground();
        if (current == null
                || (current instanceof ColorDrawable && ((ColorDrawable) current).getAlpha() == 0)) {
            return;
        }
        final float d = view.getResources().getDisplayMetrics().density;
        final LoxySquircleDrawable panel = new LoxySquircleDrawable(
                p.panelBg, LoxyKbTokens.PANEL_RADIUS_DP * d)
                .setExponent(LoxyKbTokens.KEY_SQUIRCLE_N)
                .setSpecularEdge(p.edge != 0);
        view.setBackground(panel);
    }

    /**
     * Key preview popup: G2 squircle with LTD radius "m" in the key colour. Keeps the stock
     * background's intrinsic size and padding because KeyPreviewView measures with them.
     */
    public static void applyPreviewBackground(final View view) {
        try {
            final Palette p = paletteFor(styleOf(view.getContext()));
            if (p == null) return;
            final Drawable old = view.getBackground();
            final int w = old != null ? old.getIntrinsicWidth() : -1;
            final int h = old != null ? old.getIntrinsicHeight() : -1;
            final Rect pad = new Rect();
            if (old != null) old.getPadding(pad);
            final float d = view.getResources().getDisplayMetrics().density;
            // Previews float above other keys: always opaque (glass keys are 70 % alpha).
            final int fill = p.keyFill | 0xFF000000;
            view.setBackground(new PreviewDrawable(fill, LoxyKbTokens.PREVIEW_RADIUS_DP * d,
                    w, h, pad, p.edge != 0));
        } catch (Throwable t) {
            Log.w(TAG, "Loxy key preview background failed", t);
        }
    }

    private static final class PreviewDrawable extends LoxySquircleDrawable {
        private final int mW;
        private final int mH;
        private final Rect mPad;

        PreviewDrawable(int color, float radius, int w, int h, Rect pad, boolean edge) {
            super(color, radius);
            mW = w;
            mH = h;
            mPad = pad;
            setExponent(LoxyKbTokens.KEY_SQUIRCLE_N);
            setSpecularEdge(edge);
        }

        @Override
        public int getIntrinsicWidth() {
            return mW;
        }

        @Override
        public int getIntrinsicHeight() {
            return mH;
        }

        @Override
        public boolean getPadding(Rect padding) {
            padding.set(mPad);
            return mPad.left != 0 || mPad.top != 0 || mPad.right != 0 || mPad.bottom != 0;
        }
    }
}
