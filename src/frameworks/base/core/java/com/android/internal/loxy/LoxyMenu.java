/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.animation.ValueAnimator;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Looper;
import android.os.SystemProperties;
import android.view.View;
import android.view.ViewOutlineProvider;

import com.android.internal.dynamicanimation.animation.DynamicAnimation;
import com.android.internal.dynamicanimation.animation.FloatValueHolder;
import com.android.internal.dynamicanimation.animation.SpringAnimation;
import com.android.internal.dynamicanimation.animation.SpringForce;

/**
 * The system menu's motion (item 273: the approved Stüdyo parts are the system's DEFAULT controls): Stüdyo round
 * "menü" v2 (user, 4 Dec: "Çok iyi"; v1 "Üç noktaya tıklayınca genişleyen kart"). A list menu of any app
 * (overflow, popup menu, spinner, autocomplete — the PopupWindows {@link LoxyMaterial#popupGlass} makes glass) grows
 * OUT OF its button: the glass has the button's shape and place first and flows out to the card's.
 *
 * <p>317.20: it is the glass itself that changes its shape (the view's outline, which the system glass follows), not
 * a picture of the card that is stretched: its corners stay round and its edge stays razor thin all the way, and the
 * rows are never squeezed. Opening and closing move the same springs, so a menu closed while it is still growing
 * turns round where it is, with the speed it has.
 *
 * <p>It replaces PopupWindow's duration-based enter / exit transitions for these menus only.
 * {@code persist.loxy.menu=aosp} keeps AOSP's transitions.
 *
 * @hide
 */
public final class LoxyMenu {

    /** Way out: response 0.38 s, a little over the goal (Stüdyo's MENU); way back: quick and quiet. */
    private static final float OPEN_K = 273f;
    private static final float OPEN_Z = 0.78f;
    private static final float SHUT_K = 520f;
    private static final float SHUT_Z = 1f;
    /** The rows come once the card is wide enough to read them, as large as the glass is by then. */
    private static final float ROWS_FROM = 0.45f;

    private LoxyMenu() {}

    private static boolean on(View bg, View content) {
        if (bg == null || content == null || bg == content) return false;
        if ("aosp".equals(SystemProperties.get("persist.loxy.menu", ""))) return false;
        if (Looper.myLooper() == null || !ValueAnimator.areAnimatorsEnabled()) return false;
        return LoxyMaterial.listKind(content, 2) > 0 && bg.getWidth() > 0 && bg.getHeight() > 0;
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** The menu that is on its way in or out. */
    private static final class Motion extends ViewOutlineProvider {
        final View mBg;
        final View mContent;
        final ViewOutlineProvider mOwn;
        final boolean mClipped;
        final Outline mWhole = new Outline();
        final RectF mFrom = new RectF();
        final RectF mCard = new RectF();
        final Rect mNow = new Rect();
        final float mD;
        float mRadius;
        final FloatValueHolder mValue = new FloatValueHolder(0f);
        final SpringAnimation mGrow;
        final SpringAnimation mRows;
        boolean mRowsShown;
        boolean mClosing;
        Runnable mEnd;

        Motion(View bg, View content, Rect button, float at) {
            mBg = bg;
            mContent = content;
            mOwn = bg.getOutlineProvider();
            mClipped = bg.getClipToOutline();
            mD = bg.getResources().getDisplayMetrics().density;
            if (mOwn != null) mOwn.getOutline(bg, mWhole);
            if (mWhole.mMode == Outline.MODE_ROUND_RECT && mWhole.mRect != null && !mWhole.mRect.isEmpty()) {
                mCard.set(mWhole.mRect);
                mRadius = mWhole.mRadius;
            } else {
                mCard.set(0, 0, bg.getWidth(), bg.getHeight());
                mRadius = 24f * mD;
            }
            mRadius = Math.min(mRadius, Math.min(mCard.width(), mCard.height()) / 2f);
            from(button);
            mValue.setValue(at);
            mGrow = new SpringAnimation(mValue);
            mGrow.setSpring(new SpringForce(1f));
            mGrow.setMinimumVisibleChange(0.0015f);
            mGrow.addUpdateListener((a, value, velocity) -> {
                if (!mClosing && !mRowsShown && value > ROWS_FROM) rows(1f);
                show(value);
            });
            mGrow.addEndListener((a, canceled, value, velocity) -> {
                if (canceled) return;
                if (mClosing) gone(); else open();
            });
            mRows = new SpringAnimation(content, DynamicAnimation.ALPHA);
            mRows.setSpring(new SpringForce(1f));
            mRows.setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_ALPHA);
            bg.setOutlineProvider(this);
            bg.setClipToOutline(true);
        }

        /** The button as a capsule inside the card's window: its own size, moved in where it lies outside. */
        void from(Rect button) {
            if (button == null || button.isEmpty()) {
                mFrom.set(mCard.centerX() - 24f * mD, mCard.top, mCard.centerX() + 24f * mD, mCard.top + 32f * mD);
                return;
            }
            // a wide anchor (a spinner, a text field) lends the menu its width, a small one its whole size
            float w = clamp(button.width(), 32f * mD, mCard.width());
            float h = clamp(button.height(), 28f * mD, Math.min(56f * mD, mCard.height()));
            float cx = clamp(button.exactCenterX() - mBg.getLeft(), mCard.left + w / 2f, mCard.right - w / 2f);
            float cy = clamp(button.exactCenterY() - mBg.getTop(), mCard.top + h / 2f, mCard.bottom - h / 2f);
            mFrom.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
        }

        /** The rows keep their proportions and fill the glass there is: none of them is ever cut or squeezed. */
        void fit(float t) {
            float z = clamp(mix(mFrom.width(), mCard.width(), t) / mCard.width(), 0.01f, 1f);
            float x = mix(mFrom.left, mCard.left, t);
            mContent.setPivotX(0f);
            mContent.setPivotY(0f);
            mContent.setScaleX(z);
            mContent.setScaleY(z);
            mContent.setTranslationX(x + (mContent.getLeft() - mCard.left) * z - mContent.getLeft());
            // a menu that opens upwards holds on to its lower edge
            boolean up = mFrom.centerY() > mCard.centerY();
            float held = up ? mix(mFrom.bottom, mCard.bottom, t) + (mContent.getTop() - mCard.bottom) * z
                    : mix(mFrom.top, mCard.top, t) + (mContent.getTop() - mCard.top) * z;
            mContent.setTranslationY(held - mContent.getTop());
        }

        void show(float at) {
            // the glass is there from the first frame on (a drop where the button is), never a fading picture
            mBg.setAlpha(clamp(at / 0.10f, 0f, 1f));
            // past its goal it swells a hair, away from the button, and settles
            float swell = 1f + Math.max(0f, at - 1f);
            mBg.setPivotX(mFrom.centerX());
            mBg.setPivotY(mFrom.centerY());
            mBg.setScaleX(swell);
            mBg.setScaleY(swell);
            mBg.invalidateOutline();
            fit(clamp(at, 0f, 1f));
        }

        @Override
        public void getOutline(View v, Outline out) {
            float t = clamp(mValue.getValue(), 0f, 1f);
            mNow.set(Math.round(mix(mFrom.left, mCard.left, t)), Math.round(mix(mFrom.top, mCard.top, t)),
                    Math.round(mix(mFrom.right, mCard.right, t)), Math.round(mix(mFrom.bottom, mCard.bottom, t)));
            float half = Math.min(mNow.width(), mNow.height()) / 2f;
            out.setRoundRect(mNow, Math.min(half, mix(mFrom.height() / 2f, mRadius, t)));
            out.setAlpha(1f);
        }

        void rows(float to) {
            mRowsShown = to > 0f;
            mRows.getSpring().setStiffness(to > 0f ? 420f : 1500f).setDampingRatio(1f);
            mRows.animateToFinalPosition(to);
        }

        void move(float to, float k, float z) {
            mGrow.getSpring().setStiffness(k).setDampingRatio(z);
            mGrow.animateToFinalPosition(to);
        }

        /** Open and at rest: the card is its own again (and a menu that is simply taken away is not kept here). */
        void open() {
            if (!mRowsShown) rows(1f);
            sMotions.remove(mBg);
            rest();
        }

        void rest() {
            mContent.setScaleX(1f);
            mContent.setScaleY(1f);
            mContent.setTranslationX(0f);
            mContent.setTranslationY(0f);
            if (mBg.getOutlineProvider() == this) mBg.setOutlineProvider(mOwn);
            mBg.setClipToOutline(mClipped);
            mBg.setAlpha(1f);
            mBg.setScaleX(1f);
            mBg.setScaleY(1f);
        }

        /** Back in its button: the window may go; the views may be shown again by the same PopupWindow. */
        void gone() {
            sMotions.remove(mBg);
            mRows.cancel();
            Runnable end = mEnd;
            mEnd = null;
            if (end != null) end.run();
            mContent.setAlpha(1f);
            rest();
        }
    }

    /** Menus on their way in or out, by their window's background view (guarded: a popup may live on any thread). */
    private static final java.util.Map<View, Motion> sMotions =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /**
     * After the menu's first layout: grows it out of its button. Returns false (AOSP's enter transition runs) when
     * this is not a list menu or motion is off.
     */
    public static boolean springIn(View bg, View content, Rect epicenter) {
        try {
            if (!on(bg, content)) return false;
            Motion m = new Motion(bg, content, epicenter, 0f);
            sMotions.put(bg, m);
            content.setAlpha(0f);
            m.show(0f);
            m.move(1f, OPEN_K, OPEN_Z);
            return true;
        } catch (RuntimeException e) {
            Motion m = sMotions.remove(bg);
            if (m != null) m.rest();
            bg.setAlpha(1f);
            content.setAlpha(1f);
            return false;
        }
    }

    /**
     * Closing: runs the menu back into its button, then [end] (which removes the window). Returns false (AOSP's exit
     * transition runs) when this is not a list menu or motion is off.
     */
    public static boolean springOut(View bg, View content, Rect epicenter, Runnable end) {
        try {
            if (!on(bg, content)) return false;
            Motion m = sMotions.get(bg);
            if (m == null) {
                m = new Motion(bg, content, epicenter, 1f);
                sMotions.put(bg, m);
            }
            m.mClosing = true;
            m.mEnd = end;
            m.rows(0f);
            m.move(0f, SHUT_K, SHUT_Z);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
