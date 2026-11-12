/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Hands an interrupted app launch over to the swipe gesture (LOXY_YAPILACAKLAR_1111 item 89).
 *
 * <p>Swiping home while the launch animation still runs makes Shell merge the recents transition
 * into the launch remote. The remote cancels the launch and finishes it at once. The window then
 * jumped to full screen and the gesture took it from there. In a quick open / close test the
 * launch was never seen (user: "the app comes straight onto the screen without any animation").
 *
 * <p>The launch animation records the on-screen geometry of the opening window every frame. The
 * cancel freezes the last one. The swipe handler's {@code TaskViewSimulator} then starts from
 * that geometry. A critically damped spring (stiffness of the tuned move spring) hands the window
 * over to the finger, so the window goes on from where the launch left it. If the gesture ends
 * while the hand-off still runs, the home animation starts from the blended geometry too.
 */
public final class LoxyLaunchHandoff {

    private static final String TAG = "LoxyLaunchHandoff";

    /** A recorded frame older than this at the cancel is not the one on screen. */
    private static final long FRESH_FRAME_MS = 150L;
    /**
     * Without a cancel callback (the launch remote can be finished by paths that never reach
     * LauncherAnimationRunner), the gesture takes the live frame if it is this recent: the
     * launch was cut right before the swipe started.
     */
    private static final long LIVE_TAKE_MS = 300L;
    /** The gesture has to pick the hand-off up this soon after the cancel. */
    private static final long TAKE_WITHIN_MS = 700L;
    /** Hand-off progress below this is done. */
    private static final float SETTLE = 0.002f;

    private static final Object sLock = new Object();

    // Last frame of the running launch.
    private static int sLiveTask = -1;
    private static long sLiveTime;
    private static final RectF sLiveCrop = new RectF();
    private static final RectF sLiveScreen = new RectF();
    private static float sLiveRadius;
    private static float sLiveAlpha = 1f;

    // Frozen by the cancel, taken by the gesture.
    @Nullable private static Residual sFrozen;
    private static long sFrozenTime;

    private LoxyLaunchHandoff() {}

    /**
     * Launch animation, every frame of the opening window. {@code matrix} maps window to screen
     * coordinates (scale and translation only), {@code crop} is the window crop and
     * {@code localRadius} the corner radius in window coordinates.
     */
    public static void recordFrame(int taskId, @NonNull Matrix matrix, @NonNull Rect crop,
            float localRadius, float alpha) {
        if (taskId == -1 || crop.isEmpty()) return;
        synchronized (sLock) {
            sLiveTask = taskId;
            sLiveTime = SystemClock.uptimeMillis();
            sLiveCrop.set(crop);
            matrix.mapRect(sLiveScreen, sLiveCrop);
            sLiveRadius = matrix.mapRadius(localRadius);
            sLiveAlpha = Math.max(0f, Math.min(1f, alpha));
        }
    }

    /** Launch remote cancelled (merged into another transition or aborted). Binder thread. */
    public static void onLaunchCancelled() {
        synchronized (sLock) {
            long now = SystemClock.uptimeMillis();
            if (sLiveTask == -1 || now - sLiveTime > FRESH_FRAME_MS) return;
            sFrozen = new Residual(sLiveTask, sLiveCrop, sLiveScreen, sLiveRadius, sLiveAlpha);
            sFrozenTime = now;
            sLiveTask = -1;
        }
    }

    /**
     * Swipe handler, when the recents animation starts: the frozen launch frame of
     * {@code taskId}, or null when no launch of that task was just interrupted.
     */
    @Nullable
    public static Residual take(@NonNull Context context, int taskId) {
        Residual r;
        long age;
        synchronized (sLock) {
            long now = SystemClock.uptimeMillis();
            r = sFrozen;
            age = now - sFrozenTime;
            sFrozen = null;
            if (r == null && sLiveTask == taskId && now - sLiveTime <= LIVE_TAKE_MS) {
                // The last frame the launch drew (frames at the end of the path are not
                // recorded, so a launch that completed leaves nothing fresh behind).
                r = new Residual(sLiveTask, sLiveCrop, sLiveScreen, sLiveRadius, sLiveAlpha);
                age = now - sLiveTime;
            }
            sLiveTask = -1;
        }
        if (r == null) {
            Log.d(TAG, "no hand-off: no interrupted launch of task " + taskId);
            return null;
        }
        if (r.mTaskId != taskId || age > TAKE_WITHIN_MS) {
            Log.d(TAG, "no hand-off: task " + taskId + " frozen " + r.mTaskId + " age " + age);
            return null;
        }
        float k = 900f;
        try {
            k = LoxyMotionTuning.read(context, 0, true).move[0];
        } catch (RuntimeException e) {
            Log.w(TAG, "move spring unavailable, baseline stiffness", e);
        }
        r.mOmega = (float) Math.sqrt(Math.max(100f, k));
        Log.d(TAG, "hand-off task " + taskId + " from " + r.mScreen + " alpha " + r.mAlpha);
        return r;
    }

    /** The frozen launch frame and the spring that hands it over to the gesture. */
    public static final class Residual {
        private final int mTaskId;
        private final RectF mCrop;
        private final RectF mScreen;
        private final float mRadius;
        private final float mAlpha;
        private float mOmega = 30f;
        private long mStart = -1L;

        Residual(int taskId, RectF crop, RectF screen, float radius, float alpha) {
            mTaskId = taskId;
            mCrop = new RectF(crop);
            mScreen = new RectF(screen);
            mRadius = radius;
            mAlpha = alpha;
        }

        public int taskId() {
            return mTaskId;
        }

        /**
         * Share of the launch frame in the window geometry: 1 at the hand-off, 0 once the
         * gesture owns the window. Critically damped spring step response, (1 + wt) e^-wt,
         * clocked from the first frame that asks.
         */
        public float progress(long nowMs) {
            if (mStart < 0) mStart = nowMs;
            float wt = mOmega * (nowMs - mStart) / 1000f;
            float p = (1f + wt) * (float) Math.exp(-wt);
            return p < SETTLE ? 0f : p;
        }

        /** Moves the gesture's crop and screen rect toward the launch frame by {@code p}. */
        public void blend(float p, @NonNull RectF crop, @NonNull RectF screen) {
            lerp(crop, mCrop, p);
            lerp(screen, mScreen, p);
        }

        /** On-screen corner radius at {@code p}, from the gesture's on-screen radius. */
        public float radius(float p, float gestureRadius) {
            return gestureRadius + (mRadius - gestureRadius) * p;
        }

        /** Window alpha at {@code p}: the launch's cross-fade with the icon fades back to 1. */
        public float alpha(float p) {
            return 1f + (mAlpha - 1f) * p;
        }

        private static void lerp(RectF from, RectF to, float p) {
            from.set(from.left + (to.left - from.left) * p,
                    from.top + (to.top - from.top) * p,
                    from.right + (to.right - from.right) * p,
                    from.bottom + (to.bottom - from.bottom) * p);
        }
    }
}
