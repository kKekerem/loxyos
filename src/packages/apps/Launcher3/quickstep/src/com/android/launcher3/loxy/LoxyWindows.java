/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.Log;
import android.view.SurfaceControl;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.BubbleTextView;
import com.android.quickstep.util.SurfaceTransaction;

import com.loxy.common.LoxyKeys;
import com.loxy.drawing.window.WindowFrame;
import com.loxy.drawing.window.WindowPlan;
import com.loxy.drawing.window.WindowTuning;

/**
 * Items 303, 309: puts the frames of a {@link WindowPlan} onto the surfaces of an app launch or return. The motion itself
 * is in LoxyDrawing, where the choice page of Loxy UI draws the same one.
 */
public final class LoxyWindows {

    private static final String TAG = "LoxyWindows";

    /** Corner radius of an app icon as a share of its size (item 269: nearly round). */
    public static final float ICON_RADIUS = 0.5f;

    private LoxyWindows() { }

    /** The chosen way of opening or closing, with the values of "Hareket ayarı". */
    @NonNull
    public static WindowPlan plan(@NonNull Context context, boolean opening) {
        ContentResolver cr = context.getContentResolver();
        try {
            return WindowPlan.of(key -> LoxyKeys.getString(cr, key, null), opening);
        } catch (RuntimeException e) {
            Log.w(TAG, "motion settings unavailable, defaults", e);
            return WindowPlan.of(key -> null, opening);
        }
    }

    /** A window that goes on from where it is in the air: always straight, whatever way is chosen. */
    @NonNull
    public static WindowPlan straight(@NonNull Context context) {
        return new WindowPlan(WindowPlan.ICON, tuning(context), true);
    }

    @NonNull
    public static WindowTuning tuning(@NonNull Context context) {
        ContentResolver cr = context.getContentResolver();
        try {
            return new WindowTuning(key -> LoxyKeys.getString(cr, key, null));
        } catch (RuntimeException e) {
            Log.w(TAG, "motion settings unavailable, defaults", e);
            return new WindowTuning(key -> null);
        }
    }

    /**
     * Shows as much of {@code content} (the window's own pixels) in {@code seen} (the screen) as fits without squashing it.
     *
     * @param least the picture is at least this large (then more of it is cut away); 0 = as small as fits
     * @param anchor which part stays when the height is cut: 0 = the top, 0.5 = the middle
     * @return the scale; a corner radius on the screen divided by it is the one to set
     */
    public static float picture(@NonNull RectF seen, @NonNull RectF content, float least, float anchor,
            @NonNull Matrix matrix, @NonNull Rect crop) {
        float s = Math.max(Math.max(0.001f, least),
                Math.max(seen.width() / content.width(), seen.height() / content.height()));
        float w = seen.width() / s;
        float h = seen.height() / s;
        float left = content.left + (content.width() - w) / 2f;
        float top = content.top + (content.height() - h) * anchor;
        crop.set((int) Math.floor(left + 0.01f), (int) Math.floor(top + 0.01f),
                (int) Math.ceil(left + w - 0.01f), (int) Math.ceil(top + h - 0.01f));
        matrix.setScale(s, s);
        matrix.postTranslate(seen.left - left * s, seen.top - top * s);
        return s;
    }

    /** Where {@code v}'s icon is on the screen. */
    public static void iconOnScreen(@NonNull View v, @NonNull RectF out) {
        Rect r = new Rect(0, 0, v.getWidth(), v.getHeight());
        if (v instanceof BubbleTextView) ((BubbleTextView) v).getIconBounds(r);
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        out.set(at[0] + r.left, at[1] + r.top, at[0] + r.right, at[1] + r.bottom);
    }

    /** Alpha of the window's surface: the icon lies under it, so the window gives way to it. */
    public static float alpha(@NonNull WindowFrame frame) {
        return frame.rides ? Math.min(frame.alpha, 1f - frame.icon) : frame.alpha;
    }

    /** Zooms the wallpaper on its own surface, in the same transaction as the window. */
    public static void wallpaper(@NonNull SurfaceTransaction transaction, @Nullable SurfaceControl leash, float x, float y,
            float zoom, float centreX, float centreY) {
        if (leash == null || !leash.isValid()) return;
        LoxyWallHold.window();
        Matrix m = new Matrix();
        m.setTranslate(x, y);
        m.postScale(zoom, zoom, centreX, centreY);
        transaction.forSurface(leash).setMatrix(m);
    }
}
