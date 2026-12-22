/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.ContentResolver;
import android.content.Context;

import androidx.annotation.NonNull;

import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySprings;

/**
 * App open / close fine tuning, the Good Lock Home Up "App open animation tuning" equivalent
 * (LOXY_SIMGE_VE_ANIMASYON_SARTNAMESI.md §2.2). Read once per transition.
 *
 * <p>The window position follows the <b>move</b> spring, its size, crop and corners follow the
 * <b>scale</b> spring. The defaults follow One UI (item 283): the window slides with no
 * bounce (ζ = 1.0, k = 300, about 0.36 s) and grows with a slightly livelier scale spring; it
 * returns home with ζ = 0.85 (a light bounce). Every variant 0..9 uses these values: a variant
 * scales the stiffness and moves the damping by the difference of its Madde 24 preset to the
 * default preset, so the tuning applies to all of them. loxy_motion_speed (percent, default
 * 115) and loxy_motion_bounce (0..100, default 50) apply on top, relative to their defaults.
 */
public final class LoxyMotionTuning {

    public static final float MOVE_DAMPING_DEFAULT = 1.00f;
    // Item 283 (22 Dec): One UI's pace — short, no bounce past the screen; was 224 / 0.93 / 300
    public static final float MOVE_STIFFNESS_DEFAULT = 300f;
    public static final float SCALE_DAMPING_DEFAULT = 0.95f;
    public static final float SCALE_STIFFNESS_DEFAULT = 340f;
    public static final float WALL_SCALE_DEFAULT = 1.06f;
    public static final float HOME_SCALE_DEFAULT = 0.92f;
    public static final int CORNER_DEFAULT = 100;
    public static final int BLUR_LEVEL_DEFAULT = 40;

    /** Closing damping relative to the opening one (ζ 1.0 -> 0.85 at the defaults). */
    private static final float CLOSE_MOVE_DAMPING_DROP = 0.15f;
    private static final float CLOSE_SCALE_DAMPING_DROP = 0.08f;

    private static final int SPEED_DEFAULT = 115;
    private static final int BOUNCE_DEFAULT = 50;

    /** {stiffness, damping ratio} of the window position. */
    public final float[] move;
    /** {stiffness, damping ratio} of the window size, crop and corners. */
    public final float[] scale;
    /** Wallpaper zoom at the end of an app launch, 1.00..1.40. */
    public final float wallScale;
    /** Home content scale behind the opening app, 0.80..1.00. */
    public final float homeScale;
    /** Share of the icon shape -> screen corner morph, 0..1 (1 = full morph). */
    public final float corner;
    public final boolean iconBlur;
    public final boolean wallBlur;
    /** 0..1. */
    public final float blurLevel;

    private LoxyMotionTuning(float[] move, float[] scale, float wallScale, float homeScale,
            float corner, boolean iconBlur, boolean wallBlur, float blurLevel) {
        this.move = move;
        this.scale = scale;
        this.wallScale = wallScale;
        this.homeScale = homeScale;
        this.corner = corner;
        this.iconBlur = iconBlur;
        this.wallBlur = wallBlur;
        this.blurLevel = blurLevel;
    }

    /**
     * Tuning of {@code variant} (0..9) for an opening or closing transition. Never throws: a
     * missing or malformed key keeps its default.
     */
    @NonNull
    public static LoxyMotionTuning read(@NonNull Context context, int variant, boolean open) {
        ContentResolver cr = context.getContentResolver();
        float moveZ = floatOf(cr, LoxyKeys.MOTION_MOVE_DAMPING, MOVE_DAMPING_DEFAULT, 0.5f, 1f);
        float moveK = floatOf(cr, LoxyKeys.MOTION_MOVE_STIFFNESS, MOVE_STIFFNESS_DEFAULT,
                100f, 1500f);
        float scaleZ = floatOf(cr, LoxyKeys.MOTION_SCALE_DAMPING, SCALE_DAMPING_DEFAULT,
                0.5f, 1f);
        float scaleK = floatOf(cr, LoxyKeys.MOTION_SCALE_STIFFNESS, SCALE_STIFFNESS_DEFAULT,
                100f, 1500f);

        int v = (variant < 0 || variant >= LoxySprings.APP_VARIANTS.length) ? 0 : variant;
        float[] base = LoxySprings.APP_VARIANTS[0];
        float[] preset = LoxySprings.APP_VARIANTS[v];
        float kFactor = preset[0] / base[0];
        float zShift = preset[1] - base[1];

        float speed = intOf(cr, LoxyKeys.MOTION_SPEED, SPEED_DEFAULT, 30, 300)
                / (float) SPEED_DEFAULT;
        float bounceShift = (intOf(cr, LoxyKeys.MOTION_BOUNCE, BOUNCE_DEFAULT, 0, 100)
                - BOUNCE_DEFAULT) / 250f;
        float kScale = kFactor * speed * speed;
        float zMove = moveZ + zShift - bounceShift - (open ? 0f : CLOSE_MOVE_DAMPING_DROP);
        float zScale = scaleZ + zShift - bounceShift - (open ? 0f : CLOSE_SCALE_DAMPING_DROP);

        float[] move = {clamp(moveK * kScale, 40f, 4000f), clamp(zMove, 0.35f, 1.2f)};
        float[] scale = {clamp(scaleK * kScale, 40f, 4000f), clamp(zScale, 0.35f, 1.2f)};

        float wall = floatOf(cr, LoxyKeys.MOTION_WALL_SCALE, WALL_SCALE_DEFAULT, 1f, 1.4f);
        float home = floatOf(cr, LoxyKeys.MOTION_HOME_SCALE, HOME_SCALE_DEFAULT, 0.8f, 1f);
        float corner = intOf(cr, LoxyKeys.MOTION_CORNER, CORNER_DEFAULT, 0, 100) / 100f;
        // Blur costs fluidity; weak GPUs (quality tier 2+) never blur.
        boolean weak = intOf(cr, LoxyKeys.QUALITY_TIER, 0, 0, 3) >= 2;
        boolean iconBlur = !weak && intOf(cr, LoxyKeys.MOTION_ICON_BLUR, 0, 0, 1) != 0;
        boolean wallBlur = !weak && intOf(cr, LoxyKeys.MOTION_WALL_BLUR, 0, 0, 1) != 0;
        float blurLevel = intOf(cr, LoxyKeys.MOTION_BLUR_LEVEL, BLUR_LEVEL_DEFAULT, 0, 100)
                / 100f;
        return new LoxyMotionTuning(move, scale, wall, home, corner, iconBlur, wallBlur,
                blurLevel);
    }

    private static float floatOf(ContentResolver cr, String key, float def, float min,
            float max) {
        try {
            String s = LoxyKeys.getString(cr, key, null);
            if (s == null) {
                return def;
            }
            float f = Float.parseFloat(s.trim().replace(',', '.'));
            if (Float.isNaN(f) || Float.isInfinite(f)) {
                return def;
            }
            return clamp(f, min, max);
        } catch (RuntimeException e) {
            return def;
        }
    }

    private static int intOf(ContentResolver cr, String key, int def, int min, int max) {
        float f = floatOf(cr, key, def, min, max);
        return Math.round(f);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
