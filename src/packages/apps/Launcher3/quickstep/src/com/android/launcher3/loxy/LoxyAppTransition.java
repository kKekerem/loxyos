/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import static com.android.launcher3.loxy.LoxyLauncherStyle.ICON_RADIUS_RATIO;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Loxy Motion Studio app open / close variants (loxy_motion_open / loxy_motion_close, 0..9).
 *
 * <p>Opening: AOSP drives the launch with a progress animator. For the variants 1..9 the
 * animator is only used as a clock: its length is the settle time of the variant's spring and
 * every geometric value is taken from the analytic step response of that spring (no easing
 * curves, no design durations). Variant 0 keeps the AOSP path (with the squircle start radius).
 *
 * <ul>
 *   <li>0 squircle bloom from the icon (AOSP path)</li>
 *   <li>1 parabolic rise: separate x / y springs, the window travels on a curve</li>
 *   <li>2 spring overshoot: under damped, the window grows ~3 % past the screen and settles</li>
 *   <li>3 depth push: home recedes and shrinks while the app comes forward</li>
 *   <li>4 magnetic centre: grows from the screen centre instead of the icon</li>
 *   <li>5 fluid sheet: rises from the bottom edge</li>
 *   <li>6 side panel: slides in from the side of the icon</li>
 *   <li>7 digital grid: block by block reveal around the icon</li>
 *   <li>8 clean: critically damped, no bounce</li>
 *   <li>9 massive zoom: starts large and zooms down</li>
 * </ul>
 *
 * <p>Closing uses {@code RectFSpringAnim} (already spring based); the variants change the x / y
 * springs, the target (centre, bottom edge, side), the path quantisation (grid) and the home
 * reveal scale.
 */
public final class LoxyAppTransition {

    private static final String TAG = "LoxyAppTransition";

    public static final int V_SQUIRCLE_BLOOM = 0;
    public static final int V_PARABOLIC = 1;
    public static final int V_OVERSHOOT = 2;
    public static final int V_DEPTH = 3;
    public static final int V_MAGNETIC = 4;
    public static final int V_SHEET = 5;
    public static final int V_SIDE = 6;
    public static final int V_GRID = 7;
    public static final int V_CLEAN = 8;
    public static final int V_ZOOM = 9;

    /** Spring progress is considered settled below this distance to 1. */
    private static final float SETTLE_EPSILON = 0.002f;
    private static final long MIN_DURATION_MS = 200L;
    private static final long MAX_DURATION_MS = 1200L;

    /** Per frame output of a detached (not icon bound) open variant. */
    public static final class Frame {
        public float windowAlpha = 1f;
        public float cornerRadius;
        public float iconAlpha;
    }

    private final int mVariant;
    private final Spring mMain;
    private final Spring mX;
    private final Spring mY;
    private final long mDurationMs;
    private final float mDurationSec;
    private final RectF mIconScreen;
    private final float mDisplayRadius;

    private final RectF mTmpF = new RectF();
    private final Matrix mTmpMatrix = new Matrix();
    private final float[] mTmpPt = new float[2];

    private LoxyAppTransition(int variant, float k, float z, @NonNull RectF iconScreen,
            float displayRadius) {
        mVariant = variant;
        mIconScreen = new RectF(iconScreen);
        mDisplayRadius = displayRadius;
        switch (variant) {
            case V_PARABOLIC:
                mMain = new Spring(k * 0.85f, Math.max(z, 0.8f));
                mX = new Spring(k * 0.42f, Math.max(z, 0.92f));
                mY = new Spring(k * 1.5f, Math.max(z, 0.8f));
                break;
            case V_OVERSHOOT:
                mMain = new Spring(k, clamp(z, 0.5f, 0.78f));
                mX = mMain;
                mY = mMain;
                break;
            case V_DEPTH:
                mMain = new Spring(k * 0.9f, Math.max(z, 0.8f));
                mX = mMain;
                mY = mMain;
                break;
            case V_CLEAN:
                mMain = new Spring(k, 1f);
                mX = mMain;
                mY = mMain;
                break;
            default:
                mMain = new Spring(k, z);
                mX = mMain;
                mY = mMain;
                break;
        }
        float settle = Math.max(mMain.settleSec(), Math.max(mX.settleSec(), mY.settleSec()));
        long ms = Math.round(settle * 1000f);
        mDurationMs = Math.max(MIN_DURATION_MS, Math.min(MAX_DURATION_MS, ms));
        mDurationSec = mDurationMs / 1000f;
    }

    /**
     * Returns the open transition for the selected variant, or null for variant 0 / any problem
     * (the caller then keeps the AOSP path).
     *
     * @param iconScreenBounds launcher icon bounds in screen coordinates
     * @param displayCornerRadius window corner radius at rest
     */
    @Nullable
    public static LoxyAppTransition forOpen(@NonNull Context context,
            @NonNull RectF iconScreenBounds, float displayCornerRadius) {
        try {
            int variant = LoxyMotion.appVariant(context, true);
            if (variant == V_SQUIRCLE_BLOOM) {
                return null;
            }
            float[] s = LoxyMotion.appSpring(context, true);
            if (s == null) {
                return null;
            }
            return new LoxyAppTransition(variant, s[0], s[1], iconScreenBounds,
                    displayCornerRadius);
        } catch (RuntimeException e) {
            Log.w(TAG, "Open variant unavailable, using AOSP", e);
            return null;
        }
    }

    public int variant() {
        return mVariant;
    }

    /** Length of the clock animator: the settle time of the variant's springs. */
    public long durationMs() {
        return mDurationMs;
    }

    /** True when the window does not grow out of the icon (4, 5, 6, 7, 9). */
    public boolean isDetached() {
        return mVariant == V_MAGNETIC || mVariant == V_SHEET || mVariant == V_SIDE
                || mVariant == V_GRID || mVariant == V_ZOOM;
    }

    private float time(float fraction) {
        return fraction * mDurationSec;
    }

    /** Raw main spring progress (may overshoot 1 for under damped springs). */
    public float mainProgress(float fraction) {
        return fraction >= 1f ? 1f : mMain.value(time(fraction));
    }

    /** Progress for the AOSP icon geometry (size, crop, radius); 1 for detached variants. */
    public float geometryProgress(float fraction) {
        if (isDetached()) {
            return 1f;
        }
        return Math.min(1f, mainProgress(fraction));
    }

    /** Horizontal travel progress (separate spring for the parabolic variant). */
    public float xProgress(float fraction) {
        if (isDetached() || fraction >= 1f) {
            return 1f;
        }
        return mX.value(time(fraction));
    }

    /** Vertical travel progress (separate spring for the parabolic variant). */
    public float yProgress(float fraction) {
        if (isDetached() || fraction >= 1f) {
            return 1f;
        }
        return mY.value(time(fraction));
    }

    /**
     * Variant 2: scales the window past its final size by the visible part of the spring
     * overshoot. No-op for the other variants.
     */
    public void applyOvershoot(float fraction, @NonNull Matrix matrix, @NonNull Rect crop) {
        if (mVariant != V_OVERSHOOT) {
            return;
        }
        float p = mainProgress(fraction);
        if (p <= 1f) {
            return;
        }
        float s = 1f + (p - 1f) * LoxyLauncherStyle.MOTION_OVERSHOOT_GAIN;
        mTmpF.set(crop);
        matrix.mapRect(mTmpF);
        matrix.postScale(s, s, mTmpF.centerX(), mTmpF.centerY());
    }

    /**
     * Detached variants: {@code matrix} / {@code crop} hold the final (resting) placement of the
     * window on entry and the frame's placement on exit.
     */
    public void applyDetached(float fraction, @NonNull Matrix matrix, @NonNull Rect crop,
            @NonNull Frame out) {
        float p = mainProgress(fraction);
        float pc = clamp(p, 0f, 1f);
        mTmpF.set(crop);
        matrix.mapRect(mTmpF);
        final float cx = mTmpF.centerX();
        final float cy = mTmpF.centerY();
        final float w = mTmpF.width();
        final float h = mTmpF.height();
        out.iconAlpha = 1f - clamp(pc / 0.2f, 0f, 1f);
        out.windowAlpha = 1f;
        out.cornerRadius = mDisplayRadius;
        switch (mVariant) {
            case V_MAGNETIC: {
                // A square grows out of the screen centre and unfolds to the full window.
                float side = Math.min(crop.width(), crop.height());
                float cw = lerp(side, crop.width(), pc);
                float ch = lerp(side, crop.height(), pc);
                float ccx = crop.exactCenterX();
                float ccy = crop.exactCenterY();
                crop.set(Math.round(ccx - cw / 2f), Math.round(ccy - ch / 2f),
                        Math.round(ccx + cw / 2f), Math.round(ccy + ch / 2f));
                float s = Math.min(1.02f,
                        lerp(LoxyLauncherStyle.MOTION_MAGNETIC_START_SCALE, 1f, p));
                matrix.postScale(s, s, cx, cy);
                out.windowAlpha = clamp(pc / 0.15f, 0f, 1f);
                out.cornerRadius = lerp(side * ICON_RADIUS_RATIO, mDisplayRadius, pc);
                break;
            }
            case V_SHEET: {
                float s = lerp(LoxyLauncherStyle.MOTION_SHEET_START_SCALE, 1f, pc);
                matrix.postScale(s, s, cx, mTmpF.bottom);
                matrix.postTranslate(0f, (1f - pc) * h);
                out.windowAlpha = clamp(pc / 0.05f, 0f, 1f);
                out.cornerRadius = lerp(
                        mDisplayRadius * LoxyLauncherStyle.MOTION_SHEET_RADIUS_FACTOR,
                        mDisplayRadius, pc);
                break;
            }
            case V_SIDE: {
                float dir = mIconScreen.centerX() < cx ? -1f : 1f;
                float s = lerp(LoxyLauncherStyle.MOTION_SIDE_START_SCALE, 1f, pc);
                matrix.postScale(s, s, cx, cy);
                matrix.postTranslate(dir * (1f - pc) * w, 0f);
                out.windowAlpha = clamp(pc / 0.05f, 0f, 1f);
                out.cornerRadius = lerp(
                        mDisplayRadius * LoxyLauncherStyle.MOTION_SIDE_RADIUS_FACTOR,
                        mDisplayRadius, pc);
                break;
            }
            case V_ZOOM: {
                float s = Math.max(0.97f,
                        lerp(LoxyLauncherStyle.MOTION_ZOOM_WINDOW_START_SCALE, 1f, p));
                matrix.postScale(s, s, cx, cy);
                out.windowAlpha = clamp(pc / 0.3f, 0f, 1f);
                out.iconAlpha = 1f - clamp(pc / 0.25f, 0f, 1f);
                break;
            }
            case V_GRID: {
                applyGrid(pc, matrix, crop, out);
                break;
            }
            default:
                break;
        }
    }

    /** Reveals the window block by block, ring after ring around the icon's block. */
    private void applyGrid(float pc, Matrix matrix, Rect crop, Frame out) {
        out.iconAlpha = 1f - clamp(pc / 0.15f, 0f, 1f);
        out.windowAlpha = clamp(pc / 0.06f, 0f, 1f);
        if (pc >= 0.999f || crop.width() <= 0 || crop.height() <= 0) {
            return;
        }
        float cell = Math.max(1f,
                crop.width() / (float) LoxyLauncherStyle.MOTION_GRID_COLUMNS);
        int cols = (int) Math.ceil(crop.width() / cell);
        int rows = (int) Math.ceil(crop.height() / cell);

        // Icon centre in window (crop) coordinates.
        mTmpPt[0] = mIconScreen.centerX();
        mTmpPt[1] = mIconScreen.centerY();
        if (matrix.invert(mTmpMatrix)) {
            mTmpMatrix.mapPoints(mTmpPt);
        }
        int ic = clampInt((int) Math.floor((mTmpPt[0] - crop.left) / cell), 0, cols - 1);
        int ir = clampInt((int) Math.floor((mTmpPt[1] - crop.top) / cell), 0, rows - 1);
        int maxSteps = Math.max(Math.max(ic, cols - 1 - ic), Math.max(ir, rows - 1 - ir)) + 1;
        int k = (int) Math.floor(pc * maxSteps);

        int left = crop.left + Math.round(Math.max(0, ic - k) * cell);
        int top = crop.top + Math.round(Math.max(0, ir - k) * cell);
        int right = Math.min(crop.right,
                crop.left + Math.round((Math.min(cols - 1, ic + k) + 1) * cell));
        int bottom = Math.min(crop.bottom,
                crop.top + Math.round((Math.min(rows - 1, ir + k) + 1) * cell));
        crop.set(left, top, right, bottom);
        out.cornerRadius = cell * LoxyLauncherStyle.MOTION_GRID_BLOCK_RADIUS;
    }

    // ---------------------------------------------------------------------------- home content

    /**
     * Adjusts the AOSP launcher content scales {from, to} in place for the depth push (3) and
     * massive zoom (9) variants. Opening changes the end scale, closing the start scale.
     */
    public static void adjustContentScales(@NonNull Context context, boolean opening,
            @NonNull float[] scales) {
        if (scales.length < 2) {
            return;
        }
        int v = LoxyMotion.appVariant(context, opening);
        float target;
        if (v == V_DEPTH) {
            target = LoxyLauncherStyle.MOTION_DEPTH_HOME_SCALE;
        } else if (v == V_ZOOM) {
            target = LoxyLauncherStyle.MOTION_ZOOM_HOME_SCALE;
        } else {
            return;
        }
        if (opening) {
            scales[1] = target;
        } else {
            scales[0] = target;
        }
    }

    /** Start scale of the home reveal when returning home (AOSP 0.85). */
    public static float homeRevealFromSize(@NonNull Context context, float aospFromSize) {
        int v = LoxyMotion.appVariant(context, false);
        if (v == V_DEPTH) {
            return LoxyLauncherStyle.MOTION_DEPTH_HOME_SCALE * 0.9f;
        } else if (v == V_ZOOM) {
            return LoxyLauncherStyle.MOTION_ZOOM_HOME_SCALE;
        }
        return aospFromSize;
    }

    // ---------------------------------------------------------------------------- closing

    /**
     * Tunes the RectFSpringAnim springs for the selected close variant.
     *
     * @param cfg {stiffnessX, dampingX, stiffnessY, dampingY, rectStiffness}, AOSP values on
     *            entry, modified in place. Untouched when the settings cannot be read.
     */
    public static void tuneCloseSprings(@Nullable Context context, @NonNull float[] cfg) {
        if (context == null || cfg.length < 5 || cfg[2] <= 0f) {
            return;
        }
        float[] s = LoxyMotion.appSpring(context, false);
        if (s == null) {
            return;
        }
        int v = LoxyMotion.appVariant(context, false);
        float ratioX = cfg[0] / cfg[2];
        float ratioRect = cfg[4] / cfg[2];
        float k = s[0];
        float z = s[1];
        float kx = k * ratioX;
        float ky = k;
        float kr = k * ratioRect;
        float zx = z;
        float zy = z;
        switch (v) {
            case V_PARABOLIC:
                // Slow x, fast y: the window falls into the icon on a curve.
                kx *= 0.45f;
                ky *= 1.25f;
                zx = Math.max(z, 0.9f);
                break;
            case V_OVERSHOOT:
                zx = clamp(z, 0.45f, 0.62f);
                zy = zx;
                break;
            case V_CLEAN:
                zx = 1f;
                zy = 1f;
                break;
            case V_DEPTH:
                zx = Math.max(z, 0.8f);
                zy = zx;
                break;
            default:
                break;
        }
        cfg[0] = kx;
        cfg[1] = zx;
        cfg[2] = ky;
        cfg[3] = zy;
        cfg[4] = kr;
    }

    /** Close variant 7: path quantisation step in px, 0 when not used. */
    public static float closeStepPx(@Nullable Context context, @NonNull RectF startRect) {
        if (context == null) {
            return 0f;
        }
        if (LoxyMotion.appVariant(context, false) != V_GRID) {
            return 0f;
        }
        return Math.max(startRect.width(), startRect.height())
                / LoxyLauncherStyle.MOTION_GRID_CLOSE_STEPS;
    }

    /** Close variant id (0..9). */
    public static int closeVariant(@NonNull Context context) {
        return LoxyMotion.appVariant(context, false);
    }

    /** True when the closing window does not return into its icon (4 centre, 5 sheet, 6 side). */
    public static boolean isDetachedClose(int variant) {
        return variant == V_MAGNETIC || variant == V_SHEET || variant == V_SIDE;
    }

    /** True when the detached close target keeps the window corner radius (sheet / side). */
    public static boolean keepsWindowRadiusOnClose(int variant) {
        return variant == V_SHEET || variant == V_SIDE;
    }

    /**
     * Target rect (launcher / screen coordinates) of a detached close.
     *
     * @param anchorX x of the app's launcher icon centre, NaN when unknown
     */
    @NonNull
    public static RectF detachedCloseTarget(int variant, float screenW, float screenH,
            float iconSize, float anchorX) {
        switch (variant) {
            case V_SHEET:
                return new RectF(screenW * 0.05f, screenH * 1.02f,
                        screenW * 0.95f, screenH * 1.92f);
            case V_SIDE: {
                boolean toLeft = !Float.isNaN(anchorX) && anchorX < screenW / 2f;
                return toLeft
                        ? new RectF(-screenW * 0.92f, screenH * 0.05f,
                                -screenW * 0.02f, screenH * 0.95f)
                        : new RectF(screenW * 1.02f, screenH * 0.05f,
                                screenW * 1.92f, screenH * 0.95f);
            }
            case V_MAGNETIC:
            default: {
                float half = Math.max(1f, iconSize) / 2f;
                return new RectF(screenW / 2f - half, screenH / 2f - half,
                        screenW / 2f + half, screenH / 2f + half);
            }
        }
    }

    // ---------------------------------------------------------------------------- helpers

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    private static int clampInt(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    /** Unit mass damped spring released from 0 towards 1 with zero velocity. */
    static final class Spring {
        final double mOmega;
        final double mZeta;

        Spring(float stiffness, float dampingRatio) {
            mOmega = Math.sqrt(Math.max(1f, stiffness));
            mZeta = Math.max(0.05f, dampingRatio);
        }

        /** Analytic step response at {@code t} seconds. */
        float value(float t) {
            if (t <= 0f) {
                return 0f;
            }
            double w = mOmega;
            double z = mZeta;
            double x;
            if (Math.abs(z - 1d) < 1e-3) {
                x = 1d - Math.exp(-w * t) * (1d + w * t);
            } else if (z < 1d) {
                double wd = w * Math.sqrt(1d - z * z);
                double e = Math.exp(-z * w * t);
                x = 1d - e * (Math.cos(wd * t) + (z * w / wd) * Math.sin(wd * t));
            } else {
                double r = Math.sqrt(z * z - 1d);
                double r1 = -w * (z - r);
                double r2 = -w * (z + r);
                x = 1d + (r2 * Math.exp(r1 * t) - r1 * Math.exp(r2 * t)) / (r1 - r2);
            }
            return (float) x;
        }

        /** Last time (s) the response is further than SETTLE_EPSILON from rest. */
        float settleSec() {
            float last = 0f;
            for (int i = 1; i <= 750; i++) {
                float t = i * 0.004f;
                if (Math.abs(1f - value(t)) > SETTLE_EPSILON) {
                    last = t;
                }
            }
            return last + 0.004f;
        }
    }
}
