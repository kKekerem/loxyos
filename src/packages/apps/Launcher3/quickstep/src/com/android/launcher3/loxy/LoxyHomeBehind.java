/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import static com.android.launcher3.LauncherAnimUtils.HOTSEAT_SCALE_PROPERTY_FACTORY;
import static com.android.launcher3.LauncherAnimUtils.SCALE_INDEX_WORKSPACE_STATE;
import static com.android.launcher3.LauncherAnimUtils.WORKSPACE_SCALE_PROPERTY_FACTORY;

import android.view.View;

import androidx.annotation.NonNull;

import com.android.launcher3.Launcher;

import com.loxy.drawing.window.WindowFrame;

import java.util.ArrayList;
import java.util.List;

/**
 * Item 309: the home screen behind an app that opens or closes. Pages, dock and page marks move as one sheet around the
 * middle of the screen, as the {@link WindowFrame} says; before each of them shrank around its own middle.
 */
public final class LoxyHomeBehind {

    private static final class Part {
        final View view;
        final float pivotX;
        final float pivotY;
        final boolean pivotSet;
        final float x;
        final float y;

        Part(View v) {
            view = v;
            pivotX = v.getPivotX();
            pivotY = v.getPivotY();
            pivotSet = v.isPivotSet();
            x = v.getTranslationX();
            y = v.getTranslationY();
        }
    }

    private final Launcher mLauncher;
    private final List<Part> mParts = new ArrayList<>();
    private float mCentreX;
    private float mCentreY;
    /** Size the home screen had when it was taken over (an animation that was cut). */
    private float mHeld = 1f;
    private boolean mRuns;

    public LoxyHomeBehind(@NonNull Launcher launcher) {
        mLauncher = launcher;
    }

    /** Takes the home screen over; nothing else may scale it until {@link #end}. */
    public void begin() {
        if (mRuns) return;
        mRuns = true;
        LoxyLiveIcons.setStill(true);
        mHeld = mLauncher.getWorkspace().getScaleX();
        WORKSPACE_SCALE_PROPERTY_FACTORY.get(SCALE_INDEX_WORKSPACE_STATE).set(mLauncher.getWorkspace(), 1f);
        HOTSEAT_SCALE_PROPERTY_FACTORY.get(SCALE_INDEX_WORKSPACE_STATE).set(mLauncher.getHotseat(), 1f);
        mCentreX = mLauncher.getDragLayer().getWidth() / 2f;
        mCentreY = mLauncher.getDragLayer().getHeight() / 2f;
        add(mLauncher.getWorkspace());
        add(mLauncher.getHotseat());
        View marks = mLauncher.getWorkspace().getPageIndicator();
        if (marks != null && marks.getParent() == mLauncher.getDragLayer()) add(marks);
        for (Part p : mParts) {
            p.view.setPivotX(mCentreX - p.view.getLeft());
            p.view.setPivotY(mCentreY - p.view.getTop());
            // one picture for the whole flight: the icons are not drawn again in every frame
            p.view.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }
    }

    private void add(View v) {
        if (v != null) mParts.add(new Part(v));
    }

    public void apply(@NonNull WindowFrame f) {
        if (!mRuns) return;
        float left = Math.max(0f, 1f - 4f * f.front);
        float scale = f.home * (1f + (mHeld - 1f) * left);
        for (Part p : mParts) {
            p.view.setScaleX(scale);
            p.view.setScaleY(scale);
            p.view.setTranslationX(p.x + f.homeX);
            p.view.setTranslationY(p.y + f.homeY);
            p.view.setAlpha(f.homeAlpha);
        }
    }

    /** Everything as it lies at home. */
    public void end() {
        if (!mRuns) return;
        mRuns = false;
        LoxyLiveIcons.setStill(false);
        for (Part p : mParts) {
            p.view.setScaleX(1f);
            p.view.setScaleY(1f);
            p.view.setTranslationX(p.x);
            p.view.setTranslationY(p.y);
            p.view.setAlpha(1f);
            if (p.pivotSet) {
                p.view.setPivotX(p.pivotX);
                p.view.setPivotY(p.pivotY);
            } else {
                p.view.resetPivot();
            }
            p.view.setLayerType(View.LAYER_TYPE_NONE, null);
        }
        mParts.clear();
    }
}
