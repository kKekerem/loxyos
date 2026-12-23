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
    /** Loxy (item 251): the default shape, the continuous (G2) corner of the enforced radius; reused. */
    private final android.graphics.Path mLoxyDefaultShape = new android.graphics.Path();
    private final android.graphics.RectF mLoxyRectF = new android.graphics.RectF();
    /** Loxy (item 251): the widget's own background taken off while its body is glass (given back after). */
    @androidx.annotation.Nullable private View mLoxyClearedView;
    @androidx.annotation.Nullable private android.graphics.drawable.Drawable mLoxyClearedBg;
    private boolean mLoxyGlass;
    private boolean mLoxyEdge;
    /** Loxy (item 287): the content shown in the icons' one colour, that colour, and the colour it was made for. */
    @androidx.annotation.Nullable private View mLoxyInked;
    private int mLoxyInk;
    private int mLoxyGround;
    private int mLoxyTint;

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

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        com.android.launcher3.graphics.ThemeManager.INSTANCE.get(getContext()).addChangeListener(mLoxyLook);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        com.android.launcher3.graphics.ThemeManager.INSTANCE.get(getContext()).removeChangeListener(mLoxyLook);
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
     */
    @UiThread
    private void loxyMaterial(@androidx.annotation.Nullable View background) {
        final boolean picture = background instanceof android.widget.ImageView
                && background.getId() != android.R.id.background;
        // Loxy (item 287): text that stands on the wallpaper has no body to be glass or to have an edge.
        final boolean body = background != null && (picture || background == mLoxyClearedView
                || background.getBackground() != null || background instanceof android.widget.ImageView);
        int[] look = null;
        boolean glass = false;
        try {
            look = com.android.launcher3.loxy.LoxyWidgetInk.of(getContext(),
                    com.loxy.common.LoxyKeys.getString(getContext().getContentResolver(),
                            com.loxy.common.LoxyKeys.ICON_MODE, ""));
            // a widget that is one photo stays that photo
            glass = body && !picture && look != null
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
        }
        final int tint = glass ? look[1] : 0;
        if (tint != mLoxyTint) {
            mLoxyTint = tint;
            com.android.launcher3.loxy.LoxySystemGlass.setTint(this, tint);
        }
        loxyInk(glass ? look[0] : 0);
        if (mLoxyEdge != body && com.android.launcher3.loxy.LoxySystemGlass.setEdge(this, body)) {
            mLoxyEdge = body;
        }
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
            loxyInk(0);
            if (mLoxyTint != 0) com.android.launcher3.loxy.LoxySystemGlass.setTint(this, 0);
            mLoxyTint = 0;
            if (mLoxyGlass) com.android.launcher3.loxy.LoxySystemGlass.setPlace(this, null);
            if (mLoxyEdge) com.android.launcher3.loxy.LoxySystemGlass.setEdge(this, false);
            mLoxyGlass = false;
            mLoxyEdge = false;
        }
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
        if (mLoxyShape == null) {
            // Loxy (item 251, Anayasa Madde 19): the default corner is the continuous G2 corner, never a circular
            // arc (a path outline clips since API 33, as the chosen shapes above).
            mLoxyDefaultShape.rewind();
            mLoxyRectF.set(mEnforcedRectangle);
            com.loxy.common.LoxySquircle.addRect(mLoxyDefaultShape, mLoxyRectF, mEnforcedCornerRadius,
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
        return mEnforcedCornerRadius;
    }

    /** Returns true if the corner radius are enforced for this App Widget. */
    public boolean hasEnforcedCornerRadius() {
        return mIsCornerRadiusEnforced;
    }
}
