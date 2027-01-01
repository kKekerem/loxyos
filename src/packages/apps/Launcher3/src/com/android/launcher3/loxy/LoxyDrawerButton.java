/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;

import com.android.launcher3.Launcher;
import com.android.launcher3.LauncherState;
import com.android.launcher3.R;
import com.android.launcher3.util.Themes;
import com.android.launcher3.views.ActivityContext;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySquircle;

/**
 * Dock button that opens the app drawer (loxy_drawer_button). Draws a 2x2 squircle line glyph
 * (LTD line icon, 1.5 dp stroke) and gives the LTD press feedback: spring to 0.97, spring back.
 */
public class LoxyDrawerButton extends View {

    private static final String TAG = "LoxyDrawerButton";

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mGlyph = new Path();
    private final RectF mTmp = new RectF();
    private final LoxySpringValue mPress;
    private int mGlyphSize = -1;

    public LoxyDrawerButton(@NonNull Context context) {
        super(context);
        mPaint.setStyle(Paint.Style.STROKE);
        mPaint.setStrokeWidth(LoxyDesign.dp(context, 1.5f));
        mPaint.setColor(Themes.getAttrColor(context, R.attr.workspaceTextColor));
        mPress = new LoxySpringValue(1f, LoxyLauncherStyle.PRESS_SPRING,
                (value, velocity, settled) -> {
                    setScaleX(value);
                    setScaleY(value);
                });
        setContentDescription(context.getString(R.string.all_apps_button_label));
        setFocusable(true);
        setClickable(true);
        setOnClickListener(v -> openDrawer());
    }

    /** Glyph size in px (the touch target is the view itself). */
    public void setGlyphSize(int px) {
        if (px != mGlyphSize) {
            mGlyphSize = px;
            mGlyph.reset();
            invalidate();
        }
    }

    private void openDrawer() {
        try {
            ActivityContext ac = ActivityContext.lookupContext(getContext());
            if (ac instanceof Launcher launcher) {
                launcher.getStateManager().goToState(LauncherState.ALL_APPS);
            }
        } catch (RuntimeException e) {
            // Preview contexts are not a Launcher.
            Log.w(TAG, "Unable to open the app drawer", e);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mPress.setSpring(LoxyLauncherStyle.PRESS_SPRING);
                mPress.animateTo(LoxyLauncherStyle.PRESS_SCALE);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mPress.setSpring(LoxyLauncherStyle.RELEASE_SPRING);
                mPress.animateTo(1f);
                break;
            default:
                break;
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected void onDetachedFromWindow() {
        mPress.snapTo(1f);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        int size = mGlyphSize > 0 ? mGlyphSize : Math.min(getWidth(), getHeight()) / 2;
        if (size <= 0) {
            return;
        }
        if (mGlyph.isEmpty()) {
            float stroke = mPaint.getStrokeWidth();
            float gap = size * 0.16f;
            float cell = (size - gap - stroke) / 2f;
            float radius = cell * LoxyLauncherStyle.ICON_RADIUS_RATIO;
            for (int r = 0; r < 2; r++) {
                for (int c = 0; c < 2; c++) {
                    float left = stroke / 2f + c * (cell + gap);
                    float top = stroke / 2f + r * (cell + gap);
                    mTmp.set(left, top, left + cell, top + cell);
                    LoxySquircle.addRect(mGlyph, mTmp, radius, LoxySquircle.N_ICON);
                }
            }
        }
        int save = canvas.save();
        canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
        canvas.drawPath(mGlyph, mPaint);
        canvas.restoreToCount(save);
    }
}
