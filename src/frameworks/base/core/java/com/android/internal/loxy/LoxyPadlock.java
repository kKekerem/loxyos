/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.annotation.Nullable;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.View;

import com.android.internal.dynamicanimation.animation.FloatValueHolder;
import com.android.internal.dynamicanimation.animation.SpringAnimation;
import com.android.internal.dynamicanimation.animation.SpringForce;

/**
 * The green padlock of Loxy Secure for the system's own pages (item 349.5): a locked app and the questions around it. The
 * same drawing as LoxyDrawing's SecureLock (Settings, lock screen), which the framework cannot use; keep the two alike.
 *
 * It shuts when it is first seen: the bow swings back over the body, drops in, the body takes the knock and a light runs
 * once along its edge. {@link #open} is the same way back. Springs only.
 *
 * @hide
 */
public final class LoxyPadlock extends View {
    private static final int GREEN_LIGHT = 0xFF34C759;
    private static final int GREEN_DARK = 0xFF30D158;

    /** From this size (dp) on the lock has a keyhole; a small one stays a plain sign. */
    private static final float HOLE = 40f;

    private final float mD = getResources().getDisplayMetrics().density;
    /** 0 = the bow is out and swung aside, 1 = it is shut. */
    private final FloatValueHolder mShut = new FloatValueHolder(0f);
    /** How far the body gives way under the bow; at rest 0. */
    private final FloatValueHolder mKnock = new FloatValueHolder(0f);
    /** Sideways, when something is refused; at rest 0. */
    private final FloatValueHolder mShake = new FloatValueHolder(0f);
    /** The light on its way along the edge, 0..1. */
    private final FloatValueHolder mLight = new FloatValueHolder(1f);
    private final SpringAnimation mShutting = spring(mShut, 210f, 0.92f);
    private final SpringAnimation mKnocking = spring(mKnock, 620f, 0.42f);
    private final SpringAnimation mShaking = spring(mShake, 900f, 0.22f);
    private final SpringAnimation mShining = spring(mLight, 34f, 1f);

    private final RectF mBody = new RectF();
    private final RectF mBox = new RectF();
    private final Path mWay = new Path();
    private final Path mHole = new Path();
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mBow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean mSeen;
    private boolean mLanded;
    private Runnable mOpened;

    public LoxyPadlock(Context context) {
        this(context, null);
    }

    public LoxyPadlock(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        mBow.setStyle(Paint.Style.STROKE);
        mBow.setStrokeCap(Paint.Cap.ROUND);
        mBow.setStrokeJoin(Paint.Join.ROUND);
        mShutting.addUpdateListener((a, value, velocity) -> {
            if (!mLanded && mOpened == null && value > 0.965f) {
                mLanded = true;
                mKnock.setValue(1f);
                mKnocking.animateToFinalPosition(0f);
                mLight.setValue(0f);
                mShining.animateToFinalPosition(1f);
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            if (mOpened != null && value < 0.3f) opened();
        });
        mShutting.addEndListener((a, canceled, value, velocity) -> {
            if (mOpened != null) opened();
        });
    }

    private SpringAnimation spring(FloatValueHolder value, float stiffness, float damping) {
        final SpringAnimation a = new SpringAnimation(value);
        a.setSpring(new SpringForce(value.getValue()).setStiffness(stiffness).setDampingRatio(damping));
        a.setMinimumVisibleChange(0.002f);
        a.addUpdateListener((s, v, velocity) -> invalidate());
        return a;
    }

    /** Swings the bow out; [then] runs as soon as it is clear of the body. */
    public void open(Runnable then) {
        mOpened = then;
        mLanded = false;
        mShutting.animateToFinalPosition(0f);
    }

    private void opened() {
        final Runnable then = mOpened;
        mOpened = null;
        // what follows may take this view away
        post(then);
    }

    /** The lock was not opened: it shakes. */
    public void refuse() {
        mShake.setValue(1f);
        mShaking.animateToFinalPosition(0f);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        mShutting.cancel();
        mKnocking.cancel();
        mShaking.cancel();
        mShining.cancel();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas c) {
        if (!mSeen) {
            // seen for the first time: open for a moment, then it shuts
            mSeen = true;
            post(() -> mShutting.animateToFinalPosition(1f));
        }
        final float size = Math.min(getWidth(), getHeight());
        if (size <= 0f) return;
        final boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        final int green = dark ? GREEN_DARK : GREEN_LIGHT;
        final float u = size / 24f;
        final float open = 1f - mShut.getValue();
        final float dip = mKnock.getValue();
        c.save();
        c.translate(getWidth() / 2f + mShake.getValue() * 1.6f * u, getHeight() / 2f);
        // the bow is the body's green, a shade deeper; on black a shade paler, or it would be lost
        bow(c, u, open, dip, dark ? mix(green, Color.WHITE, 0.34f) : mix(green, Color.BLACK, 0.24f));
        // the body gives way downwards and gets a little wider, its foot stays where it is
        final float wide = 0.022f * dip;
        final float top = -1.7f + (9.2f + 1.7f) * 0.045f * dip;
        mBody.set(-7.1f * (1f + wide) * u, top * u, 7.1f * (1f + wide) * u, 9.4f * u);
        final float r = 4.3f * u;
        mFill.setColor(green);
        c.drawRoundRect(mBody, r, r, mFill);
        if (size >= HOLE * mD) hole(c, u, dark);
        LoxyEdge.draw(c, getContext(), mBody, r, green, 1f);
        shine(c, r, u);
        c.restore();
    }

    /** The bow: out of the body first, then round its right leg to the other side. */
    private void bow(Canvas c, float u, float open, float dip, int color) {
        final float up = Math.max(0f, Math.min(1f, open / 0.45f)) * 3.1f + Math.min(0f, open) * 4f;
        final float leg = 4.15f;
        final float turn = (float) Math.cos(smooth(0.32f, 1f, open) * Math.PI);
        final float left = leg - 2 * leg * turn;
        final float foot = 0.2f - up + 0.25f * dip;
        final float shoulder = -5.35f - up + 0.35f * dip;
        final float half = (leg - left) / 2;
        final float high = 4.35f;
        final float k = 0.5523f;
        final float mid = (leg + left) / 2;
        mWay.rewind();
        // the free leg ends above the body as soon as the bow is out of it
        mWay.moveTo(left * u, (foot - (open > 0f ? 1.9f * smooth(0.1f, 0.5f, open) : 0f)) * u);
        mWay.lineTo(left * u, shoulder * u);
        mWay.cubicTo(left * u, (shoulder - high * k) * u, (mid - half * k) * u, (shoulder - high) * u,
                mid * u, (shoulder - high) * u);
        mWay.cubicTo((mid + half * k) * u, (shoulder - high) * u, leg * u, (shoulder - high * k) * u,
                leg * u, shoulder * u);
        mWay.lineTo(leg * u, (foot + 3.4f) * u);
        final float w = 2.7f * u * (0.62f + 0.38f * Math.abs(turn));
        final LoxyMaterial.Params p = LoxyMaterial.params(getContext());
        final float line = Math.max(1f, p.edgeWidthDp * mD);
        // its edge: the same light as on the body, then the bow itself a line's width inside
        final float l = Math.min(left, leg) * u - w / 2;
        final float t = (shoulder - high) * u - w / 2;
        final float d = Math.max(w, Math.min(Math.abs(leg - left) * u + w, foot * u - t));
        mBow.setColor(Color.BLACK);
        mBow.setStrokeWidth(w);
        mBow.setShader(new LinearGradient(l, t, l + d, t + d,
                new int[] {LoxyEdge.tone(color, 0.45f * p.edgeGain, p.edgeShift, 1f),
                        LoxyEdge.tone(color, 0f, p.edgeShift, 1f),
                        LoxyEdge.tone(color, 0.26f * p.edgeBack, p.edgeShift, 1f)},
                new float[] {0f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(mWay, mBow);
        mBow.setShader(null);
        mBow.setStrokeWidth(Math.max(1f, w - 2 * line));
        mBow.setColor(color);
        c.drawPath(mWay, mBow);
    }

    /** It turns with the key: upright when locked. What lies behind the lock is seen through it. */
    private void hole(Canvas c, float u, boolean dark) {
        mHole.rewind();
        mHole.addCircle(0f, -1.15f * u, 1.55f * u, Path.Direction.CW);
        mBox.set(-0.72f * u, -1.15f * u, 0.72f * u, 2.5f * u);
        mHole.addRoundRect(mBox, 0.72f * u, 0.72f * u, Path.Direction.CW);
        c.save();
        c.translate(0f, mBody.centerY());
        c.rotate(90f * smooth(0f, 1f, 1f - mShut.getValue()));
        mFill.setColor(dark ? Color.BLACK : Color.WHITE);
        c.drawPath(mHole, mFill);
        c.restore();
    }

    /** A short piece of the line, brighter than the rest, once along the edge. */
    private void shine(Canvas c, float r, float u) {
        final float t = mLight.getValue();
        final float a = smooth(0f, 0.12f, t) * (1f - smooth(0.72f, 1f, t));
        if (a <= 0.01f) return;
        final float w = Math.max(1f, LoxyMaterial.params(getContext()).edgeWidthDp * mD);
        final float reach = 5.2f * u;
        final float x = mBody.left + mBody.width() * (-0.35f + 1.7f * t);
        mBox.set(mBody);
        mBox.inset(w * 0.75f, w * 0.75f);
        mBow.setStrokeWidth(w * 1.5f);
        mBow.setColor(Color.WHITE);
        mBow.setShader(new LinearGradient(x - reach, mBody.top, x + reach, mBody.top + reach,
                new int[] {0x00FFFFFF, Color.argb(Math.round(225 * a), 255, 255, 255), 0x00FFFFFF}, null,
                Shader.TileMode.CLAMP));
        c.drawRoundRect(mBox, r - w * 0.75f, r - w * 0.75f, mBow);
        mBow.setShader(null);
    }

    private static float smooth(float from, float to, float x) {
        final float t = Math.max(0f, Math.min(1f, (x - from) / (to - from)));
        return t * t * (3f - 2f * t);
    }

    private static int mix(int a, int b, float t) {
        return Color.rgb(Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }
}
