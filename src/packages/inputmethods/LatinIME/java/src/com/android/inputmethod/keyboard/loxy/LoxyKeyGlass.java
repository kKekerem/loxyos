/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.inputmethod.keyboard.loxy;

import android.content.Context;
import android.graphics.Outline;
import android.os.Build;
import android.view.Display;
import android.view.RoundedCorner;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

import com.android.inputmethod.keyboard.Key;
import com.loxy.common.LoxyMaterial;
import com.loxy.common.LoxySpringValue;

import java.lang.reflect.Method;

/**
 * The Loxy keyboard chosen in Stüdyo (round "klavye" v1, user: "B olsun"): a FLOATING GLASS keyboard — a panel
 * apart from the screen edges that is the system glass of the "klavye" place, keys without plates, and the key
 * under the finger turns into glass (the system glass of the "dugme" place, over the key, so its label bends
 * inside). The system glass flag is android.view.View#setLoxyGlassPlace (hidden; LatinIME builds against the SDK,
 * hence reflection). With the place off, or on a system without the flag, the keyboard stays as before.
 */
public final class LoxyKeyGlass {
    public static final String PANEL_PLACE = "klavye";
    public static final String KEY_PLACE = "dugme";
    /** Gap between the floating panel and the screen's sides / the bottom (Stüdyo B: 6 units). */
    private static final float INSET_DP = 6f;

    private static Method sSetPlace;
    private static Method sSetTint;
    private static boolean sLooked;

    private static synchronized Method setPlaceMethod() {
        if (!sLooked) {
            sLooked = true;
            try {
                sSetPlace = View.class.getMethod("setLoxyGlassPlace", String.class);
                sSetTint = View.class.getMethod("setLoxyGlassTint", int.class);
            } catch (ReflectiveOperationException | RuntimeException e) {
                sSetPlace = null;
            }
        }
        return sSetPlace;
    }

    static boolean setPlace(final View v, final String place) {
        final Method m = setPlaceMethod();
        if (m == null) return false;
        try {
            m.invoke(v, place);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** The colour inside [v]'s glass, 0 = neutral. */
    private static void setTint(final View v, final int color) {
        if (setPlaceMethod() == null || sSetTint == null) return;
        try {
            sSetTint.invoke(v, color);
        } catch (ReflectiveOperationException | RuntimeException e) {
            android.util.Log.w("LoxyKeyGlass", "No colour in the glass", e);
        }
    }

    /** Whether this keyboard is the floating glass: Android's own look never is. */
    public static boolean on(final Context c) {
        final com.loxy.drawing.typing.KeyboardLook look = LoxyKbSettings.look();
        return look != null && look.glass;
    }

    /** Whether the "klavye" place in Loxy UI is glass (and the system has the flag). */
    static boolean placed(final Context c) {
        try {
            return setPlaceMethod() != null
                    && LoxyMaterial.camKind(c.getContentResolver(), PANEL_PLACE) > 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Makes [frame] (suggestion strip + keys, or the emoji palettes) the floating glass panel: its own background
     * goes, its outline is the panel ([INSET_DP] in from the sides and the bottom, the display's corner less the
     * gap, so the corners run parallel to the screen's). False = off (the frame keeps its look).
     */
    public static boolean applyPanel(final View frame) {
        if (frame == null) return false;
        if (!on(frame.getContext())) {
            setPlace(frame, null);
            return false;
        }
        final float d = frame.getResources().getDisplayMetrics().density;
        final float inset = INSET_DP * d;
        final float corner = Math.max(inset * 2f, displayCorner(frame, d) - inset);
        final com.loxy.drawing.typing.KeyboardLook look = LoxyKbSettings.look();
        frame.setBackground(look.veil == 0 ? null : new LoxyKbStyler.Veil(frame, look.veil));
        setTint(frame, look.tint);
        frame.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(final View v, final Outline o) {
                final int i = Math.round(inset);
                final int w = v.getWidth();
                final int h = v.getHeight();
                if (w <= 2 * i || h <= i) {
                    o.setEmpty();
                    return;
                }
                o.setRoundRect(i, 0, w - i, h - i, Math.min(corner, (h - i) / 2f));
            }
        });
        return setPlace(frame, PANEL_PLACE);
    }

    private static float displayCorner(final View v, final float d) {
        if (Build.VERSION.SDK_INT >= 31) {
            Display disp = v.getDisplay();
            if (disp == null) disp = v.getContext().getDisplay();
            if (disp != null) {
                final RoundedCorner rc = disp.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT);
                if (rc != null && rc.getRadius() > 0) return rc.getRadius();
            }
        }
        return 30f * d;
    }

    // ------------------------------------------------------------------ the pressed key

    /** The glass over the pressed key: one view in a layer over the window content. */
    private final View mHost;
    private final float mDensity;
    private Layer mLayer;
    private View mGlass;
    private final int[] mHostLoc = new int[2];
    private final int[] mLayerLoc = new int[2];
    private final android.graphics.Rect mRect = new android.graphics.Rect();
    private float mRadius;
    private Key mKey;
    private final LoxySpringValue mShown;

    /** [host] = the main keyboard view (key coordinates are in its padded space). */
    public LoxyKeyGlass(final View host) {
        mHost = host;
        mDensity = host.getResources().getDisplayMetrics().density;
        mShown = new LoxySpringValue(0f, new float[] {900f, 0.62f}, (v, vel, settled) -> {
            final View g = mGlass;
            if (g == null) return;
            final float s = 0.86f + 0.14f * Math.max(0f, v);
            g.setScaleX(s);
            g.setScaleY(s);
            g.setAlpha(Math.max(0f, Math.min(1f, v)));
            if (settled && v < 0.01f) g.setVisibility(View.INVISIBLE);
        });
    }

    /** The finger is down on [key]: the key turns into glass (a spring up out of the key). */
    public void show(final Key key) {
        if (key == null || key.isSpacer() || !ensureLayer()) return;
        mKey = key;
        mHost.getLocationInWindow(mHostLoc);
        mLayer.getLocationInWindow(mLayerLoc);
        final int l = mHostLoc[0] - mLayerLoc[0] + mHost.getPaddingLeft() + key.getX();
        final int t = mHostLoc[1] - mLayerLoc[1] + mHost.getPaddingTop() + key.getY();
        mRect.set(l, t, l + key.getWidth(), t + key.getHeight());
        mRadius = Math.min(key.getWidth(), key.getHeight()) * LoxyKbTokens.KEY_ROUNDNESS;
        mGlass.layout(mRect.left, mRect.top, mRect.right, mRect.bottom);
        mGlass.setPivotX(mRect.width() / 2f);
        mGlass.setPivotY(mRect.height() / 2f);
        mGlass.invalidateOutline();
        mGlass.setVisibility(View.VISIBLE);
        if (mShown.value() < 0.05f) mShown.snapTo(0.05f);
        mShown.animateTo(1f);
    }

    /** The finger left [key]: the glass gives the key back. */
    public void hide(final Key key) {
        if (mGlass == null || (key != null && key != mKey)) return;
        mShown.animateTo(0f);
    }

    private boolean ensureLayer() {
        if (mLayer != null && mLayer.getParent() != null) return true;
        final View root = mHost.getRootView();
        final ViewGroup content = root == null ? null : (ViewGroup) root.findViewById(android.R.id.content);
        if (content == null) return false;
        mLayer = new Layer(mHost.getContext());
        mGlass = new View(mHost.getContext());
        mGlass.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(final View v, final Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(),
                        Math.min(mRadius, Math.min(v.getWidth(), v.getHeight()) / 2f));
            }
        });
        mGlass.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        mGlass.setVisibility(View.INVISIBLE);
        if (!setPlace(mGlass, KEY_PLACE)) {
            mLayer = null;
            mGlass = null;
            return false;
        }
        mLayer.addView(mGlass);
        content.addView(mLayer, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        return true;
    }

    /** Full-window, touch-transparent layer that keeps the key glass where the last key put it. */
    private final class Layer extends FrameLayout {
        Layer(final Context c) {
            super(c);
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }

        @Override
        protected void onLayout(final boolean changed, final int l, final int t, final int r, final int b) {
            if (mGlass != null && !mRect.isEmpty()) {
                mGlass.layout(mRect.left, mRect.top, mRect.right, mRect.bottom);
            }
        }

        @Override
        public boolean onTouchEvent(final android.view.MotionEvent e) {
            return false;
        }
    }
}
