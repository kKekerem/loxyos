/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySprings;

/**
 * Loxy Motion Studio values for the app open / close transitions (loxy_motion_open/close,
 * loxy_motion_speed, loxy_motion_bounce). Only spring parameters and corner radii are changed,
 * the AOSP transition structure is kept.
 */
public final class LoxyMotion {

    private static final String TAG = "LoxyMotion";

    /** Corner radius / size ratio of a G2 squircle icon (superellipse n = 4). */
    public static final float SQUIRCLE_ICON_RADIUS_RATIO = 0.5f; // item 269: the window starts from the near-circle icon

    /** Variant 0: "squircle bloom from icon". */
    public static final int VARIANT_SQUIRCLE_BLOOM = 0;

    private LoxyMotion() { }

    /** Tuned {stiffness, dampingRatio} of the selected variant, or null on failure. */
    @Nullable
    public static float[] appSpring(@NonNull Context context, boolean open) {
        try {
            float[] s = LoxySprings.appVariant(context.getContentResolver(), open);
            if (s == null || s.length < 2 || s[0] <= 0f || s[1] <= 0f) {
                return null;
            }
            return s;
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to read motion settings", e);
            return null;
        }
    }

    /** Selected variant id (0..9), 0 when unset or invalid. */
    public static int appVariant(@NonNull Context context, boolean open) {
        try {
            int id = LoxyKeys.getInt(context.getContentResolver(),
                    open ? LoxyKeys.MOTION_APP_OPEN : LoxyKeys.MOTION_APP_CLOSE, 0);
            return (id < 0 || id >= LoxySprings.APP_VARIANTS.length) ? 0 : id;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /**
     * Length of the (AOSP, progress based) app launch animation derived from the open spring:
     * the AOSP 500 ms corresponds to the Madde 24 app launch spring, a stiffer spring scales the
     * time by sqrt(k0 / k) which is how a spring's settle time scales.
     */
    public static long openDurationMs(@NonNull Context context, long aospDurationMs) {
        float[] spring = appSpring(context, true);
        if (spring == null) {
            return aospDurationMs;
        }
        double scale = Math.sqrt(LoxySprings.APP_LAUNCH[0] / spring[0]);
        long d = Math.round(aospDurationMs * scale);
        return Math.max(250L, Math.min(800L, d));
    }
}
