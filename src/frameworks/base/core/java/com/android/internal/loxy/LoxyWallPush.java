/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.view.Choreographer;
import android.view.SurfaceControl;

/**
 * Item 281: the wallpaper comes to its place in one movement from the AOD over the lock screen to the home screen. The
 * wallpaper's own layer is scaled on a spring, so nothing is drawn again and every kind of wallpaper (picture, live,
 * video) moves the same way. SystemUI says where to with {@link #COMMAND}; the scale never goes below 1, so the
 * picture always covers the screen.
 *
 * <p>Runs on a thread of its own: neither the wallpaper's drawing nor SystemUI's holds it up.
 */
public final class LoxyWallPush implements Choreographer.FrameCallback {
    /** x: the scale to go to, y and z: the point that stays in place, as parts of the surface; all times {@link #ONE}. */
    public static final String COMMAND = "com.loxy.wallpaper.PUSH";
    public static final int ONE = 10_000;
    /** float[] {stiffness, damping ratio}. */
    public static final String EXTRA_SPRING = "spring";
    /** true: be there at once (the user removed animations). */
    public static final String EXTRA_NOW = "now";

    /** A tenth of a pixel at the edge of a 2340 px high screen. */
    private static final float NEAR = 0.00008f;
    private static final float SLOW = 0.0008f;

    private static Handler sHandler;

    private final SurfaceControl.Transaction mTransaction = new SurfaceControl.Transaction();
    // Everything below belongs to the handler's thread.
    private SurfaceControl mLayer;
    private int mWidth;
    private int mHeight;
    private float mPivotX = 0.5f;
    private float mPivotY = 0.5f;
    private float mScale = 1f;
    private float mSpeed;
    private float mTarget = 1f;
    private float mStiffness = 150f;
    private float mDamping = 1f;
    private long mLast;
    private boolean mRunning;

    private static synchronized Handler handler() {
        if (sHandler == null) {
            HandlerThread t = new HandlerThread("LoxyWallPush", Process.THREAD_PRIORITY_DISPLAY);
            t.start();
            sHandler = new Handler(t.getLooper());
        }
        return sHandler;
    }

    /** The layer the wallpaper is drawn under is {@code layer} now; {@code width} x {@code height} in its own pixels. */
    public void attach(SurfaceControl layer, int width, int height) {
        if (layer == null || !layer.isValid()) return;
        // A reference of our own: the engine may let go of its layer while a frame is on its way.
        final SurfaceControl own = new SurfaceControl(layer, "LoxyWallPush");
        handler().post(() -> {
            if (mLayer != null) mLayer.release();
            mLayer = own;
            mWidth = width;
            mHeight = height;
            if (mScale != 1f) apply();
        });
    }

    /** The surface got another size. */
    public void resize(int width, int height) {
        handler().post(() -> {
            if (mWidth == width && mHeight == height) return;
            mWidth = width;
            mHeight = height;
            if (mScale != 1f) apply();
        });
    }

    /** Takes a {@link #COMMAND}. */
    public void go(int x, int y, int z, Bundle extras) {
        final float target = Math.max(1f, Math.min(1.5f, x / (float) ONE));
        final float pivotX = Math.max(0f, Math.min(1f, y / (float) ONE));
        final float pivotY = Math.max(0f, Math.min(1f, z / (float) ONE));
        final float[] spring = extras == null ? null : extras.getFloatArray(EXTRA_SPRING);
        final boolean now = extras != null && extras.getBoolean(EXTRA_NOW);
        handler().post(() -> {
            mPivotX = pivotX;
            mPivotY = pivotY;
            if (spring != null && spring.length == 2 && spring[0] > 0f && spring[1] > 0f) {
                mStiffness = spring[0];
                mDamping = spring[1];
            }
            mTarget = target;
            if (now) {
                stop();
                mScale = target;
                apply();
            } else if (!mRunning) {
                mRunning = true;
                mLast = 0;
                Choreographer.getInstance().postFrameCallback(this);
            }
        });
    }

    /** The wallpaper is gone. */
    public void release() {
        handler().post(() -> {
            stop();
            if (mLayer != null) mLayer.release();
            mLayer = null;
        });
    }

    private void stop() {
        if (mRunning) Choreographer.getInstance().removeFrameCallback(this);
        mRunning = false;
        mSpeed = 0f;
    }

    @Override
    public void doFrame(long now) {
        if (!mRunning) return;
        final float dt = mLast == 0 ? 1f / 60f : Math.min(0.1f, (now - mLast) / 1e9f);
        mLast = now;
        step(dt);
        if (Math.abs(mScale - mTarget) < NEAR && Math.abs(mSpeed) < SLOW) {
            mScale = mTarget;
            mSpeed = 0f;
            mRunning = false;
        }
        apply();
        if (mRunning) Choreographer.getInstance().postFrameCallback(this);
    }

    /** The spring solved exactly for the time that passed: a late frame lands where the picture belongs. */
    private void step(float dt) {
        final float w = (float) Math.sqrt(mStiffness);
        final float a = mScale - mTarget;
        if (mDamping >= 0.999f) {
            final float b = mSpeed + w * a;
            final float e = (float) Math.exp(-w * dt);
            mScale = mTarget + (a + b * dt) * e;
            mSpeed = (b - w * (a + b * dt)) * e;
        } else {
            final float d = mDamping * w;
            final float wd = w * (float) Math.sqrt(1f - mDamping * mDamping);
            final float b = (mSpeed + d * a) / wd;
            final float e = (float) Math.exp(-d * dt);
            final float cos = (float) Math.cos(wd * dt);
            final float sin = (float) Math.sin(wd * dt);
            mScale = mTarget + (a * cos + b * sin) * e;
            mSpeed = ((b * wd - d * a) * cos - (a * wd + d * b) * sin) * e;
        }
    }

    private void apply() {
        if (mLayer == null || !mLayer.isValid() || mWidth <= 0 || mHeight <= 0) return;
        // Below 1 the wallpaper's edges could show.
        final float s = Math.max(1f, mScale);
        mTransaction.setMatrix(mLayer, s, 0f, 0f, s)
                .setPosition(mLayer, mPivotX * mWidth * (1f - s), mPivotY * mHeight * (1f - s))
                .apply();
    }
}
