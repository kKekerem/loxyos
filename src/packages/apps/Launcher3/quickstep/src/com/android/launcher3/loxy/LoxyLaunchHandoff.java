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

import java.util.function.Predicate;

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

    // Last frame of the swipe-home window animation (window flying to its icon).
    private static int sCloseTask = -1;
    private static long sCloseTime;
    private static final RectF sCloseCrop = new RectF();
    private static final RectF sCloseScreen = new RectF();
    private static float sCloseRadius;
    private static float sCloseAlpha = 1f;
    /** A close frame older than this is no longer on screen. */
    private static final long CLOSE_FRESH_MS = 150L;

    // A close cut short by another app's launch: that launch opens from here.
    @Nullable private static Residual sCut;
    private static long sCutTime;
    /** The other app's launch has to start this soon after the cut. */
    private static final long CUT_TAKE_MS = 700L;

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

    /**
     * Swipe-home window animation, every frame of the closing window (same arguments as
     * {@link #recordFrame}).
     */
    public static void recordCloseFrame(int taskId, @NonNull Matrix matrix, @NonNull Rect crop,
            float localRadius, float alpha) {
        if (taskId == -1 || crop.isEmpty()) return;
        synchronized (sLock) {
            sCloseTask = taskId;
            sCloseTime = SystemClock.uptimeMillis();
            sCloseCrop.set(crop);
            matrix.mapRect(sCloseScreen, sCloseCrop);
            sCloseRadius = matrix.mapRadius(localRadius);
            sCloseAlpha = Math.max(0f, Math.min(1f, alpha));
        }
    }

    /**
     * The swipe-home close was cut because another app was launched (user, 12 Nov: "for another
     * app the close speeds up; if it does not land soon, the new app goes on from where it is").
     * Freezes the closing window's last frame for that launch.
     */
    public static void markCloseCut() {
        synchronized (sLock) {
            long now = SystemClock.uptimeMillis();
            if (sCloseTask == -1 || now - sCloseTime > CLOSE_FRESH_MS) return;
            sCut = new Residual(sCloseTask, sCloseCrop, sCloseScreen, sCloseRadius, sCloseAlpha);
            sCutTime = now;
        }
    }

    /** The launch animation of the next app: the cut close's frame to open from, or null. */
    @Nullable
    public static Residual takeCutClose(@NonNull Context context) {
        Residual r;
        synchronized (sLock) {
            r = sCut;
            sCut = null;
            if (r != null && SystemClock.uptimeMillis() - sCutTime > CUT_TAKE_MS) r = null;
        }
        if (r == null) return null;
        r.mOmega = omega(context);
        Log.d(TAG, "open from the cut close of task " + r.mTaskId + " at " + r.mScreen);
        return r;
    }

    // Launch during a swipe home (UI thread). Android 17 resumes the launcher when the recents
    // transition starts, so the !hasBeenResumed() deferral of Launcher#startActivitySafely never
    // applied: an icon tapped during the landing launched at once, the recents finish clobbered
    // it, the closing window vanished in the air and the tapped app jumped to full screen
    // (12 Nov, 17th build). The swipe handler now holds the launch until it finished to home.
    @Nullable private static Object sDeferOwner;
    @Nullable private static Predicate<Runnable> sDefer;

    public static void setLaunchDeferrer(@NonNull Object owner, @NonNull Predicate<Runnable> p) {
        sDeferOwner = owner;
        sDefer = p;
        Log.d(TAG, "tap handlers set by " + owner);
    }

    public static void clearLaunchDeferrer(@NonNull Object owner) {
        if (sDeferOwner == owner) {
            sDeferOwner = null;
            sDefer = null;
            Log.d(TAG, "tap handlers cleared by " + owner);
        }
    }

    /** True when the running swipe home took {@code launch}; it runs once that swipe finished. */
    public static boolean tryDeferLaunch(@NonNull Runnable launch) {
        Predicate<Runnable> p = sDefer;
        if (p == null) {
            Log.d(TAG, "launch not held: no swipe handler");
            return false;
        }
        try {
            return p.test(launch);
        } catch (RuntimeException e) {
            Log.w(TAG, "launch deferral failed, launching now", e);
            return false;
        }
    }

    private static float omega(@NonNull Context context) {
        float k = 900f;
        try {
            k = LoxyMotionTuning.read(context, 0, true).move[0];
        } catch (RuntimeException e) {
            Log.w(TAG, "move spring unavailable, baseline stiffness", e);
        }
        return (float) Math.sqrt(Math.max(100f, k));
    }

    // Item 124: the icon of the last launch tap (screen bounds, package), for a launch merged
    // into a running swipe home (LoxyMergedLaunch).
    private static final RectF sTapIcon = new RectF();
    @Nullable private static String sTapPackage;
    private static long sTapTime;

    /**
     * Item 125: the last recorded frame of {@code taskId}'s closing window (screen rect into
     * {@code outScreen}; returns {alpha, on-screen corner radius}), or null if not that task or
     * older than {@code maxAgeMs}.
     */
    @Nullable
    public static float[] closeFrame(int taskId, long maxAgeMs, @NonNull RectF outScreen) {
        synchronized (sLock) {
            if (sCloseTask != taskId || SystemClock.uptimeMillis() - sCloseTime > maxAgeMs) {
                return null;
            }
            outScreen.set(sCloseScreen);
            return new float[] {sCloseAlpha, sCloseRadius};
        }
    }

    /** QuickstepLauncher, for every launch: notes the tapped icon and the launched package. */
    public static void noteTap(@Nullable android.view.View v,
            @Nullable android.content.Intent intent) {
        if (v == null || intent == null) return;
        Rect r = new Rect();
        if (v instanceof com.android.launcher3.BubbleTextView) {
            ((com.android.launcher3.BubbleTextView) v).getIconBounds(r);
        } else {
            r.set(0, 0, v.getWidth(), v.getHeight());
        }
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        String pkg = intent.getComponent() != null
                ? intent.getComponent().getPackageName() : intent.getPackage();
        synchronized (sLock) {
            sTapIcon.set(loc[0] + r.left, loc[1] + r.top, loc[0] + r.right, loc[1] + r.bottom);
            sTapPackage = pkg;
            sTapTime = SystemClock.uptimeMillis();
        }
    }

    /** Package of the last launch tap if it is at most {@code maxAgeMs} old, else null. */
    @Nullable
    public static String tapPackage(long maxAgeMs) {
        synchronized (sLock) {
            return SystemClock.uptimeMillis() - sTapTime <= maxAgeMs ? sTapPackage : null;
        }
    }

    /** Screen bounds of the last tapped icon if at most {@code maxAgeMs} old, else null. */
    @Nullable
    public static RectF tapIcon(long maxAgeMs) {
        synchronized (sLock) {
            if (sTapPackage == null || sTapIcon.isEmpty()
                    || SystemClock.uptimeMillis() - sTapTime > maxAgeMs) {
                return null;
            }
            return new RectF(sTapIcon);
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
        r.mOmega = omega(context);
        Log.d(TAG, "hand-off task " + taskId + " from " + r.mScreen + " alpha " + r.mAlpha);
        return r;
    }

    /**
     * Start of a swipe with no launch to hand over: the window at full screen
     * ({@code screenBounds}, on-screen corner {@code radius}). The recents animation starts
     * ~100 ms after the touch; a quick flick has moved far by then and its first frame jumped
     * from full screen to half size (item 96, 12 Nov). The hand-off spring now catches the
     * window up with the finger.
     */
    @NonNull
    public static Residual fullScreen(@NonNull Context context, int taskId,
            @NonNull Rect screenBounds, float radius) {
        RectF screen = new RectF(screenBounds);
        RectF crop = new RectF(0f, 0f, screenBounds.width(), screenBounds.height());
        Residual r = new Residual(taskId, crop, screen, radius, 1f);
        r.mOmega = omega(context);
        Log.d(TAG, "gesture start of task " + taskId + " from full screen");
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

        /**
         * Launch animation of another app opening from this (cut close) frame: moves the
         * window's {@code matrix} (scale and translation) and {@code crop} toward the frame by
         * {@code p}. Returns the uniform scale of the result.
         */
        public float applyToOpen(float p, @NonNull Matrix matrix, @NonNull Rect crop,
                @NonNull RectF tmpCrop, @NonNull RectF tmpScreen) {
            tmpCrop.set(crop);
            matrix.mapRect(tmpScreen, tmpCrop);
            lerp(tmpCrop, mCrop, p);
            lerp(tmpScreen, mScreen, p);
            float s = tmpScreen.width() / Math.max(1f, tmpCrop.width());
            if (s <= 0f) return 0f;
            tmpCrop.bottom = tmpCrop.top + tmpScreen.height() / s;
            matrix.setScale(s, s);
            matrix.postTranslate(tmpScreen.left - tmpCrop.left * s,
                    tmpScreen.top - tmpCrop.top * s);
            tmpCrop.roundOut(crop);
            return s;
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

    /**
     * An app launch merged into a running swipe home (LOXY_YAPILACAKLAR_1111 item 124).
     *
     * <p>One UI keeps the recents transition of a swipe home open while the window lands, and an
     * app tapped meanwhile opens inside it (the shell merges its opening into the recents
     * transition): no wait, no restart (Galaxy Tab S9 recording, flash/tab_1114a). AOSP Launcher3
     * finished such a merged task at once ("unexpected task appeared"), so Loxy held the tap until
     * the swipe had finished (item 113): a median 264 ms of nothing after the tap
     * (flash/loxy_1114v).
     *
     * <p>Now the tapped app starts at once; when its task appears in the recents animation, this
     * grows its window out of the tapped icon on the Loxy open springs (the same variant, tuning and
     * corner morph as the normal launch) while the closing window lands. Every frame is recorded
     * for {@link LoxyLaunchHandoff}, so a gesture that interrupts it takes the window from where it
     * is.
     */
    public static final class MergedLaunch {

        private static final String TAG = "MergedLaunch";

        /** Secure setting: 0 turns item 124 off (taps during a swipe home are held again). */
        public static final String SETTING = "loxy_merge_launch";

        /** Share of the clock over which the window fades in over its icon. */
        private static final float FADE_IN = 0.12f;
        /** Icon corner radius as a share of the icon size (Loxy squircle icons). */
        private static final float ICON_RADIUS_RATIO = 0.5f; // item 269: near-circle icon

        private final android.view.RemoteAnimationTarget mTarget;
        private final LoxyAppTransition mTransition;
        private final RectF mIcon;
        private final Rect mWindow;
        private final float mScreenRadius;
        private final float mIconRadius;
        /** Item 125: window alpha at the start (0 out of an icon, the close's alpha flying back). */
        private final float mStartAlpha;
        private final android.animation.ValueAnimator mClock = android.animation.ValueAnimator.ofFloat(0f, 1f);
        private final Matrix mMatrix = new Matrix();
        private final Rect mCrop = new Rect();
        private final RectF mRect = new RectF();
        private final float[] mTmp9 = new float[9];
        private boolean mCancelled;
        private boolean mEnded;
        /** Item 124e: the last fraction applied (where the window is now). */
        private float mLastF;
        /** Item 124e: the reverse animation, while it runs. */
        @Nullable private android.animation.ValueAnimator mBack;

        private MergedLaunch(@NonNull android.view.RemoteAnimationTarget target,
                @NonNull LoxyAppTransition transition, @NonNull RectF icon, @NonNull Rect window,
                float screenRadius, float startAlpha, float startRadius) {
            mTarget = target;
            mTransition = transition;
            mIcon = new RectF(icon);
            mWindow = new Rect(window);
            mScreenRadius = screenRadius;
            mIconRadius = startRadius >= 0f
                    ? startRadius : Math.min(icon.width(), icon.height()) * ICON_RADIUS_RATIO;
            mStartAlpha = Math.max(0f, Math.min(1f, startAlpha));
        }

        /** True unless the user turned item 124 off ({@link #SETTING} = 0). */
        public static boolean enabled(@NonNull Context context) {
            try {
                return android.provider.Settings.Secure.getInt(context.getContentResolver(), SETTING, 1) != 0;
            } catch (RuntimeException e) {
                return true;
            }
        }

        /**
         * Starts growing {@code target} out of {@code iconScreen}; {@code onEnd} runs on the main
         * thread when the window is at rest (not after {@link #cancel()}). Null when it cannot run
         * (the caller then keeps the AOSP path).
         */
        @Nullable
        public static MergedLaunch start(@NonNull Context context,
                @NonNull android.view.RemoteAnimationTarget target, @NonNull RectF iconScreen,
                float screenRadius, @NonNull Runnable onEnd) {
            return startFrom(context, target, iconScreen, 0f, -1f, screenRadius, onEnd);
        }

        /**
         * Item 125: grows {@code target} back to its window from {@code fromScreen} (on-screen rect),
         * starting at {@code startAlpha} and corner {@code startRadius} (screen px; negative: the
         * icon shape). A closing window tapped again flies back from where it is.
         */
        @Nullable
        public static MergedLaunch startFrom(@NonNull Context context,
                @NonNull android.view.RemoteAnimationTarget target, @NonNull RectF fromScreen, float startAlpha,
                float startRadius, float screenRadius, @NonNull Runnable onEnd) {
            RectF iconScreen = fromScreen;
            Rect window = target.screenSpaceBounds;
            if (window == null || window.isEmpty() || target.leash == null
                    || !target.leash.isValid() || iconScreen.isEmpty()) {
                return null;
            }
            LoxyAppTransition transition = LoxyAppTransition.forOpen(context, iconScreen,
                    screenRadius);
            if (transition == null) {
                return null;
            }
            MergedLaunch launch = new MergedLaunch(target, transition, iconScreen, window,
                    screenRadius, startAlpha, startRadius);
            launch.run(onEnd);
            return launch;
        }

        public int taskId() {
            return mTarget.taskId;
        }

        public boolean isEnded() {
            return mEnded;
        }

        /** Stops applying frames (the handler went away or the shell finished the transition). */
        public void cancel() {
            if (mCancelled) return;
            mCancelled = true;
            mClock.cancel();
            if (mBack != null) mBack.cancel();
        }

        /**
         * Item 124e: a swipe home while the window grows (or just after): it shrinks back into
         * where it came from (the icon, or the closing frame it flew back from) on a critically
         * damped spring of the move tuning, (1 + wt) e^-wt of where it is now; then
         * {@code onEnd} (the recents animation finishes to home). The opening reverses in the air.
         */
        public void reverse(@NonNull Context context, @NonNull Runnable onEnd) {
            if (mCancelled) {
                onEnd.run();
                return;
            }
            final float from = mLastF;
            mClock.removeAllUpdateListeners();
            mClock.removeAllListeners();
            mClock.cancel();
            final float w = omega(context);
            // (1 + wt) e^-wt is below 0.3 % at wt = 8.
            final long ms = Math.max(120L, Math.round(8000f / Math.max(1f, w)));
            mBack = android.animation.ValueAnimator.ofFloat(0f, 1f);
            mBack.setDuration(LoxyAppTransition.realTimeMs(ms));
            mBack.setInterpolator(x -> x);
            mBack.addUpdateListener(a -> {
                float wt = w * a.getAnimatedFraction() * ms / 1000f;
                apply(from * (1f + wt) * (float) Math.exp(-wt));
            });
            mBack.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(android.animation.Animator animation) {
                    if (mCancelled) return;
                    apply(0f);
                    mEnded = true;
                    onEnd.run();
                }
            });
            mBack.start();
            Log.d(TAG, "task " + mTarget.taskId + " goes back from " + from + " in " + ms + " ms");
        }

        private void run(@NonNull Runnable onEnd) {
            mClock.setDuration(LoxyAppTransition.realTimeMs(mTransition.durationMs()));
            mClock.setInterpolator(x -> x);
            mClock.addUpdateListener(a -> apply((float) a.getAnimatedValue()));
            mClock.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(android.animation.Animator animation) {
                    if (mCancelled) return;
                    apply(1f);
                    mEnded = true;
                    onEnd.run();
                }
            });
            apply(0f);
            mClock.start();
            Log.d(TAG, "task " + mTarget.taskId + " grows from " + mIcon + " in "
                    + mTransition.durationMs() + " ms (variant " + mTransition.variant() + ")");
        }

        private void apply(float f) {
            if (mCancelled || mTarget.leash == null || !mTarget.leash.isValid()) return;
            mLastF = f;
            float g = mTransition.geometryProgress(f);
            float px = mTransition.xProgress(f);
            float py = mTransition.yProgress(f);
            float w = lerp(mIcon.width(), mWindow.width(), g);
            float h = lerp(mIcon.height(), mWindow.height(), g);
            float cx = lerp(mIcon.centerX(), mWindow.exactCenterX(), px);
            float cy = lerp(mIcon.centerY(), mWindow.exactCenterY(), py);
            mRect.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);

            // The part of the window with the rect's aspect, centred, shown at the rect's size.
            float ww = mWindow.width();
            float wh = mWindow.height();
            float aspect = h / Math.max(1f, w);
            float cw = ww;
            float ch = ww * aspect;
            if (ch > wh) {
                ch = wh;
                cw = wh / Math.max(0.01f, aspect);
            }
            int left = Math.round((ww - cw) / 2f);
            int top = Math.round((wh - ch) / 2f);
            mCrop.set(left, top, Math.round(left + cw), Math.round(top + ch));
            float s = w / Math.max(1f, mCrop.width());
            mMatrix.setScale(s, s);
            mMatrix.postTranslate(mRect.left - mCrop.left * s, mRect.top - mCrop.top * s);
            float radius = mTransition.windowRadius(f, mIconRadius, mScreenRadius);
            float localRadius = radius / Math.max(0.01f, s);
            float alpha = mStartAlpha + (1f - mStartAlpha) * Math.min(1f, f / FADE_IN);

            android.view.SurfaceControl.Transaction t = new android.view.SurfaceControl.Transaction();
            t.setMatrix(mTarget.leash, mMatrix, mTmp9);
            t.setWindowCrop(mTarget.leash, mCrop);
            t.setCornerRadius(mTarget.leash, localRadius);
            t.setAlpha(mTarget.leash, alpha);
            t.show(mTarget.leash);
            t.apply();
            recordFrame(mTarget.taskId, mMatrix, mCrop, localRadius, alpha);
        }

        private static float lerp(float a, float b, float t) {
            return a + (b - a) * t;
        }
    }
}
