/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.os.SystemProperties;
import android.util.AttributeSet;
import android.view.View;
import android.widget.EditText;

import com.android.internal.dynamicanimation.animation.FloatValueHolder;
import com.android.internal.dynamicanimation.animation.SpringAnimation;
import com.android.internal.dynamicanimation.animation.SpringForce;

/**
 * The system's text field (items 273 and 417.4): Stüdyo's approved "Metin alanı" as the ground of every
 * {@link EditText} of the system that would show the theme's underline. A capsule for one line, a round card (20 dp) for
 * several, in the quiet fill of the controls, with the razor-thin lit line on its edge; the accent ring comes in on a
 * spring when the field is being written in. Never an underline, never a square box.
 *
 * <p>A field whose XML or style names a ground of its own (the lock screen's, a reply in a notification, a search field)
 * keeps it, and so do the apps of other makers (396). {@code persist.loxy.alan=aosp} brings the underline back.
 *
 * @hide
 */
public final class LoxyField extends Drawable {
    private static final float SIDE = 18f;
    private static final float ROOM = 12f;
    /** As tall as Stüdyo's field without a label. */
    private static final float LEAST = 50f;
    private static final float CARD = 20f;
    /** Taller than this it holds several lines. */
    private static final float ONE_LINE = 66f;
    private static final float RING = 2f;

    private final Context mContext;
    private final float mD;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mBox = new RectF();
    private final RectF mLine = new RectF();
    private final FloatValueHolder mFocus = new FloatValueHolder(0f);
    private final SpringAnimation mSpring;
    private boolean mFocused;
    private boolean mWrong;
    private boolean mEnabled = true;
    private boolean mKnown;
    private int mAlpha = 255;

    private LoxyField(Context context) {
        mContext = context;
        mD = context.getResources().getDisplayMetrics().density;
        mSpring = new SpringAnimation(mFocus);
        // Stüdyo's APPLE_SNAPPY: half a second, a bounce of 0.15
        mSpring.setSpring(new SpringForce(0f).setStiffness(158f).setDampingRatio(0.85f));
        mSpring.setMinimumVisibleChange(0.004f);
        mSpring.addUpdateListener((a, v, vel) -> invalidateSelf());
    }

    /** Gives [field], just constructed, the system's ground where it shows the theme's own. */
    public static void apply(EditText field, Context c, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        try {
            if (!LoxyMaterial.ours(c) || "aosp".equals(SystemProperties.get("persist.loxy.alan", ""))) return;
            final TypedArray a = c.obtainStyledAttributes(attrs, com.android.internal.R.styleable.View, defStyleAttr,
                    defStyleRes);
            final int ground = a.getResourceId(com.android.internal.R.styleable.View_background, 0);
            a.recycle();
            if (ground == 0 || !themed(c.getResources(), ground)) return;
            dress(field);
        } catch (RuntimeException e) {
            // the field keeps the theme's underline
        }
    }

    /** The underline of Material, of AppCompat or of an older theme. */
    private static boolean themed(Resources r, int id) {
        final String name = r.getResourceEntryName(id);
        return name.endsWith("edit_text_material") || name.startsWith("edit_text_holo");
    }

    /** The system's ground under [field], with the room its words need. */
    public static void dress(EditText field) {
        if (field.getBackground() instanceof LoxyField) return;
        final float d = field.getResources().getDisplayMetrics().density;
        final int above = field.getPaddingTop();
        final int below = field.getPaddingBottom();
        field.setBackground(new LoxyField(field.getContext()));
        // room a style keeps above the words is where the field's label stands: it stays
        if (above > below + 8 * d) {
            field.setPaddingRelative(field.getPaddingStart(), above, field.getPaddingEnd(), below);
        }
        // not setMinHeight: that would take the place of android:minLines
        field.setMinimumHeight(Math.max(field.getMinimumHeight(), Math.round(LEAST * d)));
    }

    /**
     * What is written in [field] does not do: its ring turns red and stays, also while nobody writes in it. What is
     * wrong is said under the field by whoever found out.
     */
    public static void wrong(EditText field, boolean wrong) {
        if (field != null && field.getBackground() instanceof LoxyField) ((LoxyField) field.getBackground()).wrong(wrong);
    }

    private void wrong(boolean wrong) {
        if (mWrong == wrong) return;
        mWrong = wrong;
        ring();
        invalidateSelf();
    }

    private void ring() {
        final float to = mFocused || mWrong ? 1f : 0f;
        if (mKnown && moves()) {
            mSpring.animateToFinalPosition(to);
        } else {
            if (mSpring.isRunning()) mSpring.cancel();
            mFocus.setValue(to);
        }
    }

    @Override
    public boolean getPadding(Rect out) {
        final int side = Math.round(SIDE * mD);
        final int room = Math.round(ROOM * mD);
        out.set(side, room, side, room);
        return true;
    }

    @Override
    public boolean isStateful() {
        return true;
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean focused = false;
        boolean enabled = false;
        for (int s : state) {
            if (s == android.R.attr.state_focused) focused = true;
            else if (s == android.R.attr.state_enabled) enabled = true;
        }
        final boolean changed = enabled != mEnabled || focused != mFocused;
        mEnabled = enabled;
        if (focused != mFocused || !mKnown) {
            mFocused = focused;
            ring();
            mKnown = true;
        }
        return changed;
    }

    private boolean moves() {
        if (Looper.myLooper() == null || !ValueAnimator.areAnimatorsEnabled()) return false;
        final Callback cb = getCallback();
        return cb instanceof View && ((View) cb).isAttachedToWindow() && ((View) cb).isShown();
    }

    @Override
    public void jumpToCurrentState() {
        if (mSpring.isRunning()) mSpring.skipToEnd();
    }

    private float place() {
        mBox.set(getBounds());
        final float h = mBox.height();
        return h <= ONE_LINE * mD ? h / 2f : CARD * mD;
    }

    @Override
    public void draw(Canvas c) {
        final float r = place();
        if (mBox.isEmpty()) return;
        final boolean dark = (mContext.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        final float there = mAlpha / 255f * (mEnabled ? 1f : 0.43f);
        // LoxyColors' fill
        final int fill = dark ? 0x3D767680 : 0x33787880;
        mPaint.setStyle(Paint.Style.FILL);
        mPaint.setColor(fill);
        mPaint.setAlpha(Math.round((fill >>> 24) * there));
        LoxyTint.body(c, mContext, mPaint, mBox, r, there);
        final float ring = Math.max(0f, Math.min(1f, mFocus.getValue()));
        if (ring > 0.01f) {
            final float w = RING * mD * ring;
            mLine.set(mBox);
            mLine.inset(w / 2f, w / 2f);
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(w);
            mPaint.setColor(mWrong ? (dark ? 0xFFFF4245 : 0xFFFF383C) : LoxyMark.accent(mContext) | 0xFF000000);
            mPaint.setAlpha(Math.round(255 * there));
            final float rr = Math.max(0f, r - w / 2f);
            c.drawRoundRect(mLine, rr, rr, mPaint);
        }
    }

    @Override
    public void getOutline(Outline outline) {
        final float r = place();
        outline.setRoundRect(getBounds(), r);
        outline.setAlpha(0f);
    }

    @Override
    public void setAlpha(int alpha) {
        if (mAlpha != alpha) {
            mAlpha = alpha;
            invalidateSelf();
        }
    }

    @Override
    public int getAlpha() {
        return mAlpha;
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
        mPaint.setColorFilter(filter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
