/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.animation.ValueAnimator;
import android.annotation.ColorInt;
import android.annotation.Nullable;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.AttributeSet;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.Button;

import com.android.internal.dynamicanimation.animation.DynamicAnimation;
import com.android.internal.dynamicanimation.animation.SpringAnimation;

import java.util.WeakHashMap;

/**
 * THE button of Loxy OS (item 263, user 16 Dec: "artık tüm her şey bizim butonlarımızla olacak ... asla kotlinde
 * felan çizdirmicen ... bizim dilimizde olacak artık is liquid glass true").
 *
 * <p>One component for every Loxy surface instead of hand-drawn TextViews and Material buttons: a capsule (or a
 * circle for a symbol), the system's liquid glass at the place "dugme" (its kind follows Loxy UI → Sıvı cam), the
 * edge strip that comes with the glass, and a spring press (Anayasa Madde 24; no duration animators): Stüdyo's button
 * v7 — the button grows 8.5 % and springs back past its size before settling (user: "yay efekti, biraz daha fazla
 * genişlesin sonra geri sönsün"), a tick on click, no swell with reduced motion. Kinds only
 * change what is inside the glass and the label colour:
 * <ul>
 *   <li>{@link #KIND_GLASS}: the neutral glass, the theme's label colour;</li>
 *   <li>{@link #KIND_PRIMARY}: the accent inside the glass (Apple's prominent glass button), white label;</li>
 *   <li>{@link #KIND_DESTRUCTIVE}: red inside the glass, white label;</li>
 *   <li>{@link #KIND_PLAIN}: no body (a text button inside content), accent label.</li>
 * </ul>
 * Never a square (item 269): the outline is always a capsule or a circle.
 * @hide
 */
public class LoxyButton extends Button {

    public static final int KIND_GLASS = 0;
    public static final int KIND_PRIMARY = 1;
    public static final int KIND_DESTRUCTIVE = 2;
    public static final int KIND_PLAIN = 3;

    /** The place in the system's glass table (LoxyMaterial.PLACES). */
    public static final String PLACE = "dugme";

    /** Stüdyo düğme v7 (ParcaYay.Sisme.DUGME, ParcaYay.BASMA): the press swell and its spring, both ways. */
    static final float SWELL = 0.085f;
    static final float PRESS_STIFFNESS = 700f;
    static final float PRESS_DAMPING = 0.56f;
    private static final int RED = 0xFFFF4245;

    /** The stock buttons [round] already made ours. */
    private static final WeakHashMap<View, Boolean> sRound = new WeakHashMap<>();

    private int mKind = KIND_GLASS;
    private boolean mCircle;
    private boolean mPressedShown;
    private final SpringAnimation mScaleX;
    private final SpringAnimation mScaleY;

    public LoxyButton(Context context) {
        this(context, null);
    }

    public LoxyButton(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public LoxyButton(Context context, AttributeSet attrs, int defStyleAttr) {
        // no theme style: the theme's button background, ripple and elevation are not ours
        super(context, attrs, defStyleAttr, 0);
        float d = getResources().getDisplayMetrics().density;
        setBackground(null);
        setStateListAnimator(null);
        setAllCaps(false);
        setGravity(Gravity.CENTER);
        setSingleLine(true);
        setMinHeight(Math.round(LoxySizes.BUTTON * d));
        setMinimumHeight(Math.round(LoxySizes.BUTTON * d));
        setMinWidth(Math.round(LoxySizes.BUTTON * d));
        setMinimumWidth(Math.round(LoxySizes.BUTTON * d));
        setPadding(Math.round(LoxySizes.PAD * d), 0, Math.round(LoxySizes.PAD * d), 0);
        setTextSize(TypedValue.COMPLEX_UNIT_SP, LoxySizes.ROW);
        setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                int w = v.getWidth();
                int h = v.getHeight();
                if (w <= 0 || h <= 0) return;
                if (mCircle) {
                    int s = Math.min(w, h);
                    int l = (w - s) / 2;
                    int t = (h - s) / 2;
                    o.setOval(l, t, l + s, t + s);
                } else {
                    o.setRoundRect(0, 0, w, h, h / 2f);
                }
            }
        });
        mScaleX = pressSpring(this, DynamicAnimation.SCALE_X);
        mScaleY = pressSpring(this, DynamicAnimation.SCALE_Y);
        applyKind();
    }

    /** One of the KIND_ constants. */
    public LoxyButton setKind(int kind) {
        if (mKind != kind) {
            mKind = kind;
            applyKind();
        }
        return this;
    }

    public int getKind() {
        return mKind;
    }

    /** A circle (for a symbol such as "←" or "+") instead of a capsule. */
    public LoxyButton setCircle(boolean circle) {
        if (mCircle != circle) {
            mCircle = circle;
            if (circle) setPadding(0, 0, 0, 0);
            invalidateOutline();
        }
        return this;
    }

    private void applyKind() {
        int accent = themeColor(android.R.attr.colorAccent, 0xFF0091FF);
        switch (mKind) {
            case KIND_PRIMARY:
                body(this, accent | 0xFF000000);
                setTextColor(LoxyTint.on(accent));
                break;
            case KIND_DESTRUCTIVE:
                body(this, RED);
                setTextColor(0xFFFFFFFF);
                break;
            case KIND_PLAIN:
                setLoxyGlassTint(0);
                setLoxyGlassPlace(null);
                setLoxyEdge(false);
                setBackground(null);
                setTextColor(accent);
                break;
            default:
                body(this, 0);
                setTextColor(themeColor(android.R.attr.textColorPrimary, 0xFFFFFFFF));
                break;
        }
        invalidate();
    }

    /**
     * The body of a system button on [v], whose outline is the button's shape: the glass of the place "dugme" with
     * [color] inside it (0: the neutral glass), or, when the user made that place solid in Loxy UI, a solid body of that
     * colour. Either way the razor-thin lit line runs along its edge (352).
     */
    static void body(View v, @ColorInt int color) {
        if (LoxyMaterial.Surface.isGlass(v.getContext(), PLACE)) {
            v.setBackground(null);
            v.setClipToOutline(false);
            v.setLoxyGlassPlace(PLACE);
            // 414: the colour at its full strength; what lies behind still shows as light in it (LoxyMaterial.DYE)
            v.setLoxyGlassTint(color == 0 ? 0 : color | 0xFF000000);
            return;
        }
        v.setLoxyGlassTint(0);
        v.setLoxyGlassPlace(null);
        final boolean dark = (v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        v.setBackground(new ColorDrawable(color != 0 ? color : dark ? 0xFF242427 : 0xFFE9E9EB));
        v.setClipToOutline(true);
        v.setLoxyEdge(true);
    }

    /**
     * 357: a stock round header button (back, close, a menu's icon) becomes the system's: a circle of 44 dp in the
     * middle of [v] with the body and the press of a system button. The circle its icon brought along goes. Asking
     * again is free.
     */
    public static void round(View v) {
        if (v == null || sRound.put(v, Boolean.TRUE) != null) return;
        final float side = LoxySizes.BUTTON_ROUND * v.getResources().getDisplayMetrics().density;
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline o) {
                int s = Math.round(Math.min(side, Math.min(view.getWidth(), view.getHeight())));
                if (s < 1) return;
                int l = (view.getWidth() - s) / 2;
                int t = (view.getHeight() - s) / 2;
                o.setOval(l, t, l + s, t + s);
            }
        });
        body(v, 0);
        press(v);
    }

    /** The press of a system button for a view that is none: it swells under the finger and springs back. */
    public static void press(View v) {
        final SpringAnimation sx = pressSpring(v, DynamicAnimation.SCALE_X);
        final SpringAnimation sy = pressSpring(v, DynamicAnimation.SCALE_Y);
        // never consumes: the button's own touch handling runs as before
        v.setOnTouchListener((view, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                swell(view, sx, sy, view.isEnabled());
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                swell(view, sx, sy, false);
            }
            return false;
        });
    }

    /**
     * The look of a system button on a Button of another class, which stays the same object and keeps its clicks: a
     * dialog's own buttons ({@link LoxyAlert}), the two at the end of a setup page.
     *
     * @param height in dp
     */
    public static void adopt(Button b, int kind, float height) {
        final float d = b.getResources().getDisplayMetrics().density;
        final int h = Math.round(height * d);
        b.setBackground(null);
        b.setStateListAnimator(null);
        b.setElevation(0f);
        b.setTranslationZ(0f);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setMinHeight(h);
        b.setMinimumHeight(h);
        b.setMinWidth(h);
        b.setMinimumWidth(h);
        b.setPadding(Math.round(LoxySizes.PAD * d), 0, Math.round(LoxySizes.PAD * d), 0);
        b.setCompoundDrawables(null, null, null, null);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, LoxySizes.ROW);
        b.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        b.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                if (v.getWidth() > 0 && v.getHeight() > 0) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), v.getHeight() / 2f);
                }
            }
        });
        switch (kind) {
            case KIND_PRIMARY:
                final int accent = themeColor(b.getContext(), android.R.attr.colorAccent, 0xFF0091FF) | 0xFF000000;
                body(b, accent);
                b.setTextColor(LoxyTint.on(accent));
                break;
            case KIND_DESTRUCTIVE:
                body(b, RED);
                b.setTextColor(0xFFFFFFFF);
                break;
            default:
                body(b, 0);
                b.setTextColor(themeColor(b.getContext(), android.R.attr.textColorPrimary, 0xFFFFFFFF));
                break;
        }
        b.setAlpha(b.isEnabled() ? 1f : 0.4f);
    }

    /**
     * 417.4: whether [words] on a button delete, forget, reset or format; it is red then, on every screen of the system.
     * Known by the words alone (the array {@code loxy_red_buttons}, in the phone's language): Android never says so.
     */
    public static boolean destroys(Context c, @Nullable CharSequence words) {
        final int id = c.getResources().getIdentifier("loxy_red_buttons", "array", "android");
        if (id == 0 || words == null) return false;
        final String said = words.toString().trim();
        for (String s : c.getResources().getStringArray(id)) {
            if (s.equalsIgnoreCase(said)) return true;
        }
        return false;
    }

    private static @ColorInt int themeColor(Context c, int attr, @ColorInt int fallback) {
        final TypedArray a = c.obtainStyledAttributes(new int[] {attr});
        try {
            return a.getColor(0, fallback);
        } finally {
            a.recycle();
        }
    }

    /** The icon of a [round] button without the solid circle it was drawn on (SettingsLib's back button). */
    public static void bare(Drawable icon) {
        if (!(icon instanceof LayerDrawable)) return;
        LayerDrawable layers = (LayerDrawable) icon.mutate();
        if (layers.getNumberOfLayers() > 1 && layers.getDrawable(0) instanceof GradientDrawable) {
            ((GradientDrawable) layers.getDrawable(0)).setColor(0);
        }
    }

    private @ColorInt int themeColor(int attr, @ColorInt int fallback) {
        return themeColor(getContext(), attr, fallback);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.4f);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        setPivotX(w / 2f);
        setPivotY(h / 2f);
        invalidateOutline();
    }

    /** The press follows the pressed state (touch and keys alike), on springs. */
    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        boolean pressed = isPressed() && isEnabled();
        if (pressed == mPressedShown) return;
        mPressedShown = pressed;
        swell(this, mScaleX, mScaleY, pressed);
    }

    @Override
    public boolean performClick() {
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        return super.performClick();
    }

    /** One scale spring of the press (k 700, ζ 0.56), interruptible: a new target keeps the velocity. */
    static SpringAnimation pressSpring(View v, DynamicAnimation.ViewProperty p) {
        SpringAnimation a = new SpringAnimation(v, p, 1f);
        a.getSpring().setStiffness(PRESS_STIFFNESS).setDampingRatio(PRESS_DAMPING);
        a.setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE);
        return a;
    }

    /**
     * The press of a system button (LoxyButton and the alert's buttons): pressed, it grows 8.5 % — only as far as the
     * room inside a clipping parent, never cut — and released it springs back past its size before settling. With
     * reduced motion (animators off) there is no swell.
     */
    static void swell(View v, SpringAnimation sx, SpringAnimation sy, boolean pressed) {
        float kx = 1f;
        float ky = 1f;
        boolean animate = Looper.myLooper() != null && ValueAnimator.areAnimatorsEnabled();
        if (pressed && animate) {
            kx = ky = 1f + SWELL;
            if (v.getParent() instanceof ViewGroup && ((ViewGroup) v.getParent()).getClipChildren()) {
                ViewGroup p = (ViewGroup) v.getParent();
                int w = v.getWidth();
                int h = v.getHeight();
                if (w > 0) kx = Math.min(kx, 1f + 2f * Math.min(v.getLeft(), p.getWidth() - v.getRight()) / w);
                if (h > 0) ky = Math.min(ky, 1f + 2f * Math.min(v.getTop(), p.getHeight() - v.getBottom()) / h);
                kx = Math.max(1f, kx);
                ky = Math.max(1f, ky);
            }
        }
        v.setPivotX(v.getWidth() / 2f);
        v.setPivotY(v.getHeight() / 2f);
        if (!animate) {
            if (sx.isRunning()) sx.cancel();
            if (sy.isRunning()) sy.cancel();
            v.setScaleX(1f);
            v.setScaleY(1f);
            return;
        }
        sx.animateToFinalPosition(kx);
        sy.animateToFinalPosition(ky);
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return Button.class.getName();
    }
}
