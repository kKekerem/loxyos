/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;

/**
 * Item 356.9: a widget stands still once it has been looked at.
 *
 * <p>Some widgets hide an endless animation in a spinner (a flame of 47 dp that never stops). One such view kept the home
 * screen drawing 60 frames a second for as long as it was shown, and with it every glass on the screen and the panel
 * pulled over it. Here an animation waits until the home screen has arrived, plays for a few seconds and rests; new
 * content plays it again.
 */
public final class LoxyWidgetRest {
    /** The first frame starts the animation by itself: it is held right after it. */
    private static final long HOLD_MS = 40;
    /** An app that closes has landed by then. */
    private static final long ARRIVED_MS = 900;
    private static final long PLAY_MS = 3500;

    private final ViewGroup mWidget;
    private final ArrayList<Animatable> mHeld = new ArrayList<>();
    private final Runnable mHold = this::hold;
    private final Runnable mPlay = this::play;

    public LoxyWidgetRest(@NonNull ViewGroup widget) {
        mWidget = widget;
    }

    /** The widget came into view. */
    public void arrived() {
        gone();
        mWidget.postDelayed(mHold, HOLD_MS);
        mWidget.postDelayed(mPlay, ARRIVED_MS);
    }

    /** The widget got new content while it was in view. */
    public void changed() {
        mHeld.clear();
        mWidget.removeCallbacks(mHold);
        mWidget.postDelayed(mHold, PLAY_MS);
    }

    public void gone() {
        mHeld.clear();
        mWidget.removeCallbacks(mHold);
        mWidget.removeCallbacks(mPlay);
    }

    private void play() {
        for (Animatable a : mHeld) a.start();
        changed();
    }

    private void hold() {
        mHeld.clear();
        hold(mWidget);
    }

    private void hold(View v) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof ProgressBar) {
            if (((ProgressBar) v).isIndeterminate()) hold(((ProgressBar) v).getIndeterminateDrawable());
        } else if (v instanceof ImageView) {
            hold(((ImageView) v).getDrawable());
        } else if (v instanceof ViewGroup) {
            final ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) hold(g.getChildAt(i));
        }
    }

    private void hold(@Nullable Drawable d) {
        if (!(d instanceof Animatable) || !((Animatable) d).isRunning()) return;
        ((Animatable) d).stop();
        mHeld.add((Animatable) d);
    }
}
