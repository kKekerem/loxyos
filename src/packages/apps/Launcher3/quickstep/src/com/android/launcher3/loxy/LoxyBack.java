/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.Log;
import android.window.BackEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.Launcher;

import com.loxy.common.LoxyKeys;
import com.loxy.drawing.window.BackPlan;
import com.loxy.drawing.window.WindowFrame;

/**
 * Item 317.3: the back gesture out of an app to the home screen. The window, the shade over the home screen and the home
 * screen itself come from one {@link BackPlan}; when the app is let go, the way home takes over the last frame and the
 * window's speed, so nothing starts anew.
 */
public final class LoxyBack {

    private static final String TAG = "LoxyBack";
    /** A finger that rested this long before it let go gives no speed. */
    private static final long STILL_MS = 60L;
    private static final float TOP_SPEED = 3200f;

    /** What this moment looks like. */
    public final WindowFrame frame = new WindowFrame();
    /** Speed of the window's middle, pixels a second. */
    public final PointF velocity = new PointF();

    private final Launcher mLauncher;
    private final RectF mScreen = new RectF();
    private BackPlan mPlan;
    private float mRadius;
    private float mTouchX;
    private float mTouchY;
    private float mLastX;
    private float mLastY;
    private long mLastAt;
    @Nullable private LoxyHomeBehind mHome;

    public LoxyBack(@NonNull Launcher launcher) {
        mLauncher = launcher;
    }

    /** The finger has touched the screen at {@code x}, {@code y}. */
    public void touch(float x, float y) {
        mTouchX = x;
        mTouchY = y;
        String style = null;
        try {
            style = LoxyKeys.getString(mLauncher.getContentResolver(), BackPlan.KEY, null);
        } catch (RuntimeException e) {
            Log.w(TAG, "back style unavailable, default", e);
        }
        mPlan = new BackPlan(style, LoxyWindows.tuning(mLauncher));
    }

    /** The app's window fills {@code screen}; {@code home} = the home screen is what lies behind it. */
    public void begin(@NonNull Rect screen, float screenRadius, boolean home) {
        mScreen.set(screen);
        mRadius = screenRadius;
        mLastAt = 0L;
        velocity.set(0f, 0f);
        if (home && mHome == null) {
            mHome = new LoxyHomeBehind(mLauncher);
            mHome.begin();
        }
        place(0f, 0f, 0, 0f, 0f);
    }

    /** @param q the gesture's way, already eased */
    public void move(float q, @NonNull BackEvent e) {
        if (mPlan == null || mScreen.isEmpty()) return;
        int side = e.getSwipeEdge() == BackEvent.EDGE_LEFT ? 1 : e.getSwipeEdge() == BackEvent.EDGE_RIGHT ? -1 : 0;
        place(q, e.getProgress(), side, e.getTouchX() - mTouchX, e.getTouchY() - mTouchY);
        long now = SystemClock.uptimeMillis();
        float x = frame.window.centerX();
        float y = frame.window.centerY();
        if (mLastAt != 0L && now > mLastAt) {
            float perSecond = 1000f / (now - mLastAt);
            velocity.set((velocity.x + bound((x - mLastX) * perSecond)) / 2f, (velocity.y + bound((y - mLastY) * perSecond)) / 2f);
        }
        if (now > mLastAt) {
            mLastX = x;
            mLastY = y;
            mLastAt = now;
        }
    }

    private void place(float q, float reach, int side, float dx, float dy) {
        if (mPlan == null) return;
        mPlan.at(q, reach, side, dx, dy, mScreen, mRadius, mLauncher.getResources().getDisplayMetrics().density, frame);
        if (mHome != null) mHome.apply(frame);
    }

    /** The app goes home from here; whoever moves the home screen next starts from {@link #frame}. */
    public void letGo() {
        if (SystemClock.uptimeMillis() - mLastAt > STILL_MS) velocity.set(0f, 0f);
        end();
    }

    /** Everything as it lies at home. */
    public void end() {
        if (mHome != null) mHome.end();
        mHome = null;
        mScreen.setEmpty();
    }

    private static float bound(float v) {
        return Math.max(-TOP_SPEED, Math.min(TOP_SPEED, v));
    }
}
