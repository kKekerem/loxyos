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
 * <p>Opening: AOSP drives the launch with a progress animator. For every variant the animator
 * is only used as a clock: its length is the settle time of the variant's springs and every
 * geometric value is taken from the analytic step response of a spring (no easing curves, no
 * design durations). Two springs, both from {@link LoxyMotionTuning}: the <b>move</b> spring
 * places the window, the <b>scale</b> spring sizes it, crops it and morphs its corners from the
 * icon shape to the screen corners. Rotated and inset-cropped launches keep the AOSP path.
 *
 * <ul>
 *   <li>0 Loxy (default): the window grows out of the icon, slides without bounce (ζ 1.0),
 *       squircle corners morph into the screen corners, the icon fades over the window in the
 *       first 30 % of the path</li>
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
 * <p>Closing uses {@code RectFSpringAnim} (already spring based, it keeps the gesture velocity):
 * its x / y springs take the tuned move spring, its rect scale spring the tuned scale spring
 * (both ζ 0.85 at the defaults, a light bounce). The rect scale never passes 1, so the window
 * lands exactly on the icon and the icon fades in under it during the flight (no pop-in at the
 * end). The variants change the springs, the target (centre, bottom edge, side), the path
 * quantisation (grid) and the home reveal scale.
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

    /** Share of the move path over which the launching icon fades out (§2.1). */
    private static final float ICON_FADE_PATH = 0.30f;

    private final int mVariant;
    private final LoxyMotionTuning mTuning;
    /** Scale spring: window size, crop and corners. */
    private final Spring mMain;
    /** Move springs: window position (separate x / y for the parabolic variant). */
    private final Spring mX;
    private final Spring mY;
    private final long mDurationMs;
    private final float mDurationSec;
    private final RectF mIconScreen;
    private final float mDisplayRadius;

    private final RectF mTmpF = new RectF();
    private final Matrix mTmpMatrix = new Matrix();
    private final float[] mTmpPt = new float[2];

    private LoxyAppTransition(int variant, @NonNull LoxyMotionTuning tuning,
            @NonNull RectF iconScreen, float displayRadius) {
        mVariant = variant;
        mTuning = tuning;
        mIconScreen = new RectF(iconScreen);
        mDisplayRadius = displayRadius;
        float mk = tuning.move[0];
        float mz = tuning.move[1];
        float sk = tuning.scale[0];
        float sz = tuning.scale[1];
        switch (variant) {
            case V_PARABOLIC:
                // Slow x, fast y: the window rises on a curve.
                mMain = new Spring(sk, Math.max(sz, 0.8f));
                mX = new Spring(mk * 0.45f, Math.max(mz, 0.92f));
                mY = new Spring(mk * 1.5f, Math.max(mz, 0.8f));
                break;
            case V_OVERSHOOT:
                mMain = new Spring(sk, clamp(sz, 0.5f, 0.78f));
                mX = new Spring(mk, mz);
                mY = mX;
                break;
            case V_DEPTH:
                mMain = new Spring(sk, Math.max(sz, 0.8f));
                mX = new Spring(mk, Math.max(mz, 0.8f));
                mY = mX;
                break;
            case V_CLEAN:
                mMain = new Spring(sk, 1f);
                mX = new Spring(mk, 1f);
                mY = mX;
                break;
            default:
                mMain = new Spring(sk, sz);
                mX = new Spring(mk, mz);
                mY = mX;
                break;
        }
        float settle = Math.max(mMain.settleSec(), Math.max(mX.settleSec(), mY.settleSec()));
        long ms = Math.round(settle * 1000f);
        mDurationMs = Math.max(MIN_DURATION_MS, Math.min(MAX_DURATION_MS, ms));
        mDurationSec = mDurationMs / 1000f;
    }

    /**
     * Returns the open transition for the selected variant (0..9), or null on any problem (the
     * caller then keeps the AOSP path).
     *
     * @param iconScreenBounds launcher icon bounds in screen coordinates
     * @param displayCornerRadius window corner radius at rest
     */
    @Nullable
    public static LoxyAppTransition forOpen(@NonNull Context context,
            @NonNull RectF iconScreenBounds, float displayCornerRadius) {
        try {
            int variant = LoxyMotion.appVariant(context, true);
            LoxyMotionTuning tuning = LoxyMotionTuning.read(context, variant, true);
            return new LoxyAppTransition(variant, tuning, iconScreenBounds,
                    displayCornerRadius);
        } catch (RuntimeException e) {
            Log.w(TAG, "Open variant unavailable, using AOSP", e);
            return null;
        }
    }

    @NonNull
    public LoxyMotionTuning tuning() {
        return mTuning;
    }

    /**
     * Alpha of the launching icon over the window: it fades out during the first 30 % of the
     * move path (§2.1). Detached variants handle their icon in {@link #applyDetached}.
     */
    public float iconAlpha(float fraction, float startAlpha) {
        if (fraction <= 0f) {
            return startAlpha;
        }
        float path = clamp(Math.max(xProgress(fraction), yProgress(fraction)), 0f, 1f);
        return startAlpha * (1f - clamp(path / ICON_FADE_PATH, 0f, 1f));
    }

    /**
     * Window corner radius: from the icon shape radius to the screen corner radius on the scale
     * spring; loxy_motion_corner sets how much of that morph is used (0 = screen corners all
     * the way).
     */
    public float windowRadius(float fraction, float iconRadius, float screenRadius) {
        float start = screenRadius + (iconRadius - screenRadius) * mTuning.corner;
        float g = geometryProgress(fraction);
        return start + (screenRadius - start) * g;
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

    /** Home scale behind the app for a variant: loxy_motion_home_scale, deeper for 3, 9 zooms. */
    private static float homeScaleFor(int variant, LoxyMotionTuning tuning) {
        if (variant == V_DEPTH) {
            // Depth push: further back than the tuned scale (0.92 -> 0.80 at the defaults).
            return tuning.homeScale * (LoxyLauncherStyle.MOTION_DEPTH_HOME_SCALE
                    / LoxyMotionTuning.HOME_SCALE_DEFAULT);
        } else if (variant == V_ZOOM) {
            return LoxyLauncherStyle.MOTION_ZOOM_HOME_SCALE;
        }
        return tuning.homeScale;
    }

    /**
     * Sets the AOSP launcher content scales {from, to} in place: home shrinks to
     * loxy_motion_home_scale behind an opening app (depth push 3 further, massive zoom 9 grows
     * instead). Opening changes the end scale, closing the start scale.
     */
    public static void adjustContentScales(@NonNull Context context, boolean opening,
            @NonNull float[] scales) {
        if (scales.length < 2) {
            return;
        }
        int v = LoxyMotion.appVariant(context, opening);
        float target = homeScaleFor(v, LoxyMotionTuning.read(context, v, opening));
        if (opening) {
            scales[1] = target;
        } else {
            scales[0] = target;
        }
    }

    /** Start scale of the home reveal when returning home (AOSP 0.85). */
    public static float homeRevealFromSize(@NonNull Context context, float aospFromSize) {
        try {
            int v = LoxyMotion.appVariant(context, false);
            LoxyMotionTuning tuning = LoxyMotionTuning.read(context, v, false);
            if (v == V_DEPTH) {
                return homeScaleFor(v, tuning) * 0.9f;
            }
            return homeScaleFor(v, tuning);
        } catch (RuntimeException e) {
            return aospFromSize;
        }
    }

    /**
     * Spring clock for the home content scale: an interpolator that follows the step response
     * of the tuned scale spring, and the animator length (its settle time). Replaces the AOSP
     * eased fixed-length content scale.
     */
    public static final class SpringClock implements android.animation.TimeInterpolator {
        private final Spring mSpring;
        public final long durationMs;
        private final float mDurationSec;

        SpringClock(Spring spring) {
            mSpring = spring;
            long ms = Math.round(spring.settleSec() * 1000f);
            durationMs = Math.max(MIN_DURATION_MS, Math.min(MAX_DURATION_MS, ms));
            mDurationSec = durationMs / 1000f;
        }

        @Override
        public float getInterpolation(float fraction) {
            return fraction >= 1f ? 1f : mSpring.value(fraction * mDurationSec);
        }
    }

    /** Clock of the home content scale for an opening / closing transition. */
    @NonNull
    public static SpringClock contentScaleClock(@NonNull Context context, boolean opening) {
        int v = LoxyMotion.appVariant(context, opening);
        LoxyMotionTuning tuning = LoxyMotionTuning.read(context, v, opening);
        float z = v == V_CLEAN ? 1f : tuning.scale[1];
        return new SpringClock(new Spring(tuning.scale[0], z));
    }

    /**
     * Wallpaper zoom factor for the app launch depth: loxy_motion_wall_scale relative to its
     * default (1.06 keeps the AOSP depth, 1.00 no zoom, 1.40 the strongest zoom). Clamped by
     * the caller.
     */
    /**
     * Item 119: the Loxy springs run in real time. Their animators are only clocks, and the
     * global animator duration scale (0.7 since the 10 Nov first boot) would otherwise squeeze
     * the spring physics by 1 / 0.7 (the window grew in ~300 ms, the app seemed to appear at
     * once). The speed of the Loxy motion is loxy_motion_speed. Animations off (0) stay off.
     */
    public static long realTimeMs(long springMs) {
        float scale = android.animation.ValueAnimator.getDurationScale();
        if (scale <= 0f || Math.abs(scale - 1f) < 0.01f) {
            return springMs;
        }
        return Math.round(springMs / scale);
    }

    /**
     * Item 119: share (0..1) of the AOSP launch scrim blur radius: 0 when "Duvar kağıdı
     * bulanıklığı" (loxy_motion_wall_blur) is off or the quality tier is weak, otherwise
     * "Bulanıklık düzeyi" (loxy_motion_blur_level).
     */
    public static float launchBlurScale(@NonNull Context context) {
        try {
            int v = LoxyMotion.appVariant(context, true);
            LoxyMotionTuning tuning = LoxyMotionTuning.read(context, v, true);
            return tuning.wallBlur ? Math.max(0f, Math.min(1f, tuning.blurLevel)) : 0f;
        } catch (RuntimeException e) {
            return 1f;
        }
    }

    public static float wallpaperDepthFactor(@NonNull Context context) {
        try {
            int v = LoxyMotion.appVariant(context, true);
            LoxyMotionTuning tuning = LoxyMotionTuning.read(context, v, true);
            return (tuning.wallScale - 1f) / (LoxyMotionTuning.WALL_SCALE_DEFAULT - 1f);
        } catch (RuntimeException e) {
            return 1f;
        }
    }

    // ---------------------------------------------------------------------------- closing

    /**
     * Tunes the RectFSpringAnim springs for the selected close variant: the x / y springs take
     * the tuned move spring, the rect scale spring the tuned scale spring. The AOSP stiffnesses
     * are scaled by the tuned stiffness over its default (the defaults keep the AOSP speed of a
     * return home), the damping ratios are the tuned ones (0.85 at the defaults).
     *
     * @param cfg {stiffnessX, dampingX, stiffnessY, dampingY, rectStiffness, rectDamping}, AOSP
     *            values on entry (rectDamping may be NaN = AOSP), modified in place. Untouched
     *            when the settings cannot be read.
     */
    public static void tuneCloseSprings(@Nullable Context context, @NonNull float[] cfg) {
        if (context == null || cfg.length < 6 || cfg[2] <= 0f) {
            return;
        }
        int v = LoxyMotion.appVariant(context, false);
        LoxyMotionTuning t = LoxyMotionTuning.read(context, v, false);
        float moveFactor = t.move[0] / LoxyMotionTuning.MOVE_STIFFNESS_DEFAULT;
        float scaleFactor = t.scale[0] / LoxyMotionTuning.SCALE_STIFFNESS_DEFAULT;
        float kx = cfg[0] * moveFactor;
        float ky = cfg[2] * moveFactor;
        float kr = cfg[4] * scaleFactor;
        float z = t.move[1];
        float zx = z;
        float zy = z;
        float zr = t.scale[1];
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
                zr = 1f;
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
        cfg[5] = zr;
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
