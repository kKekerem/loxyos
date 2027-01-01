/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import static com.android.launcher3.LauncherState.ALL_APPS;
import static com.android.launcher3.LauncherState.NORMAL;
import static com.android.launcher3.util.Executors.MAIN_EXECUTOR;

import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.graphics.RectF;
import android.os.Looper;
import android.util.Log;
import android.view.Choreographer;
import android.view.View;
import android.view.animation.AnimationUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.AbstractFloatingView;
import com.android.launcher3.BubbleTextView;
import com.android.launcher3.Launcher;
import com.android.launcher3.display.DisplayController;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.views.FloatingIconView;
import com.android.app.animation.Animations;
import com.loxy.drawing.window.WindowFrame;
import com.loxy.drawing.window.WindowPlan;

/**
 * Item 393: a tapped icon opens at once, as on the iPhone. The system needs a while until the app has a window to show, and
 * until then nothing moved. Now the icon sets out by itself on the very way the window will take ({@link WindowPlan}); the
 * page the app was left on comes up in it ({@link LoxyLastPage}), and with that the way is done to its end. Without such a
 * page it gets the slower the longer the window lets it wait, and stays short of half of the way. When the window comes, it
 * goes on from there. An app that does not come lets the icon go back to its place.
 */
public final class LoxyHeadStart implements Choreographer.FrameCallback {

    private static final String TAG = "LoxyHeadStart";

    /** Item 378.3: marks a start of the home screen that only calls the opening app back; the page stays where it is. */
    public static final String EXTRA_CALLED_BACK = "com.loxy.launcher.CALLED_BACK";

    /** The icon on its way, while its app has no window yet. */
    @Nullable private static LoxyHeadStart sWaiting;

    /** How far down the way the icon gets without the window, in seconds of the plan. */
    private static final float REACH = 0.05f;
    /** After this long without a window the icon goes back. */
    private static final float WAITS = 2f;
    /** Pace of the way back: the share of the way that is left falls to 1/e in this many seconds. */
    private static final float RETURN = 0.055f;
    /** The window takes over from the icon in this many seconds. */
    private static final float OVER = 0.09f;
    /** So long until the way is taken at its full pace again. */
    private static final float PICK_UP = 0.04f;
    /** The page comes up over the icon at this pace. */
    private static final float COMES = 0.025f;

    private final Launcher mLauncher;
    private final View mIcon;
    private final WindowPlan mPlan;
    private final WindowFrame mFrame = new WindowFrame();
    private final RectF mBounds = new RectF();
    private final RectF mFrom = new RectF();
    private final RectF mScreen;
    private final RectF mAt = new RectF();
    private final int[] mLayer = new int[2];
    private final float mScreenRadius;
    private final FloatingIconView mView;
    @Nullable private final LoxyHomeBehind mHome;

    private final long mStart = System.nanoTime();
    private long mLast = mStart;
    @Nullable private LoxyLastPage mPage;
    private float mPageShown;
    private long mBack = -1L;
    private float mBackFrom;
    private float mWay = WindowPlan.AHEAD;
    private float mPace = 1f;
    /** The window is there and its animation is about to start: nothing sends the icon back any more. */
    private boolean mClaimed;
    private boolean mReturned;
    private boolean mOver;

    private LoxyHeadStart(Launcher launcher, View icon, WindowPlan plan, float screenRadius) {
        mLauncher = launcher;
        mIcon = icon;
        mPlan = plan;
        mScreenRadius = screenRadius;
        Point size = DisplayController.INSTANCE.get(launcher).getInfo().currentSize;
        mScreen = new RectF(0f, 0f, size.x, size.y);
        launcher.getDragLayer().getLocationOnScreen(mLayer);
        mView = FloatingIconView.getFloatingIconView(launcher, icon, null /* visibilitySyncView */,
                null /* fadeOutView */, true /* hideOriginal */, mBounds, true /* isOpening */);
        mView.loxyHold(true);
        mFrom.set(mBounds);
        mFrom.offset(mLayer[0], mLayer[1]);
        if (launcher.isInState(NORMAL)) {
            Animations.Companion.cancelOngoingAnimation(launcher.getWorkspace());
            Animations.Companion.cancelOngoingAnimation(launcher.getHotseat());
            mHome = new LoxyHomeBehind(launcher);
            mHome.begin();
        } else {
            mHome = null;
        }
    }

    /** Lets the tapped {@code icon} set out, or null when this launch does not open out of an icon. */
    @Nullable
    public static LoxyHeadStart begin(@NonNull Launcher launcher, @Nullable View icon, float screenRadius) {
        if (!(icon instanceof BubbleTextView) || !(icon.getTag() instanceof ItemInfo)
                || !icon.isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()
                || !(launcher.isInState(NORMAL) || launcher.isInState(ALL_APPS))
                || AbstractFloatingView.getTopOpenView(launcher) != null
                || launcher.getDeviceProfile().getDeviceProperties().getTaskbarConfiguration().isTaskbarPresent()
                || LoxyLaunchHandoff.homing()) {
            return null;
        }
        WindowPlan plan = LoxyWindows.plan(launcher, true);
        if (plan.getApart()) return null;
        try {
            LoxyHeadStart head = new LoxyHeadStart(launcher, icon, plan, screenRadius);
            sWaiting = head;
            Choreographer.getInstance().postFrameCallback(head);
            LoxyLastPage.find(launcher, (ItemInfo) icon.getTag(), head.mScreen, head::page);
            return head;
        } catch (RuntimeException e) {
            Log.w(TAG, "the icon waits for its window", e);
            return null;
        }
    }

    /** Whether an app was tapped that has no window yet: a swipe up can still call it back. Main thread. */
    public static boolean waiting() {
        LoxyHeadStart w = sWaiting;
        return w != null && !w.mOver && !w.mClaimed && w.mBack < 0L;
    }

    /** The finger calls the app back before it has a window: its icon goes home at once. Main thread. */
    public static void callBack() {
        if (waiting()) sWaiting.cancel();
    }

    private void page(Bitmap picture) {
        if (mOver || mBack >= 0L || mReturned || mPage != null) {
            picture.recycle();
            return;
        }
        mPage = LoxyLastPage.over(mLauncher, mView, picture, mScreen, mFrom.width());
        if (mPage == null) picture.recycle();
    }

    /** Whether it is {@code icon} that is on its way. */
    public boolean runs(@Nullable View icon) {
        return !mOver && icon == mIcon;
    }

    /** Where the icon lies at rest, in the drag layer; the view keeps this very object up to date. */
    @NonNull
    public RectF bounds() {
        return mBounds;
    }

    @NonNull
    public FloatingIconView view() {
        return mView;
    }

    @Nullable
    public LoxyHomeBehind home() {
        return mHome;
    }

    @Override
    public void doFrame(long now) {
        if (mOver) return;
        boolean there = mIcon.isAttachedToWindow() && !mLauncher.isDestroyed()
                && (mHome == null ? mLauncher.isInState(ALL_APPS) : mLauncher.isInState(NORMAL));
        if (!there && !mClaimed) {
            drop();
            return;
        }
        if (mReturned) {
            // it waits where the window found it
        } else if (mBack < 0L) {
            setOut(now);
            if (now - mStart > WAITS * 1e9f) cancel();
        } else {
            mWay = mBackFrom * (float) Math.exp(-Math.max(0f, (now - mBack) / 1e9f) / RETURN);
            if (mWay < 0.0025f) {
                drop();
                return;
            }
        }
        draw();
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void setOut(long now) {
        float dt = Math.max(0f, Math.min(0.1f, (now - mLast) / 1e9f));
        mLast = Math.max(mLast, now);
        if (mPage != null) {
            // the page is there: the whole way, at its full pace
            float less = (float) Math.exp(-dt / PICK_UP);
            mWay = Math.min(mPlan.length, mWay + dt - (1f - mPace) * PICK_UP * (1f - less));
            mPace = 1f - (1f - mPace) * less;
            mPageShown = 1f - (1f - mPageShown) * (float) Math.exp(-dt / COMES);
        } else {
            float less = (float) Math.exp(-dt / REACH);
            mWay += mPace * REACH * (1f - less);
            mPace *= less;
        }
    }

    private void draw() {
        mPlan.open(mWay, mFrom, mFrom.width() * LoxyWindows.ICON_RADIUS, mScreen, mScreenRadius, mFrame);
        mAt.set(mFrame.window);
        mAt.offset(-mLayer[0], -mLayer[1]);
        mView.update(1f, mAt, mWay / mPlan.length, 0f, mFrame.radius, true /* isOpening */);
        if (mHome != null) mHome.apply(mFrame);
        if (mPage != null) mPage.place(mFrame, mPageShown * LoxyWindows.alpha(mFrame));
    }

    /** One frame of the window's own animation, of which {@code over} has taken over: the page stays under it till then. */
    public void follow(WindowFrame f, float over) {
        if (mPage != null) mPage.place(f, over < 1f ? mPageShown * LoxyWindows.alpha(f) : 0f);
    }

    /** The app does not come: the icon goes back to its place. */
    public void cancel() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN_EXECUTOR.execute(this::cancel);
            return;
        }
        if (mOver || mClaimed || mBack >= 0L) return;
        mBack = System.nanoTime();
        mBackFrom = mWay;
    }

    /** Everything as it lies at home, at once. */
    public void drop() {
        if (mPage != null) {
            mPage.remove();
            mPage = null;
        }
        if (mOver) return;
        mOver = true;
        if (sWaiting == this) sWaiting = null;
        Choreographer.getInstance().removeFrameCallback(this);
        mView.loxyHold(false);
        mView.onAnimationEnd(null);
        if (mHome != null) mHome.end();
    }

    /** The window is there. The icon goes on by itself until {@link #handOver}. */
    public void claim() {
        mClaimed = true;
        if (sWaiting == this) sWaiting = null;
        if (mBack >= 0L) {
            // it was on its way back already: from there on its way out again
            mBack = -1L;
            mReturned = true;
            mPace = 0f;
        }
    }

    /** The window's first frame: from now on its own animation moves the icon and the home screen. */
    public void handOver() {
        if (mOver) return;
        if (!mReturned) setOut(AnimationUtils.currentAnimationTimeMillis() * 1_000_000L);
        mOver = true;
        Choreographer.getInstance().removeFrameCallback(this);
        mView.loxyHold(false);
    }

    /** Seconds the window's own animation has left to do. */
    public float left() {
        return Math.max(OVER, mPlan.length - mWay + (1f - mPace) * PICK_UP);
    }

    /** Where on the plan the window is {@code since} seconds after {@link #handOver}; {@code whole} is when it arrives. */
    public float way(float since, float whole) {
        float way = pickedUp(since);
        // an icon that was on its way back starts further behind: it makes up for that on the whole way
        float missing = Math.max(0f, mPlan.length - pickedUp(whole));
        return way + missing * Math.min(1f, since / Math.max(0.001f, whole));
    }

    private float pickedUp(float since) {
        return mWay + since - (1f - mPace) * PICK_UP * (1f - (float) Math.exp(-since / PICK_UP));
    }

    /** How much of the window has taken over from the icon, 0..1. */
    public float over(float since) {
        float p = Math.max(0f, Math.min(1f, since / OVER));
        return p * p * (3f - 2f * p);
    }

    /** {@code r}, which is still {@code window} at first ({@code over} = 0). */
    public static void mix(@NonNull RectF r, @NonNull RectF window, float over) {
        r.set(window.left + (r.left - window.left) * over, window.top + (r.top - window.top) * over,
                window.right + (r.right - window.right) * over, window.bottom + (r.bottom - window.bottom) * over);
    }
}
