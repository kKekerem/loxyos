/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.res.Resources;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import com.android.launcher3.BubbleTextView;
import com.android.launcher3.CellLayout;
import com.android.launcher3.Hotseat;
import com.android.launcher3.LauncherState;
import com.android.launcher3.Workspace;
import com.android.launcher3.celllayout.CellLayoutLayoutParams;
import com.android.launcher3.folder.FolderIcon;
import com.android.launcher3.uioverrides.QuickstepLauncher;
import com.android.quickstep.HomeVisibilityState;
import com.loxy.common.LoxySprings;

import java.util.ArrayList;
import java.util.List;

/**
 * Loxy unlock effects, played when the home screen appears because the keyguard went away:
 * <ul>
 * <li>Unlock zoom / slide (loxy_unlock_anim): home rows settle from 1.05x (zoom) or from a small
 * offset (slide) with springs, each row starting ~16 ms after the previous one.</li>
 * <li>Pressure ripple (loxy_fp_anim = pressure_ripple): an AGSL water ripple displacement on the
 * launcher root, from the fingerprint sensor (or bottom centre), with a spring driven ring.</li>
 * </ul>
 * Everything is spring driven, there is no fixed duration animator.
 */
public final class LoxyUnlockEffects implements HomeVisibilityState.VisibilityChangeListener {

    private static final String TAG = "LoxyUnlockEffects";

    private static final float ZOOM_START_SCALE = 1.05f;
    private static final float SLIDE_START_DP = 28f;
    private static final long ROW_STAGGER_MS = 16;
    private static final float RIPPLE_AMPLITUDE_DP = 18f;
    private static final float RIPPLE_WIDTH_DP = 56f;

    /** Water ripple: displaces pixels along the ring normal, with a soft crest highlight. */
    private static final String RIPPLE_SHADER =
            "uniform shader uContent;\n"
            + "uniform float2 uOrigin;\n"
            + "uniform float uRadius;\n"
            + "uniform float uAmplitude;\n"
            + "uniform float uWidth;\n"
            + "half4 main(float2 p) {\n"
            + "  float2 d = p - uOrigin;\n"
            + "  float dist = length(d);\n"
            + "  float x = (dist - uRadius) / uWidth;\n"
            + "  float wave = exp(-x * x) * sin(x * 3.14159);\n"
            + "  float2 dir = dist > 0.001 ? d / dist : float2(0.0, 0.0);\n"
            + "  float4 c = uContent.eval(p + dir * wave * uAmplitude);\n"
            + "  float glow = 0.05 * max(wave, 0.0) * clamp(uAmplitude / 18.0, 0.0, 1.0);\n"
            + "  c.rgb = c.rgb + float3(glow, glow, glow) * c.a;\n"
            + "  return half4(c);\n"
            + "}\n";

    private final QuickstepLauncher mLauncher;
    private final LoxyLauncherSettings mSettings;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final List<SpringAnimation> mRunning = new ArrayList<>();
    @Nullable private SpringAnimation mRippleAnim;
    @Nullable private View mRippleTarget;
    private boolean mDestroyed;

    public LoxyUnlockEffects(@NonNull QuickstepLauncher launcher) {
        mLauncher = launcher;
        mSettings = LoxyLauncherSettings.get(launcher);
    }

    @Override
    public boolean handleDesktopVisibilityOnlyChanges() {
        return false;
    }

    @Override
    public void onHomeVisibilityChanged(boolean isVisible, boolean keyguardGoingAwayOrWaking,
            boolean behindDesktop) {
        if (mDestroyed || !isVisible || !keyguardGoingAwayOrWaking || behindDesktop) {
            return;
        }
        if (!mLauncher.isInState(LauncherState.NORMAL)) {
            return;
        }
        try {
            playRowMotion();
        } catch (RuntimeException e) {
            Log.e(TAG, "Unlock motion failed", e);
            finishRowMotion();
        }
        if (mSettings.isPressureRippleEnabled() && Build.VERSION.SDK_INT >= 33) {
            try {
                playRipple();
            } catch (RuntimeException e) {
                Log.e(TAG, "Pressure ripple failed", e);
                clearRipple();
            }
        }
    }

    /** Stops everything and restores the views. */
    public void destroy() {
        mDestroyed = true;
        mHandler.removeCallbacksAndMessages(null);
        finishRowMotion();
        clearRipple();
    }

    // ------------------------------------------------------------------------- unlock zoom/slide

    private void playRowMotion() {
        finishRowMotion();
        boolean zoom = !LoxyLauncherSettings.UNLOCK_SLIDE.equals(mSettings.getUnlockAnim());
        Workspace<?> workspace = mLauncher.getWorkspace();
        Hotseat hotseat = mLauncher.getHotseat();
        if (workspace == null) {
            return;
        }
        View page = workspace.getPageAt(workspace.getCurrentPage());
        float[] spring = LoxySprings.tuned(mLauncher.getContentResolver(), LoxySprings.BASELINE);
        float density = mLauncher.getResources().getDisplayMetrics().density;

        if (zoom) {
            int maxRow = 0;
            if (page instanceof CellLayout) {
                ViewGroup items = ((CellLayout) page).getShortcutsAndWidgets();
                for (int i = 0; i < items.getChildCount(); i++) {
                    View child = items.getChildAt(i);
                    int row = rowOf(child);
                    maxRow = Math.max(maxRow, row);
                    startZoom(child, row, spring);
                }
            }
            if (hotseat != null) {
                ViewGroup items = hotseat.getShortcutsAndWidgets();
                for (int i = 0; i < items.getChildCount(); i++) {
                    startZoom(items.getChildAt(i), maxRow + 1, spring);
                }
            }
        } else {
            float offset = SLIDE_START_DP * density;
            if (page instanceof CellLayout) {
                startSlide(((CellLayout) page).getShortcutsAndWidgets(), offset, 0, spring);
            }
            if (hotseat != null) {
                startSlide(hotseat.getShortcutsAndWidgets(), offset, 1, spring);
            }
        }
    }

    /** Only icons are scaled: widgets may use their scale for scale-to-fit. */
    private static boolean isIcon(View child) {
        return child instanceof BubbleTextView || child instanceof FolderIcon;
    }

    private static int rowOf(View child) {
        if (child.getLayoutParams() instanceof CellLayoutLayoutParams lp) {
            return Math.max(0, lp.getCellY());
        }
        return 0;
    }

    private void startZoom(View view, int row, float[] spring) {
        if (!isIcon(view)) {
            return;
        }
        view.setScaleX(ZOOM_START_SCALE);
        view.setScaleY(ZOOM_START_SCALE);
        SpringAnimation sx = newSpring(view, DynamicAnimation.SCALE_X, 1f, spring);
        SpringAnimation sy = newSpring(view, DynamicAnimation.SCALE_Y, 1f, spring);
        mHandler.postDelayed(() -> {
            if (!mDestroyed) {
                sx.start();
                sy.start();
            }
        }, row * ROW_STAGGER_MS);
    }

    private void startSlide(View container, float offset, int row, float[] spring) {
        container.setTranslationY(offset);
        SpringAnimation ty = newSpring(container, DynamicAnimation.TRANSLATION_Y, 0f, spring);
        mHandler.postDelayed(() -> {
            if (!mDestroyed) {
                ty.start();
            }
        }, row * ROW_STAGGER_MS);
    }

    private SpringAnimation newSpring(View view, DynamicAnimation.ViewProperty property,
            float target, float[] spring) {
        SpringAnimation anim = new SpringAnimation(view, property, target);
        anim.getSpring()
                .setStiffness(spring[0])
                .setDampingRatio(Math.max(0.5f, spring[1]));
        anim.addEndListener((a, canceled, value, velocity) -> mRunning.remove(a));
        mRunning.add(anim);
        return anim;
    }

    private void finishRowMotion() {
        mHandler.removeCallbacksAndMessages(null);
        for (SpringAnimation anim : new ArrayList<>(mRunning)) {
            if (anim.isRunning()) {
                anim.cancel();
            }
        }
        mRunning.clear();
        // Restore final values in case springs never started.
        Workspace<?> workspace = mLauncher.getWorkspace();
        if (workspace != null) {
            View page = workspace.getPageAt(workspace.getCurrentPage());
            if (page instanceof CellLayout) {
                resetChildren(((CellLayout) page).getShortcutsAndWidgets());
            }
        }
        Hotseat hotseat = mLauncher.getHotseat();
        if (hotseat != null) {
            resetChildren(hotseat.getShortcutsAndWidgets());
        }
    }

    private static void resetChildren(ViewGroup group) {
        group.setTranslationY(0f);
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (isIcon(child)) {
                child.setScaleX(1f);
                child.setScaleY(1f);
            }
        }
    }

    // ------------------------------------------------------------------------- pressure ripple

    @RequiresApi(33)
    private void playRipple() {
        clearRipple();
        View target = mLauncher.getDragLayer();
        if (target == null || target.getWidth() <= 0 || target.getHeight() <= 0) {
            return;
        }
        float density = mLauncher.getResources().getDisplayMetrics().density;
        float w = target.getWidth();
        float h = target.getHeight();
        float[] origin = fingerprintLocation(w, h);
        float maxRadius = (float) Math.hypot(Math.max(origin[0], w - origin[0]),
                Math.max(origin[1], h - origin[1]));
        float maxAmplitude = RIPPLE_AMPLITUDE_DP * density;

        RuntimeShader shader = new RuntimeShader(RIPPLE_SHADER);
        shader.setFloatUniform("uOrigin", origin[0], origin[1]);
        shader.setFloatUniform("uWidth", RIPPLE_WIDTH_DP * density);
        shader.setFloatUniform("uRadius", 0f);
        shader.setFloatUniform("uAmplitude", maxAmplitude);
        target.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "uContent"));
        mRippleTarget = target;

        SpringAnimation ring = new SpringAnimation(new FloatValueHolder(0f));
        ring.setSpring(new SpringForce(maxRadius)
                .setStiffness(SpringForce.STIFFNESS_VERY_LOW * 1.6f)
                .setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY));
        ring.setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_PIXELS);
        ring.addUpdateListener((anim, value, velocity) -> {
            if (mRippleTarget == null) {
                return;
            }
            float progress = Math.min(1f, Math.max(0f, value / maxRadius));
            float decay = (1f - progress) * (1f - progress);
            shader.setFloatUniform("uRadius", value);
            shader.setFloatUniform("uAmplitude", maxAmplitude * decay);
            mRippleTarget.setRenderEffect(
                    RenderEffect.createRuntimeShaderEffect(shader, "uContent"));
        });
        ring.addEndListener((anim, canceled, value, velocity) -> clearRipple());
        mRippleAnim = ring;
        ring.start();
    }

    private void clearRipple() {
        SpringAnimation anim = mRippleAnim;
        mRippleAnim = null;
        if (anim != null && anim.isRunning()) {
            anim.cancel();
        }
        View target = mRippleTarget;
        mRippleTarget = null;
        if (target != null && Build.VERSION.SDK_INT >= 31) {
            target.setRenderEffect(null);
        }
    }

    /**
     * Under display fingerprint sensor centre from the framework config (x, y, radius), else the
     * bottom centre at 85% of the height.
     */
    private float[] fingerprintLocation(float w, float h) {
        try {
            Resources sys = Resources.getSystem();
            int id = sys.getIdentifier("config_udfps_sensor_props", "array", "android");
            if (id != 0) {
                int[] props = sys.getIntArray(id);
                if (props != null && props.length >= 2 && props[0] > 0 && props[1] > 0) {
                    int[] loc = new int[2];
                    mLauncher.getDragLayer().getLocationOnScreen(loc);
                    return new float[] {props[0] - loc[0], props[1] - loc[1]};
                }
            }
        } catch (RuntimeException e) {
            // fall through to the default position
        }
        return new float[] {w / 2f, h * 0.85f};
    }
}
