/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.inputmethod.keyboard.loxy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;

import com.android.inputmethod.keyboard.internal.KeyDrawParams;
import com.android.inputmethod.latin.R;
import com.loxy.common.LoxySquircleDrawable;
import com.loxy.drawing.typing.KeyboardLook;

/**
 * Applies the Loxy keyboard's look ({@link KeyboardLook}, shared with the choice pages in Settings) to LatinIME's
 * views. Whether a view belongs to a Loxy keyboard is a theme attribute ({@code loxyKeyboardStyle}) of the context it
 * was inflated with; the colours come from {@link LoxyKbSettings#look()}, whose every change inflates the views anew.
 */
public final class LoxyKbStyler {
    private static final String TAG = "LoxyKbStyler";

    private LoxyKbStyler() {}

    /** Everything a KeyboardView needs to draw a Loxy keyboard. */
    public static final class ViewStyle {
        public final Drawable normal;
        public final Drawable functional;
        public final Drawable spacebar;
        /** Visible key gap in px. */
        public final int keyGapPx;
        private final KeyboardLook mLook;

        ViewStyle(Drawable normal, Drawable functional, Drawable spacebar, int keyGapPx, KeyboardLook look) {
            this.normal = normal;
            this.functional = functional;
            this.spacebar = spacebar;
            this.keyGapPx = keyGapPx;
            mLook = look;
        }

        public void applyTextColors(final KeyDrawParams p) {
            p.mTextColor = mLook.ink;
            p.mFunctionalTextColor = mLook.ink;
            p.mTextInactivatedColor = mLook.ink2;
            p.mHintLetterColor = mLook.ink2;
            p.mHintLabelColor = mLook.ink2;
            p.mShiftedLetterHintInactivatedColor = mLook.ink2;
            p.mShiftedLetterHintActivatedColor = mLook.ink;
            p.mPreviewTextColor = mLook.ink;
        }

        /** The letters and signs on a key; the enter key may have a plate of its own colour. */
        public int ink(final boolean action) {
            return action ? mLook.inkOnAction : mLook.ink;
        }
    }

    /** The look [context]'s views have, null for Android's own keyboard. */
    static KeyboardLook lookOf(final Context context) {
        try {
            final TypedValue tv = new TypedValue();
            if (context.getTheme().resolveAttribute(R.attr.loxyKeyboardStyle, tv, true) && tv.data != LoxyKbTokens.STYLE_NONE) {
                return LoxyKbSettings.look();
            }
        } catch (Throwable t) {
            Log.w(TAG, "Cannot resolve loxyKeyboardStyle", t);
        }
        return null;
    }

    /**
     * Returns the Loxy style for a keyboard view created with {@code context}, or null when the theme is not a Loxy
     * theme (stock AOSP drawables are used then).
     *
     * @param panel true for popup panels (more keys): keys are transparent until pressed.
     */
    public static ViewStyle viewStyleFor(final Context context, final boolean panel) {
        try {
            final KeyboardLook p = lookOf(context);
            if (p == null) return null;
            final float d = context.getResources().getDisplayMetrics().density;
            final Drawable normal = plate(d, panel ? 0 : p.key, panel ? p.panelPressed : p.keyPressed, p);
            final Drawable functional = plate(d, panel ? 0 : p.function, panel ? p.panelPressed : p.functionPressed, p);
            final Drawable spacebar = plate(d, panel ? 0 : p.space, p.glass ? p.space : p.keyPressed, p);
            final int gap = panel ? -1 : Math.round(LoxyKbTokens.KEY_GAP_DP * d);
            return new ViewStyle(normal, functional, spacebar, gap, p);
        } catch (Throwable t) {
            Log.w(TAG, "Loxy key style failed, using AOSP", t);
            return null;
        }
    }

    private static Drawable plate(final float d, final int fill, final int pressed, final KeyboardLook p) {
        return new LoxyKeyDrawable(fill, pressed, p.action, p.actionPressed, p.stickyOn, LoxyKbTokens.KEY_RADIUS_DP * d,
                LoxyKbTokens.KEY_SQUIRCLE_N, Math.round(LoxyKbTokens.KEY_INTRINSIC_DP * d));
    }

    /** Colour of the IME navigation bar, {@code fallback} for AOSP; see-through under the floating glass. */
    public static int navigationBarColor(final Context context, final int fallback) {
        if (LoxyKeyGlass.on(context)) return android.graphics.Color.TRANSPARENT;
        final KeyboardLook p = LoxyKbSettings.look();
        return p == null ? fallback : (p.groundEnd | 0xFF000000);
    }

    /** Dark navigation buttons over a light keyboard. */
    public static void applyNavigationBarAppearance(final Window window, final boolean visible) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || window == null) return;
        try {
            final WindowInsetsController controller = window.getInsetsController();
            if (controller == null) return;
            final KeyboardLook p = LoxyKbSettings.look();
            final boolean light = visible && p != null && p.inkOnGround == android.graphics.Color.BLACK;
            controller.setSystemBarsAppearance(light ? WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS : 0,
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        } catch (Throwable t) {
            Log.w(TAG, "Cannot set navigation bar appearance", t);
        }
    }

    /** Main keyboard / emoji palette container background; the floating glass behind them shows through. */
    public static void applyKeyboardBackground(final View view) {
        final KeyboardLook p = lookOf(view.getContext());
        if (p == null) return;
        if (p.glass) {
            view.setBackground(null);
        } else if (p.groundEnd != p.ground) {
            view.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {p.ground, p.groundEnd}));
        } else {
            view.setBackground(new ColorDrawable(p.ground));
        }
    }

    /** The suggestions stand on the keyboard's ground: no background of their own. */
    public static void applyStripBackground(final View view) {
        final KeyboardLook p = lookOf(view.getContext());
        if (p == null) return;
        view.setBackground(p.glass ? null : new ColorDrawable(p.ground));
    }

    /** Whether what lies on the keyboard's ground has to be light. */
    public static boolean isDark(final Context context) {
        final KeyboardLook p = lookOf(context);
        return p == null || android.graphics.Color.luminance(p.inkOnGround | 0xFF000000) > 0.5f;
    }

    /** Colour of a suggestion, {@code fallback} for AOSP. */
    public static int suggestionColor(final Context context, final int fallback) {
        final KeyboardLook p = lookOf(context);
        return p == null ? fallback : p.inkOnGround;
    }

    /** Popup panel (more keys) background; transparent panels (action popups) stay as is. */
    public static void applyPanelBackground(final View view) {
        final KeyboardLook p = lookOf(view.getContext());
        if (p == null) return;
        final Drawable current = view.getBackground();
        if (current == null
                || (current instanceof ColorDrawable && ((ColorDrawable) current).getAlpha() == 0)) {
            return;
        }
        final float d = view.getResources().getDisplayMetrics().density;
        view.setBackground(new LoxySquircleDrawable(p.panel, LoxyKbTokens.PANEL_RADIUS_DP * d)
                .setExponent(LoxyKbTokens.KEY_SQUIRCLE_N));
    }

    /**
     * Key preview popup in the pressed key's colour. Keeps the stock background's intrinsic size and padding because
     * KeyPreviewView measures with them.
     */
    public static void applyPreviewBackground(final View view) {
        try {
            final KeyboardLook p = lookOf(view.getContext());
            if (p == null) return;
            final Drawable old = view.getBackground();
            final int w = old != null ? old.getIntrinsicWidth() : -1;
            final int h = old != null ? old.getIntrinsicHeight() : -1;
            final Rect pad = new Rect();
            if (old != null) old.getPadding(pad);
            final float d = view.getResources().getDisplayMetrics().density;
            view.setBackground(new PreviewDrawable(p.cap, LoxyKbTokens.PREVIEW_RADIUS_DP * d, w, h, pad));
        } catch (Throwable t) {
            Log.w(TAG, "Loxy key preview background failed", t);
        }
    }

    private static final class PreviewDrawable extends LoxySquircleDrawable {
        private final int mW;
        private final int mH;
        private final Rect mPad;

        PreviewDrawable(int color, float radius, int w, int h, Rect pad) {
            super(color, radius);
            mW = w;
            mH = h;
            mPad = pad;
            setExponent(LoxyKbTokens.KEY_SQUIRCLE_N);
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

    /** A colour that comes up from the lower end of the glass, inside the glass's shape (the view's outline). */
    static final class Veil extends Drawable {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mPath = new Path();
        private final Outline mOutline = new Outline();
        private final Rect mRect = new Rect();
        private final View mView;
        private final int mColor;

        Veil(final View view, final int color) {
            mView = view;
            mColor = color;
        }

        @Override
        public void draw(final Canvas canvas) {
            if (mView.getOutlineProvider() == null) return;
            mView.getOutlineProvider().getOutline(mView, mOutline);
            if (!mOutline.getRect(mRect) || mRect.isEmpty()) return;
            final Rect b = getBounds();
            mPaint.setShader(new LinearGradient(0f, mRect.top, 0f, mRect.bottom, mColor & 0xFFFFFF, mColor, Shader.TileMode.CLAMP));
            mPath.rewind();
            final float r = Math.max(0f, mOutline.getRadius());
            mPath.addRoundRect(new RectF(mRect), r, r, Path.Direction.CW); // parca: klavyenin zemini
            canvas.save();
            canvas.translate(b.left, b.top);
            canvas.drawPath(mPath, mPaint);
            canvas.restore();
        }

        @Override
        public void setAlpha(final int alpha) {
            mPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(final ColorFilter filter) {
            mPaint.setColorFilter(filter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
