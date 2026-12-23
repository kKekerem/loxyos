/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.animation.ValueAnimator;
import android.os.Looper;
import android.os.SystemProperties;
import android.view.View;

import com.android.internal.dynamicanimation.animation.FloatValueHolder;
import com.android.internal.dynamicanimation.animation.SpringAnimation;
import com.android.internal.dynamicanimation.animation.SpringForce;

/**
 * The system's switch (item 273, user 16 Dec: the approved Stüdyo parts become the system's DEFAULT controls). The
 * look and motion of Stüdyo round "anahtar" v3 (user, 4 Dec: "Çok iyi"), drawn for {@link android.widget.Switch}:
 *
 * <ul>
 *   <li>A 63 × 28 dp capsule track: green when on (Apple's system green), light grey when off (#39393D in dark).</li>
 *   <li>A white 39 × 24 dp capsule knob with a faint shadow (fainter in dark mode, item 244d).</li>
 *   <li>Held: the knob lifts 4 dp, stretches 8 dp and turns into the system glass ({@link LoxyMaterial.Lens}, place
 *       "tutamak"): the track bends inside it, the system's razor-thin strip round it, nothing else (317.20).</li>
 *   <li>Tapped: it crosses as a drop of that glass and lands white.</li>
 *   <li>The knob travels on a spring (k 800, ζ 0.78 — Stüdyo's ANAHTAR) and stretches with its speed, switching on
 *       and off alike. Springs only (Anayasa Madde 24): AOSP's 250 ms ObjectAnimator is not used.</li>
 * </ul>
 *
 * <p>{@link android.widget.Switch} keeps everything else: checked state, dragging, flinging, keyboard,
 * accessibility, RTL, its text label. An app that brings its own track / thumb drawables or shows on/off text gets
 * AOSP's switch unchanged.
 *
 * <p>Customisable (Loxy UI, mirrored into properties by LoxyServices so every process reads them cheaply):
 * {@code persist.loxy.anahtar} = "" (standard) | "etiketli" (on/off marks) | "cerceveli" (outlined when off,
 * bolder marks) | "aosp" (AOSP's switch device-wide); {@code persist.loxy.anahtar_renk} = "" (green) | "vurgu"
 * (the theme accent).
 *
 * @hide
 */
public final class LoxySwitch {

    /** Where the switch's position goes (Switch.setThumbPosition). */
    public interface PositionSink {
        void setPosition(float position);
    }

    private static final float TRACK_W = 63f;
    private static final float TRACK_H = 28f;
    private static final float KNOB_W = 39f;
    private static final float KNOB_H = 24f;
    /** Room around the track: the held knob lifts and stretches past it. */
    private static final float SIDE = 6f;
    private static final float LIFT_DP = 4f;
    private static final float STRETCH_DP = 8f;
    private static final float MAGNIFY = 0.10f;
    /** How near its place the knob turns white again. */
    private static final float SETTLE = 0.22f;

    private final View mHost;
    private final float mD;
    private final boolean mMarks;
    private final boolean mOutline;
    private final int mAccent;
    private final boolean mAccentOn;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mTrack = new RectF();
    private final RectF mKnob = new RectF();
    private final RectF mTmp = new RectF();
    private final Path mClip = new Path();
    private final SpringAnimation mPosition;
    private final FloatValueHolder mPositionValue = new FloatValueHolder(0f);
    private final SpringAnimation mPress;
    private final FloatValueHolder mPressValue = new FloatValueHolder(0f);
    private final PositionSink mSink;
    private float mSpeed;
    /** How far on the switch is in the frame being drawn (0..1). */
    private float mOnNow;
    private boolean mPressed;
    /** 317.20: the held knob is THE system glass (place "tutamak"), bending the track under it. */
    private final LoxyMaterial.Lens mLens = new LoxyMaterial.Lens();
    private final LoxyMaterial.Lens.Behind mUnderLens = this::underLens;
    private int mTrackNow;
    /** The knob is on its way after a tap: it stays glass until it is nearly there. */
    private boolean mTravelling;
    private float mTarget;

    private LoxySwitch(View host, PositionSink sink, String style, boolean accentOn) {
        mHost = host;
        mD = host.getResources().getDisplayMetrics().density;
        mOutline = "cerceveli".equals(style);
        mMarks = mOutline || "etiketli".equals(style);
        mAccent = accent(host.getContext());
        mAccentOn = accentOn;
        mSink = sink;
        mPosition = new SpringAnimation(mPositionValue);
        mPosition.setSpring(new SpringForce(0f).setStiffness(800f).setDampingRatio(0.78f));
        mPosition.setMinimumVisibleChange(0.001f);
        mPosition.addUpdateListener((a, value, velocity) -> {
            mSpeed = velocity;
            sink.setPosition(value);
            if (mTravelling && Math.abs(value - mTarget) < SETTLE) arrived();
        });
        mPosition.addEndListener((a, canceled, value, velocity) -> {
            mSpeed = 0f;
            arrived();
            mHost.invalidate();
        });
        mPress = new SpringAnimation(mPressValue);
        mPress.setSpring(new SpringForce(0f).setStiffness(700f).setDampingRatio(0.74f));
        mPress.setMinimumVisibleChange(0.002f);
        mPress.addUpdateListener((a, value, velocity) -> mHost.invalidate());
    }

    /** The Loxy switch for [host], or null when the device runs AOSP's switch. */
    public static LoxySwitch create(View host, PositionSink sink) {
        String style = SystemProperties.get("persist.loxy.anahtar", "");
        if ("aosp".equals(style)) return null;
        boolean accentOn = "vurgu".equals(SystemProperties.get("persist.loxy.anahtar_renk", ""));
        return new LoxySwitch(host, sink, style, accentOn);
    }

    /**
     * Springs run on the view's own looper thread. A switch inflated on a thread with no looper (async inflation)
     * or animations turned off (accessibility "remove animations") snaps instead.
     */
    private static boolean canAnimate() {
        return Looper.myLooper() != null && ValueAnimator.areAnimatorsEnabled();
    }

    // ------------------------------------------------------------------ sizes (px)

    public int width() {
        return Math.round((TRACK_W + 2 * SIDE) * mD);
    }

    public int height() {
        return Math.round((TRACK_H + 2 * LIFT_DP) * mD);
    }

    public int knobWidth() {
        return Math.round(KNOB_W * mD);
    }

    /** How far the knob travels (px): what Switch's drag maps a finger movement onto. */
    public int scrollRange() {
        float inset = (TRACK_H - KNOB_H) / 2f;
        return Math.round((TRACK_W - 2 * inset - KNOB_W) * mD);
    }

    // ------------------------------------------------------------------ motion

    /** The knob springs to [target] (0 off, 1 on) from where it is now ([from]). */
    public void animateTo(float from, float target) {
        if (!canAnimate()) {
            cancel();
            mSink.setPosition(target);
            return;
        }
        if (!mPosition.isRunning()) mPositionValue.setValue(from);
        mTarget = target;
        // a quick tap is over before the knob has lifted: it crosses as a drop of glass and lands white
        if (Math.abs(target - from) > SETTLE && mHost.isShown()) {
            mTravelling = true;
            hold();
        }
        mPosition.animateToFinalPosition(target);
    }

    private void arrived() {
        if (!mTravelling) return;
        mTravelling = false;
        hold();
    }

    /** Glass while a finger is on it or while it is crossing. */
    private void hold() {
        mPress.animateToFinalPosition(mPressed || mTravelling ? 1f : 0f);
    }

    /** Stops the knob where it is (Switch jumps / drags it itself then). */
    public void cancel() {
        if (mPosition.isRunning()) mPosition.cancel();
        mSpeed = 0f;
        arrived();
    }

    /** The finger is on the switch: the knob turns into the lens (or back). */
    public void setPressed(boolean pressed) {
        if (mPressed == pressed) return;
        mPressed = pressed;
        if (!canAnimate()) {
            mTravelling = false;
            if (mPress.isRunning()) mPress.cancel();
            mPressValue.setValue(pressed ? 1f : 0f);
            mHost.invalidate();
            return;
        }
        hold();
    }

    public void jumpToCurrentState() {
        arrived();
        if (mPress.isRunning()) mPress.skipToEnd();
        if (mPosition.isRunning()) mPosition.skipToEnd();
        mSpeed = 0f;
    }

    // ------------------------------------------------------------------ drawing

    private boolean dark() {
        return (mHost.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private static int mix(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int aa = a >>> 24, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int ba = b >>> 24, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return (Math.round(aa + (ba - aa) * t) << 24) | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }

    private void track(Canvas c, int color) {
        mPaint.setStyle(Paint.Style.FILL);
        mPaint.setColor(color);
        c.drawRoundRect(mTrack, mTrack.height() / 2f, mTrack.height() / 2f, mPaint);
        LoxyEdge.draw(c, mHost.getContext(), mTrack, mTrack.height() / 2f, color, 1f);
    }

    /**
     * Draws the switch into the box Switch laid out ([l], [t], [r], [b]). [position] is the knob's place, 0 = left;
     * [on] how far it is on (0..1, for the colour); both as Switch keeps them (RTL already applied to [position]).
     */
    public void draw(Canvas c, int l, int t, int r, int b, float position, float on, boolean enabled,
            boolean focused) {
        boolean dark = dark();
        float cx = (l + r) / 2f;
        float cy = (t + b) / 2f;
        float tw = TRACK_W * mD;
        float th = TRACK_H * mD;
        mTrack.set(cx - tw / 2f, cy - th / 2f, cx + tw / 2f, cy + th / 2f);
        int save = enabled ? -1 : c.saveLayerAlpha(null, 110);
        int offColor = dark ? 0xFF39393D : 0xFFE9E9EB;
        int onColor = mAccentOn ? (mAccent | 0xFF000000) : (dark ? 0xFF30D158 : 0xFF34C759);
        float onAmount = Math.max(0f, Math.min(1f, on));
        mOnNow = onAmount;
        mTrackNow = mix(offColor, onColor, onAmount);

        float held = Math.max(0f, Math.min(1.15f, mPressValue.getValue()));
        float h1 = Math.min(1f, held);
        float kw = KNOB_W * mD;
        float kh = KNOB_H * mD;
        float inset = (th - kh) / 2f;
        float stretch = STRETCH_DP * mD * h1 + Math.min(9f * mD, Math.abs(mSpeed) * 1.6f * mD);
        float travel = tw - 2 * inset - kw - stretch;
        float p = Math.max(0f, Math.min(1f, position));
        float kx = mTrack.left + inset + travel * p;
        float lift = LIFT_DP * mD * h1;
        mKnob.set(kx - lift / 2f, mTrack.top + inset - lift, kx + kw + stretch + lift / 2f,
                mTrack.top + inset + kh + lift);
        float kr = mKnob.height() / 2f;

        if (held > 0.01f) {
            // the glass shows the track itself, bent: outside it the track, inside it only what the glass lets through
            mClip.rewind();
            mClip.addRoundRect(mKnob, kr, kr, Path.Direction.CW);
            int s = c.save();
            c.clipOutPath(mClip);
            underLens(c);
            c.restoreToCount(s);
            mLens.draw(c, mHost.getContext(), mKnob, kr, h1, MAGNIFY, mUnderLens);
        } else {
            underLens(c);
        }
        float fill = 1f - h1;
        if (fill > 0.01f) {
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(0xFFFFFFFF);
            mPaint.setAlpha(Math.round(255 * fill));
            int shadow = Math.round((dark ? 0x14 : 0x40) * fill);
            mPaint.setShadowLayer(3f * mD, 0f, 1.5f * mD, shadow << 24);
            c.drawRoundRect(mKnob, kr, kr, mPaint);
            mPaint.clearShadowLayer();
            mPaint.setAlpha(255);
            LoxyEdge.draw(c, mHost.getContext(), mKnob, kr, 0xFFFFFFFF, fill);
        }
        if (focused) {
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(2f * mD);
            mPaint.setColor(mAccent);
            mTmp.set(mTrack);
            mTmp.inset(-3f * mD, -3f * mD);
            c.drawRoundRect(mTmp, mTmp.height() / 2f, mTmp.height() / 2f, mPaint);
            mPaint.setStyle(Paint.Style.FILL);
        }
        if (save >= 0) c.restoreToCount(save);
    }

    /** Everything of the switch that lies under its knob. */
    private void underLens(Canvas c) {
        boolean dark = dark();
        track(c, mTrackNow);
        if (mOutline && mOnNow < 0.99f) {
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(1.5f * mD);
            int tertiary = dark ? 0x008E8E93 : 0x00AEAEB2;
            mPaint.setColor(tertiary | (Math.round(255 * 0.6f * (1f - mOnNow)) << 24));
            c.drawRoundRect(mTrack, mTrack.height() / 2f, mTrack.height() / 2f, mPaint);
            mPaint.setStyle(Paint.Style.FILL);
        }
        if (mMarks) marks(c, mOnNow, dark);
    }

    /** The on/off marks ("I" where the knob is not when on, "O" when off), centred in the free strip. */
    private void marks(Canvas c, float p, boolean dark) {
        float inset = (mTrack.height() - KNOB_H * mD) / 2f;
        float free = mTrack.width() - 2f * inset - KNOB_W * mD;
        boolean rtl = mHost.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        float a = mTrack.left + inset + free / 2f;
        float b = mTrack.right - inset - free / 2f;
        float onX = rtl ? b : a;
        float offX = rtl ? a : b;
        float cy = mTrack.centerY();
        float lw = (mOutline ? 2.2f : 1.6f) * mD;
        float bh = mTrack.height() * (mOutline ? 0.20f : 0.18f);
        mPaint.setStyle(Paint.Style.FILL);
        mPaint.setColor(0x00FFFFFF | (Math.round(255 * Math.max(0f, p * 1.6f - 0.6f)) << 24));
        c.drawRoundRect(onX - lw / 2f, cy - bh, onX + lw / 2f, cy + bh, lw / 2f, lw / 2f, mPaint);
        mPaint.setStyle(Paint.Style.STROKE);
        mPaint.setStrokeWidth((mOutline ? 2.0f : 1.4f) * mD);
        int ring = dark ? 0x00AEAEB2 : 0x00B8B8BD;
        mPaint.setColor(ring | (Math.round(255 * Math.max(0f, (1f - p) * 1.6f - 0.6f)) << 24));
        c.drawCircle(offX, cy, (mOutline ? 4.4f : 3.8f) * mD, mPaint);
        mPaint.setStyle(Paint.Style.FILL);
    }

    /** Whether ([x], [y]) is on the switch (the whole track, plus [slop]). */
    public boolean hit(float x, float y, int l, int t, int r, int b, int slop) {
        return x > l - slop && x < r + slop && y > t - slop && y < b + slop;
    }

    /** The theme's colorAccent (Loxy blue by default): focus ring and the "vurgu" on colour. */
    private static int accent(Context c) {
        android.util.TypedValue v = new android.util.TypedValue();
        if (c.getTheme().resolveAttribute(android.R.attr.colorAccent, v, true)) return v.data;
        return 0xFF0A84FF;
    }
}
