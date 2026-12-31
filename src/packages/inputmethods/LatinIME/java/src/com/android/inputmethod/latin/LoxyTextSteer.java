/*
 * Copyright (C) 2026 Loxy OS
 *
 * Licensed under the Apache License, Version 2.0
 */
// WSL-YER: loxy_is/LatinIME/java/src/com/android/inputmethod/latin/LoxyTextSteer.java
package com.android.inputmethod.latin;

import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.SurroundingText;

import java.text.BreakIterator;

/**
 * The text's half of a steering finger (item 403, details 77 and 78): one letter, one line or one
 * word further in the field that is being written in.
 *
 * <p>The text around the cursor is read once when the finger starts and again only near the end of
 * what was read, so a step costs the app nothing but the new place of its cursor.
 */
final class LoxyTextSteer {
    /** Letters read on each side of the cursor. */
    private static final int WINDOW = 1500;
    /** Letters left before the end of what was read at which it is read again. */
    private static final int NEAR = 60;
    private static final int UNKNOWN = -1;

    /** Sends one press of a hardware key to the app. */
    interface Keys {
        void press(int keyCode);
    }

    private final Keys mKeys;
    private final BreakIterator mLetters = BreakIterator.getCharacterInstance();
    private InputConnection mLink;
    private String mText = "";
    /** Place of the first letter of {@link #mText} in the field. */
    private int mBase;
    /** The cursor's place in the field; for words the beginning of what is picked. */
    private int mPlace;
    /** Where what is picked ends. */
    private int mEnd;
    /** There is more text after {@link #mText}. */
    private boolean mMore;
    /** The app does not say where its cursor is (a terminal): only arrow keys can move it. */
    private boolean mBlind;
    /** The app says where the text it hands over begins in the field. */
    private boolean mTellsBase;
    /** When it does not: since when its own word on the new place of the cursor is awaited. */
    private long mAwaited;
    private boolean mManyLines;
    private boolean mRightToLeft;

    LoxyTextSteer(final Keys keys) {
        mKeys = keys;
    }

    /**
     * @param arrows the field takes key presses only
     * @param expected where the keyboard believes the cursor to be, {@link #UNKNOWN} when it
     *         does not know
     * @return false when there is nothing to walk through or to pick
     */
    boolean begin(final InputConnection link, final boolean words, final boolean arrows,
            final int expected, final boolean manyLines, final boolean rightToLeft) {
        mLink = link;
        mManyLines = manyLines;
        mRightToLeft = rightToLeft;
        mAwaited = 0;
        mBlind = arrows;
        if (link == null) return false;
        if (arrows) return !words;
        if (!read(expected)) return false;
        if (words) return !mBlind && mPlace == mEnd && mPlace > mBase;
        mPlace = mEnd;
        return mBlind || !mText.isEmpty();
    }

    private boolean read(final int expected) {
        final SurroundingText around = mLink.getSurroundingText(WINDOW, WINDOW, 0);
        final int start = around == null ? 0 : around.getSelectionStart();
        final int end = around == null ? 0 : around.getSelectionEnd();
        int base = around == null ? UNKNOWN : around.getOffset();
        mText = around == null ? "" : around.getText().toString();
        mTellsBase = base >= 0;
        if (base < 0 && around != null && expected >= start) base = expected - start;
        mBlind = base < 0;
        if (mBlind) return true;
        if (start < 0 || end < start || end > mText.length()) return false;
        mBase = base;
        mPlace = base + start;
        mEnd = base + end;
        mMore = mText.length() - end >= WINDOW;
        mLetters.setText(mText);
        return true;
    }

    /** @return whether the cursor went anywhere */
    boolean letters(final int count) {
        if (awaiting()) return false;
        int left = mRightToLeft ? -count : count;
        if (mBlind) {
            final int key = left > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
            for (int i = Math.min(12, Math.abs(left)); i > 0; i--) mKeys.press(key);
            return left != 0;
        }
        final int from = mPlace - mBase;
        int at = from;
        for (; left > 0 && at < mText.length(); left--) {
            final int next = mLetters.following(at);
            at = next == BreakIterator.DONE ? mText.length() : next;
        }
        for (; left < 0 && at > 0; left++) {
            final int next = mLetters.preceding(at);
            at = next == BreakIterator.DONE ? 0 : next;
        }
        if (at == from) return false;
        mPlace = mBase + at;
        mEnd = mPlace;
        mLink.setSelection(mPlace, mPlace);
        if (at < NEAR && mBase > 0 || mText.length() - at < NEAR && mMore) again();
        return true;
    }

    /**
     * Only the app knows where its lines break, so it moves the cursor itself; at the very first or
     * last letter the key is not sent, since the app would then leave the field.
     */
    boolean lines(final int count) {
        if (mBlind || !mManyLines || awaiting()) return false;
        boolean moved = false;
        for (int i = Math.min(4, Math.abs(count)); i > 0; i--) {
            final int from = mPlace;
            if (count < 0 ? from == 0 : from - mBase >= mText.length() && !mMore) break;
            mKeys.press(count < 0 ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN);
            if (!mTellsBase) {
                mAwaited = SystemClock.uptimeMillis();
                return true;
            }
            if (!again() || mPlace == from) break;
            moved = true;
        }
        return moved;
    }

    private boolean awaiting() {
        return mAwaited != 0 && SystemClock.uptimeMillis() - mAwaited < 200;
    }

    /** The app's own word on where the cursor is. */
    void seen(final int place) {
        if (mAwaited == 0 || mBlind || place < 0 || place == mPlace) return;
        mAwaited = 0;
        mPlace = place;
        again();
    }

    /** Reads once more; what was sent before has been done by then. */
    private boolean again() {
        final int place = mPlace;
        if (read(place) && !mBlind) return true;
        mBlind = false;
        mText = "";
        mBase = place;
        mPlace = place;
        mEnd = place;
        mMore = false;
        return false;
    }

    /** Picks the last {@code count} words before the cursor. @return whether the pick changed */
    boolean words(final int count) {
        int at = mEnd - mBase;
        for (int i = 0; i < count && at > 0; i++) at = wordBefore(mText, at);
        if (mBase + at == mPlace) return false;
        mPlace = mBase + at;
        mLink.setSelection(mPlace, mEnd);
        return true;
    }

    /**
     * The beginning of the word that ends at {@code at}, the spaces after it included. A line break
     * is a step of its own, so one word never takes the line above with it.
     */
    static int wordBefore(final CharSequence text, final int at) {
        int i = at;
        while (i > 0 && text.charAt(i - 1) != '\n' && Character.isWhitespace(text.charAt(i - 1))) i--;
        if (i > 0 && text.charAt(i - 1) == '\n') return i == at ? i - 1 : i;
        while (i > 0 && !Character.isWhitespace(text.charAt(i - 1))) i--;
        return i;
    }

    /** The cursor's place, {@link #UNKNOWN} when the app does not say. */
    int place() {
        return mBlind ? UNKNOWN : mPlace;
    }

    int end() {
        return mBlind ? UNKNOWN : mEnd;
    }

    void finish() {
        mLink = null;
        mText = "";
    }
}
