/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.graphics.Outline;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

/**
 * A round plate for a picture that is not ours to draw: what the camera sees while a code is scanned, a code another
 * telephone shall read (item 417.4.6). It cuts its contents round and carries the system's razor-thin lit line on its
 * edge; no frame in a colour, no shadow.
 */
public final class LoxyFrame extends FrameLayout {
    private static final float RADIUS = 34f;

    public LoxyFrame(Context context, AttributeSet attrs) {
        super(context, attrs);
        final float radius = RADIUS * getResources().getDisplayMetrics().density;
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(),
                        Math.min(radius, Math.min(v.getWidth(), v.getHeight()) / 2f));
            }
        });
        setClipToOutline(true);
        setLoxyEdge(true);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        invalidateOutline();
    }
}
