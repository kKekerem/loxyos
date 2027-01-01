/*
 * Copyright (C) 2014 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License
 */

package com.android.systemui.statusbar.notification.row;

import static com.android.systemui.Flags.lockscreenBlurForNotifications;
import static com.android.systemui.Flags.notificationRowTransparency;
import static com.android.systemui.util.ColorUtilKt.hexColorString;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.UiThread;
import androidx.annotation.VisibleForTesting;

import com.android.internal.graphics.drawable.BackgroundBlurDrawable;
import com.android.internal.util.ContrastColorUtil;
import com.android.systemui.Dumpable;
import com.android.systemui.common.shared.colors.SurfaceEffectColors;
import com.android.systemui.loxy.LoxyAppStyles;
import com.android.systemui.loxy.LoxyMaterials;
import com.android.systemui.loxy.LoxyPrefs;
import com.android.systemui.loxy.notification.LoxyNotifStyle;
import com.android.systemui.res.R;
import com.android.systemui.statusbar.notification.shared.NotificationAddXOnHoverToDismiss;
import com.android.systemui.util.Assert;
import com.android.systemui.util.DrawableDumpKt;
import com.loxy.common.LoxyMaterial;

import java.io.PrintWriter;
import java.util.Arrays;

/**
 * A view that can be used for both the dimmed and normal background of an notification.
 */
public class NotificationBackgroundView extends View implements Dumpable,
        ExpandableNotificationRow.DismissButtonTargetVisibilityListener {

    private final boolean mDontModifyCorners;
    private Drawable mBackground;
    private int mClipTopAmount;
    private int mTopOverlap;
    private int mBottomOverlap;
    private int mClipBottomAmount;
    private int mTintColor;
    @Nullable private Integer mRippleColor;
    private final float[] mCornerRadii = new float[8];
    private final float[] mFocusOverlayCornerRadii = new float[8];
    private float mFocusOverlayStroke = 0;
    private boolean mBottomIsRounded;
    private boolean mBottomAmountClips = true;
    private int mActualHeight = -1;
    private int mActualWidth = -1;
    private boolean mExpandAnimationRunning;
    private int mExpandAnimationWidth = -1;
    private int mExpandAnimationHeight = -1;
    private int mDrawableAlpha = 255;
    private final ColorStateList mLightColoredStatefulColors;
    private final ColorStateList mDarkColoredStatefulColors;
    private int mNormalColor;
    private final int convexR = 9;
    private final int concaveR = 22;
    private BackgroundBlurDrawable mBackgroundBlurDrawable;
    @VisibleForTesting
    protected View.OnAttachStateChangeListener mOnAttachStateChangeListener;

    // True only if the dismiss button is visible.
    private boolean mDrawDismissButtonCutout = false;
    private boolean mOnKeyguard = true;

    // Loxy: material (NOTIF_CARD), per-app accent stripe and glass rim.
    @Nullable private String mLoxyPackage;
    private int mLoxyAccentColor;
    private int mLoxyAppHue;
    /** 382: the card is to be the system's glass, and whether that glass is there now (otherwise a solid body is). */
    private boolean mLoxyGlass;
    private boolean mLoxyGlassShown;
    /** The card and the ones piled behind it, as {@link android.view.View#setLoxyGlassBoxes} takes them. */
    private final float[] mLoxyBoxes = new float[com.android.internal.loxy.LoxyMaterial.MAX_BOXES
            * com.android.internal.loxy.LoxyMaterial.BOX_FLOATS];
    private boolean mLoxyHasTint;
    private final Paint mLoxyAccentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mLoxyPath = new Path();
    private final RectF mLoxyRect = new RectF();

    // Loxy (317.6): the card's own body while a heads-up arrives or leaves; width -1 = as laid out.
    private float mLoxyBodyWidth = -1f;
    private float mLoxyBodyHeight;
    private float mLoxyBodyRadius;
    private float mLoxyBodyBlack;
    private float mLoxyBodyAlpha = 1f;
    private final float[] mLoxyBodyRadii = new float[8];
    private final Paint mLoxyBlackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    // Loxy (340.4a): the cards of a closed group whose lower edges show under this one.
    private int mLoxyPile;
    private float mLoxyPileShown;
    private final Path mLoxyPilePath = new Path();
    private final RectF mLoxyPileRect = new RectF();
    private final Paint mLoxyPilePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public NotificationBackgroundView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mDontModifyCorners = getResources().getBoolean(R.bool.config_clipNotificationsToOutline);
        mLightColoredStatefulColors = getResources().getColorStateList(
                R.color.notification_state_color_light);
        mDarkColoredStatefulColors = getResources().getColorStateList(
                R.color.notification_state_color_dark);
        if (notificationRowTransparency()) {
            mNormalColor = SurfaceEffectColors.surfaceEffect1(getContext());
        } else  {
            mNormalColor = mContext.getColor(
                    com.android.internal.R.color.materialColorSurfaceContainerHigh);
        }
        mFocusOverlayStroke = getResources().getDimension(R.dimen.notification_focus_stroke_width);
        mLoxyAccentPaint.setStyle(Paint.Style.FILL);
    }

    @Override
    public void onTargetVisibilityChanged(boolean targetVisible) {
        if (NotificationAddXOnHoverToDismiss.isUnexpectedlyInLegacyMode()) {
            return;
        }

        if (mDrawDismissButtonCutout != targetVisible) {
            mDrawDismissButtonCutout = targetVisible;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float clipTop = Math.max(mClipTopAmount, mTopOverlap);
        int clipBottomAmount = Math.max(mClipBottomAmount, mBottomOverlap);
        if (clipTop + clipBottomAmount < getActualHeight() || mExpandAnimationRunning
                || hasLoxyBody()) {
            canvas.save();
            if (!mExpandAnimationRunning && !hasLoxyBody()) {
                canvas.clipRect(0, clipTop, getWidth(),
                        getActualHeight() - clipBottomAmount);
                loxyFillGlass(clipTop, getActualHeight() - clipBottomAmount);
            } else {
                loxyFillGlass(0f, 0f);
            }

            if (!NotificationAddXOnHoverToDismiss.isEnabled()) {
                if (mBackgroundBlurDrawable != null) {
                    draw(canvas, mBackgroundBlurDrawable);
                } else {
                    draw(canvas, mBackground);
                }
                loxyDrawDecorations(canvas);
                loxyDrawPile(canvas);
                loxyDrawBlack(canvas);
                canvas.restore();
                return;
            }

            Rect backgroundBounds = null;
            if (mBackground != null || mBackgroundBlurDrawable != null
                    || mDrawDismissButtonCutout) {
                backgroundBounds = calculateBackgroundBounds();
            }

            if (mDrawDismissButtonCutout) {
                canvas.clipPath(calculateDismissButtonCutoutPath(backgroundBounds));
            }
            if (mBackgroundBlurDrawable != null) {
                mBackgroundBlurDrawable.setBounds(backgroundBounds);
                mBackgroundBlurDrawable.draw(canvas);
            } else if (mBackground != null) {
                mBackground.setBounds(backgroundBounds);
                mBackground.draw(canvas);
            }
            loxyDrawDecorations(canvas);
            loxyDrawPile(canvas);
            loxyDrawBlack(canvas);

            canvas.restore();
        } else if (mLoxyGlass) {
            // Loxy: nothing of the card is left to see, its glass goes with it
            setLoxyGlassBoxes(mLoxyBoxes, 0, 0f, 0f);
        }
    }

    private Path calculateDismissButtonCutoutPath(Rect backgroundBounds) {
        // TODO(b/365585705): Adapt to RTL after the UX design is finalized.

        NotificationAddXOnHoverToDismiss.isUnexpectedlyInLegacyMode();

        Path path = new Path();

        final int left = backgroundBounds.left;
        final int right = backgroundBounds.right;
        final int top = backgroundBounds.top;
        final int bottom = backgroundBounds.bottom;

        // Generate the path clockwise from the left-top corner.
        path.moveTo(left, top);
        path.lineTo(right - 2 * convexR - concaveR, top);
        path.quadTo(right - convexR - concaveR, top, right - convexR - concaveR,
                top + convexR);
        path.quadTo(right - convexR - concaveR, top + convexR + concaveR, right - convexR,
                top + convexR + concaveR);
        path.quadTo(right, top + convexR + concaveR, right, top + 2 * convexR + concaveR);
        path.lineTo(right, bottom);
        path.lineTo(left, bottom);
        path.lineTo(left, top);

        return path;
    }

    private Rect calculateBackgroundBounds() {
        NotificationAddXOnHoverToDismiss.isUnexpectedlyInLegacyMode();

        return loxyBounds();
    }

    /** Loxy: where the card is drawn in this view; the glass, the body, the edge and the pile all start from it. */
    private Rect loxyBounds() {
        if (hasLoxyBody()) {
            return loxyBodyBounds();
        }
        int top = 0;
        int bottom = getActualHeight();
        bottom -= loxyBottomInset();
        final boolean alignedToRight = isAlignedToRight();
        final int width = getWidth();
        final int actualWidth = getActualWidth();

        int left = alignedToRight ? width - actualWidth : 0;
        int right = alignedToRight ? width : actualWidth;

        if (mExpandAnimationRunning) {
            // Horizontally center this background view inside of the container
            left = (int) ((width - actualWidth) / 2.0f);
            right = (int) (left + actualWidth);
        }

        return new Rect(left, top, right, bottom);
    }

    /**
     * @return Whether the background view should be right-aligned. This only matters if the
     * actualWidth is different than the full (measured) width. In other words, this is used to
     * define the short-shelf alignment.
     */
    protected boolean isAlignedToRight() {
        return isLayoutRtl();
    }

    private void draw(Canvas canvas, Drawable drawable) {
        NotificationAddXOnHoverToDismiss.assertInLegacyMode();

        if (drawable != null) {
            drawable.setBounds(loxyBounds());
            drawable.draw(canvas);
        }
    }

    @Override
    protected boolean verifyDrawable(Drawable who) {
        return super.verifyDrawable(who) || who == mBackground;
    }

    @Override
    protected void drawableStateChanged() {
        setState(getDrawableState());
    }

    @Override
    public void drawableHotspotChanged(float x, float y) {
        if (mBackground != null) {
            mBackground.setHotspot(x, y);
        }
    }

    /**
     * Update the view on whether the device is currently on the keyguard.
     */
    public void setOnKeyguard(boolean onKeyguard) {
        if (onKeyguard == mOnKeyguard) {
            return;
        }

        // TODO: (b/445495701) - Determine why this value is opposite of expected, then use in #draw
        // to restrict the blurred background to the keyguard only.
        mOnKeyguard = onKeyguard;
    }

    /**
     * Stateful colors are colors that will overlay on the notification original color when one of
     * hover states, pressed states or other similar states is activated.
     */
    private void setStatefulColors() {
        Drawable statefulLayer = getStatefulBackgroundLayer();
        if (statefulLayer == null) {
            return;
        }
        if (mTintColor != mNormalColor) {
            ColorStateList newColor = ContrastColorUtil.isColorDark(mTintColor)
                    ? mDarkColoredStatefulColors : mLightColoredStatefulColors;
            ((GradientDrawable) statefulLayer.mutate()).setColor(newColor);
        }
    }

    /**
     * Sets a background drawable. As we need to change our bounds independently of layout, we need
     * the notion of a background independently of the regular View background..
     */
    public void setCustomBackground(Drawable background) {
        if (mBackground != null) {
            mBackground.setCallback(null);
            unscheduleDrawable(mBackground);
        }
        mBackground = background;
        mRippleColor = null;
        mBackground.mutate();
        if (mBackground != null) {
            mBackground.setCallback(this);
            setTint(mTintColor);
            loxyApplyAlpha();
        }
        if (mBackground instanceof RippleDrawable) {
            ((RippleDrawable) mBackground).setForceSoftware(true);
        }
        updateBackgroundRadii();
        invalidate();
    }

    public void setCustomBackground(int drawableResId) {
        final Drawable d = mContext.getDrawable(drawableResId);
        setCustomBackground(d);
    }

    /**
     * Update whether this view should allow a blurred background or not.
     *
     * @param enabled - If true, queues creation of a {BackgroundBlurDrawable}. If false, removes
     *     any reference to a blurred drawable.
     */
    @UiThread
    public void setBlurBackgroundEnabled(boolean enabled) {
        if (!lockscreenBlurForNotifications()) {
            return;
        }
        Assert.isMainThread();

        if (enabled && mBackgroundBlurDrawable == null) {
            if (mOnAttachStateChangeListener != null) {
                removeOnAttachStateChangeListener(mOnAttachStateChangeListener);
            }
            mOnAttachStateChangeListener =
                    new OnAttachStateChangeListener() {
                        @Override
                        public void onViewAttachedToWindow(View view) {
                            if (mBackgroundBlurDrawable == null) {
                                mBackgroundBlurDrawable =
                                        view.getViewRootImpl().createBackgroundBlurDrawable();
                                mBackgroundBlurDrawable.setBlurRadius(
                                        getResources().getDimensionPixelSize(
                                                R.dimen.notification_background_blur_radius));
                                mBackgroundBlurDrawable.setXfermode(null);
                                mBackgroundBlurDrawable.setCallback(
                                        NotificationBackgroundView.this);
                                mBackgroundBlurDrawable.setColor(mNormalColor);

                                updateBackgroundRadii();
                                invalidate();
                            }
                            NotificationBackgroundView.this.removeOnAttachStateChangeListener(this);
                            mOnAttachStateChangeListener = null;
                        }

                        @Override
                        public void onViewDetachedFromWindow(View view) {}
                    };
            addOnAttachStateChangeListener(mOnAttachStateChangeListener);

            if (isAttachedToWindow()) {
                mOnAttachStateChangeListener.onViewAttachedToWindow(this);
            }
        } else if (!enabled) {
            if (mOnAttachStateChangeListener != null) {
                removeOnAttachStateChangeListener(mOnAttachStateChangeListener);
                mOnAttachStateChangeListener = null;
            }
            if (mBackgroundBlurDrawable != null) {
                mBackgroundBlurDrawable.setCallback(null);
            }
            mBackgroundBlurDrawable = null;
        }
    }

    public Drawable getBaseBackgroundLayer() {
        return ((LayerDrawable) mBackground).getDrawable(0);
    }

    private Drawable getStatefulBackgroundLayer() {
        return ((LayerDrawable) mBackground).getDrawable(1);
    }

    public void setTint(int tintColor) {
        Drawable baseLayer = getBaseBackgroundLayer();
        // Loxy: NOTIF_CARD material only changes the alpha of the card colour.
        final int cardColor = loxyCardColor(tintColor);
        if (notificationRowTransparency()) {
            ((GradientDrawable) baseLayer.mutate()).setColor(cardColor);
        } else {
            baseLayer.mutate().setTintMode(PorterDuff.Mode.SRC_ATOP);
            baseLayer.setTint(cardColor);
        }
        if (mBackgroundBlurDrawable != null) {
            mBackgroundBlurDrawable.setColor(cardColor);
        }
        mLoxyHasTint = true;
        mTintColor = tintColor;
        loxyUpdateGlass();
        setStatefulColors();
        invalidate();
    }

    public void setActualHeight(int actualHeight) {
        if (mExpandAnimationRunning) {
            return;
        }
        mActualHeight = actualHeight;
        invalidate();
    }

    private int getActualHeight() {
        if (mExpandAnimationRunning && mExpandAnimationHeight > -1) {
            return mExpandAnimationHeight;
        } else if (mActualHeight > -1) {
            return mActualHeight;
        }
        return getHeight();
    }

    public void setActualWidth(int actualWidth) {
        mActualWidth = actualWidth;
    }

    private int getActualWidth() {
        if (mExpandAnimationRunning && mExpandAnimationWidth > -1) {
            return mExpandAnimationWidth;
        } else if (mActualWidth > -1) {
            return mActualWidth;
        }
        return getWidth();
    }

    public void setClipTopAmount(int clipTopAmount) {
        mClipTopAmount = clipTopAmount;
        invalidate();
    }

    /**
     * Sets the overlap on the top of the view with other views. As a result we should clip the
     * background and content such that no overlap is visible anymore.
     * This is related to setClipTopAmount, however it is a separate way to clip which is usually
     * then combined with the clipTopAmount to take the maximum.
     */
    public void setTopOverlap(int topOverlap) {
        mTopOverlap = topOverlap;
        invalidate();
    }

    /**
     * Sets the overlap on the bottom of the view with other views. As a result we should clip the
     * background and content such that no overlap is visible anymore.
     * This is related to setClipBottomAmount, however it is a separate way to clip which is usually
     * then combined with the clipBottomAmount to take the maximum.
     */
    public void setBottomOverlap(int bottomOverlap) {
        mBottomOverlap = bottomOverlap;
        invalidate();
    }

    public void setClipBottomAmount(int clipBottomAmount) {
        mClipBottomAmount = clipBottomAmount;
        invalidate();
    }

    @Override
    public boolean hasOverlappingRendering() {

        // Prevents this view from creating a layer when alpha is animating.
        return false;
    }

    public void setState(int[] drawableState) {
        if (mBackground != null && mBackground.isStateful()) {
            mBackground.setState(drawableState);
        }
    }

    public void setRippleColor(int color) {
        if (mBackground instanceof RippleDrawable) {
            RippleDrawable ripple = (RippleDrawable) mBackground;
            ripple.setColor(ColorStateList.valueOf(color));
            mRippleColor = color;
        } else {
            mRippleColor = null;
        }
    }

    public void setDrawableAlpha(int drawableAlpha) {
        mDrawableAlpha = drawableAlpha;
        if (mExpandAnimationRunning) {
            return;
        }
        loxyApplyAlpha();
        invalidate();
    }

    /**
     * Sets the current top and bottom radius for this background.
     */
    public void setRadius(float topRoundness, float bottomRoundness) {
        if (topRoundness == mCornerRadii[0] && bottomRoundness == mCornerRadii[4]) {
            return;
        }
        mBottomIsRounded = bottomRoundness != 0.0f;
        mCornerRadii[0] = topRoundness;
        mCornerRadii[1] = topRoundness;
        mCornerRadii[2] = topRoundness;
        mCornerRadii[3] = topRoundness;
        mCornerRadii[4] = bottomRoundness;
        mCornerRadii[5] = bottomRoundness;
        mCornerRadii[6] = bottomRoundness;
        mCornerRadii[7] = bottomRoundness;
        updateBackgroundRadii();
    }

    public void setBottomAmountClips(boolean clips) {
        if (clips != mBottomAmountClips) {
            mBottomAmountClips = clips;
            invalidate();
        }
    }

    @VisibleForTesting
    protected boolean isBlurEnabled() {
        return mBackgroundBlurDrawable != null;
    }

    private void updateBackgroundRadii() {
        final float[] radii = loxyRadii();
        // Loxy (11 Nov): the backdrop blur is drawn by SurfaceFlinger and is not clipped by the
        // row outline, so it needs the radii even when the row clips to its outline
        // (config_clipNotificationsToOutline); without them a square blurred rectangle showed
        // around every rounded card.
        if (mBackgroundBlurDrawable != null) {
            mBackgroundBlurDrawable.setCornerRadius(radii[0], radii[1], radii[2], radii[3],
                    radii[4], radii[5], radii[6], radii[7]);
        }
        if (mDontModifyCorners) {
            return;
        }
        if (mBackground instanceof LayerDrawable layerDrawable) {
            int numberOfLayers = layerDrawable.getNumberOfLayers();
            for (int i = 0; i < numberOfLayers; i++) {
                GradientDrawable gradientDrawable = (GradientDrawable) layerDrawable.getDrawable(i);
                gradientDrawable.setCornerRadii(radii);
            }
            updateFocusOverlayRadii(layerDrawable);
        }
    }

    private void updateFocusOverlayRadii(LayerDrawable background) {
        GradientDrawable overlay =
                (GradientDrawable) background.findDrawableByLayerId(
                        R.id.notification_focus_overlay);
        if (overlay == null) {
            return;
        }
        for (int i = 0; i < mCornerRadii.length; i++) {
            // in theory subtracting mFocusOverlayStroke/2 should be enough but notification
            // background is still peeking a bit from below - probably due to antialiasing or
            // overlay uneven scaling. So let's subtract full mFocusOverlayStroke to make sure the
            // radius is a bit smaller and covers background corners fully
            mFocusOverlayCornerRadii[i] = Math.max(0, mCornerRadii[i] - mFocusOverlayStroke);
        }
        overlay.setCornerRadii(mFocusOverlayCornerRadii);
    }

    /** Set the current expand animation size. */
    public void setExpandAnimationSize(int width, int height) {
        mExpandAnimationHeight = height;
        mExpandAnimationWidth = width;
        invalidate();
    }

    public void setExpandAnimationRunning(boolean running) {
        mExpandAnimationRunning = running;
        if (mBackground instanceof LayerDrawable) {
            GradientDrawable gradientDrawable =
                    (GradientDrawable) ((LayerDrawable) mBackground).getDrawable(0);
            // Speed optimization: disable AA if transfer mode is not SRC_OVER. AA is not easy to
            // spot during animation anyways.
            gradientDrawable.setAntiAlias(!running);
        }
        if (!mExpandAnimationRunning) {
            setDrawableAlpha(mDrawableAlpha);
        }
        invalidate();
    }

    /** Loxy: the package whose APP_STYLES accent colour (if any) is drawn on this card. */
    public void setLoxyPackage(@Nullable String packageName, int userId, int notificationColor) {
        mLoxyPackage = packageName;
        mLoxyAppHue = 0;
        loxyRefresh();
        com.android.systemui.loxy.notification.LoxyAppHue.of(getContext(), packageName, userId, notificationColor,
                hue -> {
                    if (java.util.Objects.equals(packageName, mLoxyPackage)) {
                        mLoxyAppHue = hue;
                        loxyHue();
                    }
                });
    }

    /** Loxy (404.2): the colour inside the glass: the app's own ground, the one the user gave the app, or its icon's. */
    private void loxyHue() {
        setLoxyGlassTint(loxyColourful(mTintColor) ? mTintColor | 0xFF000000 : 0);
        setLoxyGlassAppHue(mLoxyAccentColor != 0 ? mLoxyAccentColor : mLoxyAppHue, mLoxyAccentColor != 0);
    }

    /** Loxy: re-reads material, accent and glass settings and redraws. */
    public void loxyRefresh() {
        mLoxyAccentColor = LoxyAppStyles.accentColor(mLoxyPackage);
        if (mLoxyHasTint && mBackground instanceof LayerDrawable) {
            setTint(mTintColor);
        }
        loxyUpdateGlass();
        invalidate();
    }

    /** Loxy (15 Dec, 215e): the card is the system material of the place "bildirim" (Sıvı cam settings). */
    private static final String LOXY_PLACE = "bildirim";

    /** Loxy: the app gave the card a colour of its own; the glass carries it inside. */
    private static boolean loxyColourful(int color) {
        float[] hsl = new float[3];
        com.android.internal.graphics.ColorUtils.colorToHSL(color, hsl);
        return hsl[1] > 0.15f && hsl[2] > 0.08f && hsl[2] < 0.92f;
    }

    private int loxyCardColor(int tintColor) {
        // 0 means "no tint" for AOSP (tint optimisation); never turn it into a colour.
        if (tintColor == 0 || loxyColourful(tintColor)
                || !com.android.internal.loxy.LoxyMaterial.Surface.isGlass(getContext(), LOXY_PLACE)) {
            return tintColor;
        }
        if (lockscreenBlurForNotifications()) {
            // AOSP's own blur carries the card in this configuration: the glass veil over it
            return com.android.internal.loxy.LoxyMaterial.Surface.tint(getContext(), LOXY_PLACE);
        }
        // seen only while there is no glass (a device or a moment without it): an opaque card, never black glass
        boolean night = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        return night ? 0xF0242427 : 0xF0F2F2F7;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        loxyUpdateGlass();
    }

    /**
     * Loxy (382): the card is the system's glass object itself (bending, blur of the chosen kind, edge strip), not a
     * veil over a blurred region. Its shape are the boxes {@link #loxyFillGlass} gives while the card is drawn.
     */
    private void loxyUpdateGlass() {
        final boolean want = !lockscreenBlurForNotifications() && LoxyMaterials.deviceSupportsBlur()
                && com.android.internal.loxy.LoxyMaterial.Surface.isGlass(getContext(), LOXY_PLACE);
        loxyHue();
        if (want == mLoxyGlass) {
            return;
        }
        mLoxyGlass = want;
        if (want) {
            // boxes first: the view's outline is never its shape
            setLoxyGlassBoxes(mLoxyBoxes, 0, 0f, 0f);
            setLoxyGlassPlace(LOXY_PLACE);
        } else {
            setLoxyGlassPlace(null);
            setLoxyGlassBoxes(null, 0, 0f, 0f);
            loxyGlassShown(false);
        }
        invalidate();
    }

    private void loxyGlassShown(boolean shown) {
        if (shown != mLoxyGlassShown) {
            mLoxyGlassShown = shown;
            loxyApplyAlpha();
        }
    }

    /** Loxy: the card and the ones behind it, as they are drawn now, become the boxes of its glass. */
    private void loxyFillGlass(float clipTop, float clipBottom) {
        if (!mLoxyGlass) {
            return;
        }
        final Rect b = loxyBounds();
        final float[] radii = loxyRadii();
        final float alpha = loxyAlpha() / 255f;
        loxyBox(mLoxyBoxes, 0, b.left, b.top, b.right, b.bottom, radii[0], radii[4], alpha);
        int n = 1;
        if (loxyHasPile()) {
            for (int i = 0; i < mLoxyPile && n < com.android.internal.loxy.LoxyMaterial.MAX_BOXES; i++) {
                final float radius = loxyPileBox(b, i);
                loxyBox(mLoxyBoxes, n++, mLoxyPileRect.left, mLoxyPileRect.top, mLoxyPileRect.right,
                        mLoxyPileRect.bottom, radius, radius, alpha * loxyPileAlpha(i));
            }
        }
        // a hole for the pointer's dismiss button cannot be cut into it: a solid body for that while
        loxyGlassShown(setLoxyGlassBoxes(mLoxyBoxes, mDrawDismissButtonCutout ? 0 : n, clipTop, clipBottom)
                && !mDrawDismissButtonCutout);
    }

    /** Loxy: one box of {@link android.view.View#setLoxyGlassBoxes}. */
    protected static void loxyBox(float[] out, int i, float left, float top, float right, float bottom,
            float topRadius, float bottomRadius, float opacity) {
        final int at = i * com.android.internal.loxy.LoxyMaterial.BOX_FLOATS;
        out[at] = left;
        out[at + 1] = top;
        out[at + 2] = right;
        out[at + 3] = bottom;
        out[at + 4] = topRadius;
        out[at + 5] = bottomRadius;
        out[at + 6] = opacity;
    }

    /** Loxy (item 285): glass in boxes of the subclass's own (the shelf); false = it draws solid bodies. */
    protected final boolean loxyGlassBoxes(float[] boxes, int count) {
        final boolean shown = mLoxyGlass && setLoxyGlassBoxes(boxes, count, 0f, 0f);
        loxyGlassShown(shown);
        return shown;
    }

    /** Loxy: the colour of this card where it is not glass. */
    protected final int loxyPieceColor() {
        return loxyCardColor(mTintColor != 0 ? mTintColor : mNormalColor);
    }

    /** Loxy: the thin lit edge of a solid body (glass has its own from the system). */
    protected final void loxyEdgePiece(Canvas canvas, RectF bounds, float radius, int alpha) {
        com.android.internal.loxy.LoxyEdge.draw(canvas, getContext(), bounds, radius, loxyPieceColor(), alpha / 255f);
    }

    /**
     * Loxy (340.4a): [behind] cards of the same app lie under this one; [shown] 1 = their edges stand out under it,
     * 0 = they are all the way behind it.
     */
    public void setLoxyPile(int behind, float shown) {
        final float s = behind > 0 ? shown : 0f;
        if (mLoxyPile == behind && mLoxyPileShown == s) {
            return;
        }
        mLoxyPile = behind;
        mLoxyPileShown = s;
        invalidate();
    }

    /** Loxy: the height the edges of the cards behind take now. */
    private float loxyPileRoom() {
        return mLoxyPile * mLoxyPileShown * LoxyNotifStyle.pileStep(getResources());
    }

    /** What the card's own lower edge stays above the view's: what is cut off, or the cards behind. */
    private int loxyBottomInset() {
        if (mExpandAnimationRunning) {
            return 0;
        }
        final int cut = mBottomIsRounded && mBottomAmountClips
                ? Math.max(mClipBottomAmount, mBottomOverlap) : 0;
        return Math.max(cut, Math.round(loxyPileRoom()));
    }

    private boolean loxyHasPile() {
        return mLoxyPile > 0 && mLoxyPileShown > 0.01f && !mExpandAnimationRunning;
    }

    /** Loxy: the [i]th card behind the card at [b], into {@link #mLoxyPileRect}; its corner radius. */
    private float loxyPileBox(Rect b, int i) {
        final float side = LoxyNotifStyle.pileSide(getResources()) * (i + 1);
        final float radius = Math.min(Math.max(mCornerRadii[4], mCornerRadii[0]), b.height() / 2f);
        final float bottom = b.bottom + LoxyNotifStyle.pileStep(getResources()) * mLoxyPileShown * (i + 1);
        mLoxyPileRect.set(b.left + side, bottom - 2f * radius, b.right - side, bottom);
        return radius;
    }

    /** Loxy: the same material, a little paler each time. */
    private float loxyPileAlpha(int i) {
        return mLoxyPileShown * (i == 0 ? 0.85f : 0.65f);
    }

    /**
     * Loxy: the cards behind as solid bodies, from the nearest to the farthest, each only outside the card before it.
     * While the card is glass they are boxes of the same glass ({@link #loxyFillGlass}).
     */
    private void loxyDrawPile(Canvas canvas) {
        if (mLoxyGlassShown || !loxyHasPile()) {
            return;
        }
        final Rect b = loxyBounds();
        if (b.isEmpty()) {
            return;
        }
        canvas.save();
        mLoxyPilePath.reset();
        mLoxyPileRect.set(b);
        mLoxyPilePath.addRoundRect(mLoxyPileRect, loxyRadii(), Path.Direction.CW);
        final int color = loxyPieceColor();
        for (int i = 0; i < mLoxyPile; i++) {
            canvas.clipOutPath(mLoxyPilePath);
            final float radius = loxyPileBox(b, i);
            mLoxyPilePath.reset();
            mLoxyPilePath.addRoundRect(mLoxyPileRect, radius, radius, Path.Direction.CW);
            final int alpha = Math.round(loxyAlpha() * loxyPileAlpha(i));
            mLoxyPilePaint.setColor(color);
            mLoxyPilePaint.setAlpha(Math.round(Color.alpha(color) * alpha / 255f));
            canvas.drawPath(mLoxyPilePath, mLoxyPilePaint);
            loxyEdgePiece(canvas, mLoxyPileRect, radius, alpha);
        }
        canvas.restore();
    }

    /** Loxy: per-app accent stripe and the thin edge of a solid card, drawn inside the clip. */
    private void loxyDrawDecorations(Canvas canvas) {
        // glass has the colour inside
        final boolean accent = mLoxyAccentColor != 0 && !mLoxyGlassShown;
        if (mLoxyGlassShown) {
            return;
        }
        final Rect b = loxyBounds();
        if (b.isEmpty()) {
            return;
        }
        mLoxyRect.set(b);
        mLoxyPath.reset();
        mLoxyPath.addRoundRect(mLoxyRect, loxyRadii(), Path.Direction.CW);
        if (accent) {
            final float stripe = LoxyNotifStyle.accentStripeWidth(getResources());
            canvas.save();
            canvas.clipPath(mLoxyPath);
            mLoxyAccentPaint.setColor(mLoxyAccentColor | 0xFF000000);
            mLoxyAccentPaint.setAlpha(loxyAlpha());
            if (isLayoutRtl()) {
                canvas.drawRect(mLoxyRect.right - stripe, mLoxyRect.top, mLoxyRect.right,
                        mLoxyRect.bottom, mLoxyAccentPaint);
            } else {
                canvas.drawRect(mLoxyRect.left, mLoxyRect.top, mLoxyRect.left + stripe,
                        mLoxyRect.bottom, mLoxyAccentPaint);
            }
            canvas.restore();
        }
        if (!mLoxyGlassShown) {
            loxyEdgePiece(canvas, mLoxyRect,
                    hasLoxyBody() ? mLoxyBodyRadius : Math.max(mCornerRadii[0], mCornerRadii[4]), loxyAlpha());
        }
    }

    /**
     * Loxy (317.6): the card as a body of its own size around the view's top middle while a heads-up arrives or
     * leaves. [black] 1 = as black as the camera it comes out of, 0 = the card's own material.
     */
    public void setLoxyBody(float width, float height, float radius, float black, float alpha) {
        final boolean round = !hasLoxyBody() || mLoxyBodyRadius != radius;
        final boolean strength = !hasLoxyBody() || mLoxyBodyAlpha != alpha;
        mLoxyBodyWidth = Math.max(1f, width);
        mLoxyBodyHeight = Math.max(1f, height);
        mLoxyBodyRadius = radius;
        mLoxyBodyBlack = black;
        mLoxyBodyAlpha = alpha;
        if (round) {
            Arrays.fill(mLoxyBodyRadii, radius);
            updateBackgroundRadii();
        }
        if (strength) {
            loxyApplyAlpha();
        }
        invalidate();
    }

    /** Loxy: back to the card as it is laid out. */
    public void clearLoxyBody() {
        if (!hasLoxyBody()) {
            return;
        }
        mLoxyBodyWidth = -1f;
        mLoxyBodyBlack = 0f;
        mLoxyBodyAlpha = 1f;
        updateBackgroundRadii();
        loxyApplyAlpha();
        invalidate();
    }

    private boolean hasLoxyBody() {
        return mLoxyBodyWidth >= 0f;
    }

    private Rect loxyBodyBounds() {
        final int left = Math.round((getWidth() - mLoxyBodyWidth) / 2f);
        // the cards behind come out only from under a card that is nearly as wide as it will be
        final float grown = getWidth() > 0
                ? Math.max(0f, Math.min(1f, (mLoxyBodyWidth / getWidth() - 0.8f) / 0.2f)) : 0f;
        return new Rect(left, 0, left + Math.round(mLoxyBodyWidth),
                Math.max(1, Math.round(mLoxyBodyHeight - loxyPileRoom() * grown)));
    }

    private float[] loxyRadii() {
        return hasLoxyBody() ? mLoxyBodyRadii : mCornerRadii;
    }

    private int loxyAlpha() {
        return Math.round(mDrawableAlpha * mLoxyBodyAlpha);
    }

    private void loxyApplyAlpha() {
        if (mBackground != null) {
            mBackground.setAlpha(loxyAlpha());
            if (mLoxyGlassShown && mBackground instanceof LayerDrawable) {
                // the glass is the body; the layers over it still show the touch
                getBaseBackgroundLayer().setAlpha(0);
            }
        }
        if (mBackgroundBlurDrawable != null) {
            mBackgroundBlurDrawable.setAlpha(loxyAlpha());
        }
    }

    private void loxyDrawBlack(Canvas canvas) {
        if (!hasLoxyBody() || mLoxyBodyBlack <= 0f) {
            return;
        }
        mLoxyRect.set(loxyBodyBounds());
        mLoxyBlackPaint.setColor(0xFF000000);
        mLoxyBlackPaint.setAlpha(Math.round(255f * mLoxyBodyBlack * mLoxyBodyAlpha));
        canvas.drawRoundRect(mLoxyRect, mLoxyBodyRadius, mLoxyBodyRadius, mLoxyBlackPaint);
    }

    @Override
    public void dump(PrintWriter pw, @NonNull String[] args) {
        pw.println("mDontModifyCorners: " + mDontModifyCorners);
        pw.println("mClipTopAmount: " + mClipTopAmount);
        pw.println("mClipBottomAmount: " + mClipBottomAmount);
        pw.println("mTopOverlap: " + mTopOverlap);
        pw.println("mBottomOverlap: " + mBottomOverlap);
        pw.println("mCornerRadii: " + Arrays.toString(mCornerRadii));
        pw.println("mBottomIsRounded: " + mBottomIsRounded);
        pw.println("mBottomAmountClips: " + mBottomAmountClips);
        pw.println("mActualWidth: " + mActualWidth);
        pw.println("mActualHeight: " + mActualHeight);
        pw.println("mTintColor: " + hexColorString(mTintColor));
        pw.println("mRippleColor: " + hexColorString(mRippleColor));
        pw.println("mBackground: " + DrawableDumpKt.dumpToString(mBackground));
        pw.println("mBackgroundBlurDrawable: "
                + DrawableDumpKt.dumpToString(mBackgroundBlurDrawable));
    }

    /** create a concise dump of this view's colors */
    public String toDumpString() {
        return "<NotificationBackgroundView"
                + " tintColor=" + hexColorString(mTintColor)
                + " rippleColor=" + hexColorString(mRippleColor)
                + " bgColor=" + DrawableDumpKt.getSolidColor(mBackground)
                + " blurEnabled=" + (mBackgroundBlurDrawable != null)
                + " loxyGlass=" + mLoxyGlassShown
                + ">";

    }
}
