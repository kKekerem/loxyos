/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.view.View;

import java.util.Collections;
import java.util.Map;

/**
 * The live picture at the top of a page of Loxy UI: the scenes its choices are made on ({@link LoxyPickHero}), with what
 * is set now. Values that wait for "Uygula" win over the stored ones.
 */
public class LoxyPreviewView extends View {
    private final LoxyPickHero mHero = new LoxyPickHero(this);
    private Map<String, Object> mStaged = Collections.emptyMap();

    public LoxyPreviewView(Context context) {
        this(context, null);
    }

    public LoxyPreviewView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    /** The page of Loxy UI this picture belongs to. */
    public void setPage(String page) {
        mHero.show(page != null ? page : "");
        invalidate();
    }

    public void setStaged(Map<String, Object> staged) {
        mStaged = staged != null ? staged : Collections.emptyMap();
    }

    /** Plays the scenes from their beginning. */
    public void playTest() {
        mHero.restart();
    }

    /** [value] of [key] under a finger: shown, not stored. */
    public void live(String key, Object value) {
        java.util.HashMap<String, Object> now = new java.util.HashMap<>(mStaged);
        now.put(key, value);
        mHero.stage(now);
        invalidate();
    }

    /** Reads everything again. */
    public void refresh() {
        mHero.refresh(mStaged);
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mHero.attach();
    }

    @Override
    protected void onDetachedFromWindow() {
        mHero.detach();
        super.onDetachedFromWindow();
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus) invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (getWidth() <= 0 || getHeight() <= 0) return;
        mHero.draw(c, getWidth(), getHeight());
        if (isShown() && hasWindowFocus()) postInvalidateOnAnimation();
    }
}
