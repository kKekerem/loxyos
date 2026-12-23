/*
 * Copyright (C) 2011 The Android Open Source Project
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
 * limitations under the License.
 */

package com.android.launcher3;

import static android.view.View.MeasureSpec.makeMeasureSpec;

import static com.android.launcher3.LauncherAnimUtils.VIEW_TRANSLATE_X;
import static com.android.launcher3.util.MultiTranslateDelegate.INDEX_BUBBLE_ADJUSTMENT_ANIM;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewDebug;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import androidx.annotation.IntDef;
import androidx.annotation.Nullable;

import com.android.launcher3.ShortcutAndWidgetContainer.TranslationProvider;
import com.android.launcher3.celllayout.CellLayoutLayoutParams;
import com.android.launcher3.dagger.LauncherComponentProvider;
import com.android.launcher3.dragndrop.SystemDragItemInfo;
import com.android.launcher3.homescreenfiles.HomeScreenFilesUtilsKt;
import com.android.launcher3.loxy.LoxyDrawerButton;
import com.android.launcher3.loxy.LoxyGlassPainter;
import com.android.launcher3.loxy.LoxyLauncherSettings;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.LauncherAppWidgetInfo;
import com.android.launcher3.util.HorizontalInsettableView;
import com.android.launcher3.util.LauncherBindableItemsContainer.ItemOperator;
import com.android.launcher3.util.MultiPropertyFactory;
import com.android.launcher3.util.MultiPropertyFactory.MultiProperty;
import com.android.launcher3.util.MultiTranslateDelegate;
import com.android.launcher3.util.MultiValueAlpha;
import com.android.launcher3.views.ActivityContext;
import com.android.launcher3.widget.PendingAddWidgetInfo;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxyMaterial;

import java.io.PrintWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * View class that represents the bottom row of the home screen.
 */
public class Hotseat extends CellLayout implements Insettable {

    public static final int ALPHA_CHANNEL_TASKBAR_ALIGNMENT = 0;
    public static final int ALPHA_CHANNEL_PREVIEW_RENDERER = 1;
    public static final int ALPHA_CHANNEL_TASKBAR_STASH = 2;
    public static final int ALPHA_CHANNEL_ASSISTANT_VISIBILITY = 3;
    // Loxy: hides the QSB when loxy_home_search is 0.
    public static final int ALPHA_CHANNEL_LOXY_SEARCH = 4;
    public static final int ALPHA_CHANNEL_CHANNELS_COUNT = 5;

    @Retention(RetentionPolicy.RUNTIME)
    @IntDef({ALPHA_CHANNEL_TASKBAR_ALIGNMENT, ALPHA_CHANNEL_PREVIEW_RENDERER,
            ALPHA_CHANNEL_TASKBAR_STASH, ALPHA_CHANNEL_ASSISTANT_VISIBILITY,
            ALPHA_CHANNEL_LOXY_SEARCH})
    public @interface HotseatQsbAlphaId {
    }

    public static final int ICONS_TRANSLATION_X_NAV_BAR_ALIGNMENT = 0;
    public static final int ICONS_TRANSLATION_X_CHANNELS_COUNT = 1;

    @Retention(RetentionPolicy.RUNTIME)
    @IntDef({ICONS_TRANSLATION_X_NAV_BAR_ALIGNMENT})
    public @interface IconsTranslationX {
    }

    // Ratio of empty space, qsb should take up to appear visually centered.
    public static final float QSB_CENTER_FACTOR = .325f;
    private static final int BUBBLE_BAR_ADJUSTMENT_ANIMATION_DURATION_MS = 250;

    @ViewDebug.ExportedProperty(category = "launcher")
    private boolean mHasVerticalHotseat;
    private Workspace<?> mWorkspace;
    private boolean mSendTouchToWorkspace;
    private final MultiValueAlpha mIconsAlphaChannels;
    private final MultiValueAlpha mQsbAlphaChannels;

    private @Nullable MultiProperty mQsbTranslationX;

    private final MultiPropertyFactory mIconsTranslationXFactory;

    private final View mQsb;

    // Loxy: floating squircle dock capsule (loxy_material_dock) and home search toggle.
    private final LoxyLauncherSettings mLoxySettings;
    private final LoxyGlassPainter mLoxyDockPainter;
    private final RectF mLoxyDockRect = new RectF();
    private final float mLoxyDockPadH;
    private final float mLoxyDockPadV;
    @Nullable private Drawable mLoxyDockBlur;
    private int mLoxyDockBlurRadius = -1;
    private boolean mLoxyDockBlurEdge;
    private final LoxyDrawerButton mLoxyDrawerButton;
    // Loxy (item 215e, 16 Dec): the dock as SYSTEM glass, the "dock" place of Loxy UI > Malzemeler > Sıvı cam. A
    // plain view under the icons whose outline is the dock pill; the framework draws the glass (what lies behind,
    // the lens, the tint) and the edge strip. Systems without the glass flag keep the drawn dock below.
    private final View mLoxyDockGlass;
    private final RectF mLoxyDockGlassRect = new RectF();
    private float mLoxyDockGlassRadius = -1f;
    private boolean mLoxyDockSystemGlass;
    // Loxy: the drawer button follows the icons' state alpha (all apps, overview...).
    private final ViewTreeObserver.OnPreDrawListener mLoxyButtonAlphaSync = () -> {
        syncLoxyDrawerButtonAlpha();
        return true;
    };
    @Nullable private Rect mLoxyLastInsets;
    private final LoxyLauncherSettings.Listener mLoxyListener = key -> {
        if (LoxyKeys.HOME_SEARCH.equals(key)) {
            updateLoxyQsbVisibility();
        }
        if (LoxyKeys.DRAWER_BUTTON.equals(key) && mLoxyLastInsets != null) {
            // Re-applies the dock padding with / without the drawer button space.
            setInsets(new Rect(mLoxyLastInsets));
        }
        updateLoxyDock();
        invalidate();
    };

    public Hotseat(Context context) {
        this(context, null);
    }

    public Hotseat(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public Hotseat(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        mQsb = LauncherComponentProvider.get(context).getQsbWidgetFactory().createView(this);

        addView(mQsb);
        mIconsAlphaChannels = new MultiValueAlpha(getShortcutsAndWidgets(),
                ALPHA_CHANNEL_CHANNELS_COUNT);
        mIconsAlphaChannels.setUpdateVisibility(true);
        if (mQsb instanceof Reorderable qsbReorderable) {
            mQsbTranslationX = qsbReorderable.getTranslateDelegate()
                    .getTranslationX(MultiTranslateDelegate.INDEX_NAV_BAR_ANIM);
        }
        mIconsTranslationXFactory = new MultiPropertyFactory<>(getShortcutsAndWidgets(),
                VIEW_TRANSLATE_X, ICONS_TRANSLATION_X_CHANNELS_COUNT, Float::sum);
        mQsbAlphaChannels = new MultiValueAlpha(mQsb, ALPHA_CHANNEL_CHANNELS_COUNT);
        mQsbAlphaChannels.setUpdateVisibility(true);

        float density = getResources().getDisplayMetrics().density;
        mLoxySettings = LoxyLauncherSettings.get(context);
        mLoxyDockPainter = new LoxyGlassPainter(density);
        mLoxyDockPadH = 6 * density;
        mLoxyDockPadV = 8 * density;
        mLoxyDockGlass = new View(context);
        mLoxyDockGlass.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        mLoxyDockGlass.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                // never empty or square: the framework would put its own shape in place for good
                if (mLoxyDockGlassRect.isEmpty() || mLoxyDockGlassRadius <= 0f) {
                    o.setRoundRect(0, 0, Math.max(1, v.getWidth()), Math.max(1, v.getHeight()),
                            Math.max(1f, Math.min(v.getWidth(), v.getHeight()) / 2f));
                    return;
                }
                o.setRoundRect(Math.round(mLoxyDockGlassRect.left), Math.round(mLoxyDockGlassRect.top),
                        Math.round(mLoxyDockGlassRect.right), Math.round(mLoxyDockGlassRect.bottom),
                        mLoxyDockGlassRadius);
            }
        });
        mLoxyDockGlass.setVisibility(View.GONE);
        addView(mLoxyDockGlass, 0);
        updateLoxyDock();

        // Loxy: app drawer button at the end of the dock (loxy_drawer_button, default on).
        mLoxyDrawerButton = new LoxyDrawerButton(context);
        addView(mLoxyDrawerButton);
        mLoxyDrawerButton.setVisibility(View.GONE);
    }

    private void syncLoxyDrawerButtonAlpha() {
        View icons = getShortcutsAndWidgets();
        float alpha = icons.getVisibility() == View.VISIBLE ? icons.getAlpha() : 0f;
        if (mLoxyDrawerButton != null && mLoxyDrawerButton.getAlpha() != alpha) {
            mLoxyDrawerButton.setAlpha(alpha);
        }
    }

    /** Loxy: true when the dock shows the drawer button (phones, horizontal dock only). */
    private boolean shouldShowLoxyDrawerButton() {
        if (mHasVerticalHotseat || !mLoxySettings.isDrawerButtonEnabled()) {
            return false;
        }
        DeviceProfile dp = mActivity.getDeviceProfile();
        return !dp.isVerticalBarLayout()
                && !dp.getHotseatProfile().isQsbInline()
                && !dp.getDeviceProperties().getTaskbarConfiguration().isTaskbarPresent();
    }

    /** Loxy: horizontal space reserved at the end of the dock for the drawer button. */
    private int getLoxyDrawerButtonSpace() {
        DeviceProfile dp = mActivity.getDeviceProfile();
        return dp.getWorkspaceProfile().getIconSizePx()
                + Math.max(dp.getHotseatProfile().getBorderSpace(), Math.round(mLoxyDockPadH));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mLoxySettings.addListener(mLoxyListener);
        updateLoxyDock();
        getViewTreeObserver().addOnPreDrawListener(mLoxyButtonAlphaSync);
    }

    @Override
    protected void onDetachedFromWindow() {
        mLoxySettings.removeListener(mLoxyListener);
        getViewTreeObserver().removeOnPreDrawListener(mLoxyButtonAlphaSync);
        releaseLoxyDockBlur();
        super.onDetachedFromWindow();
    }

    /** Loxy: re-reads the dock material. */
    private void updateLoxyDock() {
        LoxyLauncherSettings.Surface surface = mLoxySettings.getMaterial(LoxyMaterial.DOCK);
        mLoxyDockPainter.setSurface(surface, LoxyLauncherSettings.surfaceTint(getContext()));
        boolean wantSystem = surface.isGlass()
                && LoxyMaterial.camKind(getContext().getContentResolver(), LOXY_DOCK_PLACE) > 0;
        boolean system = wantSystem && setLoxyGlassPlace(mLoxyDockGlass, LOXY_DOCK_PLACE);
        if (!system && mLoxyDockSystemGlass) setLoxyGlassPlace(mLoxyDockGlass, null);
        mLoxyDockSystemGlass = system;
        syncLoxyDockGlass();
        int blurRadius = surface.isGlass() && !system ? surface.blurRadiusPx : 0;
        if (blurRadius != mLoxyDockBlurRadius) {
            releaseLoxyDockBlur();
            mLoxyDockBlurRadius = blurRadius;
        }
    }

    private void releaseLoxyDockBlur() {
        if (mLoxyDockBlur != null) {
            mLoxyDockBlur.setVisible(false, false);
            mLoxyDockBlur = null;
        }
    }

    /** The Loxy UI glass place of the dock (com.android.internal.loxy.LoxyMaterial.PLACES). */
    private static final String LOXY_DOCK_PLACE = "dock";

    /**
     * View.setLoxyGlassPlace of the Loxy framework (hidden), by reflection: launcher-src is also built against the
     * public SDK. False where the system has no glass flag (then the drawn dock stays).
     */
    private static boolean setLoxyGlassPlace(View v, @Nullable String place) {
        try {
            View.class.getMethod("setLoxyGlassPlace", String.class).invoke(v, place);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** Shows the system-glass dock view with the current dock shape (after layout and setting changes). */
    private void syncLoxyDockGlass() {
        if (mLoxyDockGlass == null) {
            return;
        }
        boolean show = mLoxyDockSystemGlass && !mHasVerticalHotseat && mLoxyDockPainter.isVisible()
                && !LoxyLauncherSettings.DOCK_NONE.equals(mLoxySettings.getDockStyle());
        float radius = show ? computeLoxyDockShape() : -1f;
        if (radius <= 0f) {
            mLoxyDockGlass.setVisibility(View.GONE);
            return;
        }
        if (!mLoxyDockRect.equals(mLoxyDockGlassRect) || radius != mLoxyDockGlassRadius) {
            mLoxyDockGlassRect.set(mLoxyDockRect);
            mLoxyDockGlassRadius = radius;
            mLoxyDockGlass.invalidateOutline();
        }
        mLoxyDockGlass.setVisibility(View.VISIBLE);
    }

    /** Loxy: hides the hotseat search bar when loxy_home_search is 0. */
    private void updateLoxyQsbVisibility() {
        // A dedicated alpha channel keeps the bar hidden whatever other channels animate.
        boolean show = mLoxySettings.isHomeSearchEnabled();
        mQsbAlphaChannels.get(ALPHA_CHANNEL_LOXY_SEARCH).setValue(show ? 1f : 0f);
        if (!show) {
            mQsb.setVisibility(View.INVISIBLE);
        }
    }

    @Override
    public void setAlpha(float alpha) {
        // every frame of an app opening or closing comes here, mostly with the same value: drawing the glass again then
        // would throw away the one picture of the dock that the flight uses
        boolean changed = alpha != getAlpha();
        super.setAlpha(alpha);
        if (!changed) return;
        // The backdrop blur region does not follow the view alpha, keep it in sync.
        if (mLoxyDockBlur != null) {
            mLoxyDockBlur.setAlpha(Math.round(255 * Math.max(0f, Math.min(1f, alpha))));
        }
        // the system glass takes its fade from the view tree when the glass view draws
        if (mLoxyDockSystemGlass && mLoxyDockGlass != null) {
            mLoxyDockGlass.invalidate();
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (!mLoxyDockSystemGlass && !mHasVerticalHotseat && mLoxyDockPainter.isVisible()
                && !LoxyLauncherSettings.DOCK_NONE.equals(mLoxySettings.getDockStyle())) {
            drawLoxyDock(canvas);
        }
        super.dispatchDraw(canvas);
    }

    private void drawLoxyDock(Canvas canvas) {
        float radius = computeLoxyDockShape();
        if (radius < 0f) {
            return;
        }
        boolean edge = LoxyLauncherSettings.DOCK_EDGE.equals(mLoxySettings.getDockStyle());
        drawLoxyDockShape(canvas, radius, edge);
    }

    /** The dock pill (or edge panel) into mLoxyDockRect; its corner radius, or -1 before the icons are laid out. */
    private float computeLoxyDockShape() {
        View icons = getShortcutsAndWidgets();
        if (icons.getWidth() <= 0 || icons.getHeight() <= 0) {
            return -1f;
        }
        DeviceProfile dp = mActivity.getDeviceProfile();
        float rowHeight = Math.min(icons.getHeight(), dp.getHotseatProfile().getCellHeightPx());
        if (rowHeight <= 0) {
            rowHeight = icons.getHeight();
        }
        float radius;
        boolean edge = LoxyLauncherSettings.DOCK_EDGE.equals(mLoxySettings.getDockStyle());
        if (edge) {
            // Loxy: edge-to-edge panel; it runs past the bottom of the view so only the top
            // corners (LTD xl squircle) are visible.
            radius = LoxyDesign.dp(getContext(), LoxyDesign.RADIUS_XL);
            mLoxyDockRect.set(0, icons.getTop() - mLoxyDockPadV * 1.5f, getWidth(),
                    getHeight() + radius);
        } else {
            // Loxy: floating pill detached from the edges (default).
            float pillLeft = icons.getLeft();
            float pillRight = icons.getRight();
            if (mLoxyDrawerButton.getVisibility() == View.VISIBLE) {
                pillLeft = Math.min(pillLeft, mLoxyDrawerButton.getLeft());
                pillRight = Math.max(pillRight, mLoxyDrawerButton.getRight());
            }
            mLoxyDockRect.set(pillLeft - mLoxyDockPadH, icons.getTop() - mLoxyDockPadV,
                    pillRight + mLoxyDockPadH,
                    icons.getTop() + rowHeight + mLoxyDockPadV);
            radius = mLoxyDockRect.height() / 2f;
        }
        return radius;
    }

    private void drawLoxyDockShape(Canvas canvas, float radius, boolean edge) {
        if (edge != mLoxyDockBlurEdge) {
            // The blur drawable bakes its corner radius in, rebuild it for the new shape.
            releaseLoxyDockBlur();
            mLoxyDockBlurEdge = edge;
        }

        // Backdrop blur needs a hardware canvas (it draws a RenderNode).
        if (mLoxyDockBlurRadius > 0 && canvas.isHardwareAccelerated()) {
            if (mLoxyDockBlur == null) {
                try {
                    mLoxyDockBlur = mActivity.getActivityComponent().getBlurBackgroundHelper()
                            .createBackdropBlurDrawable(mLoxyDockBlurRadius, radius * 0.92f);
                } catch (RuntimeException e) {
                    mLoxyDockBlur = null;
                }
                if (mLoxyDockBlur != null) {
                    mLoxyDockBlur.setAlpha(Math.round(255 * getAlpha()));
                }
            }
            if (mLoxyDockBlur != null) {
                mLoxyDockBlur.setBounds(Math.round(mLoxyDockRect.left),
                        Math.round(mLoxyDockRect.top), Math.round(mLoxyDockRect.right),
                        Math.round(mLoxyDockRect.bottom));
                mLoxyDockBlur.draw(canvas);
            }
        }
        mLoxyDockPainter.draw(canvas, mLoxyDockRect, radius, 1f);
    }

    /** Provides translation X for hotseat icons for the channel. */
    public MultiProperty getIconsTranslationX(@IconsTranslationX int channelId) {
        return mIconsTranslationXFactory.get(channelId);
    }

    /** Provides translation X for hotseat Qsb. */
    @Nullable
    public MultiProperty getQsbTranslationX() {
        return mQsbTranslationX;
    }

    /**
     * Returns orientation specific cell X given invariant order in the hotseat
     */
    public int getCellXFromOrder(int rank) {
        return mHasVerticalHotseat ? 0 : rank;
    }

    /**
     * Returns orientation specific cell Y given invariant order in the hotseat
     */
    public int getCellYFromOrder(int rank) {
        return mHasVerticalHotseat ? (getCountY() - (rank + 1)) : 0;
    }

    boolean isHasVerticalHotseat() {
        return mHasVerticalHotseat;
    }

    /** Returns whether the hotseat is a valid drop target for the specified drag object. */
    public boolean isValidDropTarget(DropTarget.DragObject dragObject) {
        final ShortcutAndWidgetContainer shortcutAndWidgetContainer = getShortcutsAndWidgets();
        return shortcutAndWidgetContainer != null
                && shortcutAndWidgetContainer.getVisibility() == View.VISIBLE
                && isSupportedDrag(dragObject);
    }

    public void resetLayout(boolean hasVerticalHotseat) {
        ActivityContext activityContext = ActivityContext.lookupContext(getContext());
        boolean bubbleBarEnabled = activityContext.isBubbleBarEnabled();
        boolean hasBubbles = activityContext.hasBubbles();
        removeAllViewsInLayout();
        mHasVerticalHotseat = hasVerticalHotseat;
        DeviceProfile dp = mActivity.getDeviceProfile();

        if (bubbleBarEnabled) {
            if (dp.shouldAdjustHotseatForBubbleBar(getContext(), hasBubbles)) {
                getShortcutsAndWidgets().setTranslationProvider(
                        cellX -> dp.getHotseatAdjustedTranslation(getContext(), cellX));
                if (mQsb instanceof HorizontalInsettableView) {
                    HorizontalInsettableView insettableQsb = (HorizontalInsettableView) mQsb;
                    final float insetFraction =
                            (float) dp.getWorkspaceProfile().getIconSizePx()
                                    / dp.getHotseatProfile().getQsbWidth();
                    // post this to the looper so that QSB has a chance to redraw itself, e.g.
                    // after device rotation
                    mQsb.post(() -> insettableQsb.setHorizontalInsets(insetFraction));
                }
            } else {
                getShortcutsAndWidgets().setTranslationProvider(null);
                if (mQsb instanceof HorizontalInsettableView) {
                    ((HorizontalInsettableView) mQsb).setHorizontalInsets(0);
                }
            }
        }

        resetCellSize(dp);
        if (hasVerticalHotseat) {
            setGridSize(1, dp.getHotseatProfile().getNumShownIcons());
        } else {
            setGridSize(dp.getHotseatProfile().getNumShownIcons(), 1);
        }
    }

    /**
     * Adjust the hotseat icons for the bubble bar.
     *
     * <p>When the bubble bar becomes visible, if needed, this method animates the hotseat icons
     * to reduce the spacing between them and make room for the bubble bar. The QSB width is
     * animated as well to align with the hotseat icons.
     *
     * <p>When the bubble bar goes away, any adjustments that were previously made are reversed.
     */
    public void adjustForBubbleBar(boolean isBubbleBarVisible) {
        DeviceProfile dp = mActivity.getDeviceProfile();
        boolean shouldAdjust = isBubbleBarVisible
                && dp.shouldAdjustHotseatOrQsbForBubbleBar(getContext());
        boolean shouldAdjustHotseat = shouldAdjust
                && dp.shouldAlignBubbleBarWithHotseat();
        ShortcutAndWidgetContainer icons = getShortcutsAndWidgets();
        // update the translation provider for future layout passes of hotseat icons.
        if (shouldAdjustHotseat) {
            icons.setTranslationProvider(
                    cellX -> dp.getHotseatAdjustedTranslation(getContext(), cellX));
        } else {
            icons.setTranslationProvider(null);
        }
        AnimatorSet animatorSet = new AnimatorSet();
        for (int i = 0; i < icons.getChildCount(); i++) {
            View child = icons.getChildAt(i);
            if (child.getLayoutParams() instanceof CellLayoutLayoutParams lp) {
                float tx = shouldAdjustHotseat
                        ? dp.getHotseatAdjustedTranslation(getContext(), lp.getCellX()) : 0;
                if (child instanceof Reorderable) {
                    MultiTranslateDelegate mtd = ((Reorderable) child).getTranslateDelegate();
                    animatorSet.play(
                            mtd.getTranslationX(INDEX_BUBBLE_ADJUSTMENT_ANIM).animateToValue(tx));
                } else {
                    animatorSet.play(ObjectAnimator.ofFloat(child, VIEW_TRANSLATE_X, tx));
                }
            }
        }
        //TODO(b/381109832) refactor & simplify adjustment logic
        boolean shouldAdjustQsb =
                shouldAdjustHotseat || (shouldAdjust && dp.shouldAlignBubbleBarWithQSB());
        if (mQsb instanceof HorizontalInsettableView horizontalInsettableQsb) {
            final float currentInsetFraction = horizontalInsettableQsb.getHorizontalInsets();
            final float targetInsetFraction = shouldAdjustQsb
                    ? (float) dp.getWorkspaceProfile().getIconSizePx() / dp.getHotseatProfile()
                    .getQsbWidth()
                    : 0;
            ValueAnimator qsbAnimator =
                    ValueAnimator.ofFloat(currentInsetFraction, targetInsetFraction);
            qsbAnimator.addUpdateListener(animation -> {
                float insetFraction = (float) animation.getAnimatedValue();
                horizontalInsettableQsb.setHorizontalInsets(insetFraction);
            });
            animatorSet.play(qsbAnimator);
        }
        animatorSet.setDuration(BUBBLE_BAR_ADJUSTMENT_ANIMATION_DURATION_MS).start();
    }

    @Override
    protected int getTranslationXForCell(int cellX, int cellY) {
        TranslationProvider translationProvider = getShortcutsAndWidgets().getTranslationProvider();
        if (translationProvider == null) return 0;
        return (int) translationProvider.getTranslationX(cellX);
    }

    @Override
    public void setInsets(Rect insets) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) getLayoutParams();
        DeviceProfile grid = mActivity.getDeviceProfile();

        int topOverlap = 0;
        if (grid.isVerticalBarLayout()) {
            mQsb.setVisibility(View.GONE);
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            if (grid.isSeascape()) {
                lp.gravity = Gravity.LEFT;
                lp.width = grid.getHotseatProfile().getBarSizePx() + insets.left;
            } else {
                lp.gravity = Gravity.RIGHT;
                lp.width = grid.getHotseatProfile().getBarSizePx() + insets.right;
            }
        } else {
            // Loxy: loxy_home_search = 0 hides the search bar (its space was already removed
            // from the device profile).
            boolean loxyShowQsb = mLoxySettings.isHomeSearchEnabled();
            mQsb.setVisibility(loxyShowQsb ? View.VISIBLE : View.INVISIBLE);
            updateLoxyQsbVisibility();
            lp.gravity = Gravity.BOTTOM;
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;

            // Since QSB is laid out relative to bottom, it expects a certain amount of available
            // space in its parent (hotseat). If hotseatBarSizePx is less than that, we let it go
            // beyond and offset the content accordingly.
            int totalHeightForQsb = grid.getQsbOffsetY() + grid.getHotseatProfile().getQsbHeight();
            topOverlap = loxyShowQsb
                    ? Math.max(0, totalHeightForQsb - grid.getHotseatProfile().getBarSizePx())
                    : 0;
            lp.height = grid.getHotseatProfile().getBarSizePx() + topOverlap;
        }

        Rect padding = grid.getHotseatLayoutPadding(getContext());
        // Loxy: the drawer button takes the end of the dock, the icons share the rest.
        mLoxyLastInsets = new Rect(insets);
        boolean loxyButton = shouldShowLoxyDrawerButton();
        mLoxyDrawerButton.setVisibility(loxyButton ? View.VISIBLE : View.GONE);
        int loxyButtonSpace = loxyButton ? getLoxyDrawerButtonSpace() : 0;
        boolean rtl = Utilities.isRtl(getResources());
        setPadding(padding.left + (rtl ? loxyButtonSpace : 0), padding.top + topOverlap,
                padding.right + (rtl ? 0 : loxyButtonSpace), padding.bottom);
        setLayoutParams(lp);
        InsettableFrameLayout.dispatchInsets(this, insets);
    }

    public void setWorkspace(Workspace<?> w) {
        mWorkspace = w;
        setCellLayoutContainer(w);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        // We allow horizontal workspace scrolling from within the Hotseat. We do this by delegating
        // touch intercept the Workspace, and if it intercepts, delegating touch to the Workspace
        // for the remainder of the this input stream.
        int yThreshold = getMeasuredHeight() - getPaddingBottom();
        if (mWorkspace != null && ev.getY() <= yThreshold) {
            mSendTouchToWorkspace = mWorkspace.onInterceptTouchEvent(ev);
            return mSendTouchToWorkspace;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        // See comment in #onInterceptTouchEvent
        if (mSendTouchToWorkspace) {
            final int action = event.getAction();
            switch (action & MotionEvent.ACTION_MASK) {
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    mSendTouchToWorkspace = false;
            }
            return mWorkspace.onTouchEvent(event);
        }
        // Always let touch follow through to Workspace.
        return false;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (!mHasVerticalHotseat && mBorderSpace != null) {
            // Loxy: with the drawer button the dock is narrower; tighten the icon gaps so the
            // cells never get smaller than the icons.
            DeviceProfile ldp = mActivity.getDeviceProfile();
            int base = ldp.getHotseatProfile().getBorderSpace();
            int bs = base;
            if (mLoxyDrawerButton.getVisibility() != View.GONE && mCountX > 1) {
                int icon = ldp.getWorkspaceProfile().getIconSizePx();
                int child = MeasureSpec.getSize(widthMeasureSpec)
                        - getPaddingLeft() - getPaddingRight();
                if (mCountX * icon + (mCountX - 1) * base > child) {
                    bs = Math.max(0, (child - mCountX * icon) / (mCountX - 1));
                }
            }
            if (mBorderSpace.x != bs) {
                mBorderSpace = new Point(bs, mBorderSpace.y);
                mCellWidth = -1; // forces CellLayout to push the new cell dimensions
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);

        DeviceProfile dp = mActivity.getDeviceProfile();
        mQsb.measure(
                makeMeasureSpec(dp.getHotseatProfile().getQsbWidth(), MeasureSpec.EXACTLY),
                makeMeasureSpec(dp.getHotseatProfile().getQsbHeight(), MeasureSpec.EXACTLY)
        );
        mLoxyDockGlass.measure(makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY),
                makeMeasureSpec(getMeasuredHeight(), MeasureSpec.EXACTLY));
        if (mLoxyDrawerButton.getVisibility() != View.GONE) {
            int size = dp.getWorkspaceProfile().getIconSizePx();
            mLoxyDrawerButton.setGlyphSize(Math.round(size * 0.46f));
            mLoxyDrawerButton.measure(makeMeasureSpec(size, MeasureSpec.EXACTLY),
                    makeMeasureSpec(size, MeasureSpec.EXACTLY));
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);

        int qsbMeasuredWidth = mQsb.getMeasuredWidth();
        int left;
        DeviceProfile dp = mActivity.getDeviceProfile();
        if (dp.getHotseatProfile().isQsbInline()) {
            int qsbSpace = dp.getHotseatProfile().getBorderSpace();
            left = Utilities.isRtl(getResources()) ? r - getPaddingRight() + qsbSpace
                    : l + getPaddingLeft() - qsbMeasuredWidth - qsbSpace;
        } else {
            left = (r - l - qsbMeasuredWidth) / 2;
        }
        int right = left + qsbMeasuredWidth;

        int bottom = b - t - dp.getQsbOffsetY();
        int top = bottom - dp.getHotseatProfile().getQsbHeight();
        mQsb.layout(left, top, right, bottom);

        if (mLoxyDrawerButton.getVisibility() != View.GONE) {
            // Loxy: centred on the icon row, in the space reserved by setInsets.
            int size = mLoxyDrawerButton.getMeasuredWidth();
            View icons = getShortcutsAndWidgets();
            int rowHeight = Math.min(dp.getHotseatProfile().getCellHeightPx(),
                    icons.getHeight() > 0 ? icons.getHeight() : Integer.MAX_VALUE);
            int centerY = icons.getTop() + rowHeight / 2;
            int bLeft = Utilities.isRtl(getResources())
                    ? icons.getLeft() - getLoxyDrawerButtonSpace()
                            + (getLoxyDrawerButtonSpace() - size) / 2
                    : icons.getRight() + (getLoxyDrawerButtonSpace() - size) / 2;
            mLoxyDrawerButton.layout(bLeft, centerY - size / 2, bLeft + size,
                    centerY - size / 2 + size);
        }
        mLoxyDockGlass.layout(0, 0, r - l, b - t);
        syncLoxyDockGlass();
    }

    /**
     * Sets the alpha value of the specified alpha channel of just our ShortcutAndWidgetContainer.
     */
    public void setIconsAlpha(float alpha, @HotseatQsbAlphaId int channelId) {
        getIconsAlpha(channelId).setValue(alpha);
    }

    /**
     * Sets the alpha value of just our QSB.
     */
    public void setQsbAlpha(float alpha, @HotseatQsbAlphaId int channelId) {
        getQsbAlpha(channelId).setValue(alpha);
    }

    /** Returns the alpha channel for ShortcutAndWidgetContainer */
    public MultiProperty getIconsAlpha(@HotseatQsbAlphaId int channelId) {
        return mIconsAlphaChannels.get(channelId);
    }

    /** Returns the alpha channel for Qsb */
    public MultiProperty getQsbAlpha(@HotseatQsbAlphaId int channelId) {
        return mQsbAlphaChannels.get(channelId);
    }

    /**
     * Returns the QSB inside hotseat
     */
    public View getQsb() {
        return mQsb;
    }

    @Nullable
    @Override
    public View mapOverItems(ItemOperator op) {
        if (Flags.enableQsbOnHotseat()
                && mQsb != null
                && mQsb.getTag() instanceof ItemInfo info
                && op.evaluate(info, mQsb)) {
            return mQsb;
        }
        return super.mapOverItems(op);
    }

    /** Dumps the Hotseat internal state */
    public void dump(String prefix, PrintWriter writer) {
        writer.println(prefix + "Hotseat:");
        mIconsAlphaChannels.dump(
                prefix + "\t",
                writer,
                "mIconsAlphaChannels",
                "ALPHA_CHANNEL_TASKBAR_ALIGNMENT",
                "ALPHA_CHANNEL_PREVIEW_RENDERER",
                "ALPHA_CHANNEL_TASKBAR_STASH");
        mQsbAlphaChannels.dump(
                prefix + "\t",
                writer,
                "mQsbAlphaChannels",
                "ALPHA_CHANNEL_TASKBAR_ALIGNMENT",
                "ALPHA_CHANNEL_PREVIEW_RENDERER",
                "ALPHA_CHANNEL_TASKBAR_STASH"
        );
    }

    // TODO(b/479881252): Determine whether it still makes sense to disallow all instances of
    //  `SystemDragItemInfo` once `SystemDragController` is supported in all `ActivityContext`s. The
    //  current assumption is that `SystemDragItemInfo` indicates files dragged from another app.
    private boolean isSupportedDrag(DropTarget.DragObject d) {
        return !(HomeScreenFilesUtilsKt.isFileSystemItem(d.dragInfo)
                || d.dragInfo instanceof LauncherAppWidgetInfo
                || d.dragInfo instanceof PendingAddWidgetInfo
                || d.dragInfo instanceof SystemDragItemInfo);
    }

}
