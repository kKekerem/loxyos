/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.appwidget.AppWidgetHostView;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.widget.LauncherAppWidgetHostView;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxySpringValue;

import java.util.ArrayList;
import java.util.List;

/**
 * A widget stack ("widget mixer"): extra widgets live inside the host widget's view as pages.
 * Page 0 is the host's own content, the mixed widgets follow. Pages are switched by a vertical
 * swipe, a tap on the page dots or (optionally) a slow auto rotation; every switch is the LTD
 * baseline spring. The host keeps its model item, cell and drag / resize behaviour.
 */
public final class LoxyWidgetStack {

    private final LauncherAppWidgetHostView mHost;
    private final List<AppWidgetHostView> mPages = new ArrayList<>();
    private final Paint mDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float mDotSize;
    private final float mDotGap;
    private final float mMargin;
    private final int mTouchSlop;

    private float mPosition;
    @Nullable private LoxySpringValue mSpring;

    private boolean mDragging;
    private boolean mIndicatorDown;
    private float mDownX;
    private float mDownY;
    private float mStartPosition;
    @Nullable private VelocityTracker mVelocity;

    private boolean mRotate;
    private final Runnable mRotateRunnable = this::onRotateTick;

    public LoxyWidgetStack(@NonNull LauncherAppWidgetHostView host) {
        mHost = host;
        mDotSize = LoxyDesign.dp(host.getContext(), LoxyLauncherStyle.WIDGET_STACK_DOT_DP);
        mDotGap = LoxyDesign.dp(host.getContext(), LoxyLauncherStyle.WIDGET_STACK_DOT_GAP_DP);
        mMargin = LoxyDesign.dp(host.getContext(),
                LoxyLauncherStyle.WIDGET_STACK_INDICATOR_MARGIN_DP);
        mTouchSlop = ViewConfiguration.get(host.getContext()).getScaledTouchSlop();
        mDotPaint.setStyle(Paint.Style.FILL);
    }

    // ------------------------------------------------------------------------------ pages

    public int pageCount() {
        return 1 + mPages.size();
    }

    /** Index of the page currently shown (0 = the host's own widget). */
    public int currentPage() {
        return Math.max(0, Math.min(pageCount() - 1, Math.round(mPosition)));
    }

    @Nullable
    public AppWidgetHostView getPage(int index) {
        return index >= 1 && index <= mPages.size() ? mPages.get(index - 1) : null;
    }

    public boolean isPageView(View child) {
        return child instanceof AppWidgetHostView && mPages.contains(child);
    }

    public void addPage(@NonNull AppWidgetHostView page) {
        if (mPages.contains(page)) {
            return;
        }
        ViewParent parent = page.getParent();
        if (parent instanceof ViewGroup group) {
            group.removeView(page);
        }
        mPages.add(page);
        // A long press anywhere on the stack drags / resizes the host.
        page.setOnLongClickListener(v -> mHost.performLongClick());
        mHost.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        applyTransforms();
    }

    public void removePage(@NonNull AppWidgetHostView page) {
        if (mPages.remove(page)) {
            mHost.removeView(page);
            mPosition = Math.min(mPosition, pageCount() - 1);
            applyTransforms();
        }
    }

    /** Places every page relative to the current position. */
    public void applyTransforms() {
        float h = mHost.getHeight();
        for (int i = 0; i < mHost.getChildCount(); i++) {
            View child = mHost.getChildAt(i);
            int index = isPageView(child) ? mPages.indexOf(child) + 1 : 0;
            child.setTranslationY((index - mPosition) * h);
        }
        mHost.invalidate();
    }

    // ------------------------------------------------------------------------------ motion

    public void animateToPage(int page, float velocityPagesPerSecond) {
        int target = Math.max(0, Math.min(pageCount() - 1, page));
        if (mSpring != null) {
            mSpring.stop();
        }
        mSpring = new LoxySpringValue(mPosition, LoxyLauncherStyle.WIDGET_STACK_SPRING,
                (value, velocity, settled) -> {
                    mPosition = value;
                    applyTransforms();
                });
        mSpring.animateTo(target);
        if (velocityPagesPerSecond != 0f) {
            mSpring.kick(velocityPagesPerSecond);
        }
    }

    public void setRotate(boolean rotate) {
        mRotate = rotate;
        mHost.removeCallbacks(mRotateRunnable);
        if (rotate && mHost.isAttachedToWindow()) {
            mHost.postDelayed(mRotateRunnable, LoxyLauncherStyle.WIDGET_STACK_ROTATE_MS);
        }
    }

    public boolean isRotating() {
        return mRotate;
    }

    private void onRotateTick() {
        if (!mRotate || !mHost.isAttachedToWindow()) {
            return;
        }
        if (!mDragging && pageCount() > 1 && mHost.isShown()) {
            int next = (currentPage() + 1) % pageCount();
            animateToPage(next, 0f);
        }
        mHost.postDelayed(mRotateRunnable, LoxyLauncherStyle.WIDGET_STACK_ROTATE_MS);
    }

    public void onAttached() {
        setRotate(mRotate);
    }

    public void onDetached() {
        mHost.removeCallbacks(mRotateRunnable);
        if (mSpring != null) {
            mSpring.stop();
        }
    }

    // ------------------------------------------------------------------------------ touch

    private boolean isOnIndicator(float x) {
        return x > mHost.getWidth() - (mMargin * 2 + mDotSize * 3);
    }

    /** Called from the host's onInterceptTouchEvent; true to take the gesture. */
    public boolean onInterceptTouchEvent(@NonNull MotionEvent ev) {
        if (pageCount() < 2) {
            return false;
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mDownX = ev.getX();
                mDownY = ev.getY();
                mStartPosition = mPosition;
                mDragging = false;
                mIndicatorDown = isOnIndicator(ev.getX());
                obtainVelocity().clear();
                obtainVelocity().addMovement(ev);
                return false;
            case MotionEvent.ACTION_MOVE: {
                obtainVelocity().addMovement(ev);
                float dx = ev.getX() - mDownX;
                float dy = ev.getY() - mDownY;
                if (Math.abs(dx) > mTouchSlop || Math.abs(dy) > mTouchSlop) {
                    mIndicatorDown = false;
                }
                if (Math.abs(dy) > mTouchSlop * 0.5f && Math.abs(dy) > Math.abs(dx) * 1.5f) {
                    startDrag();
                    return true;
                }
                return false;
            }
            case MotionEvent.ACTION_UP:
                if (mIndicatorDown) {
                    mIndicatorDown = false;
                    animateToPage((currentPage() + 1) % pageCount(), 0f);
                    return true;
                }
                return false;
            default:
                mIndicatorDown = false;
                return false;
        }
    }

    private void startDrag() {
        mDragging = true;
        mIndicatorDown = false;
        if (mSpring != null) {
            mSpring.stop();
        }
        mStartPosition = mPosition;
        mHost.cancelLongPress();
        ViewParent parent = mHost.getParent();
        if (parent != null) {
            parent.requestDisallowInterceptTouchEvent(true);
        }
    }

    /** Called from the host's onTouchEvent; true when the stack handled the event. */
    public boolean onTouchEvent(@NonNull MotionEvent ev) {
        if (pageCount() < 2) {
            return false;
        }
        if (!mDragging) {
            // Tap on the dots when the content did not take the down event.
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                mDownX = ev.getX();
                mDownY = ev.getY();
                mIndicatorDown = isOnIndicator(ev.getX());
                obtainVelocity().clear();
                obtainVelocity().addMovement(ev);
            } else if (action == MotionEvent.ACTION_MOVE) {
                obtainVelocity().addMovement(ev);
                float dx = ev.getX() - mDownX;
                float dy = ev.getY() - mDownY;
                if (Math.abs(dy) > mTouchSlop * 0.5f && Math.abs(dy) > Math.abs(dx) * 1.5f) {
                    startDrag();
                }
            } else if (action == MotionEvent.ACTION_UP && mIndicatorDown) {
                mIndicatorDown = false;
                animateToPage((currentPage() + 1) % pageCount(), 0f);
                return true;
            }
            return mDragging;
        }
        obtainVelocity().addMovement(ev);
        float h = Math.max(1f, mHost.getHeight());
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE: {
                float pos = mStartPosition - (ev.getY() - mDownY) / h;
                // Rubber band at both ends.
                float max = pageCount() - 1;
                if (pos < 0f) {
                    pos *= 0.3f;
                } else if (pos > max) {
                    pos = max + (pos - max) * 0.3f;
                }
                mPosition = pos;
                applyTransforms();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                VelocityTracker vt = obtainVelocity();
                vt.computeCurrentVelocity(1000);
                float pagesPerSecond = -vt.getYVelocity() / h;
                int target = Math.round(mPosition + pagesPerSecond * 0.15f);
                mDragging = false;
                animateToPage(target, pagesPerSecond);
                return true;
            }
            default:
                return true;
        }
    }

    private VelocityTracker obtainVelocity() {
        if (mVelocity == null) {
            mVelocity = VelocityTracker.obtain();
        }
        return mVelocity;
    }

    // ------------------------------------------------------------------------------ drawing

    /** Vertical page dots on the end edge. */
    public void drawIndicator(@NonNull Canvas canvas) {
        int pages = pageCount();
        if (pages < 2) {
            return;
        }
        float total = pages * mDotSize + (pages - 1) * mDotGap;
        float x = mHost.getWidth() - mMargin - mDotSize / 2f;
        float y = (mHost.getHeight() - total) / 2f + mDotSize / 2f;
        int current = currentPage();
        int active = LoxyLauncherStyle.stackDotActive(mHost.getContext());
        int inactive = LoxyLauncherStyle.stackDotInactive(mHost.getContext());
        for (int i = 0; i < pages; i++) {
            mDotPaint.setColor(i == current ? active : inactive);
            canvas.drawCircle(x, y, mDotSize / 2f, mDotPaint);
            y += mDotSize + mDotGap;
        }
    }
}
