/*
 * Copyright (C) 2026 Loxy OS
 *
 * Licensed under the Apache License, Version 2.0
 */
// WSL-YER: loxy_is/LatinIME/java/src/com/android/inputmethod/keyboard/loxy/LoxySteer.java
package com.android.inputmethod.keyboard.loxy;

import com.android.inputmethod.latin.common.Constants;

/**
 * A finger that no longer types but steers (item 403, details 77 and 78): held on the space bar, or
 * swept along it, it walks the cursor through the text; swept left from the delete key it picks
 * whole words, which go when it is lifted.
 *
 * <p>This is the finger's half only: distances in, steps out. What a step means in the text is
 * {@code LoxyTextSteer}.
 */
public final class LoxySteer {
    public static final int NONE = 0;
    /** The cursor walks with the finger. */
    public static final int CURSOR = 1;
    /** Whole words before the cursor are picked; lifting the finger deletes them. */
    public static final int WORDS = 2;

    /** Side travel, in dp, after which a sweep on the key is a sweep and not a crooked tap. */
    private static final float SWEEP_SPACE = 28f;
    private static final float SWEEP_DELETE = 18f;
    /** Finger travel, in dp, for one letter, one line and one word. */
    private static final float LETTER = 8f;
    private static final float LINE = 26f;
    private static final float WORD = 24f;
    /** A quick finger goes further: up to this much more, from this speed on (dp per ms). */
    private static final float QUICK_MORE = 1.4f;
    private static final float QUICK_FROM = 0.18f;

    /** Where the steps go. */
    public interface Walk {
        /** The cursor by so many letters (right is positive) and lines (down is positive). */
        void cursor(int letters, int lines);

        /** So many words before the cursor are picked now. */
        void words(int count);
    }

    private final float mDensity;
    private Object mFinger;
    private int mKind = NONE;
    private boolean mHeld;
    private boolean mStayed;
    private int mStartX;
    private int mLastX;
    private int mLastY;
    private long mLastTime;
    private float mAlong;
    private float mDown;
    private float mSpeed;
    private int mWords;

    public LoxySteer(final float density) {
        mDensity = density > 0f ? density : 1f;
    }

    /**
     * What a finger that came down on {@code code} and has gone {@code dx}, {@code dy} pixels since
     * wants: {@link #NONE} while it may still be a tap.
     */
    public int wanted(final int code, final int dx, final int dy, final boolean repeating) {
        final float side = Math.abs(dx) / mDensity;
        final float off = Math.abs(dy) / mDensity;
        if (code == Constants.CODE_SPACE) {
            return side > SWEEP_SPACE && side > 2f * off ? CURSOR : NONE;
        }
        if (code == Constants.CODE_DELETE) {
            return dx < 0 && !repeating && side > SWEEP_DELETE && side > 1.5f * off ? WORDS : NONE;
        }
        return NONE;
    }

    /**
     * @param held the key was held, so the finger has not moved yet; lifted like that it only
     *         wanted what a long press on the key does.
     * @param downX where the finger came down
     */
    public void begin(final Object finger, final int kind, final boolean held, final int downX,
            final int x, final int y, final long time, final Walk walk) {
        mFinger = finger;
        mKind = kind;
        mHeld = held;
        mStayed = held;
        mStartX = downX;
        mLastX = x;
        mLastY = y;
        mLastTime = time;
        mAlong = 0f;
        mDown = 0f;
        mSpeed = 0f;
        mWords = 0;
        if (kind == WORDS) pick(x, walk);
    }

    public boolean on() {
        return mFinger != null;
    }

    public boolean by(final Object finger) {
        return mFinger != null && mFinger == finger;
    }

    public int kind() {
        return mKind;
    }

    /** The key was held and let go without the finger going anywhere. */
    public boolean stayed() {
        return mHeld && mStayed;
    }

    public void end() {
        mFinger = null;
        mKind = NONE;
    }

    public void move(final int x, final int y, final long time, final Walk walk) {
        if (mKind == WORDS) {
            pick(x, walk);
            return;
        }
        final float dx = (x - mLastX) / mDensity;
        final float dy = (y - mLastY) / mDensity;
        final float dt = Math.max(1f, time - mLastTime);
        mLastX = x;
        mLastY = y;
        mLastTime = time;
        mSpeed += ((float) Math.hypot(dx, dy) / dt - mSpeed) * 0.4f;
        mAlong += dx * (1f + Math.max(0f, Math.min(QUICK_MORE, (mSpeed - QUICK_FROM) * 2.2f)));
        // a thumb goes along an arc: what it drifts while it goes sideways is no wish for another line
        if (Math.abs(dy) > Math.abs(dx)) {
            mDown += dy;
        } else {
            mDown *= 0.85f;
        }
        final int letters = (int) (mAlong / LETTER);
        final int lines = (int) (mDown / LINE);
        if (lines != 0) {
            mDown -= lines * LINE;
            mAlong = 0f;
        } else {
            mAlong -= letters * LETTER;
        }
        if (letters == 0 && lines == 0) return;
        mStayed = false;
        walk.cursor(lines != 0 ? 0 : letters, lines);
    }

    /** The number of words follows the finger both ways: back to the right gives them back. */
    private void pick(final int x, final Walk walk) {
        final float left = (mStartX - x) / mDensity;
        final int words = left < SWEEP_DELETE * 0.6f ? 0
                : 1 + (int) (Math.max(0f, left - SWEEP_DELETE) / WORD);
        if (words == mWords) return;
        mWords = words;
        walk.words(words);
    }
}
