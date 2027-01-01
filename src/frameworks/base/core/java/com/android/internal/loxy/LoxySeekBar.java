/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Looper;
import android.os.SystemProperties;
import android.view.HapticFeedbackConstants;
import android.view.View;

import com.android.internal.dynamicanimation.animation.FloatValueHolder;
import com.android.internal.dynamicanimation.animation.SpringAnimation;
import com.android.internal.dynamicanimation.animation.SpringForce;

/**
 * The system's slider (item 273: the approved Stüdyo parts are the system's DEFAULT controls): the look and motion
 * of Stüdyo round "kaydırıcı" v3 (user, 4 Dec: "Çok iyi"), drawn for {@link android.widget.SeekBar}.
 *
 * <ul>
 *   <li>A 6 dp capsule track in the system fill colour; the part before the thumb in the accent colour (or the
 *       app's progress tint); buffered (secondary) progress a step lighter.</li>
 *   <li>A white 38 × 24 dp oval thumb with a soft shadow.</li>
 *   <li>Touched: the thumb grows by 14 × 8 dp and turns into the system glass ({@link LoxyMaterial.Lens}, place
 *       "tutamak"): the rail bends inside it, the system's razor-thin strip round it, nothing else; it is drawn out
 *       along its way as a drop is, and goes back to white on release (317.20).</li>
 *   <li>The value follows the finger directly while dragging; a tap (or a value set by the app) travels there on
 *       a spring (k 900, ζ 0.85 — Stüdyo's KAYDIRICI). Springs only (Anayasa Madde 24): ProgressBar's 80 ms animator is not used.</li>
 *   <li>Haptic ticks at both ends, and on every step of a stepped slider (tick marks or ≤ 20 steps).</li>
 *   <li>Tick marks as dots under the track.</li>
 * </ul>
 *
 * <p>{@link android.widget.AbsSeekBar} keeps everything else (touch mapping, keys, accessibility, listeners). An app
 * that brings its own thumb / progress drawable, or a style that sets them, keeps AOSP's drawing;
 * {@code persist.loxy.kaydirici}: "aosp" turns the Loxy slider off device-wide, "thick" and "thin" are its other looks
 * (a round thumb on a thick or a hairline rail).
 *
 * @hide
 */
public final class LoxySeekBar {

    private static final float TRACK_H = 6f;
    private static final float THUMB_W = 38f;
    private static final float THUMB_H = 24f;
    private static final float GROW_W = 14f;
    private static final float GROW_H = 8f;
    private static final String MAGNIFY = "parca.tutamak.buyut_kaydirici";
    /** How far the glass is drawn out at most (dp). */
    private static final float TAIL_DP = 12f;
    /**
     * 403.65/66: pulled past its end the rail gives like rubber — it reaches a little further that way ({@link
     * #REACH_DP}, the room there is beside a held thumb), its other end comes along ({@link #FOLLOW_DP}) and it gets
     * thinner — and springs back when the finger lets go.
     */
    private static final float REACH_DP = 4f;
    private static final float FOLLOW_DP = 9f;
    private static final float THINNER = 0.16f;
    /** The pull (dp) past the end at which half of the give is used up. */
    private static final float PULL_DP = 70f;
    /** Room for the held thumb's shadow / lens above and below. */
    private static final float MIN_H = THUMB_H + GROW_H + 4f;

    /** The hold spring (Stüdyo's TOPUZ_CAM): the thumb grows into the lens and back on it. */
    public static final float HOLD_STIFFNESS = 700f;
    public static final float HOLD_DAMPING = 0.74f;
    /** The held thumb's size (dp) along and across the rail: the room a host gives {@link #drawThumb}. */
    public static final float HELD_LENGTH_DP = THUMB_W + GROW_W;
    public static final float HELD_THICKNESS_DP = THUMB_H + GROW_H;

    /** The user's slider look (Loxy UI, "Kaydırıcı görünümü"), mirrored here by LoxyServices; "aosp" is not ours. */
    private static final String PROP_LOOK = "persist.loxy.kaydirici";

    private final View mHost;
    private final float mD;
    private final int mAccent;
    /** The measures (dp) of the look: the glass oval's, or a round thumb's on a thick or a hairline rail. */
    private final float mTrackH;
    private final float mTrackGrow;
    private final float mThumbW;
    private final float mThumbH;
    private final float mGrowW;
    private final float mGrowH;
    /** From the end of the rail to the thumb's middle when it stands there. */
    private final float mEnd;
    /** The thin look's thumb has the colour of the rail's active part. */
    private final boolean mTinted;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mTrack = new RectF();
    private final RectF mThumb = new RectF();
    private final RectF mTmp = new RectF();
    private final Path mClip = new Path();
    private final FloatValueHolder mShownValue = new FloatValueHolder(0f);
    private final SpringAnimation mShown;
    private final FloatValueHolder mPressValue = new FloatValueHolder(0f);
    private final SpringAnimation mPress;
    private boolean mPressed;
    private boolean mJumpNext;
    private boolean mPlaced;
    private int mLastUserProgress = Integer.MIN_VALUE;
    /** 403.67: the value before the finger came, and whether it has been left: passing it again ticks. */
    private int mFirstProgress;
    private boolean mLeftFirst;
    /** 317.20: the held thumb is THE system glass (place "tutamak"), bending the rail under it. */
    private final LoxyMaterial.Lens mLens = new LoxyMaterial.Lens();
    private final LoxyMaterial.Lens.Behind mUnderLens = this::rail;
    /** The rail being drawn: what the glass bends. */
    private boolean mDark;
    private boolean mMirror;
    private boolean mUpright;
    private float mX;
    private float mSecX;
    private int mActive;
    private int mInactive;
    /** Where the drop's tail is: it follows the thumb on its own spring, so the glass is drawn out along its way. */
    private final FloatValueHolder mTailValue = new FloatValueHolder(0f);
    private final SpringAnimation mTail;

    /** How far the rail is drawn out: -1 (past its left end) .. 1 (past its right end). */
    private final FloatValueHolder mGiveValue = new FloatValueHolder(0f);
    private final SpringAnimation mGive;

    private LoxySeekBar(View host, String look) {
        mHost = host;
        mD = host.getResources().getDisplayMetrics().density;
        mAccent = accent(host.getContext());
        boolean thick = "thick".equals(look);
        boolean thin = "thin".equals(look);
        boolean round = thick || thin;
        mTrackH = thick ? 16f : thin ? 4f : TRACK_H;
        mTrackGrow = thick ? 6f : 0f;
        mThumbW = thick ? 24f : thin ? 20f : THUMB_W;
        mThumbH = round ? mThumbW : THUMB_H;
        mGrowW = round ? 4f : GROW_W;
        mGrowH = round ? 4f : GROW_H;
        mEnd = round ? mTrackH / 2f : THUMB_W / 2f;
        mTinted = thin;
        mShown = new SpringAnimation(mShownValue);
        mShown.setSpring(new SpringForce(0f).setStiffness(900f).setDampingRatio(0.85f));
        mShown.setMinimumVisibleChange(0.0005f);
        mShown.addUpdateListener((a, v, vel) -> {
            follow(v);
            mHost.invalidate();
        });
        mPress = new SpringAnimation(mPressValue);
        mPress.setSpring(new SpringForce(0f).setStiffness(HOLD_STIFFNESS).setDampingRatio(HOLD_DAMPING));
        mPress.setMinimumVisibleChange(0.002f);
        mPress.addUpdateListener((a, v, vel) -> mHost.invalidate());
        mTail = new SpringAnimation(mTailValue);
        mTail.setSpring(new SpringForce(0f).setStiffness(420f).setDampingRatio(0.7f));
        mTail.setMinimumVisibleChange(0.0005f);
        mTail.addUpdateListener((a, v, vel) -> mHost.invalidate());
        mGive = new SpringAnimation(mGiveValue);
        mGive.setSpring(new SpringForce(0f).setStiffness(420f).setDampingRatio(0.5f));
        mGive.setMinimumVisibleChange(0.002f);
        mGive.addUpdateListener((a, v, vel) -> mHost.invalidate());
    }

    /** The Loxy slider for [host], or null when the device runs AOSP's slider. */
    public static LoxySeekBar create(View host) {
        return create(host, SystemProperties.get(PROP_LOOK, ""));
    }

    /** The slider in one [look] ("aosp": none, "thick", "thin", anything else the glass oval), whatever is set. */
    public static LoxySeekBar create(View host, String look) {
        return "aosp".equals(look) ? null : new LoxySeekBar(host, look);
    }

    private static boolean canAnimate() {
        return Looper.myLooper() != null && ValueAnimator.areAnimatorsEnabled();
    }

    /** The smallest content height (px) the slider needs: the held thumb and its shadow. */
    public int minHeight() {
        return Math.round(MIN_H * mD);
    }

    // ------------------------------------------------------------------ motion

    /** A finger landed: the next value change (the jump to the finger) travels on the spring. */
    public void touchDown() {
        mJumpNext = true;
        setPressed(true);
    }

    /** The finger left (or the gesture was taken over). */
    public void touchUp() {
        mJumpNext = false;
        setPressed(false);
    }

    /**
     * The value moved to [scale] (0..1). [followFinger]: the user is dragging, so the thumb sits under the finger
     * (once it has caught up with a tap's jump).
     */
    public void setTarget(float scale, boolean followFinger) {
        boolean jump = mJumpNext;
        mJumpNext = false;
        if (!mPlaced || !canAnimate() || !mHost.isAttachedToWindow() || !mHost.isLaidOut()) {
            snap(scale);
            return;
        }
        if (followFinger && !jump && !mShown.isRunning()) {
            mShownValue.setValue(scale);
            follow(scale);
            mHost.invalidate();
            return;
        }
        mShown.animateToFinalPosition(scale);
    }

    /** Puts the thumb at [scale] at once (layout, first value). */
    public void snap(float scale) {
        if (mShown.isRunning()) mShown.cancel();
        if (mTail.isRunning()) mTail.cancel();
        mShownValue.setValue(scale);
        mTailValue.setValue(scale);
        mPlaced = true;
        mHost.invalidate();
    }

    /** The tail runs after the thumb, now at [scale]. */
    private void follow(float scale) {
        if (canAnimate()) mTail.animateToFinalPosition(scale);
        else mTailValue.setValue(scale);
    }

    /** The finger is [px] past the rail's end: positive to the right, negative to the left, 0 on the rail. */
    public void pull(float px) {
        if (!canAnimate()) return;
        float p = Math.abs(px) / mD;
        float give = Math.signum(px) * p / (p + PULL_DP);
        if (give == 0f) {
            if (mGiveValue.getValue() != 0f) mGive.animateToFinalPosition(0f);
            return;
        }
        if (mGive.isRunning()) mGive.cancel();
        mGiveValue.setValue(give);
        mHost.invalidate();
    }

    /** Lays the present give on the rail [r]. */
    private void stretch(RectF r) {
        float g = Math.max(-1f, Math.min(1f, mGiveValue.getValue()));
        if (g == 0f) return;
        float a = Math.abs(g);
        if (g > 0f) {
            r.right += REACH_DP * mD * g;
            r.left += FOLLOW_DP * mD * g;
        } else {
            r.left += REACH_DP * mD * g;
            r.right += FOLLOW_DP * mD * g;
        }
        r.inset(0f, r.height() * THINNER * a / 2f);
    }

    private void setPressed(boolean pressed) {
        if (!pressed) pull(0f);
        if (mPressed == pressed) return;
        mPressed = pressed;
        if (!canAnimate()) {
            if (mPress.isRunning()) mPress.cancel();
            mPressValue.setValue(pressed ? 1f : 0f);
            mHost.invalidate();
            return;
        }
        mPress.animateToFinalPosition(pressed ? 1f : 0f);
    }

    public void jumpToCurrentState() {
        if (mPress.isRunning()) mPress.skipToEnd();
        if (mShown.isRunning()) mShown.skipToEnd();
        if (mTail.isRunning()) mTail.skipToEnd();
        if (mGive.isRunning()) mGive.skipToEnd();
    }

    /** The user moved the value to [progress]: a firm tick at the ends, a light one on every step in between. */
    public void userProgress(int progress, int min, int max, boolean stepped) {
        int last = mLastUserProgress;
        mLastUserProgress = progress;
        if (last == Integer.MIN_VALUE || last == progress) return;
        if (progress == min || progress == max) {
            mHost.performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK);
        } else if (stepped || passedFirst(last, progress, max - min)) {
            mHost.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
    }

    /** From [last] to [progress] the value the slider had before the finger came was passed. */
    private boolean passedFirst(int last, int progress, int range) {
        if (!mLeftFirst) {
            mLeftFirst = Math.abs(progress - mFirstProgress) > range * 0.03f;
            return false;
        }
        return last != mFirstProgress && (last < mFirstProgress) != (progress < mFirstProgress)
                || progress == mFirstProgress;
    }

    /** The gesture ended: the next drag starts counting again. */
    public void userDone() {
        mLastUserProgress = Integer.MIN_VALUE;
    }

    /** Lets the haptics know where the user starts. */
    public void userStart(int progress) {
        mLastUserProgress = progress;
        mFirstProgress = progress;
        mLeftFirst = false;
    }

    // ------------------------------------------------------------------ drawing

    private boolean dark() {
        return (mHost.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * Draws the slider. The thumb's centre travels where AbsSeekBar maps the finger ([pl] .. w - [pr]), pulled in
     * just enough that the held lens is not cut by the view's edge.
     *
     * @param secondary the buffered part (0..1), negative for none
     * @param tint the app's progress tint, 0 for the accent
     * @param ticks the number of steps to mark under the track, 0 for none
     */
    public void draw(Canvas c, int w, int h, int pl, int pt, int pr, int pb, boolean mirror, boolean enabled,
            boolean focused, float secondary, int tint, int ticks) {
        boolean dark = dark();
        int save = enabled ? -1 : c.saveLayerAlpha(null, 110);
        float halfLens = Math.max(mThumbW + mGrowW, 2f * mEnd) / 2f * mD;
        float half = mEnd * mD;
        float h1 = Math.max(0f, Math.min(1f, mPressValue.getValue()));
        float inset = Math.max(0f, halfLens - pl);
        float insetR = Math.max(0f, halfLens - pr);
        float start = pl + inset;
        float end = w - pr - insetR;
        if (end < start) end = start;
        float cy = pt + (h - pt - pb) / 2f;
        float th = (mTrackH + mTrackGrow * h1) * mD;
        mTrack.set(start - half, cy - th / 2f, end + half, cy + th / 2f);
        stretch(mTrack);
        float shown = Math.max(0f, Math.min(1f, mShownValue.getValue()));
        // the thumb goes along with the end it is pulled over
        float x = (mirror ? end - shown * (end - start) : start + shown * (end - start))
                + REACH_DP * mD * Math.max(-1f, Math.min(1f, mGiveValue.getValue()));
        float sec = secondary < 0f ? -1f : Math.max(0f, Math.min(1f, secondary));
        float secX = sec < 0f ? x : (mirror ? end - sec * (end - start) : start + sec * (end - start));
        int active = tint != 0 ? tint : (mAccent | 0xFF000000);
        int inactive = inactiveColor(dark);
        rail(dark, x, secX, mirror, active, inactive, false);
        if (ticks > 0) ticks(c, dark, start, end, ticks);

        placeThumb(x, cy, h1, false);
        // a drop of glass is drawn out along its way and gets thinner for it
        float tail = (mTailValue.getValue() - shown) * (end - start) * (mirror ? -1f : 1f) * 0.6f * h1;
        tail = Math.max(-TAIL_DP * mD, Math.min(TAIL_DP * mD, tail));
        if (tail < 0f) mThumb.left += tail;
        else mThumb.right += tail;
        mThumb.inset(0f, Math.abs(tail) * 0.10f);
        knob(c, h1);
        if (focused) {
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(2f * mD);
            mPaint.setColor(mAccent | 0xFF000000);
            mTmp.set(mTrack);
            mTmp.inset(-6f * mD, -12f * mD);
            c.drawRoundRect(mTmp, mTmp.height() / 2f, mTmp.height() / 2f, mPaint);
            mPaint.setStyle(Paint.Style.FILL);
        }
        if (save >= 0) c.restoreToCount(save);
    }

    /**
     * Draws only the thumb, centred at ([cx], [cy]), for a slider whose rail is drawn elsewhere — SystemUI's Compose
     * sliders (item 263: one drawing, the framework's; no copy of it in Kotlin). [held] (0..1) is the hold, driven by
     * the host on the {@link #HOLD_STIFFNESS} / {@link #HOLD_DAMPING} spring: 0 is the white oval, 1 the glass lens
     * with the rail — [active] up to the centre, [inactive] (0: the system's fill colour) after it — magnified inside.
     * [vertical] rails fill upwards,
     * [mirror] horizontal ones from the right. The host gives it {@link #HELD_LENGTH_DP} × {@link #HELD_THICKNESS_DP}
     * (dp) of room plus the shadow's few dp.
     */
    public void drawThumb(Canvas c, float cx, float cy, float held, boolean vertical, boolean mirror, int active,
            int inactive, boolean enabled) {
        boolean dark = dark();
        float h1 = Math.max(0f, Math.min(1f, held));
        placeThumb(cx, cy, h1, vertical);
        int save = -1;
        if (!enabled) {
            mTmp.set(mThumb);
            mTmp.inset(-8f * mD, -8f * mD);
            save = c.saveLayerAlpha(mTmp, 110);
        }
        // the rail under the lens, laid along the slider's own axis (turned inside the lens when vertical)
        float th = mTrackH * mD;
        float reach = HELD_LENGTH_DP * mD;
        mTrack.set(cx - reach, cy - th / 2f, cx + reach, cy + th / 2f);
        rail(dark, cx, cx, mirror, active, inactive != 0 ? inactive : inactiveColor(dark), vertical);
        thumb(c, h1);
        if (save >= 0) c.restoreToCount(save);
    }

    /**
     * Draws only the rail, for a host that places the thumb itself (SystemUI's Compose sliders, item 263): the thumb's
     * centre travels from [start] to [end] on the line [cross] — x for a horizontal rail, y for a vertical one, whose
     * [start] is its bottom — and, as in {@link #draw}, the capsule reaches half a resting thumb past both ends. The
     * part up to [fraction] (0..1) is [active], the rest [inactive] (0: the system's fill colour); [mirror] fills a
     * horizontal rail from the right.
     */
    public void drawRail(Canvas c, float start, float end, float cross, float fraction, boolean vertical,
            boolean mirror, int active, int inactive, boolean enabled) {
        boolean dark = dark();
        int s = c.save();
        float x0;
        float cy;
        float len;
        if (vertical) {
            // drawn as a horizontal rail from the bottom, turned a quarter left about its start
            c.rotate(-90f, cross, start);
            x0 = cross;
            cy = start;
            len = start - end;
            mirror = false;
        } else {
            x0 = start;
            cy = cross;
            len = end - start;
        }
        len = Math.max(0f, len);
        float half = mEnd * mD;
        float th = mTrackH * mD;
        mTrack.set(x0 - half, cy - th / 2f, x0 + len + half, cy + th / 2f);
        if (!enabled) {
            mTmp.set(mTrack);
            c.saveLayerAlpha(mTmp, 110);
        }
        float f = Math.max(0f, Math.min(1f, fraction));
        float x = mirror ? x0 + len - f * len : x0 + f * len;
        track(c, dark, x, x, mirror, active, inactive != 0 ? inactive : inactiveColor(dark));
        c.restoreToCount(s);
    }

    private static int inactiveColor(boolean dark) {
        return dark ? 0x5C787880 : 0x33787880;
    }

    /** The thumb's rectangle around ([x], [cy]) at hold [h1]: longer along the rail, swapped for a vertical one. */
    private void placeThumb(float x, float cy, float h1, boolean vertical) {
        float along = (mThumbW + mGrowW * h1) * mD;
        float across = (mThumbH + mGrowH * h1) * mD;
        float w = vertical ? across : along;
        float h = vertical ? along : across;
        mThumb.set(x - w / 2f, cy - h / 2f, x + w / 2f, cy + h / 2f);
    }

    /** What lies under the thumb this frame. */
    private void rail(boolean dark, float x, float secX, boolean mirror, int active, int inactive,
            boolean vertical) {
        mDark = dark;
        mX = x;
        mSecX = secX;
        mMirror = mirror;
        mActive = active;
        mInactive = inactive;
        mUpright = vertical;
    }

    private void rail(Canvas c) {
        int s = c.save();
        // a vertical rail is the horizontal one turned a quarter left: its start (the accent) at the bottom
        if (mUpright) c.rotate(-90f, mThumb.centerX(), mThumb.centerY());
        track(c, mDark, mX, mSecX, mMirror, mActive, mInactive);
        c.restoreToCount(s);
    }

    /** The rail and the thumb over it: outside the glass the rail, inside it only what the glass lets through. */
    private void knob(Canvas c, float h1) {
        if (h1 > 0.01f) {
            float r = Math.min(mThumb.width(), mThumb.height()) / 2f;
            mClip.rewind();
            mClip.addRoundRect(mThumb, r, r, Path.Direction.CW);
            int s = c.save();
            c.clipOutPath(mClip);
            rail(c);
            c.restoreToCount(s);
        } else {
            rail(c);
        }
        thumb(c, h1);
    }

    /** The thumb at {@link #mThumb}: white with a soft shadow, giving way to the glass as it is held. */
    private void thumb(Canvas c, float h1) {
        float r = Math.min(mThumb.width(), mThumb.height()) / 2f;
        boolean dark = mDark;
        if (h1 > 0.01f) mLens.draw(c, mHost.getContext(), mThumb, r, h1, MAGNIFY, mUnderLens);
        float fill = 1f - h1;
        if (fill > 0.01f) {
            mPaint.setStyle(Paint.Style.FILL);
            int body = mTinted ? mActive | 0xFF000000 : 0xFFFFFFFF;
            mPaint.setColor(body);
            mPaint.setAlpha(Math.round(255 * fill));
            int shadow = Math.round((dark ? 0x22 : 0x40) * fill);
            mPaint.setShadowLayer(4f * mD, 0f, 1.5f * mD, shadow << 24);
            c.drawRoundRect(mThumb, r, r, mPaint);
            mPaint.clearShadowLayer();
            mPaint.setAlpha(255);
            LoxyEdge.draw(c, mHost.getContext(), mThumb, r, body, fill);
        }
    }

    private void track(Canvas c, boolean dark, float x, float secX, boolean mirror, int active, int inactive) {
        float r = mTrack.height() / 2f;
        mPaint.setStyle(Paint.Style.FILL);
        mPaint.setColor(inactive);
        LoxyTint.body(c, mHost.getContext(), mPaint, mTrack, r, 1f);
        if (secX != x) {
            mPaint.setColor(dark ? 0x66EBEBF5 : 0x4D3C3C43);
            part(secX, mirror);
            c.drawRoundRect(mTmp, r, r, mPaint);
        }
        mPaint.setColor(active);
        part(x, mirror);
        LoxyTint.body(c, mHost.getContext(), mPaint, mTmp, r, 1f);
    }

    /** The track from its start to [x] (a capsule at least as long as it is high). */
    /** The filled part of the rail up to {@code x}, into {@link #mTmp}. */
    private void part(float x, boolean mirror) {
        if (mirror) {
            mTmp.set(Math.min(mTrack.right - mTrack.height(), x), mTrack.top, mTrack.right, mTrack.bottom);
        } else {
            mTmp.set(mTrack.left, mTrack.top, Math.max(mTrack.left + mTrack.height(), x), mTrack.bottom);
        }
    }

    private void ticks(Canvas c, boolean dark, float start, float end, int n) {
        mPaint.setStyle(Paint.Style.FILL);
        mPaint.setColor(dark ? 0x4DEBEBF5 : 0x4D3C3C43);
        float dy = mTrack.bottom + 9f * mD;
        float rad = 1.75f * mD;
        for (int i = 0; i <= n; i++) {
            c.drawCircle(start + (end - start) * i / n, dy, rad, mPaint);
        }
    }

    private static int accent(Context c) {
        android.util.TypedValue v = new android.util.TypedValue();
        if (c.getTheme().resolveAttribute(android.R.attr.colorAccent, v, true)) return v.data;
        return 0xFF0091FF;
    }
}
