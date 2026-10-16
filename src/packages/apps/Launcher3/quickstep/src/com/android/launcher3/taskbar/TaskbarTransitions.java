/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.launcher3.taskbar;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;

import androidx.annotation.Nullable;

import com.android.launcher3.R;
import com.android.launcher3.loxy.LoxyLauncherSettings;
import com.android.launcher3.taskbar.navbutton.NearestTouchFrame;
import com.android.systemui.shared.statusbar.phone.BarTransitions;
import com.loxy.common.LoxyMaterial;

import java.io.PrintWriter;

/** Manages task bar transitions */
public class TaskbarTransitions extends BarTransitions implements
        TaskbarControllers.LoggableTaskbarController {

    private final TaskbarActivityContext mContext;

    private boolean mWallpaperVisible;

    private boolean mLightsOut;
    private boolean mAutoDim;
    private View mNavButtons;
    private float mDarkIntensity;

    private final NearestTouchFrame mView;

    /** Loxy: NAVBAR material layer, created the first time a non-opaque material is used. */
    @Nullable
    private LoxyNavbarBackground mLoxyBackground;
    private boolean mLoxyActive;

    public TaskbarTransitions(TaskbarActivityContext context, NearestTouchFrame view) {
        super(view, R.drawable.nav_background);

        mContext = context;
        mView = view;
    }

    void init() {
        mView.addOnLayoutChangeListener(
                (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                    mNavButtons = mView.findViewById(R.id.end_nav_buttons);
                    applyLightsOut(false, true);
                });
        mNavButtons = mView.findViewById(R.id.end_nav_buttons);

        applyModeBackground(-1, getMode(), false /*animate*/);
        applyLightsOut(false /*animate*/, true /*force*/);
        if (mContext.isPhoneButtonNavMode()) {
            mBarBackground.setOverrideAlpha(1);
        }
    }

    void setWallpaperVisibility(boolean visible) {
        mWallpaperVisible = visible;
        applyLightsOut(true, false);
    }

    @Override
    public void setAutoDim(boolean autoDim) {
        // Ensure we aren't in gestural nav if we are triggering auto dim
        if (autoDim && !mContext.isPhoneButtonNavMode()) {
            return;
        }
        if (mAutoDim == autoDim) return;
        mAutoDim = autoDim;
        applyLightsOut(true, false);
    }

    @Override
    protected void onTransition(int oldMode, int newMode, boolean animate) {
        super.onTransition(oldMode, newMode, animate);
        applyLightsOut(animate, false /*force*/);
    }

    private void applyLightsOut(boolean animate, boolean force) {
        // apply to lights out
        applyLightsOut(isLightsOut(getMode()), animate, force);
    }

    private void applyLightsOut(boolean lightsOut, boolean animate, boolean force) {
        if (!force && lightsOut == mLightsOut) return;

        mLightsOut = lightsOut;
        if (mNavButtons == null) return;

        // ok, everyone, stop it right there
        mNavButtons.animate().cancel();

        // Bump percentage by 10% if dark.
        float darkBump = mDarkIntensity / 10;
        final float navButtonsAlpha = lightsOut ? 0.6f + darkBump : 1f;

        if (!animate) {
            mNavButtons.setAlpha(navButtonsAlpha);
        } else {
            final int duration = lightsOut ? LIGHTS_OUT_DURATION : LIGHTS_IN_DURATION;
            mNavButtons.animate()
                    .alpha(navButtonsAlpha)
                    .setDuration(duration)
                    .start();
        }
    }

    void onDarkIntensityChanged(float darkIntensity) {
        mDarkIntensity = darkIntensity;
        if (mAutoDim) {
            applyLightsOut(false, true);
        }
        if (mLoxyBackground != null) {
            mLoxyBackground.setDarkIntensity(darkIntensity);
        }
    }

    /**
     * Loxy: applies the NAVBAR material (loxy_material_navbar). OPAQUE, the default, keeps the
     * AOSP background exactly as it is; any other material silences the AOSP mode colour and
     * draws the Loxy surface instead.
     *
     * @param settings the Loxy settings, or null outside the phone 3-button mode (the AOSP
     *                 background is then kept / restored).
     * @param edge one of the {@link LoxyNavbarBackground} EDGE_ constants (glass hairline side).
     */
    void updateLoxyMaterial(@Nullable LoxyLauncherSettings settings, int edge) {
        if (mLoxyBackground == null) {
            if (settings == null || settings.isOpaque(LoxyMaterial.NAVBAR)) {
                // Nothing to draw, keep the AOSP background object untouched.
                return;
            }
            mLoxyBackground = new LoxyNavbarBackground(mView);
            mLoxyBackground.setDarkIntensity(mDarkIntensity);
            // AOSP background first, the Loxy surface above it (below the buttons).
            mView.setBackground(new LayerDrawable(
                    new Drawable[] {mBarBackground, mLoxyBackground}));
        }
        mLoxyBackground.setEdge(edge);
        mLoxyActive = mLoxyBackground.updateMaterial(settings);
        // Default override alpha of the AOSP background is 1 (see init()).
        mBarBackground.setOverrideAlpha(mLoxyActive ? 0f : 1f);
    }

    /** Loxy: releases the material layer (blur region and listeners). */
    void destroyLoxyMaterial() {
        if (mLoxyBackground != null) {
            mLoxyBackground.release();
        }
        mLoxyActive = false;
    }

    @Override
    public void dumpLogs(String prefix, PrintWriter pw) {
        pw.println(prefix + "TaskbarTransitions:");

        pw.println(prefix + "\tmMode=" + getMode());
        pw.println(prefix + "\tmAlwaysOpaque: " + isAlwaysOpaque());
        pw.println(prefix + "\tmWallpaperVisible: " + mWallpaperVisible);
        pw.println(prefix + "\tmLightsOut: " + mLightsOut);
        pw.println(prefix + "\tmAutoDim: " + mAutoDim);
        pw.println(prefix + "\tbg overrideAlpha: " + mBarBackground.getOverrideAlpha());
        pw.println(prefix + "\tbg color: " + mBarBackground.getColor());
        pw.println(prefix + "\tbg frame: " + mBarBackground.getFrame());
        pw.println(prefix + "\tmLoxyActive: " + mLoxyActive);
    }
}
