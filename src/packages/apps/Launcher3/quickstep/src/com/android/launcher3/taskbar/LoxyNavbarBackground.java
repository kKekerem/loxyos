/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.taskbar;

import android.animation.ArgbEvaluator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.View;
import android.view.ViewRootImpl;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.internal.graphics.drawable.BackgroundBlurDrawable;
import com.android.launcher3.loxy.LoxyLauncherSettings;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxyMaterial;

import java.util.function.Consumer;

/**
 * Loxy: surface of the phone 3-button navigation bar for the NAVBAR material
 * (loxy_material_navbar). It is layered above the AOSP bar background, which is silenced while a
 * Loxy material is active:
 *
 * <ul>
 *   <li>OPAQUE (default): nothing is drawn, the AOSP background is untouched.</li>
 *   <li>TRANSLUCENT: LTD background colour at the translucent alpha.</li>
 *   <li>TRANSPARENT: nothing at all, the bar is fully clear.</li>
 *   <li>GLASS: cross-window backdrop blur + tinted fill + specular hairline on the inner edge.
 *       When the window manager does not allow cross-window blur (unsupported GPU, battery saver,
 *       emulator), it falls back to the translucent fill.</li>
 * </ul>
 *
 * <p>The tint follows the nav button dark intensity (dark icons sit on a light surface and vice
 * versa) so the buttons keep their AOSP contrast. The bar runs edge to edge, so it is a plain
 * rectangle like the AOSP one.
 */
final class LoxyNavbarBackground extends Drawable implements View.OnAttachStateChangeListener {

    private static final String TAG = "LoxyNavbarBackground";

    /** Inner edge (the one facing the content) that carries the glass hairline. */
    static final int EDGE_TOP = 0;
    static final int EDGE_LEFT = 1;
    static final int EDGE_RIGHT = 2;

    /** Glass hairline on a dark surface (specular) and on a light surface (LTD separator). */
    private static final int HAIRLINE_ON_DARK = 0x38FFFFFF;
    private static final int HAIRLINE_ON_LIGHT = LoxyDesign.SEPARATOR[LoxyDesign.THEME_LIGHT];
    /** LoxyMaterial's TRANSLUCENT_ALPHA default (percent), used by the glass fallback. */
    private static final int TRANSLUCENT_ALPHA_DEFAULT = 72;

    private final View mHost;
    private final Paint mPaint = new Paint();
    private final float mHairlineWidth;
    private final Rect mTmpRect = new Rect();
    private final Consumer<Boolean> mBlurEnabledListener = this::onCrossWindowBlurEnabled;

    private LoxyLauncherSettings.Surface mSurface = LoxyLauncherSettings.Surface.OPAQUE;
    private int mTranslucentAlpha = Math.round(TRANSLUCENT_ALPHA_DEFAULT * 2.55f);
    private int mLightTint = LoxyDesign.BG[LoxyDesign.THEME_LIGHT];
    private int mDarkTint = LoxyDesign.BG[LoxyDesign.THEME_DARK];
    private float mDarkIntensity;
    private int mEdge = EDGE_TOP;

    @Nullable
    private BackgroundBlurDrawable mBlur;
    private boolean mBlurEnabled;
    private boolean mBlurListenerRegistered;
    private boolean mReleased;

    LoxyNavbarBackground(@NonNull View host) {
        mHost = host;
        mHairlineWidth = Math.max(1f, Math.round(
                host.getResources().getDisplayMetrics().density * 0.75f));
        mHost.addOnAttachStateChangeListener(this);
        if (mHost.isAttachedToWindow()) {
            onViewAttachedToWindow(mHost);
        }
    }

    /**
     * Re-reads the NAVBAR material, the glass parameters and the LTD colours.
     *
     * @param settings null disables the Loxy surface (not the phone 3-button bar).
     * @return true when the Loxy surface replaces the AOSP bar background.
     */
    boolean updateMaterial(@Nullable LoxyLauncherSettings settings) {
        if (settings == null) {
            mSurface = LoxyLauncherSettings.Surface.OPAQUE;
            releaseBlurDrawable();
            invalidateSelf();
            return false;
        }
        Context context = mHost.getContext();
        mSurface = settings.getMaterial(LoxyMaterial.NAVBAR);
        int translucentPct = LoxyKeys.getInt(context.getContentResolver(),
                LoxyKeys.TRANSLUCENT_ALPHA, TRANSLUCENT_ALPHA_DEFAULT);
        mTranslucentAlpha = Math.max(0, Math.min(255, Math.round(translucentPct * 2.55f)));
        int accent = LoxyDesign.accent(context);
        mLightTint = LoxyDesign.tint(LoxyDesign.BG[LoxyDesign.THEME_LIGHT], accent,
                LoxyDesign.SURFACE_TINT[LoxyDesign.THEME_LIGHT] * 0.5f);
        mDarkTint = LoxyDesign.theme(context) == LoxyDesign.THEME_EXTRA_DARK
                ? LoxyDesign.BG[LoxyDesign.THEME_EXTRA_DARK]
                : LoxyDesign.tint(LoxyDesign.BG[LoxyDesign.THEME_DARK], accent,
                        LoxyDesign.SURFACE_TINT[LoxyDesign.THEME_DARK] * 0.5f);
        updateBlurDrawable();
        invalidateSelf();
        return isActive();
    }

    /** True when a Loxy material (anything but OPAQUE) is selected. */
    boolean isActive() {
        return !mReleased && !mSurface.isOpaque();
    }

    /** 0 = light nav icons (dark surface) .. 1 = dark nav icons (light surface). */
    void setDarkIntensity(float darkIntensity) {
        if (mDarkIntensity != darkIntensity) {
            mDarkIntensity = darkIntensity;
            if (isActive()) {
                invalidateSelf();
            }
        }
    }

    void setEdge(int edge) {
        if (mEdge != edge) {
            mEdge = edge;
            invalidateSelf();
        }
    }

    /** Drops the blur region and every listener; the drawable then draws nothing. */
    void release() {
        mReleased = true;
        mHost.removeOnAttachStateChangeListener(this);
        unregisterBlurListener();
        releaseBlurDrawable();
    }

    // ------------------------------------------------------------------------------- drawing

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (!isActive()) {
            return;
        }
        Rect bounds = getBounds();
        if (bounds.isEmpty()) {
            return;
        }
        boolean blurring = mBlur != null && mBlurEnabled && canvas.isHardwareAccelerated();
        if (blurring) {
            if (!mBlur.getBounds().equals(bounds)) {
                mBlur.setBounds(bounds);
            }
            mBlur.draw(canvas);
        }

        int fillAlpha = getFillAlpha(blurring);
        int tint = (int) ArgbEvaluator.getInstance().evaluate(
                clamp01(mDarkIntensity), mDarkTint, mLightTint);
        if (fillAlpha > 0) {
            mPaint.setColor((tint & 0x00FFFFFF) | (fillAlpha << 24));
            canvas.drawRect(bounds, mPaint);
        }

        if (mSurface.isGlass()) {
            int hairline = (int) ArgbEvaluator.getInstance().evaluate(
                    clamp01(mDarkIntensity), HAIRLINE_ON_DARK, HAIRLINE_ON_LIGHT);
            mPaint.setColor(hairline);
            int w = Math.round(mHairlineWidth);
            switch (mEdge) {
                case EDGE_LEFT:
                    mTmpRect.set(bounds.left, bounds.top, bounds.left + w, bounds.bottom);
                    break;
                case EDGE_RIGHT:
                    mTmpRect.set(bounds.right - w, bounds.top, bounds.right, bounds.bottom);
                    break;
                default:
                    mTmpRect.set(bounds.left, bounds.top, bounds.right, bounds.top + w);
                    break;
            }
            canvas.drawRect(mTmpRect, mPaint);
        }
    }

    private int getFillAlpha(boolean blurring) {
        switch (mSurface.material) {
            case LoxyMaterial.GLASS:
                // Without a real backdrop blur the light glass tint would be too see-through,
                // fall back to the translucent material.
                return blurring ? mSurface.fillAlpha : mTranslucentAlpha;
            case LoxyMaterial.TRANSLUCENT:
                return mSurface.fillAlpha;
            default:
                return 0;
        }
    }

    @Override
    protected void onBoundsChange(@NonNull Rect bounds) {
        super.onBoundsChange(bounds);
        if (mBlur != null) {
            mBlur.setBounds(bounds);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        // The material decides the alpha.
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        // Not supported (BackgroundBlurDrawable rejects colour filters).
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    // ---------------------------------------------------------------------------------- blur

    @Override
    public void onViewAttachedToWindow(@NonNull View v) {
        if (mReleased) {
            return;
        }
        registerBlurListener();
        updateBlurDrawable();
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull View v) {
        // The nav buttons can move to another window (IME); the blur belongs to the old root.
        unregisterBlurListener();
        releaseBlurDrawable();
    }

    private void registerBlurListener() {
        if (mBlurListenerRegistered) {
            return;
        }
        WindowManager wm = mHost.getContext().getSystemService(WindowManager.class);
        if (wm == null) {
            return;
        }
        try {
            // Called back right away with the current state, then on every change.
            wm.addCrossWindowBlurEnabledListener(mHost::post, mBlurEnabledListener);
            mBlurListenerRegistered = true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Cross-window blur state unavailable", e);
            mBlurEnabled = false;
        }
    }

    private void unregisterBlurListener() {
        if (!mBlurListenerRegistered) {
            return;
        }
        mBlurListenerRegistered = false;
        WindowManager wm = mHost.getContext().getSystemService(WindowManager.class);
        if (wm != null) {
            try {
                wm.removeCrossWindowBlurEnabledListener(mBlurEnabledListener);
            } catch (RuntimeException e) {
                Log.w(TAG, "Unable to remove the blur listener", e);
            }
        }
    }

    private void onCrossWindowBlurEnabled(Boolean enabled) {
        boolean value = enabled != null && enabled;
        if (mBlurEnabled != value) {
            mBlurEnabled = value;
            updateBlurDrawable();
            invalidateSelf();
        }
    }

    /** Creates, updates or drops the backdrop blur for the current material and window. */
    private void updateBlurDrawable() {
        boolean wanted = !mReleased && mSurface.isGlass() && mSurface.needsBlur() && mBlurEnabled
                && mHost.isAttachedToWindow();
        if (!wanted) {
            releaseBlurDrawable();
            return;
        }
        if (mBlur == null) {
            ViewRootImpl root = mHost.getViewRootImpl();
            if (root == null) {
                return;
            }
            try {
                mBlur = root.createBackgroundBlurDrawable();
            } catch (RuntimeException e) {
                Log.w(TAG, "Backdrop blur unavailable, using the translucent fallback", e);
                mBlur = null;
                return;
            }
            mBlur.setBounds(getBounds());
        }
        mBlur.setBlurRadius(mSurface.blurRadiusPx);
    }

    private void releaseBlurDrawable() {
        if (mBlur != null) {
            mBlur.setVisible(false, false);
            mBlur = null;
        }
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
