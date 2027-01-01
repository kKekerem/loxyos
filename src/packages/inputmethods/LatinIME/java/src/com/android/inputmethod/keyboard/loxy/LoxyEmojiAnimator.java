/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.inputmethod.keyboard.loxy;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.Log;

import com.airbnb.lottie.LottieComposition;
import com.airbnb.lottie.LottieCompositionFactory;
import com.airbnb.lottie.LottieDrawable;
import com.airbnb.lottie.LottieListener;
import com.airbnb.lottie.LottieTask;
import com.android.inputmethod.keyboard.Key;
import com.android.inputmethod.keyboard.KeyboardView;

import java.util.HashSet;
import java.util.Locale;

/**
 * Plays Google's Animated Noto Emoji (Lottie JSON, CC BY 4.0, assets/loxy_emoji/) in place of the
 * static emoji under the finger on the emoji palette. Exactly one emoji animates at a time in the
 * whole keyboard; compositions are loaded lazily, one file per press, off the UI thread (Lottie
 * task) and cached by Lottie's small LRU cache. While the key is held the animation loops; after
 * release it finishes its current loop and the static glyph comes back.
 */
public final class LoxyEmojiAnimator implements LottieListener<LottieComposition> {
    private static final String TAG = "LoxyEmojiAnimator";
    private static final int VS16 = 0xFE0F;

    /** Names (without .json) of the bundled animations, listed once per process. */
    private static HashSet<String> sAvailable;
    /** The animator currently playing; only one emoji animates at a time. */
    private static LoxyEmojiAnimator sActive;

    private final KeyboardView mHost;
    private final LottieDrawable mDrawable = new LottieDrawable();
    private final LottieListener<Throwable> mFailureListener = new LottieListener<Throwable>() {
        @Override
        public void onResult(final Throwable error) {
            Log.w(TAG, "Cannot load animated emoji", error);
            finish();
        }
    };
    private LottieTask<LottieComposition> mTask;
    private Key mKey;
    private boolean mReady;
    private boolean mHeld;
    private int mSize = -1;

    public LoxyEmojiAnimator(final KeyboardView host) {
        mHost = host;
        mDrawable.setCallback(host);
        mDrawable.addAnimatorListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(final Animator animation) {
                finish();
            }
        });
    }

    /** True for the drawable this animator renders (for View#verifyDrawable). */
    public boolean owns(final Drawable who) {
        return who == mDrawable;
    }

    /** True while the animation replaces the static glyph of {@code key}. */
    public boolean isShowing(final Key key) {
        return mReady && key == mKey;
    }

    public void onPress(final Key key) {
        if (!LoxyKbSettings.isEmojiAnimEnabled()) {
            return;
        }
        if (key == mKey && mTask != null) {
            mHeld = true;
            if (mReady && !LoxyKbSettings.isWeakGpu()) {
                mDrawable.setRepeatCount(LottieDrawable.INFINITE);
            }
            return;
        }
        final String name = assetNameFor(mHost.getContext(), key);
        if (name == null) {
            return;
        }
        if (sActive != null && sActive != this) {
            sActive.cancel();
        }
        cancel();
        sActive = this;
        mKey = key;
        mHeld = true;
        try {
            mTask = LottieCompositionFactory.fromAsset(mHost.getContext(),
                    LoxyKbTokens.EMOJI_ASSET_DIR + "/" + name + ".json");
            mTask.addListener(this);
            mTask.addFailureListener(mFailureListener);
        } catch (Throwable t) {
            Log.w(TAG, "Animated emoji failed", t);
            cancel();
        }
    }

    public void onRelease(final Key key) {
        if (key != mKey) {
            return;
        }
        mHeld = false;
        if (mReady) {
            // Finish the current loop, then the static glyph comes back.
            mDrawable.setRepeatCount(0);
        }
    }

    @Override
    public void onResult(final LottieComposition composition) {
        if (mKey == null) {
            return;
        }
        try {
            mDrawable.setComposition(composition);
            mDrawable.setRepeatCount(mHeld && !LoxyKbSettings.isWeakGpu()
                    ? LottieDrawable.INFINITE : 0);
            mDrawable.setProgress(0f);
            mSize = -1;
            mReady = true;
            mDrawable.playAnimation();
            mHost.invalidateKey(mKey);
            mHost.invalidate();
        } catch (Throwable t) {
            Log.w(TAG, "Animated emoji playback failed", t);
            cancel();
        }
    }

    /** Draws the animation over the key (the host skips the key's static label). */
    public void draw(final Canvas canvas) {
        final Key key = mKey;
        if (!mReady || key == null) {
            return;
        }
        final int w = key.getDrawWidth();
        final int h = key.getHeight();
        final int size = Math.round(Math.min(w, h) * LoxyKbTokens.EMOJI_SIZE_RATIO);
        if (size <= 0) {
            return;
        }
        if (size != mSize) {
            mSize = size;
            mDrawable.setBounds(0, 0, size, size);
        }
        final float left = key.getDrawX() + mHost.getPaddingLeft() + (w - size) / 2f;
        final float top = key.getY() + mHost.getPaddingTop() + (h - size) / 2f;
        final int save = canvas.save();
        canvas.translate(left, top);
        try {
            mDrawable.draw(canvas);
        } catch (Throwable t) {
            Log.w(TAG, "Animated emoji draw failed", t);
            mReady = false;
        }
        canvas.restoreToCount(save);
    }

    /** Animation reached its end: show the static glyph again. */
    private void finish() {
        final Key key = mKey;
        detachTask();
        mReady = false;
        mHeld = false;
        mKey = null;
        if (sActive == this) {
            sActive = null;
        }
        if (key != null) {
            mHost.invalidateKey(key);
            mHost.invalidate();
        }
    }

    /** Stops immediately (another emoji, page hidden, view detached). */
    public void cancel() {
        if (mDrawable.isAnimating()) {
            mDrawable.cancelAnimation();
        }
        finish();
    }

    private void detachTask() {
        final LottieTask<LottieComposition> task = mTask;
        mTask = null;
        if (task != null) {
            task.removeListener(this);
            task.removeFailureListener(mFailureListener);
        }
    }

    // ------------------------------------------------------------------ asset lookup

    private static synchronized HashSet<String> available(final Context context) {
        if (sAvailable == null) {
            final HashSet<String> set = new HashSet<>();
            try {
                final String[] files = context.getAssets().list(LoxyKbTokens.EMOJI_ASSET_DIR);
                if (files != null) {
                    for (final String f : files) {
                        if (f.endsWith(".json")) {
                            set.add(f.substring(0, f.length() - 5));
                        }
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "Cannot list animated emoji", t);
            }
            sAvailable = set;
        }
        return sAvailable;
    }

    /** Maps an emoji key to its animation file name ("1f600", "2764_fe0f"...), or null. */
    static String assetNameFor(final Context context, final Key key) {
        String text = key.getOutputText();
        if (text == null) {
            final int code = key.getCode();
            if (code > 0) {
                text = new String(Character.toChars(code));
            } else {
                text = key.getLabel();
            }
        }
        if (text == null || text.isEmpty()) {
            return null;
        }
        final HashSet<String> available = available(context);
        if (available.isEmpty()) {
            return null;
        }
        final String exact = toName(text, true, true);
        if (available.contains(exact)) return exact;
        // Noto names drop or keep FE0F inconsistently; try both, then the base without skin tone.
        final String noVs = toName(text, false, true);
        if (available.contains(noVs)) return noVs;
        final String withVs = noVs + "_fe0f";
        if (available.contains(withVs)) return withVs;
        final String noTone = toName(text, false, false);
        if (available.contains(noTone)) return noTone;
        return null;
    }

    private static String toName(final String text, final boolean keepVs16,
            final boolean keepSkinTone) {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            final int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (!keepVs16 && cp == VS16) continue;
            if (!keepSkinTone && cp >= 0x1F3FB && cp <= 0x1F3FF) continue;
            if (sb.length() > 0) sb.append('_');
            sb.append(Integer.toHexString(cp).toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }
}
