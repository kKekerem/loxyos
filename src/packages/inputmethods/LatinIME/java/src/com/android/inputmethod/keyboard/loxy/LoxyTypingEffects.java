/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.inputmethod.keyboard.loxy;

import android.content.Context;
import android.graphics.Canvas;
import android.view.Choreographer;

import com.android.inputmethod.keyboard.Key;
import com.android.inputmethod.keyboard.PointerTracker;
import com.android.inputmethod.keyboard.internal.AbstractDrawingPreview;
import com.android.inputmethod.keyboard.internal.KeyDrawParams;
import com.loxy.common.LoxyColors;
import com.loxy.drawing.typing.KeyPress;
import com.loxy.drawing.typing.KeyboardLook;
import com.loxy.drawing.typing.TypingPainter;

/**
 * What a key does when it is pressed (item 317.18), drawn by {@link TypingPainter} on LatinIME's overlay above the
 * keyboard. Every press is a function of the time since it began and since the finger left it, so frames that come late
 * lose nothing. Frames are asked for only while something moves: a held key stands still.
 *
 * <p>Item 344: a letter rises out of its key with every press; the chosen effect (sparks, a wave of light, nothing) plays
 * under it, so the letter stays readable.
 */
public final class LoxyTypingEffects extends AbstractDrawingPreview implements Choreographer.FrameCallback {
    private static final int MAX_PRESSES = 12;
    /** After this long under the finger nothing moves any more. */
    private static final float STILL = 0.9f;

    private static final class Press {
        final KeyPress look = new KeyPress();
        Key key;
        String kind;
        long down;
        long up;
    }

    private final Press[] mPresses = new Press[MAX_PRESSES];
    private final TypingPainter mPainter = new TypingPainter();
    private final float mDensity;
    private long mNow;
    private boolean mRunning;
    private int mSerial;

    public LoxyTypingEffects(final Context context) {
        mDensity = context.getResources().getDisplayMetrics().density;
        for (int i = 0; i < MAX_PRESSES; i++) mPresses[i] = new Press();
    }

    /** Whether the pressed letter rises out of its key; only Android's own keyboard theme keeps Android's popup. */
    public static boolean lifts() {
        return LoxyKbSettings.look() != null;
    }

    /**
     * Lets the letter of a pressed key rise and starts the chosen effect.
     *
     * @param touchX touch x in keyboard view coordinates (NaN = unknown, the key centre is used)
     * @param paddingLeft keyboard view padding, to map key coordinates to view coordinates
     * @param lifts the key's letter rises (letters do; shift, delete and the like do not)
     */
    public void onKeyPressed(final Key key, final float touchX, final float touchY, final int paddingLeft,
            final int paddingTop, final KeyDrawParams params, final boolean lifts) {
        if (key.isSpacer() || key.getDrawWidth() <= 0) return;
        final String effect = TypingPainter.effect(LoxyKbSettings.anim());
        if (!TypingPainter.NONE.equals(effect)) start(key, effect, touchX, touchY, paddingLeft, paddingTop, params);
        if (lifts) {
            start(key, TypingPainter.LIFT, touchX, touchY, paddingLeft, paddingTop, params);
        }
    }

    private void start(final Key key, final String kind, final float touchX, final float touchY,
            final int paddingLeft, final int paddingTop, final KeyDrawParams params) {
        final boolean lifts = TypingPainter.LIFT.equals(kind);
        final Press p = take(key, lifts);
        final KeyPress k = p.look;
        final float gap = Math.max(0f, LoxyKbTokens.KEY_GAP_DP * mDensity);
        final float grow = Math.max(0f, (key.getHorizontalGap() - gap) / 2f);
        final float tall = Math.max(0f, (key.getVerticalGap() - gap) / 2f);
        final float left = key.getDrawX() + paddingLeft - grow;
        final float top = key.getY() + paddingTop - tall;
        k.getKey().set(left, top, left + key.getDrawWidth() + 2f * grow, top + key.getHeight() + 2f * tall);
        k.setRadius(Math.min(k.getKey().width(), k.getKey().height()) * LoxyKbTokens.KEY_ROUNDNESS);
        final boolean inside = !Float.isNaN(touchX) && k.getKey().contains(touchX, touchY);
        k.setTouchX(inside ? touchX : k.getKey().centerX());
        k.setTouchY(inside ? touchY : k.getKey().centerY());
        k.setLight(LoxyKbSettings.effectColor());
        k.setSeed(++mSerial);
        final KeyboardLook look = LoxyKbSettings.look();
        if (lifts) {
            k.setCap(look != null ? look.cap : LoxyColors.RAISED_DARK);
            k.setInk(look != null ? look.ink : params.mPreviewTextColor);
            k.setLabel(key.getPreviewLabel());
            k.setSize(key.selectTextSize(params));
            k.setFace(key.selectPreviewTypeface(params));
        }
        p.key = key;
        p.kind = kind;
        p.down = System.nanoTime();
        p.up = 0L;
        run();
    }

    public void onKeyReleased(final Key key) {
        for (final Press p : mPresses) {
            if (p.key != key || p.up != 0L) continue;
            p.up = System.nanoTime();
            run();
        }
    }

    /** Stops everything (keyboard hidden, view detached...). */
    public void cancelAll() {
        boolean any = false;
        for (final Press p : mPresses) {
            any |= p.key != null;
            p.key = null;
        }
        if (any) invalidateDrawingView();
    }

    /** A free place, or the oldest; a key that rises again before it is back in its place goes on with its own. */
    private Press take(final Key key, final boolean same) {
        Press oldest = mPresses[0];
        for (final Press p : mPresses) {
            if (same && p.key == key && TypingPainter.LIFT.equals(p.kind)) return p;
        }
        for (final Press p : mPresses) {
            if (p.key == null) return p;
            if (p.down < oldest.down) oldest = p;
        }
        return oldest;
    }

    private void run() {
        if (mRunning) return;
        mRunning = true;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override
    public void doFrame(final long now) {
        mRunning = false;
        mNow = now;
        boolean moves = false;
        boolean any = false;
        for (final Press p : mPresses) {
            if (p.key == null) continue;
            any = true;
            final float t = (now - p.down) / 1e9f;
            final float up = p.up == 0L ? -1f : Math.max(0f, (now - p.up) / 1e9f);
            if (TypingPainter.over(p.kind, t, up)) {
                p.key = null;
            } else {
                moves |= up >= 0f || t < STILL;
            }
        }
        if (any) invalidateDrawingView();
        if (moves) run();
    }

    @Override
    public void drawPreview(final Canvas canvas) {
        if (!isPreviewEnabled()) return;
        draw(canvas, false);
        draw(canvas, true);
    }

    /** The light first, the risen letters above all of it. */
    private void draw(final Canvas canvas, final boolean letters) {
        for (final Press p : mPresses) {
            if (p.key == null || letters != TypingPainter.LIFT.equals(p.kind)) continue;
            // the frame that shows the press may have begun before it
            mPainter.draw(canvas, p.kind, p.look, Math.max(0f, (mNow - p.down) / 1e9f),
                    p.up == 0L ? -1f : Math.max(0f, (mNow - p.up) / 1e9f), mDensity);
        }
    }

    @Override
    public void setPreviewPosition(final PointerTracker tracker) {
        // Effects are driven by key press/release, not by pointer positions.
    }

    @Override
    public void onDeallocateMemory() {
        cancelAll();
    }

    /** Step response of a damped spring (mass 1) after {@code t} seconds: the fade of the gesture trail. */
    public static float springStep(final float t, final float[] spring) {
        return com.loxy.drawing.Springs.INSTANCE.at(t, spring[0], spring[1]);
    }
}
