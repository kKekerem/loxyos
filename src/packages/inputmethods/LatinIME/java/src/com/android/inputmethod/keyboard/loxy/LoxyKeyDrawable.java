/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.inputmethod.keyboard.loxy;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import com.loxy.common.LoxySquircle;

/**
 * State-aware G2 squircle key background. It understands the same states LatinIME's key
 * background selectors use (pressed, active = action key, checkable/checked = sticky keys,
 * empty) so it can replace a StateListDrawable without per-state child drawables.
 *
 * One instance is shared by all keys of a view; the superellipse path is cached for the last
 * few key sizes so drawing a keyboard does not rebuild paths per key. The key gap is applied by
 * KeyboardView through the drawable bounds.
 */
public final class LoxyKeyDrawable extends Drawable {
    private static final int CACHE_SIZE = 6;

    private final int mFill;
    private final int mPressed;
    private final int mActiveFill;
    private final int mActivePressed;
    private final int mStickyOnFill;
    private final float mRadius;
    private final float mN;
    private final int mIntrinsicSize;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mEdgePaint;

    private final int[] mCacheW = new int[CACHE_SIZE];
    private final int[] mCacheH = new int[CACHE_SIZE];
    private final Path[] mCachePath = new Path[CACHE_SIZE];
    private int mCacheNext;
    private Path mCurrentPath;
    private final RectF mTmpRect = new RectF();

    private int mCurrentColor;
    private int mAlpha = 255;

    /**
     * @param fill normal colour, @param pressed pressed colour, @param activeFill action key,
     * @param activePressed pressed action key, @param stickyOnFill checked sticky key,
     * @param edge specular edge colour (0 = none). Colours with alpha 0 are not drawn.
     */
    public LoxyKeyDrawable(int fill, int pressed, int activeFill, int activePressed,
            int stickyOnFill, int edge, float radiusPx, float n, float edgeWidthPx,
            int intrinsicSizePx) {
        mFill = fill;
        mPressed = pressed;
        mActiveFill = activeFill;
        mActivePressed = activePressed;
        mStickyOnFill = stickyOnFill;
        mRadius = radiusPx;
        mN = n;
        mIntrinsicSize = intrinsicSizePx;
        mCurrentColor = fill;
        if (edge != 0) {
            mEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            mEdgePaint.setStyle(Paint.Style.STROKE);
            mEdgePaint.setStrokeWidth(edgeWidthPx);
            mEdgePaint.setColor(edge);
        } else {
            mEdgePaint = null;
        }
    }

    @Override
    public boolean isStateful() {
        return true;
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean pressed = false, active = false, checkable = false, checked = false;
        boolean empty = false;
        for (int s : state) {
            if (s == android.R.attr.state_pressed) pressed = true;
            else if (s == android.R.attr.state_active) active = true;
            else if (s == android.R.attr.state_checkable) checkable = true;
            else if (s == android.R.attr.state_checked) checked = true;
            else if (s == android.R.attr.state_empty) empty = true;
        }
        final int color;
        if (active) {
            color = pressed ? mActivePressed : mActiveFill;
        } else if (checkable && checked) {
            color = pressed ? mActivePressed : mStickyOnFill;
        } else if (empty) {
            color = pressed ? mPressed : 0;
        } else {
            color = pressed ? mPressed : mFill;
        }
        if (color == mCurrentColor) return false;
        mCurrentColor = color;
        return true;
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        mCurrentPath = pathFor(bounds.width(), bounds.height());
    }

    private Path pathFor(int w, int h) {
        for (int i = 0; i < CACHE_SIZE; i++) {
            if (mCachePath[i] != null && mCacheW[i] == w && mCacheH[i] == h) {
                return mCachePath[i];
            }
        }
        final int slot = mCacheNext;
        mCacheNext = (mCacheNext + 1) % CACHE_SIZE;
        Path path = mCachePath[slot];
        if (path == null) {
            path = new Path();
            mCachePath[slot] = path;
        } else {
            path.reset();
        }
        mCacheW[slot] = w;
        mCacheH[slot] = h;
        mTmpRect.set(0f, 0f, w, h);
        if (!mTmpRect.isEmpty()) {
            // the corner follows the key (244a): never a box with small corners
            final float shortSide = Math.min(w, h);
            final float r = Math.min(shortSide / 2f,
                    Math.max(mRadius, LoxyKbTokens.KEY_ROUNDNESS * shortSide));
            LoxySquircle.addRect(path, mTmpRect, r, mN);
        }
        return path;
    }

    @Override
    public void draw(Canvas canvas) {
        final Path path = mCurrentPath;
        if (path == null || (mCurrentColor >>> 24) == 0) {
            return;
        }
        final Rect b = getBounds();
        if (b.left != 0 || b.top != 0) {
            canvas.save();
            canvas.translate(b.left, b.top);
        }
        mPaint.setColor(mCurrentColor);
        if (mAlpha != 255) mPaint.setAlpha((mPaint.getAlpha() * mAlpha) / 255);
        canvas.drawPath(path, mPaint);
        if (mEdgePaint != null) {
            canvas.drawPath(path, mEdgePaint);
        }
        if (b.left != 0 || b.top != 0) {
            canvas.restore();
        }
    }

    @Override
    public int getIntrinsicWidth() {
        return mIntrinsicSize;
    }

    @Override
    public int getIntrinsicHeight() {
        return mIntrinsicSize;
    }

    @Override
    public void setAlpha(int alpha) {
        mAlpha = alpha;
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        mPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
