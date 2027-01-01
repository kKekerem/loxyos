/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.animation.ValueAnimator;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Looper;
import android.os.SystemProperties;
import android.util.PathParser;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.ListView;

import com.android.internal.R;
import com.android.internal.dynamicanimation.animation.FloatValueHolder;
import com.android.internal.dynamicanimation.animation.SpringAnimation;
import com.android.internal.dynamicanimation.animation.SpringForce;

/**
 * The menu over selected text (Cut, Copy, Paste …) in every app (item 334): Apple's edit menu is glass like every other
 * menu, so the floating toolbar is THE system glass of the "menu" place instead of a filled box.
 *
 * <ul>
 *   <li>It appears as a drop over the middle of the selection and flows out to its capsule; it goes the same way
 *       back, quicker. The glass itself changes its shape (the outline, which the system glass follows); the words
 *       are never squeezed.</li>
 *   <li>"More": the same glass flows from the capsule to the card with the rest of the actions; the arrow at its end
 *       rides along to the other side and turns round. Tapped again while it moves, it turns back where it is.</li>
 *   <li>No divider lines; a pressed action is a capsule inside the glass.</li>
 * </ul>
 *
 * <p>Nothing is laid out while it moves: the container is as large as the largest state from the start and only its
 * outline, the alphas and the arrow follow the springs. {@code persist.loxy.menu=aosp} brings AOSP's toolbar back.
 *
 * @hide
 */
public final class LoxyEditMenu extends ViewOutlineProvider {
    private static final String PLACE = "menu";

    private static final float IN_K = 380f;
    private static final float IN_Z = 0.74f;
    private static final float OUT_K = 900f;
    private static final float FLOW_K = 330f;
    private static final float FLOW_Z = 0.80f;
    /** AOSP's wait before it leaves: a selection that changes asks for a new menu at once. */
    private static final long LINGER_MS = 150;

    private final ViewGroup mGlass;
    private final float mD;
    private final Chevron mArrow;
    private final FloatValueHolder mThere = new FloatValueHolder(0f);
    private final FloatValueHolder mFlow = new FloatValueHolder(0f);
    private final SpringAnimation mAppear;
    private final SpringAnimation mUnfold;

    private View mMain;
    private View mMore;
    private View mButton;
    /** The two shapes, in the container's own coordinates; [mOpen] is empty when there is nothing more. */
    private final Rect mClosed = new Rect();
    private final Rect mOpen = new Rect();
    private final Rect mNow = new Rect();
    private boolean mUp;
    private boolean mRtl;
    private int mX;
    private int mY;
    /** Where the drop starts, in the container's coordinates, and whether the selection is under the menu. */
    private float mDropX;
    private boolean mAbove = true;
    private Runnable mGone;
    private boolean mLeaving;

    private LoxyEditMenu(ViewGroup container) {
        mGlass = container;
        mD = container.getResources().getDisplayMetrics().density;
        mArrow = new Chevron(24f * mD);
        mAppear = new SpringAnimation(mThere).setSpring(new SpringForce(1f));
        mAppear.setMinimumVisibleChange(0.002f);
        mAppear.addUpdateListener((a, v, s) -> {
            show();
            // nothing of it can be seen any more: the window need not wait for the spring's tail
            if (mLeaving && v <= 0.02f) {
                mAppear.cancel();
                mThere.setValue(0f);
                gone();
            }
        });
        mAppear.addEndListener((a, canceled, v, s) -> {
            if (!canceled && mLeaving) gone();
        });
        mUnfold = new SpringAnimation(mFlow).setSpring(new SpringForce(1f).setStiffness(FLOW_K).setDampingRatio(FLOW_Z));
        mUnfold.setMinimumVisibleChange(0.002f);
        mUnfold.addUpdateListener((a, v, s) -> show());
        container.setElevation(0f);
        container.setOutlineProvider(this);
        container.setClipToOutline(true);
        // set from the place's own setting: the glass, or the plain surface when the user turned it off
        if (glass(container.getContext())) {
            container.setBackground(null);
            container.setLoxyGlassPlace(PLACE);
        } else {
            container.setBackground(new ColorDrawable(container.getContext().getColor(
                    R.color.materialColorSurfaceContainerHighest)));
        }
        // positions are offsets from where a view was laid out, which right-to-left layouts only know afterwards
        container.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> show());
    }

    private static boolean glass(Context c) {
        return LoxyMaterial.Surface.isGlass(c, PLACE) && LoxyMaterial.overWindows();
    }

    /** Null when AOSP's own toolbar is wanted. */
    @Nullable
    public static LoxyEditMenu create(@NonNull ViewGroup container) {
        return wanted() ? new LoxyEditMenu(container) : null;
    }

    static boolean wanted() {
        // the springs need a looper; a toolbar has one, a test may not
        return Looper.myLooper() != null && !"aosp".equals(SystemProperties.get("persist.loxy.menu", ""));
    }

    /**
     * Whether the toolbar takes light words and symbols. AOSP asks the app's theme; the glass is dark in the dark
     * theme whatever the app looks like, and its words have to go with it.
     */
    public static boolean light(@NonNull Context c, boolean appIsLight) {
        if (!wanted() || !glass(c)) return appIsLight;
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                != Configuration.UI_MODE_NIGHT_YES;
    }

    /** The arrow that opens the rest, on AOSP's own button (its tint stays). */
    public void button(@NonNull ImageView button) {
        button.setImageDrawable(mArrow);
        button.setBackground(press(button.getContext()));
    }

    /** One action: pressed, a capsule inside the glass. */
    public static void item(@NonNull View item) {
        if (wanted()) item.setBackground(press(item.getContext()));
    }

    /** The list of the rest: its rows show the press themselves; it fades out where it goes on. */
    public static void list(@NonNull ListView list) {
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setScrollIndicators(0);
        list.setVerticalFadingEdgeEnabled(true);
        list.setFadingEdgeLength(Math.round(18f * list.getResources().getDisplayMetrics().density));
    }

    /** Whether it is on its way between the two states: a finger waits. */
    public boolean unfolding() {
        return mUnfold.isRunning();
    }

    private static Drawable press(Context c) {
        final int in = Math.round(4f * c.getResources().getDisplayMetrics().density);
        int ink = c.getColor(R.color.materialColorOnSurface);
        return new RippleDrawable(ColorStateList.valueOf((ink & 0x00FFFFFF) | 0x24000000), null, new Capsule(in));
    }

    /**
     * Everything at rest in one of the two states. [closed] and [open] are sizes; the container becomes as large as
     * both together at ([x], [y]) in the window. [up]: the rest opens upwards. The toolbar's right end stays where it
     * is (the left one from right to left).
     */
    public void rest(@NonNull View main, @Nullable View more, @Nullable View button, int closedW, int closedH,
            int openW, int openH, boolean open, boolean up, boolean rtl, int x, int y) {
        mMain = main;
        mMore = openW > 0 ? more : null;
        mButton = openW > 0 ? button : null;
        mUp = up;
        mRtl = rtl;
        mX = x;
        mY = y;
        int w = Math.max(closedW, openW);
        int h = Math.max(closedH, openH);
        int cx = rtl ? 0 : w - closedW;
        int cy = up && openW > 0 ? h - closedH : 0;
        mClosed.set(cx, cy, cx + closedW, cy + closedH);
        if (openW > 0) {
            int ox = rtl ? 0 : w - openW;
            mOpen.set(ox, 0, ox + openW, openH);
        } else {
            mOpen.setEmpty();
        }
        mUnfold.cancel();
        mFlow.setValue(open && openW > 0 ? 1f : 0f);
        ViewGroup.LayoutParams p = mGlass.getLayoutParams();
        if (p.width != w || p.height != h) {
            p.width = w;
            p.height = h;
            mGlass.setLayoutParams(p);
        }
        mGlass.setMinimumWidth(w);
        mGlass.setMinimumHeight(h);
        show();
    }

    /** The place the finger can touch, in the window's coordinates. */
    public Rect touchable(boolean open) {
        Rect r = new Rect(open && !mOpen.isEmpty() ? mOpen : mClosed);
        r.offset(mX, mY);
        return r;
    }

    /** "More", and back. */
    public void unfold(boolean open) {
        if (ValueAnimator.areAnimatorsEnabled()) {
            mUnfold.animateToFinalPosition(open ? 1f : 0f);
        } else {
            mUnfold.cancel();
            mFlow.setValue(open ? 1f : 0f);
            show();
        }
    }

    /**
     * It comes: from a drop over [selectionX] (window coordinates), or from wherever it is on its way out.
     * [above]: the menu stands above the selection.
     */
    public void appear(float selectionX, boolean above) {
        mLeaving = false;
        mAbove = above;
        mDropX = selectionX - mX;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            mAppear.cancel();
            mThere.setValue(1f);
            show();
            return;
        }
        mAppear.getSpring().setStiffness(IN_K).setDampingRatio(IN_Z);
        mAppear.animateToFinalPosition(1f);
        show();
    }

    /** It goes, and [gone] takes the window away. [linger]: wait a moment, a new one may be asked for. */
    public void leave(boolean linger, @NonNull Runnable gone) {
        mGone = gone;
        mLeaving = true;
        mGlass.removeCallbacks(mGo);
        if (linger && mGlass.isAttachedToWindow()) mGlass.postDelayed(mGo, LINGER_MS); else mGo.run();
    }

    private final Runnable mGo = this::go;

    private void go() {
        if (!mLeaving) return;
        if (!ValueAnimator.areAnimatorsEnabled() || mThere.getValue() <= 0f || !mGlass.isAttachedToWindow()) {
            mAppear.cancel();
            mThere.setValue(0f);
            gone();
            return;
        }
        mAppear.getSpring().setStiffness(OUT_K).setDampingRatio(1f);
        mAppear.animateToFinalPosition(0f);
    }

    private void gone() {
        mLeaving = false;
        mGlass.removeCallbacks(mGo);
        Runnable r = mGone;
        mGone = null;
        if (r != null) r.run();
    }

    /** It is shown again before it was gone: its window goes now, the glass keeps the state it is in. */
    public void stay() {
        if (mLeaving) {
            mAppear.cancel();
            gone();
        }
    }

    // ------------------------------------------------------------------ drawing

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private void show() {
        if (mMain == null) return;
        float there = mThere.getValue();
        float t = mOpen.isEmpty() ? 0f : mFlow.getValue();
        float flow = clamp(t, 0f, 1f);
        // a hair past the goal it swells and settles
        float swell = 1f + Math.max(0f, there - 1f) + Math.max(0f, t - 1f);
        mGlass.setAlpha(clamp(there / 0.14f, 0f, 1f));
        mGlass.setPivotX(mix(mClosed.centerX(), mOpen.isEmpty() ? mClosed.centerX() : mOpen.centerX(), flow));
        mGlass.setPivotY(mClosed.centerY());
        mGlass.setScaleX(swell);
        mGlass.setScaleY(swell);
        mGlass.setX(mX);
        mGlass.setY(mY + (mAbove ? 1f : -1f) * 6f * mD * (1f - clamp(there, 0f, 1f)));
        mGlass.invalidateOutline();

        // the words come once there is glass under them
        float words = clamp((there - 0.42f) / 0.42f, 0f, 1f);
        float main = words * clamp(1f - flow / 0.38f, 0f, 1f);
        put(mMain, mClosed.left, mClosed.top, main);
        if (mMore != null && mButton != null) {
            int bw = mButton.getLayoutParams() != null && mButton.getLayoutParams().width > 0
                    ? mButton.getLayoutParams().width : mButton.getWidth();
            int bh = mClosed.height();
            put(mMore, mOpen.left, mUp ? mOpen.top : mOpen.top + bh, words * clamp((flow - 0.34f) / 0.5f, 0f, 1f));
            float from = mRtl ? mClosed.left : mClosed.right - bw;
            float to = mRtl ? mOpen.right - bw : mOpen.left;
            put(mButton, mix(from, to, t), mClosed.top, words);
            // it points to where the menu goes on, and back; half way it points to the side the card opens to
            float turn = 180f * t;
            mArrow.turn(mRtl ? 180f + (mUp ? turn : -turn) : (mUp ? -turn : turn));
        }
    }

    private static void put(View v, float x, float y, float alpha) {
        v.setX(x);
        v.setY(y);
        v.setAlpha(alpha);
        v.setVisibility(alpha > 0f ? View.VISIBLE : View.INVISIBLE);
    }

    @Override
    public void getOutline(View v, Outline out) {
        float t = mOpen.isEmpty() ? 0f : clamp(mFlow.getValue(), 0f, 1f);
        Rect o = mOpen.isEmpty() ? mClosed : mOpen;
        float l = mix(mClosed.left, o.left, t);
        float r = mix(mClosed.right, o.right, t);
        float top = mix(mClosed.top, o.top, t);
        float bottom = mix(mClosed.bottom, o.bottom, t);
        // the drop: as round as the capsule is high
        float p = clamp(mThere.getValue(), 0f, 1f);
        float half = mClosed.height() / 2f;
        float x = clamp(mDropX, l + Math.min(half, (r - l) / 2f), r - Math.min(half, (r - l) / 2f));
        l = mix(x - half, l, p);
        r = mix(x + half, r, p);
        mNow.set(Math.round(l), Math.round(top), Math.round(r), Math.round(bottom));
        if (mNow.isEmpty()) {
            out.setEmpty();
            return;
        }
        // one radius all the way: the capsule's
        out.setRoundRect(mNow, Math.min(half, Math.min(mNow.width(), mNow.height()) / 2f));
        out.setAlpha(1f);
    }

    /** The mask of a press: a capsule a little inside its action. */
    private static final class Capsule extends Drawable {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int mIn;

        Capsule(int in) {
            mIn = in;
            mPaint.setColor(Color.WHITE);
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float r = (b.height() - 2f * mIn) / 2f;
            c.drawRoundRect(b.left + mIn, b.top + mIn, b.right - mIn, b.bottom - mIn, r, r, mPaint);
        }

        @Override
        public void setAlpha(int alpha) {
            mPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter f) {
            mPaint.setColorFilter(f);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Material's rounded "chevron_right", turned by the menu's spring. */
    private static final class Chevron extends Drawable {
        private static final String PATH = "M9.29,6.71c-0.39,0.39 -0.39,1.02 0,1.41L13.17,12l-3.88,3.88c-0.39,0.39"
                + " -0.39,1.02 0,1.41 0.39,0.39 1.02,0.39 1.41,0l4.59,-4.59c0.39,-0.39 0.39,-1.02 0,-1.41L10.7,6.7"
                + "c-0.38,-0.38 -1.02,-0.38 -1.41,0.01z";
        private final Path mPath = PathParser.createPathFromPathData(PATH);
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float mSize;
        private ColorStateList mTint;
        private float mTurn;

        Chevron(float size) {
            mSize = size;
            mPaint.setColor(Color.WHITE);
        }

        void turn(float degrees) {
            if (mTurn == degrees) return;
            mTurn = degrees;
            invalidateSelf();
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            int n = c.save();
            c.rotate(mTurn, b.exactCenterX(), b.exactCenterY());
            c.translate(b.left, b.top);
            c.scale(b.width() / 24f, b.height() / 24f);
            c.drawPath(mPath, mPaint);
            c.restoreToCount(n);
        }

        @Override
        public int getIntrinsicWidth() {
            return Math.round(mSize);
        }

        @Override
        public int getIntrinsicHeight() {
            return Math.round(mSize);
        }

        @Override
        public void setTintList(@Nullable ColorStateList tint) {
            mTint = tint;
            onStateChange(getState());
        }

        @Override
        public boolean isStateful() {
            return mTint != null && mTint.isStateful();
        }

        @Override
        protected boolean onStateChange(int[] state) {
            int alpha = mPaint.getAlpha();
            mPaint.setColor(mTint != null ? mTint.getColorForState(state, mTint.getDefaultColor()) : Color.WHITE);
            if (alpha != 255) mPaint.setAlpha(alpha);
            invalidateSelf();
            return true;
        }

        @Override
        public void setAlpha(int alpha) {
            mPaint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter f) {
            mPaint.setColorFilter(f);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
