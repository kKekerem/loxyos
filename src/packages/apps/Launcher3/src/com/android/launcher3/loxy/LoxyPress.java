/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.annotation.SuppressLint;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;

import com.loxy.common.LoxySpringValue;

/**
 * LTD press feedback for any view: spring to 0.97 while pressed, spring back on release.
 * The listener never consumes the event, clicks keep working.
 */
public final class LoxyPress implements View.OnTouchListener {

    private final LoxySpringValue mSpring;

    private LoxyPress(@NonNull View view) {
        mSpring = new LoxySpringValue(1f, LoxyLauncherStyle.PRESS_SPRING,
                (value, velocity, settled) -> {
                    view.setScaleX(value);
                    view.setScaleY(value);
                });
    }

    /** Adds the press feedback to {@code view} (replaces its OnTouchListener). */
    public static void attach(@NonNull View view) {
        view.setOnTouchListener(new LoxyPress(view));
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouch(View v, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mSpring.setSpring(LoxyLauncherStyle.PRESS_SPRING);
                mSpring.animateTo(LoxyLauncherStyle.PRESS_SCALE);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mSpring.setSpring(LoxyLauncherStyle.RELEASE_SPRING);
                mSpring.animateTo(1f);
                break;
            default:
                break;
        }
        return false;
    }
}
