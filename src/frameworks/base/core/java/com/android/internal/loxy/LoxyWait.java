/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.AttributeSet;

import com.android.internal.R;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;

/**
 * The mark that says "a moment" in every {@link android.widget.ProgressBar} of the system (372): Stüdyo's eight petals
 * standing in a circle (com.loxy.parca.ParcaBekleme), the bright one stepping round twelve times a second, the others
 * fading behind it. Android's turning ring asked for a new picture sixty times a second; this one asks for twelve, and for
 * none while it is not seen.
 *
 * <p>{@code android:width}, {@code android:height}: how large it wants to be; {@code android:tint}: its colour, for which
 * {@code indeterminateTint} of the bar may set another.
 */
public final class LoxyWait extends Drawable implements Animatable, Runnable {

    private static final long STEP_MS = 83;
    private static final int PETALS = 8;

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Look mLook;
    private boolean mMutated;
    private float mDensity = 1f;
    private int mColor;
    private int mAlpha = 255;
    private int mStep;
    private boolean mRunning;

    public LoxyWait() {
        this(new Look(), null);
    }

    private LoxyWait(@NonNull Look look, @Nullable Resources r) {
        mLook = look;
        if (r != null) mDensity = r.getDisplayMetrics().density;
        mPaint.setStyle(Paint.Style.STROKE);
        mPaint.setStrokeCap(Paint.Cap.ROUND);
        color();
    }

    @Override
    public void inflate(@NonNull Resources r, @NonNull XmlPullParser parser, @NonNull AttributeSet attrs,
            @Nullable Resources.Theme theme) throws XmlPullParserException, IOException {
        super.inflate(r, parser, attrs, theme);
        mDensity = r.getDisplayMetrics().density;
        TypedArray a = obtainAttributes(r, theme, attrs, R.styleable.VectorDrawable);
        read(a);
        mLook.mThemed = a.extractThemeAttrs();
        a.recycle();
        color();
    }

    private void read(TypedArray a) {
        mLook.mChanging |= a.getChangingConfigurations();
        mLook.mWidth = a.getDimensionPixelSize(R.styleable.VectorDrawable_width, mLook.mWidth);
        mLook.mHeight = a.getDimensionPixelSize(R.styleable.VectorDrawable_height, mLook.mHeight);
        ColorStateList tint = a.getColorStateList(R.styleable.VectorDrawable_tint);
        if (tint != null) mLook.mTint = tint;
    }

    @Override
    public boolean canApplyTheme() {
        return mLook.canApplyTheme() || super.canApplyTheme();
    }

    @Override
    public void applyTheme(@NonNull Resources.Theme theme) {
        super.applyTheme(theme);
        mDensity = theme.getResources().getDisplayMetrics().density;
        if (mLook.mThemed != null) {
            TypedArray a = theme.resolveAttributes(mLook.mThemed, R.styleable.VectorDrawable);
            read(a);
            a.recycle();
        }
        if (mLook.mTint != null && mLook.mTint.canApplyTheme()) mLook.mTint = mLook.mTint.obtainForTheme(theme);
        color();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void draw(@NonNull Canvas c) {
        Rect b = getBounds();
        float size = Math.min(b.width(), b.height());
        // as wide as its place while that is small; a large place gets a mark, not a wheel
        float r = Math.min(0.46f * size, Math.max(0.25f * size, 11f * mDensity));
        float cx = b.exactCenterX();
        float cy = b.exactCenterY();
        mPaint.setStrokeWidth(r * 0.24f);
        float own = (mColor >>> 24) * mAlpha / 255f;
        for (int i = 0; i < PETALS; i++) {
            int age = Math.floorMod(mStep - i, PETALS);
            mPaint.setColor((mColor & 0x00FFFFFF) | (Math.round(own * (1f - age / (float) PETALS * 0.8f)) << 24));
            double angle = Math.PI * 2 * i / PETALS - Math.PI / 2;
            float x = (float) Math.cos(angle);
            float y = (float) Math.sin(angle);
            c.drawLine(cx + x * r * 0.46f, cy + y * r * 0.46f, cx + x * r * 0.88f, cy + y * r * 0.88f, mPaint);
        }
    }

    // ------------------------------------------------------------------ its steps

    @Override
    public void start() {
        if (mRunning) return;
        mRunning = true;
        next();
    }

    @Override
    public void stop() {
        mRunning = false;
        unscheduleSelf(this);
    }

    @Override
    public boolean isRunning() {
        return mRunning;
    }

    @Override
    public void run() {
        if (!mRunning || !isVisible()) return;
        mStep = (mStep + 1) % PETALS;
        invalidateSelf();
        next();
    }

    private void next() {
        unscheduleSelf(this);
        scheduleSelf(this, SystemClock.uptimeMillis() + STEP_MS);
    }

    @Override
    public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = super.setVisible(visible, restart);
        if (!visible) unscheduleSelf(this);
        else if (mRunning && changed) next();
        return changed;
    }

    // ------------------------------------------------------------------ as a drawable

    private void color() {
        ColorStateList tint = mLook.mTint;
        mColor = tint == null ? 0xFF8E8E93 : tint.getColorForState(getState(), tint.getDefaultColor());
    }

    @Override
    public void setTintList(@Nullable ColorStateList tint) {
        if (tint == null) return;   // "no tint" is its own colour
        mLook.mTint = tint;
        color();
        invalidateSelf();
    }

    @Override
    public boolean isStateful() {
        return mLook.mTint != null && mLook.mTint.isStateful();
    }

    @Override
    protected boolean onStateChange(@NonNull int[] state) {
        int was = mColor;
        color();
        return was != mColor;
    }

    @Override
    public void setAlpha(int alpha) {
        if (alpha == mAlpha) return;
        mAlpha = alpha;
        invalidateSelf();
    }

    @Override
    public int getAlpha() {
        return mAlpha;
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter filter) {
        mPaint.setColorFilter(filter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    @Override
    public int getIntrinsicWidth() {
        return mLook.mWidth;
    }

    @Override
    public int getIntrinsicHeight() {
        return mLook.mHeight;
    }

    @Override
    public int getChangingConfigurations() {
        return super.getChangingConfigurations() | mLook.mChanging;
    }

    @Override
    public ConstantState getConstantState() {
        return mLook;
    }

    @Override
    public @NonNull Drawable mutate() {
        if (!mMutated && super.mutate() == this) {
            mLook = new Look(mLook);
            mMutated = true;
        }
        return this;
    }

    /** What two marks from the same resource share. */
    private static final class Look extends ConstantState {
        int mWidth = -1;
        int mHeight = -1;
        ColorStateList mTint;
        int[] mThemed;
        int mChanging;

        Look() {
        }

        Look(Look from) {
            mWidth = from.mWidth;
            mHeight = from.mHeight;
            mTint = from.mTint;
            mThemed = from.mThemed;
            mChanging = from.mChanging;
        }

        @Override
        public boolean canApplyTheme() {
            return mThemed != null || (mTint != null && mTint.canApplyTheme());
        }

        @Override
        public @NonNull Drawable newDrawable() {
            return new LoxyWait(new Look(this), null);
        }

        @Override
        public @NonNull Drawable newDrawable(@Nullable Resources r) {
            return new LoxyWait(new Look(this), r);
        }

        @Override
        public int getChangingConfigurations() {
            return mChanging | (mTint != null ? mTint.getChangingConfigurations() : 0);
        }
    }
}
