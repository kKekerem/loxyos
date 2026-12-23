/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.graphics.RectF;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.systemui.shared.system.QuickStepContract;

import com.loxy.drawing.window.WindowFrame;
import com.loxy.drawing.window.WindowPlan;

/**
 * Item 309: an app on its way home. The springs run in RectFSpringAnim, which keeps the finger's speed; everything that
 * goes with the window (its corners, its icon, the home screen, the wallpaper) comes from the {@link WindowPlan}.
 */
public final class LoxyReturn {

    public final WindowPlan plan;
    /** What this moment looks like; {@link WindowFrame#window} in the launcher's coordinates. */
    public final WindowFrame frame = new WindowFrame();
    /** Corner radius on the screen the window was let go with. */
    public float fromRadius;
    /** Zoom of the wallpaper when the window was let go. */
    public float fromWall = 1f;

    private final RectF mIcon = new RectF();
    private final RectF mScreen;
    private final float[] mBoth = new float[2];
    @Nullable private LoxyHomeBehind mHome;

    public LoxyReturn(@NonNull Context context, @NonNull WindowPlan plan, @NonNull RectF icon, float width, float height) {
        this.plan = plan;
        mIcon.set(icon);
        mScreen = new RectF(0f, 0f, width, height);
        fromRadius = QuickStepContract.getWindowCornerRadius(context);
    }

    /** The app's icon, when the window does not fly into it (its target is the edge of the screen then). */
    public void icon(@NonNull RectF icon) {
        mIcon.set(icon);
    }

    public void home(@Nullable LoxyHomeBehind home) {
        mHome = home;
        if (home != null) {
            plan.land(0f, fromRadius, mIcon, mIcon.width() * LoxyWindows.ICON_RADIUS, mScreen, frame);
            home.apply(frame);
        }
    }

    /** Width and height of the window, each 0..1 of the way. */
    @NonNull
    public float[] shape(float progress) {
        plan.shape(progress, mBoth);
        return mBoth;
    }

    /** A new frame of the springs: {@code rect} is moved to where the icon is while the home screen still comes forward. */
    public void update(@NonNull RectF rect, float progress) {
        frame.window.set(rect);
        plan.land(progress, fromRadius, mIcon, mIcon.width() * LoxyWindows.ICON_RADIUS, mScreen, frame);
        rect.set(frame.window);
        frame.wall = 1f + (fromWall - 1f) * (1f - Math.max(0f, Math.min(1f, progress)));
        if (mHome != null) mHome.apply(frame);
    }
}
