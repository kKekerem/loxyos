/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Outline;
import android.graphics.drawable.ColorDrawable;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

import com.android.internal.loxy.LoxyMaterial;

/**
 * The sheet of a window that rises from the bottom over another app (item 417.4.6): the system glass of the place
 * "alt_sayfa", or one plain tone when that is off in Loxy UI. A sheet whose layout names a background keeps it: what
 * holds cards of its own must not be glass. Its corners and the thin lit line are the same either way.
 */
public final class LoxySheet extends FrameLayout {
    private static final String PLACE = "alt_sayfa";
    private static final float RADIUS = 34f;

    public LoxySheet(Context context, AttributeSet attrs) {
        super(context, attrs);
        final float radius = RADIUS * getResources().getDisplayMetrics().density;
        if (getBackground() != null || !LoxyMaterial.dress(this, PLACE, radius, null, 0)) {
            if (getBackground() == null) {
                final ColorStateList plain = context.getColorStateList(
                        com.android.internal.R.color.materialColorSurfaceContainer);
                setBackground(new ColorDrawable(plain.getDefaultColor()));
            }
            setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(),
                            Math.min(radius, Math.min(v.getWidth(), v.getHeight()) / 2f));
                }
            });
            setLoxyEdge(true);
        }
        setClipToOutline(true);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        invalidateOutline();
    }
}
