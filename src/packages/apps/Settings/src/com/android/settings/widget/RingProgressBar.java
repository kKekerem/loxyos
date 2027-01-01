/*
 * Copyright (C) 2016 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.settings.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.widget.ProgressBar;

import com.android.settings.R;

/**
 * A (determinate) progress bar in the form of a ring. The progress bar goes clockwise starting
 * from the 12 o'clock position. This view maintain equal width and height using a strategy similar
 * to "centerInside" for ImageView.
 *
 * <p>Loxy (417.4.6): drawn here instead of by a drawable: a full 10 dp line with round ends, one flat tone, on a quiet
 * track, in the colours the page gives it.
 */
public class RingProgressBar extends ProgressBar {
    private static final float LINE_DP = 10f;
    /** The quiet fill of every control that is not full yet. */
    private static final int TRACK = 0x33787880;

    private final Paint mLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mBox = new RectF();

    public RingProgressBar(Context context) {
        this(context, null);
    }

    public RingProgressBar(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public RingProgressBar(Context context, AttributeSet attrs, int defStyleAttr) {
        this(context, attrs, defStyleAttr, R.style.RingProgressBarStyle);
    }

    public RingProgressBar(Context context, AttributeSet attrs, int defStyleAttr,
            int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        mLine.setStyle(Paint.Style.STROKE);
        mLine.setStrokeCap(Paint.Cap.ROUND);
        mLine.setStrokeWidth(LINE_DP * getResources().getDisplayMetrics().density);
    }

    @Override
    protected synchronized void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        final int measuredHeight = getMeasuredHeight();
        final int measuredWidth = getMeasuredWidth();
        final int shortSide = Math.min(measuredHeight, measuredWidth);
        setMeasuredDimension(shortSide, shortSide);
    }

    @Override
    protected synchronized void onDraw(Canvas canvas) {
        final float in = mLine.getStrokeWidth() / 2f + 1f;
        mBox.set(in, in, getWidth() - in, getHeight() - in);
        if (mBox.isEmpty()) return;
        final ColorStateList track = getProgressBackgroundTintList();
        mLine.setColor(track != null ? track.getDefaultColor() : TRACK);
        canvas.drawOval(mBox, mLine);
        final float part = getMax() > 0 ? getProgress() / (float) getMax() : 0f;
        if (part <= 0f) return;
        final ColorStateList full = getProgressTintList();
        mLine.setColor(full != null ? full.getDefaultColor()
                : getContext().getColor(com.android.internal.R.color.materialColorPrimary));
        canvas.drawArc(mBox, -90f, 360f * Math.min(1f, part), false, mLine);
    }
}
