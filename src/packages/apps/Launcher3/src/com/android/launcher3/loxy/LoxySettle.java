/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.animation.ValueAnimator;
import android.content.Context;

import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySprings;
import com.loxy.common.LoxyWay;

/**
 * Item 400: what the launcher does when the finger lets go of a page, the drawer, a sheet or the recent apps. AOSP
 * played a curve of a fixed length there that began with a speed of its own; here the finger's speed goes on in a spring.
 */
public final class LoxySettle {

    /** The user's speed of all movements (Loxy UI > Hareket). */
    public static float quick(Context context) {
        return LoxyKeys.getInt(context.getContentResolver(), LoxyKeys.MOTION_SPEED,
                LoxySprings.MOTION_SPEED_DEFAULT) / 100f;
    }

    /** The way of {@code spring} from standing still, for a transition that is started by a tap. */
    public static LoxyWay way(Context context, float[] spring) {
        return new LoxyWay().set(spring, quick(context));
    }

    /**
     * Lets {@code player} go from {@code from} to {@code to}; {@code speed}: how fast the finger was in that progress, per
     * second (positive = to larger values).
     */
    public static LoxyWay play(ValueAnimator player, Context context, float[] spring, float from, float to, // parca: süreyi yay verir
            float speed) {
        final float rest = to - from;
        final LoxyWay way = new LoxyWay().set(spring, quick(context), Math.abs(rest) < 1e-4f ? 0f : speed / rest,
                LoxyWay.FINE);
        player.setFloatValues(from, to);
        player.setDuration(Math.abs(rest) < 1e-4f ? 0 : way.ms); // parca: yayın kendi süresi
        player.setInterpolator(way);
        return way;
    }

    private LoxySettle() {}
}
