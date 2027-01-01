/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.wm.shell.loxy;

import android.annotation.ColorInt;
import android.graphics.Color;
import android.view.View;
import android.window.SplashScreenView;

import com.android.internal.dynamicanimation.animation.FloatValueHolder;
import com.android.internal.dynamicanimation.animation.SpringAnimation;
import com.android.internal.dynamicanimation.animation.SpringForce;
import com.android.internal.graphics.ColorUtils;

/**
 * Item 348.7: the sheet an app is on until its first page is drawn. It has a breath of the app's own colour, so an app that
 * starts from nothing is not a black (or white) slab, and it gives way to the page with a spring.
 */
public final class LoxySplash {
    private static final float GREY = 0.18f;
    private static final float DARK_SATURATION = 0.70f;
    private static final float DARK_VALUE = 0.17f;
    private static final float LIGHT_SATURATION = 0.10f;
    private static final float STIFFNESS = 420f;
    /** How much the icon grows while it goes. */
    private static final float ICON_GROWS = 0.14f;
    private static final float ICON_GONE_AT = 0.55f;

    private LoxySplash() { }

    /**
     * Ground of the sheet: as dark or as light as the theme wants it ({@code theme}), in the colour of the icon's plate, or
     * of the drawing on it when the plate has no colour.
     */
    @ColorInt
    public static int ground(@ColorInt int theme, @ColorInt int plate, boolean plateIsGrey, @ColorInt int drawing) {
        float[] hsv = new float[3];
        Color.colorToHSV(theme, hsv);
        // the app has a colour of its own there
        if (hsv[1] > GREY && hsv[2] > GREY) return theme;
        Color.colorToHSV(plateIsGrey ? drawing : plate, hsv);
        if (hsv[1] < GREY || hsv[2] < GREY) return theme;
        if (ColorUtils.calculateLuminance(theme) < 0.2) {
            hsv[1] = Math.min(hsv[1], DARK_SATURATION);
            hsv[2] = DARK_VALUE;
        } else {
            hsv[1] *= LIGHT_SATURATION;
            hsv[2] = 1f;
        }
        return Color.HSVToColor(hsv);
    }

    /** The page is drawn: the sheet dissolves over it, its icon ahead of it. {@code done} runs once. */
    public static void leave(SplashScreenView sheet, Runnable done) {
        final View icon = sheet.getIconView();
        final View branding = sheet.getBrandingView();
        final float iconAlpha = icon != null ? icon.getAlpha() : 0f;
        final float brandingAlpha = branding != null ? branding.getAlpha() : 0f;
        sheet.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        final SpringAnimation spring = new SpringAnimation(new FloatValueHolder(0f));
        spring.setSpring(new SpringForce(1f).setStiffness(STIFFNESS)
                .setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY));
        spring.setMinimumVisibleChange(1f / 256f);
        spring.addUpdateListener((animation, p, velocity) -> {
            final float gone = Math.min(1f, p / ICON_GONE_AT);
            if (icon != null) {
                icon.setAlpha(iconAlpha * (1f - gone));
                icon.setScaleX(1f + ICON_GROWS * p);
                icon.setScaleY(1f + ICON_GROWS * p);
            }
            if (branding != null) branding.setAlpha(brandingAlpha * (1f - gone));
            sheet.setAlpha(1f - Math.min(1f, p));
        });
        spring.addEndListener((animation, cancelled, value, velocity) -> done.run());
        spring.start();
    }
}
