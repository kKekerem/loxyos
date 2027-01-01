/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.launcher3.widget;

import android.content.Context;
import android.graphics.Outline;
import android.graphics.Rect;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.RemoteViews;

import androidx.annotation.UiThread;

import com.android.launcher3.R;
import com.android.launcher3.util.Executors;

/**
 * Launcher AppWidgetHostView with support for rounded corners and a fallback View.
 */
public abstract class BaseLauncherAppWidgetHostView extends NavigableAppWidgetHostView {

    private static final ViewOutlineProvider VIEW_OUTLINE_PROVIDER = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            // Since ShortcutAndWidgetContainer sets clipChildren to false, we should restrict the
            // outline to be the view bounds, otherwise widgets might draw themselves outside of
            // the launcher view. Setting alpha to 0 to match the previous behavior.
            outline.setRect(0, 0, view.getWidth(), view.getHeight());
            outline.setAlpha(.0f);
        }
    };

    protected final LayoutInflater mInflater;

    private final Rect mEnforcedRectangle = new Rect();
    private final float mEnforcedCornerRadius;
    private final ViewOutlineProvider mCornerRadiusEnforcementOutline = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            if (mLoxyShape != null) {
                // Loxy (item 109): the Material 3 shape the user chose for this widget.
                outline.setPath(mLoxyShape);
            } else if (mEnforcedRectangle.isEmpty() || mEnforcedCornerRadius <= 0) {
                outline.setEmpty();
            } else {
                outline.setRoundRect(mEnforcedRectangle, mEnforcedCornerRadius);
            }
        }
    };

    private boolean mIsCornerRadiusEnforced;
    /** Loxy: the widget's chosen shape inside {@link #mEnforcedRectangle}, null = rounded. */
    @androidx.annotation.Nullable private android.graphics.Path mLoxyShape;
    /** Loxy (item 391): how round that shape is, for the window that grows out of the widget. */
    private float mLoxyCorner;
    /** Loxy (item 251): the default shape, the continuous (G2) corner of the enforced radius; reused. */
    private final android.graphics.Path mLoxyDefaultShape = new android.graphics.Path();
    private final android.graphics.RectF mLoxyRectF = new android.graphics.RectF();
    /** Loxy (item 251): the widget's own background taken off while its body is glass (given back after). */
    @androidx.annotation.Nullable private View mLoxyClearedView;
    @androidx.annotation.Nullable private android.graphics.drawable.Drawable mLoxyClearedBg;
    private boolean mLoxyGlass;
    private boolean mLoxyHueAsked;
    private boolean mLoxyEdge;
    /** Loxy (item 287): the content shown in the icons' one colour, that colour, and the colour it was made for. */
    @androidx.annotation.Nullable private View mLoxyInked;
    private int mLoxyInk;
    private int mLoxyGround;
    private int mLoxyTint;
    /** Loxy (item 396): how often the widget was filled, and what it stood on inside itself the last time (0: nothing). */
    private int mLoxyFills;
    private int mLoxyMeasured;
    private int mLoxyInside;
    /** Loxy (item 356.9): an endless animation in the widget plays a little and rests. */
    private final com.android.launcher3.loxy.LoxyWidgetRest mLoxyRest = new com.android.launcher3.loxy.LoxyWidgetRest(this);

    public BaseLauncherAppWidgetHostView(Context context) {
        super(context);

        setExecutor(Executors.THREAD_POOL_EXECUTOR);
        setClipToOutline(true);

        mInflater = LayoutInflater.from(context);
        mEnforcedCornerRadius = RoundedCornerEnforcement.computeEnforcedRadius(getContext());
    }

    @Override
    protected View getErrorView() {
        return mInflater.inflate(R.layout.appwidget_error, this, false);
    }

    /**
     * Fall back to error layout instead of showing widget.
     */
    public void switchToErrorView() {
        // Update the widget with 0 Layout id, to reset the view to error view.
        updateAppWidget(new RemoteViews(getAppWidgetInfo().provider.getPackageName(), 0));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        try {
            super.onLayout(changed, left, top, right, bottom);
        } catch (final RuntimeException e) {
            post(this::switchToErrorView);
        }

        enforceRoundedCorners();
    }

    /** Loxy (item 287): the look of the icons changed, the widget goes along with it. */
    private final com.android.launcher3.graphics.ThemeManager.ThemeChangeListener mLoxyLook =
            () -> post(this::requestLayout);
    /** Loxy (item 391): the shape of all widgets was changed in Loxy UI. */
    private final com.android.launcher3.loxy.LoxyLauncherSettings.Listener mLoxyShapes = key -> {
        if (com.loxy.common.LoxyKeys.WIDGET_SHAPE.equals(key)) requestLayout();
    };

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        com.android.launcher3.graphics.ThemeManager.INSTANCE.get(getContext()).addChangeListener(mLoxyLook);
        com.android.launcher3.loxy.LoxyLauncherSettings.get(getContext()).addListener(mLoxyShapes);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        com.android.launcher3.graphics.ThemeManager.INSTANCE.get(getContext()).removeChangeListener(mLoxyLook);
        com.android.launcher3.loxy.LoxyLauncherSettings.get(getContext()).removeListener(mLoxyShapes);
    }

    @Override
    public void updateAppWidget(RemoteViews remoteViews) {
        mLoxyFills++;
        super.updateAppWidget(remoteViews);
        // the constructor of the class above may fill the view before our fields are there
        if (mLoxyRest != null && isAttachedToWindow()) mLoxyRest.changed();
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (mLoxyRest == null) return;
        if (isVisible) mLoxyRest.arrived(); else mLoxyRest.gone();
    }

    /** Loxy (item 109): applies the widget's shape after the user picked one. */
    @UiThread
    public void loxyRefreshShape() {
        enforceRoundedCorners();
    }

    /**
     * Loxy (item 251, 16 Dec): every widget gets the system edge strip (the razor-thin flat strip lit from the top
     * left, 15 Dec: on every object, glass or not); in the glass icon modes (clear light / clear dark / tinted, as
     * iOS's clear and tinted Home Screen) the widget's body is the system glass of the "widget" place (its kind from
     * Loxy UI) and the widget's own background is taken off while it is glass, given back when it is not.
     *
     * A widget can say what its body is with the tag of its background: "loxy_glass" is that glass in every icon mode,
     * "loxy_shape" has an outline of its own (a flower, a ring, a capsule) and draws its line itself.
     */
    @UiThread
    private void loxyMaterial(@androidx.annotation.Nullable View background) {
        final Object says = background != null ? background.getTag() : null;
        final boolean shape = "loxy_shape".equals(says);
        final boolean picture = shape || background instanceof android.widget.ImageView
                && background.getId() != android.R.id.background;
        // Loxy (item 287): text that stands on the wallpaper has no body to be glass or to have an edge.
        final boolean body = background != null && !shape && (picture || background == mLoxyClearedView
                || background.getBackground() != null || background instanceof android.widget.ImageView);
        int[] look = null;
        boolean glass = false;
        try {
            look = com.android.launcher3.loxy.LoxyWidgetInk.of(getContext(),
                    com.loxy.common.LoxyKeys.getString(getContext().getContentResolver(),
                            com.loxy.common.LoxyKeys.ICON_MODE, ""));
            // Item 396: a widget that covers itself (a picture, a card inside it) has nothing to let the glass through
            final View content = look != null && getChildCount() > 0 ? getChildAt(0) : null;
            final int now = content == null ? 0 : java.util.Objects.hash(System.identityHashCode(content),
                    content.getWidth(), content.getHeight(), mLoxyFills);
            if (now != mLoxyMeasured) {
                mLoxyMeasured = now;
                mLoxyInside = content == null ? 0
                        : com.android.launcher3.loxy.LoxyWidgetInk.inside(content, picture ? null : background);
            }
            glass = body && !picture && (look != null ? mLoxyInside == 0 : "loxy_glass".equals(says))
                    && com.android.launcher3.loxy.LoxySystemGlass.supported()
                    && com.android.launcher3.loxy.LoxySystemGlass.placeOn(this, "widget");
        } catch (RuntimeException e) {
            glass = false;
        }
        if (mLoxyClearedView != null && (!glass || mLoxyClearedView != background)) loxyGiveBack();
        if (glass && mLoxyClearedView == null) {
            mLoxyClearedView = background;
            mLoxyClearedBg = background.getBackground();
            if (mLoxyClearedBg != null) {
                mLoxyGround = com.android.launcher3.loxy.LoxyWidgetInk.groundOf(mLoxyClearedBg,
                        background.getWidth(), background.getHeight());
                background.setBackground(null);
            } else {
                final android.widget.ImageView image = (android.widget.ImageView) background;
                mLoxyGround = com.android.launcher3.loxy.LoxyWidgetInk.groundOf(image.getDrawable(),
                        background.getWidth(), background.getHeight());
                image.setImageAlpha(0);
            }
        }
        if (glass != mLoxyGlass) {
            mLoxyGlass = glass;
            com.android.launcher3.loxy.LoxySystemGlass.setPlace(this, glass ? "widget" : null);
            if (glass) loxyAppHue();
        }
        final int tint = glass && look != null ? look[1] : 0;
        if (tint != mLoxyTint) {
            mLoxyTint = tint;
            com.android.launcher3.loxy.LoxySystemGlass.setTint(this, tint);
        }
        if (!loxyTones(background, picture) && !loxyTinted(look)) loxyInk(glass && look != null ? look[0] : 0);
        if (mLoxyEdge != body && com.android.launcher3.loxy.LoxySystemGlass.setEdge(this, body)) {
            mLoxyEdge = body;
        }
    }

    /** Loxy (404.2): the glass hears which colour the widget's app has; its icon is looked at once, off this thread. */
    private void loxyAppHue() {
        final android.appwidget.AppWidgetProviderInfo info = getAppWidgetInfo();
        if (info == null || mLoxyHueAsked) return;
        mLoxyHueAsked = true;
        final android.content.Context app = getContext().getApplicationContext();
        com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR.execute(() -> {
            int hue = 0;
            try {
                hue = com.loxy.common.LoxyIconHue.of(
                        app.getPackageManager().getApplicationIcon(info.provider.getPackageName()));
            } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException e) {
                // an app that is just going: its widget takes what lies behind it
            }
            final int found = hue;
            com.android.launcher3.util.Executors.MAIN_EXECUTOR.execute(
                    () -> com.android.launcher3.loxy.LoxySystemGlass.setAppHue(this, found));
        });
    }

    /** The background we took off, back (also when the widget re-inflated: harmless on a view that is gone). */
    private void loxyGiveBack() {
        if (mLoxyClearedBg == null) {
            if (mLoxyClearedView instanceof android.widget.ImageView) {
                ((android.widget.ImageView) mLoxyClearedView).setImageAlpha(255);
            }
        } else if (mLoxyClearedView.getBackground() == null) {
            mLoxyClearedView.setBackground(mLoxyClearedBg);
        }
        mLoxyClearedView = null;
        mLoxyClearedBg = null;
    }

    /** Shows the content in [ink]; 0 gives it its own colours back. */
    private void loxyInk(int ink) {
        final View content = ink != 0 && getChildCount() > 0 ? getChildAt(0) : null;
        // the ground's own alpha is always 0 or full, so together they say which filter is on
        final int key = 31 * ink + mLoxyGround;
        if (content == mLoxyInked && (content == null || key == mLoxyInk)) return;
        if (mLoxyInked != null && mLoxyInked != content) mLoxyInked.setLayerType(LAYER_TYPE_NONE, null);
        mLoxyInked = content;
        mLoxyInk = key;
        if (content != null) com.android.launcher3.loxy.LoxyWidgetInk.set(content, ink, mLoxyGround);
    }

    /**
     * Loxy (item 366): with the icons in the shades of one colour the whole widget, its own ground too, is shown in the
     * same shades. False when the icons have another look.
     */
    private boolean loxyTones(@androidx.annotation.Nullable View background, boolean picture) {
        final com.android.launcher3.loxy.LoxyIconStyle.Resolved r;
        try {
            r = com.android.launcher3.loxy.LoxyWidgetInk.tones(getContext(),
                    com.loxy.common.LoxyKeys.getString(getContext().getContentResolver(),
                            com.loxy.common.LoxyKeys.ICON_MODE, ""));
        } catch (RuntimeException e) {
            return false;
        }
        final View content = getChildCount() > 0 ? getChildAt(0) : null;
        if (r == null || content == null) return false;
        int ground = 0;
        if (background != null && !picture) {
            final android.graphics.drawable.Drawable own = background.getBackground() != null
                    ? background.getBackground() : background instanceof android.widget.ImageView
                    ? ((android.widget.ImageView) background).getDrawable() : null;
            ground = com.android.launcher3.loxy.LoxyWidgetInk.groundOf(own, background.getWidth(),
                    background.getHeight());
        }
        final float strength = r.style.params.strength;
        final int key = java.util.Objects.hash(r.bg, strength, ground);
        if (content == mLoxyInked && key == mLoxyInk) return true;
        if (mLoxyInked != null && mLoxyInked != content) mLoxyInked.setLayerType(LAYER_TYPE_NONE, null);
        mLoxyInked = content;
        mLoxyInk = key;
        com.android.launcher3.loxy.LoxyWidgetInk.setTones(content, r.bg, strength, ground);
        return true;
    }

    /**
     * Loxy (item 396): with the tinted icons a widget that covers itself is shown in their two colours, its light and
     * dark kept. False when it is not one, or when the icons have another look (the clear ones leave it as it is).
     */
    private boolean loxyTinted(@androidx.annotation.Nullable int[] look) {
        final View content = getChildCount() > 0 ? getChildAt(0) : null;
        if (look == null || look[1] == 0 || mLoxyInside == 0 || content == null) return false;
        final int key = java.util.Objects.hash(look[0], look[1], mLoxyInside);
        if (content == mLoxyInked && key == mLoxyInk) return true;
        if (mLoxyInked != null && mLoxyInked != content) mLoxyInked.setLayerType(LAYER_TYPE_NONE, null);
        mLoxyInked = content;
        mLoxyInk = key;
        com.android.launcher3.loxy.LoxyWidgetInk.setTint(content, look[1] | 0xFF000000, look[0], mLoxyInside);
        return true;
    }

    /** The view that holds the widget's ground: the one we took it from as long as that view is still shown here. */
    @androidx.annotation.Nullable
    private View loxyBackground() {
        // Without its background the view no longer counts as one, and the search would strip a part of the content.
        for (View v = mLoxyClearedView; v != null; ) {
            if (v.getVisibility() != VISIBLE) break;
            final android.view.ViewParent parent = v.getParent();
            if (parent == this) return mLoxyClearedView;
            v = parent instanceof View ? (View) parent : null;
        }
        return RoundedCornerEnforcement.findBackground(this);
    }

    @UiThread
    private void resetRoundedCorners() {
        if (mLoxyGlass || mLoxyEdge || mLoxyClearedView != null) {
            // no shape to hold the material (no background / opted out): plain widget
            loxyGiveBack();
            if (mLoxyTint != 0) com.android.launcher3.loxy.LoxySystemGlass.setTint(this, 0);
            mLoxyTint = 0;
            if (mLoxyGlass) com.android.launcher3.loxy.LoxySystemGlass.setPlace(this, null);
            if (mLoxyEdge) com.android.launcher3.loxy.LoxySystemGlass.setEdge(this, false);
            mLoxyGlass = false;
            mLoxyEdge = false;
        }
        // what stands on the wallpaper without a ground of its own takes the shades as well
        if (!loxyTones(null, false)) loxyInk(0);
        mLoxyShape = null;
        setOutlineProvider(VIEW_OUTLINE_PROVIDER);
        mIsCornerRadiusEnforced = false;
    }

    @UiThread
    private void enforceRoundedCorners() {
        if (mEnforcedCornerRadius <= 0) {
            resetRoundedCorners();
            return;
        }
        View background = loxyBackground();
        if (background == null
                || RoundedCornerEnforcement.hasAppWidgetOptedOut(background)) {
            resetRoundedCorners();
            return;
        }
        RoundedCornerEnforcement.computeRoundedRectangle(this,
                background,
                mEnforcedRectangle);
        mLoxyShape = com.android.launcher3.loxy.LoxyWidgetShape.outline(getContext(),
                getAppWidgetId(), mEnforcedRectangle);
        mLoxyCorner = mLoxyShape != null
                ? Math.min(mEnforcedRectangle.width(), mEnforcedRectangle.height()) / 2f
                : com.android.launcher3.loxy.LoxyWidgetShape.corner(getContext(), getAppWidgetId(),
                        mEnforcedRectangle, mEnforcedCornerRadius);
        if (mLoxyShape == null) {
            // Loxy (item 251, Anayasa Madde 19): the default corner is the continuous G2 corner, never a circular
            // arc (a path outline clips since API 33, as the chosen shapes above).
            mLoxyDefaultShape.rewind();
            mLoxyRectF.set(mEnforcedRectangle);
            com.loxy.common.LoxySquircle.addRect(mLoxyDefaultShape, mLoxyRectF, mLoxyCorner,
                    com.loxy.common.LoxySquircle.N_CARD);
            mLoxyShape = mLoxyDefaultShape;
        }
        loxyMaterial(background);
        setOutlineProvider(mCornerRadiusEnforcementOutline);
        mIsCornerRadiusEnforced = true;
        invalidateOutline();
    }

    /** Returns the corner radius currently enforced, in pixels. */
    public float getEnforcedCornerRadius() {
        return mIsCornerRadiusEnforced ? mLoxyCorner : mEnforcedCornerRadius;
    }

    /** Returns true if the corner radius are enforced for this App Widget. */
    public boolean hasEnforcedCornerRadius() {
        return mIsCornerRadiusEnforced;
    }
}
