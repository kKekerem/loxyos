/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.services;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySprings;

/** The progress of a live activity as a ring; one that is not known goes round. Public: the layouts inflate it. */
public final class IslandRing extends View {
    /** Turns in a second while the progress is not known, and how much of the ring is drawn then. */
    private static final float SPEED = 0.9f;
    private static final float ARC = 0.28f;

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final LoxySpringValue mPart;
    private int mColor = 0xFFFFFFFF;
    private int mTrack;
    private boolean mUnknown;

    public IslandRing(Context context) {
        this(context, null);
    }

    public IslandRing(Context context, AttributeSet attrs) {
        super(context, attrs);
        mTrack = context.getColor(R.color.island_control);
        mPaint.setStyle(Paint.Style.STROKE);
        mPaint.setStrokeCap(Paint.Cap.ROUND);
        mPart = new LoxySpringValue(0f, LoxySprings.BASELINE, (v, vel, settled) -> invalidate());
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** {@code part} 0..1, below 0: not known. */
    void show(float part, int color, int track) {
        mColor = color;
        mTrack = track;
        final boolean unknown = part < 0f;
        if (!unknown) {
            if (!mUnknown && isLaidOut() && isShown()) mPart.animateTo(Math.min(1f, part));
            else mPart.snapTo(Math.min(1f, part));
        }
        mUnknown = unknown;
        setVisibility(VISIBLE);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        final float size = Math.min(getWidth(), getHeight());
        final float stroke = size * (size > 36f * getResources().getDisplayMetrics().density ? 0.10f : 0.13f);
        final float r = (size - stroke) / 2f;
        final float x = getWidth() / 2f;
        final float y = getHeight() / 2f;
        mPaint.setStrokeWidth(stroke);
        mPaint.setColor(mTrack);
        c.drawCircle(x, y, r, mPaint);
        mPaint.setColor(mColor);
        if (mUnknown) {
            final float turn = (SystemClock.uptimeMillis() % 100_000L) / 1000f * SPEED;
            c.drawArc(x - r, y - r, x + r, y + r, 360f * (turn - (float) Math.floor(turn)) - 90f, 360f * ARC, false, mPaint);
            if (isShown()) postInvalidateOnAnimation();
            return;
        }
        final float part = Math.max(0f, Math.min(1f, mPart.value()));
        if (part > 0.001f) c.drawArc(x - r, y - r, x + r, y + r, -90f, 360f * part, false, mPaint);
    }

    @Override
    protected void onDetachedFromWindow() {
        mPart.stop();
        super.onDetachedFromWindow();
    }
}
