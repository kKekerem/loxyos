/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.annotation.ColorInt;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * The body of a small button that lies on a notification: a capsule in a soft tone of its own words with the razor-thin
 * lit line on its edge. Never glass itself, because the card under it is. The view around it stays as tall as a finger
 * needs; only the capsule in its middle is drawn.
 * @hide
 */
public final class LoxyCapsule extends Drawable {
    /** Free room above and below the capsule, inside the 48 dp a finger gets. */
    private static final float ROOM = 7f;
    private static final float RADIUS = 20f;
    private static final float SOFT = 0.14f;

    private final Context mContext;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mBox = new RectF();
    private final float mDensity;
    private int mBody;
    private int mInk = Color.WHITE;
    private int mAlpha = 255;

    public LoxyCapsule(@NonNull Context context) {
        mContext = context;
        mDensity = context.getResources().getDisplayMetrics().density;
    }

    /** The capsule under [button]; it gets one, and the press of a system button, when it has none yet. */
    public static LoxyCapsule of(@NonNull View button) {
        if (button.getBackground() instanceof LoxyCapsule) return (LoxyCapsule) button.getBackground();
        final int l = button.getPaddingLeft();
        final int t = button.getPaddingTop();
        final int r = button.getPaddingRight();
        final int b = button.getPaddingBottom();
        final LoxyCapsule c = new LoxyCapsule(button.getContext());
        button.setBackground(c);
        button.setPadding(l, t, r, b);
        button.setStateListAnimator(null);
        LoxyButton.press(button);
        return c;
    }

    /** A full body of its own, for the one button that leads on; 0: the soft tone of the ink. */
    public LoxyCapsule setBody(@ColorInt int color) {
        if (mBody != color) {
            mBody = color;
            invalidateSelf();
        }
        return this;
    }

    /** The colour of the words on it. */
    public LoxyCapsule setInk(@ColorInt int color) {
        if (mInk != color) {
            mInk = color;
            invalidateSelf();
        }
        return this;
    }

    private int ground() {
        if (Color.alpha(mBody) != 0) return mBody;
        return Color.argb(Math.round(Color.alpha(mInk) * SOFT), Color.red(mInk), Color.green(mInk), Color.blue(mInk));
    }

    private float place() {
        mBox.set(getBounds());
        final float room = Math.min(ROOM * mDensity, mBox.height() / 6f);
        mBox.inset(0f, room);
        return Math.min(mBox.height() / 2f, RADIUS * mDensity);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        final float r = place();
        if (mBox.isEmpty()) return;
        final int ground = ground();
        mPaint.setColor(ground);
        mPaint.setAlpha(Color.alpha(ground) * mAlpha / 255);
        canvas.drawRoundRect(mBox, r, r, mPaint);
        // the line belongs to the whole part, however soft its body is
        LoxyEdge.draw(canvas, mContext, mBox, r, ground | 0xFF000000, mAlpha / 255f * (Color.alpha(mBody) != 0 ? 1f : 0.45f));
    }

    @Override
    public void getOutline(@NonNull Outline outline) {
        final float r = place();
        outline.setRoundRect(Math.round(mBox.left), Math.round(mBox.top), Math.round(mBox.right),
                Math.round(mBox.bottom), r);
        outline.setAlpha(0f);
    }

    @Override
    public void setAlpha(int alpha) {
        if (mAlpha != alpha) {
            mAlpha = alpha;
            invalidateSelf();
        }
    }

    @Override
    public int getAlpha() {
        return mAlpha;
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter filter) {
        mPaint.setColorFilter(filter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
