/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.view.View;

import androidx.annotation.Nullable;

import com.loxy.common.LoxyCam;

/**
 * The Loxy system glass for launcher views (item 215e, 16 Dec): View.setLoxyGlassPlace of the Loxy framework, by
 * reflection because launcher-src is also built against the public SDK.
 */
public final class LoxySystemGlass {
    private LoxySystemGlass() {}

    /** Whether the glass file makes the part [place] of glass. */
    public static boolean placeOn(View v, String place) {
        return LoxyCam.now().kind(place) != LoxyCam.NONE;
    }

    /** Whether this system has the glass flag at all. */
    public static boolean supported() {
        try {
            View.class.getMethod("setLoxyGlassPlace", String.class);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /**
     * The edge strip alone (View.setLoxyEdge of the Loxy framework): the razor-thin flat strip lit from the top left
     * that every object has, glass or not (15 Dec). False where the system has no such flag.
     */
    public static boolean setEdge(View v, boolean edge) {
        try {
            View.class.getMethod("setLoxyEdge", boolean.class).invoke(v, edge);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** Puts [v] in [place] (null takes it out); false where the system has no glass flag. */
    public static boolean setPlace(View v, @Nullable String place) {
        try {
            View.class.getMethod("setLoxyGlassPlace", String.class).invoke(v, place);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    @Nullable private static java.lang.reflect.Method sStamps;
    private static boolean sStampsAsked;

    /**
     * 332: the glass of [v] is made of copies of a few shapes (View.setLoxyGlassStamps of the Loxy framework): copy i is
     * [stamps][[which][i]] put in place by six numbers in [state] (scale centre x, y; move x, y; scale; opacity).
     * Whether the glass shows them now; false also where the system does not know them.
     */
    public static boolean setStamps(View v, @Nullable android.graphics.Path[] stamps, @Nullable int[] which,
            @Nullable float[] state) {
        if (!sStampsAsked) {
            sStampsAsked = true;
            try {
                sStamps = View.class.getMethod("setLoxyGlassStamps", android.graphics.Path[].class, int[].class,
                        float[].class);
            } catch (ReflectiveOperationException | RuntimeException e) {
                // a system without them: the icons keep the plate they draw themselves
            }
        }
        if (sStamps == null) return false;
        try {
            return Boolean.TRUE.equals(sStamps.invoke(v, stamps, which, state));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** The colour the glass of [v] is dyed with (its alpha is how strongly), 0 for none. */
    public static void setTint(View v, int color) {
        try {
            View.class.getMethod("setLoxyGlassTint", int.class).invoke(v, color);
        } catch (ReflectiveOperationException | RuntimeException e) {
            // a system without the Loxy glass
        }
    }

    /** 404.2: the colour of the app that [v] belongs to, for glass that takes the colour of its app; 0 for none. */
    public static void setAppHue(View v, int color) {
        try {
            View.class.getMethod("setLoxyGlassAppHue", int.class, boolean.class).invoke(v, color, false);
        } catch (ReflectiveOperationException | RuntimeException e) {
            // a system without the Loxy glass
        }
    }

    /**
     * Item 318: a stock button becomes a capsule of the system glass of [place]: its fill goes, its ink and its press
     * stay. False, and nothing changed, when the place is off or the system has no glass.
     */
    public static boolean dress(View v, String place, int ripple) {
        if (!supported() || !placeOn(v, place)) return false;
        v.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline o) {
                final int w = view.getWidth();
                final int h = view.getHeight();
                if (w < 1 || h < 1) {
                    o.setRoundRect(0, 0, 1, 1, 0.5f);
                    o.setAlpha(0f);
                    return;
                }
                o.setRoundRect(0, 0, w, h, Math.min(w, h) / 2f);
            }
        });
        v.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ripple), null,
                new android.graphics.drawable.ColorDrawable(0xFFFFFFFF)));
        return setPlace(v, place);
    }
}
