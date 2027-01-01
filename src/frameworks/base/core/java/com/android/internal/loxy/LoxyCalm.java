/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.os.SystemProperties;
import android.view.animation.Interpolator;

/**
 * Item 400: a spring without swing for the framework's own movements that are played by an animator (the keyboard): it
 * moves at once, comes to rest softly and never goes past its place. The animator has to run for {@link #ms}.
 * {@code persist.loxy.yay=aosp} brings AOSP's curves back.
 *
 * @hide
 */
public final class LoxyCalm implements Interpolator {
    /** The keyboard: nine tenths of the way in 150 ms, still after 320 ms. */
    public static final LoxyCalm KEYBOARD = new LoxyCalm(26f);

    /** The part of the way that is left when it counts as arrived is 0.2 %: (1 + x)·e^-x with this x. */
    private static final float WHOLE = 8.4f;

    public final long ms;
    private final float mEnd;

    /** @param quick the root of the stiffness, 1/s */
    public LoxyCalm(float quick) {
        ms = Math.round(1000f * WHOLE / quick);
        mEnd = way(WHOLE);
    }

    public static boolean on() {
        return !"aosp".equals(SystemProperties.get("persist.loxy.yay", ""));
    }

    private static float way(float x) {
        return (float) (1 - (1 + x) * Math.exp(-x));
    }

    @Override
    public float getInterpolation(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        return way(t * WHOLE) / mEnd;
    }
}
