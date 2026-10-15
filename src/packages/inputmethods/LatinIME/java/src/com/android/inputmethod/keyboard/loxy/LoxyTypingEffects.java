/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.inputmethod.keyboard.loxy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

import com.android.inputmethod.keyboard.Key;
import com.android.inputmethod.keyboard.PointerTracker;
import com.android.inputmethod.keyboard.internal.AbstractDrawingPreview;
import com.android.inputmethod.keyboard.internal.KeyDrawParams;
import com.android.inputmethod.latin.utils.TypefaceUtils;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySquircle;

import java.util.Random;

/**
 * Loxy typing animations drawn on LatinIME's DrawingPreviewPlacerView overlay (above the main
 * keyboard, below the key preview popups and the gesture trail):
 * <ul>
 * <li>pop: a squircle key cap that springs up while the key is held and settles on release,</li>
 * <li>ripple: a ring expanding from the touch point,</li>
 * <li>particles: a few dots bursting out of the key and fading.</li>
 * </ul>
 * Spring physics only (LoxySpringValue). A fixed pool of slots is allocated up front; nothing is
 * allocated per frame and every spring stops when its effect is finished (idle = no callbacks).
 */
public final class LoxyTypingEffects extends AbstractDrawingPreview {
    private static final int MAX_SLOTS = 8;
    private static final int MAX_PARTICLES = 12;

    private final Slot[] mSlots = new Slot[MAX_SLOTS];
    private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mTmpRect = new RectF();
    private final Random mRandom = new Random();
    private final float mDensity;
    private int mSerial;

    public LoxyTypingEffects(final Context context) {
        mDensity = context.getResources().getDisplayMetrics().density;
        for (int i = 0; i < MAX_SLOTS; i++) {
            mSlots[i] = new Slot();
        }
        mStrokePaint.setStyle(Paint.Style.STROKE);
        mTextPaint.setTextAlign(Paint.Align.CENTER);
    }

    /**
     * Starts the configured effect for a pressed key.
     *
     * @param touchX touch x in keyboard view coordinates (NaN = unknown, the key centre is used)
     * @param paddingLeft keyboard view padding, to map key coordinates to view coordinates
     */
    public void onKeyPressed(final Key key, final float touchX, final float touchY,
            final int paddingLeft, final int paddingTop, final KeyDrawParams params) {
        final int anim = LoxyKbSettings.anim();
        if (anim == LoxyKbSettings.ANIM_NONE || key.isSpacer()) {
            return;
        }
        final float left = key.getDrawX() + paddingLeft;
        final float top = key.getY() + paddingTop;
        final float width = key.getDrawWidth();
        final float height = key.getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        final float cx = left + width / 2f;
        final float cy = top + height / 2f;
        final boolean inside = !Float.isNaN(touchX) && touchX >= left && touchX <= left + width
                && touchY >= top && touchY <= top + height;
        final Slot slot = obtainSlot(anim == LoxyKbSettings.ANIM_POP ? key : null);
        slot.mType = anim;
        slot.mKey = key;
        slot.mColor = LoxyKbSettings.effectColor();
        slot.mSerial = ++mSerial;
        final float size = Math.max(width, height);
        switch (anim) {
            case LoxyKbSettings.ANIM_POP:
                slot.mCx = cx;
                slot.mCy = cy;
                slot.mPath.reset();
                mTmpRect.set(-width / 2f, -height / 2f, width / 2f, height / 2f);
                LoxySquircle.addRect(slot.mPath, mTmpRect,
                        LoxyKbTokens.KEY_RADIUS_DP * mDensity, LoxyKbTokens.KEY_SQUIRCLE_N);
                setupLabel(slot, key, params);
                slot.start(LoxyKbTokens.POP_PRESS_SPRING);
                break;
            case LoxyKbSettings.ANIM_RIPPLE:
                slot.mCx = inside ? touchX : cx;
                slot.mCy = inside ? touchY : cy;
                slot.mMaxRadius = size * LoxyKbTokens.RIPPLE_RADIUS_FACTOR;
                slot.mLabel = null;
                slot.start(LoxyKbTokens.RIPPLE_SPRING);
                break;
            case LoxyKbSettings.ANIM_PARTICLES:
            default:
                slot.mCx = inside ? touchX : cx;
                slot.mCy = inside ? touchY : cy;
                slot.mLabel = null;
                final int count = Math.min(MAX_PARTICLES, LoxyKbSettings.isWeakGpu()
                        ? LoxyKbTokens.PARTICLE_COUNT_LOW : LoxyKbTokens.PARTICLE_COUNT);
                slot.mParticleCount = count;
                final float dist = size * LoxyKbTokens.PARTICLE_DISTANCE_FACTOR;
                final double step = Math.PI * 2 / count;
                final double phase = mRandom.nextDouble() * step;
                for (int i = 0; i < count; i++) {
                    final double a = phase + i * step + (mRandom.nextDouble() - 0.5) * step * 0.5;
                    final float d = dist * (0.6f + 0.4f * mRandom.nextFloat());
                    slot.mDx[i] = (float) Math.cos(a) * d;
                    slot.mDy[i] = (float) Math.sin(a) * d;
                }
                slot.start(LoxyKbTokens.PARTICLE_SPRING);
                break;
        }
        requestRedraw();
    }

    private void setupLabel(final Slot slot, final Key key, final KeyDrawParams params) {
        final String label = key.getLabel();
        if (label == null || params == null || LoxyKbSettings.isWeakGpu()) {
            slot.mLabel = null;
            return;
        }
        slot.mLabel = label;
        slot.mTypeface = key.selectTypeface(params);
        slot.mTextSize = key.selectTextSize(params);
        slot.mTextColor = key.selectTextColor(params);
        mTextPaint.setTypeface(slot.mTypeface);
        mTextPaint.setTextSize(slot.mTextSize);
        slot.mBaseline = TypefaceUtils.getReferenceCharHeight(mTextPaint) / 2f;
    }

    public void onKeyReleased(final Key key) {
        for (final Slot slot : mSlots) {
            if (slot.mActive && slot.mType == LoxyKbSettings.ANIM_POP && slot.mKey == key
                    && !slot.mReleased) {
                slot.release();
            }
        }
    }

    /** Stops every running effect (keyboard hidden, view detached...). */
    public void cancelAll() {
        boolean any = false;
        for (final Slot slot : mSlots) {
            if (slot.mActive) {
                slot.finish();
                any = true;
            }
        }
        if (any) requestRedraw();
    }

    private Slot obtainSlot(final Key popKey) {
        // A pop on the same key restarts its slot so repeated taps do not stack caps.
        Slot oldest = null;
        for (final Slot slot : mSlots) {
            if (popKey != null && slot.mActive && slot.mKey == popKey
                    && slot.mType == LoxyKbSettings.ANIM_POP) {
                slot.finish();
                return slot;
            }
        }
        for (final Slot slot : mSlots) {
            if (!slot.mActive) return slot;
            if (oldest == null || slot.mSerial < oldest.mSerial) oldest = slot;
        }
        oldest.finish();
        return oldest;
    }

    private void requestRedraw() {
        invalidateDrawingView();
    }

    @Override
    public void drawPreview(final Canvas canvas) {
        if (!isPreviewEnabled()) {
            return;
        }
        for (final Slot slot : mSlots) {
            if (!slot.mActive) continue;
            final float v = slot.mValue;
            switch (slot.mType) {
                case LoxyKbSettings.ANIM_POP:
                    drawPop(canvas, slot, v);
                    break;
                case LoxyKbSettings.ANIM_RIPPLE:
                    drawRipple(canvas, slot, v);
                    break;
                default:
                    drawParticles(canvas, slot, v);
                    break;
            }
        }
    }

    private void drawPop(final Canvas canvas, final Slot slot, final float v) {
        final float alpha = clamp01(v);
        if (alpha <= 0f) return;
        final float scale = 1f + LoxyKbTokens.POP_SCALE_GAIN * v;
        canvas.save();
        canvas.translate(slot.mCx, slot.mCy);
        canvas.scale(scale, scale);
        mFillPaint.setColor(slot.mColor);
        mFillPaint.setAlpha((int) (LoxyKbTokens.POP_FILL_ALPHA * alpha));
        canvas.drawPath(slot.mPath, mFillPaint);
        if (slot.mLabel != null) {
            mTextPaint.setTypeface(slot.mTypeface);
            mTextPaint.setTextSize(slot.mTextSize);
            mTextPaint.setColor(slot.mTextColor);
            mTextPaint.setAlpha((int) ((slot.mTextColor >>> 24) * alpha));
            canvas.drawText(slot.mLabel, 0f, slot.mBaseline, mTextPaint);
        }
        canvas.restore();
    }

    private void drawRipple(final Canvas canvas, final Slot slot, final float v) {
        final float p = clamp01(v);
        final float fade = 1f - p;
        if (fade <= 0f) return;
        mStrokePaint.setColor(slot.mColor);
        mStrokePaint.setAlpha((int) (LoxyKbTokens.RIPPLE_ALPHA * fade));
        mStrokePaint.setStrokeWidth(LoxyKbTokens.RIPPLE_STROKE_DP * mDensity * (0.5f + fade));
        canvas.drawCircle(slot.mCx, slot.mCy, slot.mMaxRadius * p, mStrokePaint);
    }

    private void drawParticles(final Canvas canvas, final Slot slot, final float v) {
        final float p = clamp01(v);
        final float fade = 1f - p;
        if (fade <= 0f) return;
        mFillPaint.setColor(slot.mColor);
        mFillPaint.setAlpha((int) (LoxyKbTokens.PARTICLE_ALPHA * fade));
        final float r = LoxyKbTokens.PARTICLE_RADIUS_DP * mDensity * (0.4f + 0.6f * fade);
        for (int i = 0; i < slot.mParticleCount; i++) {
            canvas.drawCircle(slot.mCx + slot.mDx[i] * v, slot.mCy + slot.mDy[i] * v, r,
                    mFillPaint);
        }
    }

    private static float clamp01(final float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    @Override
    public void setPreviewPosition(final PointerTracker tracker) {
        // Effects are driven by key press/release, not by pointer positions.
    }

    @Override
    public void onDeallocateMemory() {
        cancelAll();
    }

    /**
     * Step response of a damped spring (mass 1) at time {@code t} seconds: 0 at t=0, settling
     * at 1. Used to drive fades analytically from event timestamps (gesture trail).
     */
    public static float springStep(final float t, final float[] spring) {
        if (t <= 0f) return 0f;
        final double w0 = Math.sqrt(spring[0]);
        final double zeta = spring[1];
        final double x;
        if (zeta < 1.0) {
            final double wd = w0 * Math.sqrt(1.0 - zeta * zeta);
            x = 1.0 - Math.exp(-zeta * w0 * t) * (Math.cos(wd * t)
                    + zeta / Math.sqrt(1.0 - zeta * zeta) * Math.sin(wd * t));
        } else {
            x = 1.0 - (1.0 + w0 * t) * Math.exp(-w0 * t);
        }
        return (float) x;
    }

    private final class Slot implements LoxySpringValue.Listener {
        final LoxySpringValue mSpring =
                new LoxySpringValue(0f, LoxyKbTokens.POP_RELEASE_SPRING, this);
        final Path mPath = new Path();
        final float[] mDx = new float[MAX_PARTICLES];
        final float[] mDy = new float[MAX_PARTICLES];
        boolean mActive;
        boolean mArming;
        boolean mReleased;
        int mType;
        int mSerial;
        Key mKey;
        int mColor;
        float mValue;
        float mCx;
        float mCy;
        float mMaxRadius;
        int mParticleCount;
        String mLabel;
        Typeface mTypeface;
        float mTextSize;
        int mTextColor;
        float mBaseline;

        void start(final float[] spring) {
            mArming = true;
            mSpring.snapTo(0f);
            mArming = false;
            mValue = 0f;
            mReleased = false;
            mActive = true;
            mSpring.setSpring(spring);
            mSpring.animateTo(1f);
        }

        void release() {
            mReleased = true;
            mSpring.setSpring(LoxyKbTokens.POP_RELEASE_SPRING);
            mSpring.animateTo(0f);
        }

        void finish() {
            mArming = true;
            mSpring.stop();
            mArming = false;
            mActive = false;
            mKey = null;
            mLabel = null;
            mTypeface = null;
        }

        @Override
        public void onSpringUpdate(final float value, final float velocity,
                final boolean settled) {
            if (mArming || !mActive) return;
            mValue = value;
            if (mType == LoxyKbSettings.ANIM_POP) {
                if (mReleased && (settled
                        || (Math.abs(value) < 0.01f && Math.abs(velocity) < 0.5f))) {
                    finish();
                }
            } else if (settled || value >= LoxyKbTokens.EFFECT_FINISH) {
                finish();
            }
            requestRedraw();
        }
    }
}
