/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.provider.Settings;
import android.util.Log;
import android.view.RemoteAnimationTarget;
import android.view.SurfaceControl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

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
public final class LoxyMergedLaunch {

    private static final String TAG = "LoxyMergedLaunch";

    /** Secure setting: 0 turns item 124 off (taps during a swipe home are held again). */
    public static final String SETTING = "loxy_merge_launch";

    /** Share of the clock over which the window fades in over its icon. */
    private static final float FADE_IN = 0.12f;
    /** Icon corner radius as a share of the icon size (Loxy squircle icons). */
    private static final float ICON_RADIUS_RATIO = 0.28f;

    private final RemoteAnimationTarget mTarget;
    private final LoxyAppTransition mTransition;
    private final RectF mIcon;
    private final Rect mWindow;
    private final float mScreenRadius;
    private final float mIconRadius;
    /** Item 125: window alpha at the start (0 out of an icon, the close's alpha flying back). */
    private final float mStartAlpha;
    private final ValueAnimator mClock = ValueAnimator.ofFloat(0f, 1f);
    private final Matrix mMatrix = new Matrix();
    private final Rect mCrop = new Rect();
    private final RectF mRect = new RectF();
    private final float[] mTmp9 = new float[9];
    private boolean mCancelled;
    private boolean mEnded;

    private LoxyMergedLaunch(@NonNull RemoteAnimationTarget target,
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
            return Settings.Secure.getInt(context.getContentResolver(), SETTING, 1) != 0;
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
    public static LoxyMergedLaunch start(@NonNull Context context,
            @NonNull RemoteAnimationTarget target, @NonNull RectF iconScreen,
            float screenRadius, @NonNull Runnable onEnd) {
        return startFrom(context, target, iconScreen, 0f, -1f, screenRadius, onEnd);
    }

    /**
     * Item 125: grows {@code target} back to its window from {@code fromScreen} (on-screen rect),
     * starting at {@code startAlpha} and corner {@code startRadius} (screen px; negative: the
     * icon shape). A closing window tapped again flies back from where it is.
     */
    @Nullable
    public static LoxyMergedLaunch startFrom(@NonNull Context context,
            @NonNull RemoteAnimationTarget target, @NonNull RectF fromScreen, float startAlpha,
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
        LoxyMergedLaunch launch = new LoxyMergedLaunch(target, transition, iconScreen, window,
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
    }

    private void run(@NonNull Runnable onEnd) {
        mClock.setDuration(LoxyAppTransition.realTimeMs(mTransition.durationMs()));
        mClock.setInterpolator(x -> x);
        mClock.addUpdateListener(a -> apply((float) a.getAnimatedValue()));
        mClock.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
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

        SurfaceControl.Transaction t = new SurfaceControl.Transaction();
        t.setMatrix(mTarget.leash, mMatrix, mTmp9);
        t.setWindowCrop(mTarget.leash, mCrop);
        t.setCornerRadius(mTarget.leash, localRadius);
        t.setAlpha(mTarget.leash, alpha);
        t.show(mTarget.leash);
        t.apply();
        LoxyLaunchHandoff.recordFrame(mTarget.taskId, mMatrix, mCrop, localRadius, alpha);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
