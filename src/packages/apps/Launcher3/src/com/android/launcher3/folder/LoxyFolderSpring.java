/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.folder;

import android.animation.ValueAnimator;
import android.content.Context;
import android.util.FloatProperty;

import com.android.launcher3.anim.SpringAnimationBuilder;

import java.util.function.Consumer;

/** Item 317.19: what moves in a folder icon moves on a spring; no fixed times. */
public final class LoxyFolderSpring {
    /** Something is held over the folder, or lands in it. */
    static final float[] ACCEPT = {520f, 0.55f};
    /** Icons that change their places. */
    static final float[] SHIFT = {340f, 0.78f};
    /** Colours and strokes: quick, no swing. */
    static final float[] FADE = {1400f, 0.95f};

    private LoxyFolderSpring() {}

    /** A spring from 0 to 1; {@code onValue} gets where it is (a little past 1 while it swings). */
    public static ValueAnimator progress(Context context, float[] spring, Consumer<Float> onValue) { // parca: yay kurucusu
        return new SpringAnimationBuilder(context)
                .setStartValue(0f)
                .setEndValue(1f)
                .setStiffness(spring[0])
                .setDampingRatio(spring[1])
                .setMinimumVisibleChange(0.004f)
                .build(onValue, VALUE);
    }

    private static final FloatProperty<Consumer<Float>> VALUE = new FloatProperty<>("loxyFolderSpring") {
        @Override
        public void setValue(Consumer<Float> on, float value) {
            on.accept(value);
        }

        @Override
        public Float get(Consumer<Float> on) {
            return 0f;
        }
    };
}
