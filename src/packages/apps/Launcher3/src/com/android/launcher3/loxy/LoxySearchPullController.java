/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.AbstractFloatingView;
import com.android.launcher3.Launcher;
import com.android.launcher3.LauncherState;
import com.android.launcher3.util.TouchController;

/**
 * Loxy: pulling down anywhere on the home screen (below the status bar) opens the search sheet
 * ({@link LoxySearchSheet}). Placed before the AOSP status bar controller, so on the home screen
 * the pull opens search; the notification shade stays on the status bar itself.
 */
public class LoxySearchPullController implements TouchController {

    private final Launcher mLauncher;
    private final int mTouchSlop;

    private boolean mCanIntercept;
    private float mDownX;
    private float mDownY;
    @Nullable private LoxySearchSheet mSheet;
    @Nullable private VelocityTracker mVelocity;

    public LoxySearchPullController(@NonNull Launcher launcher) {
        mLauncher = launcher;
        mTouchSlop = ViewConfiguration.get(launcher).getScaledTouchSlop();
    }

    @Override
    public boolean onControllerInterceptTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mCanIntercept = canIntercept(ev);
                mDownX = ev.getX();
                mDownY = ev.getY();
                return false;
            case MotionEvent.ACTION_MOVE: {
                if (!mCanIntercept) {
                    return false;
                }
                float dy = ev.getY() - mDownY;
                float dx = ev.getX() - mDownX;
                if (dy > mTouchSlop && dy > Math.abs(dx) * 1.5f) {
                    try {
                        mSheet = LoxySearchSheet.attach(mLauncher);
                    } catch (RuntimeException e) {
                        mCanIntercept = false;
                        return false;
                    }
                    mDownY = ev.getY();
                    obtainVelocity().addMovement(ev);
                    return true;
                }
                if (Math.abs(dx) > mTouchSlop || dy < -mTouchSlop) {
                    mCanIntercept = false;
                }
                return false;
            }
            default:
                mCanIntercept = false;
                return false;
        }
    }

    @Override
    public boolean onControllerTouchEvent(MotionEvent ev) {
        LoxySearchSheet sheet = mSheet;
        if (sheet == null) {
            return false;
        }
        obtainVelocity().addMovement(ev);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                sheet.setPullDistance(ev.getY() - mDownY);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                VelocityTracker vt = obtainVelocity();
                vt.computeCurrentVelocity(1000);
                float vy = ev.getActionMasked() == MotionEvent.ACTION_CANCEL
                        ? -1f : vt.getYVelocity();
                vt.recycle();
                mVelocity = null;
                mSheet = null;
                mCanIntercept = false;
                sheet.release(vy);
                return true;
            }
            default:
                return true;
        }
    }

    private boolean canIntercept(MotionEvent ev) {
        if (!mLauncher.isInState(LauncherState.NORMAL)) {
            return false;
        }
        if (AbstractFloatingView.getTopOpenViewWithType(mLauncher,
                AbstractFloatingView.TYPE_TOUCH_CONTROLLER_NO_INTERCEPT) != null) {
            return false;
        }
        if (mLauncher.getWorkspace() != null && mLauncher.getWorkspace().isOverlayShown()) {
            return false;
        }
        int top = mLauncher.getDeviceProfile().getInsets().top;
        int bottom = mLauncher.getDragLayer().getHeight()
                - mLauncher.getDeviceProfile().getInsets().bottom;
        return ev.getY() > top && ev.getY() < bottom;
    }

    private VelocityTracker obtainVelocity() {
        if (mVelocity == null) {
            mVelocity = VelocityTracker.obtain();
        }
        return mVelocity;
    }
}
