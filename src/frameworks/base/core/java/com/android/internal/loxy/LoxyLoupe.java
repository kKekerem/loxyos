/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.animation.ValueAnimator;
import android.annotation.NonNull;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Looper;
import android.view.SurfaceControl;
import android.view.View;

import com.android.internal.dynamicanimation.animation.DynamicAnimation;
import com.android.internal.dynamicanimation.animation.FloatValueHolder;
import com.android.internal.dynamicanimation.animation.SpringAnimation;
import com.android.internal.dynamicanimation.animation.SpringForce;

/**
 * The loupe over the text while the cursor or a selection handle is dragged (item 334): a capsule of THE system glass
 * (its clear kind: a loupe is there to read through), the text larger inside and bent at the rim. It rises out of the
 * line under the finger on a spring and goes back into it.
 *
 * <p>{@link android.widget.Magnifier} keeps doing what it did — which pixels, where, in which frame. This class only
 * draws them and moves the loupe's own layer inside the one the magnifier positions, so the two never disagree.
 *
 * <p>Also the motion of the text handles ({@link Handle}).
 *
 * @hide
 */
public final class LoxyLoupe {
    /** Size (dp), magnification, and how far its middle stands above the line's middle (dp). */
    public static final float WIDTH = 118f;
    public static final float HEIGHT = 54f;
    public static final float ZOOM = 1.3f;
    public static final float ABOVE = 50f;

    private final Context mContext;
    private final SurfaceControl mLayer;
    private final SurfaceControl.Transaction mMove = new SurfaceControl.Transaction();
    private final LoxyMaterial.Lens mLens = new LoxyMaterial.Lens();
    private final Paint mPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect mFrom = new Rect();
    private final RectF mBox;
    private final float mDrop;
    private final FloatValueHolder mThere = new FloatValueHolder(0f);
    private final SpringAnimation mSpring;
    private Runnable mGone;

    /** [layer]: the loupe's own layer, [drop]: how far below its place the line lies (px). */
    public LoxyLoupe(@NonNull Context context, @NonNull SurfaceControl layer, int width, int height, float drop) {
        mContext = context;
        mLayer = layer;
        mBox = new RectF(0f, 0f, width, height);
        mDrop = drop;
        mSpring = new SpringAnimation(mThere).setSpring(new SpringForce(1f));
        mSpring.setMinimumVisibleChange(0.002f);
        mSpring.addUpdateListener((a, v, s) -> {
            place(v);
            if (mGone != null && v <= 0.02f) {
                mSpring.cancel();
                gone();
            }
        });
        mSpring.addEndListener((a, canceled, v, s) -> {
            if (!canceled) gone();
        });
        place(0f);
    }

    /** Whether text fields get this loupe ({@code persist.loxy.menu=aosp}: AOSP's). */
    public static boolean wanted() {
        return LoxyEditMenu.wanted();
    }

    /** The larger text through the glass. */
    public void draw(@NonNull Canvas canvas, @NonNull Bitmap text) {
        mFrom.set(0, 0, text.getWidth(), text.getHeight());
        mLens.draw(canvas, mContext, mBox, mBox.height() / 2f, 1f, 0f, LoxyMaterial.KIND_CLEAR,
                c -> c.drawBitmap(text, mFrom, mBox, mPaint));
    }

    /** Its first picture is on its way to the screen. */
    public void appear() {
        if (!moves()) {
            mThere.setValue(1f);
            place(1f);
            return;
        }
        mSpring.getSpring().setStiffness(420f).setDampingRatio(0.72f);
        mSpring.animateToFinalPosition(1f);
    }

    /** Back into the line, then [gone]. The picture in it stays as it is. */
    public void leave(@NonNull Runnable gone) {
        mGone = gone;
        if (!moves() || mThere.getValue() <= 0.02f) {
            mSpring.cancel();
            gone();
            return;
        }
        mSpring.getSpring().setStiffness(1000f).setDampingRatio(1f);
        mSpring.animateToFinalPosition(0f);
    }

    private static boolean moves() {
        return ValueAnimator.areAnimatorsEnabled() && Looper.myLooper() == Looper.getMainLooper();
    }

    private void gone() {
        Runnable r = mGone;
        mGone = null;
        if (r != null) r.run();
    }

    private void place(float there) {
        if (!mLayer.isValid()) return;
        float s = 0.34f + 0.66f * there;
        float left = (1f - s) * mBox.width() / 2f;
        float top = (1f - s) * mBox.height() / 2f + (1f - there) * mDrop;
        mMove.setPosition(mLayer, left, top)
                .setMatrix(mLayer, s, 0f, 0f, s)
                .setAlpha(mLayer, Math.max(0f, Math.min(1f, there / 0.3f)))
                .apply();
    }

    /**
     * The handles at the ends of a selection and under the cursor: they grow out of the line they hang from, and the one
     * the finger holds is a little larger.
     */
    public static final class Handle {
        private final View mView;
        private final SpringAnimation mX;
        private final SpringAnimation mY;

        public Handle(@NonNull View view) {
            mView = view;
            mX = spring(DynamicAnimation.SCALE_X);
            mY = spring(DynamicAnimation.SCALE_Y);
        }

        private SpringAnimation spring(DynamicAnimation.ViewProperty p) {
            SpringAnimation a = new SpringAnimation(mView, p);
            a.setSpring(new SpringForce(1f).setStiffness(600f).setDampingRatio(0.62f));
            return a;
        }

        /** Its tip, in the view's coordinates: the point that stays on the line. */
        public void tip(float x) {
            mView.setPivotX(x);
            mView.setPivotY(0f);
        }

        public void appear() {
            if (!moves()) return;
            mX.cancel();
            mY.cancel();
            mView.setScaleX(0.2f);
            mView.setScaleY(0.2f);
            to(1f);
        }

        public void hold(boolean held) {
            if (moves()) to(held ? 1.22f : 1f);
        }

        private void to(float scale) {
            mX.animateToFinalPosition(scale);
            mY.animateToFinalPosition(scale);
        }
    }
}
