/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.icu.text.MeasureFormat;
import android.icu.util.Measure;
import android.icu.util.MeasureUnit;

import com.loxy.common.LoxyCam;
import com.loxy.common.LoxyKeys;

import java.text.NumberFormat;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Item 337.2: the numbers of Loxy UI's sliders the way people read them ("1,1 dp", "%40", "45°", "0,5 sn"), whatever
 * whole numbers they are stored in. The unit of a value of the glass stands in its file ({@link LoxyCam#range}).
 */
public final class LoxyUnits {
    private enum Unit { NUMBER, PERCENT, DP, MILLISECONDS, HUNDREDTHS, TALL }

    /** The clock's height axis at its natural proportions. */
    private static final float TALL_AS_DRAWN = 700f;

    private static final Map<String, Unit> UNITS = new HashMap<>();

    private static void put(Unit unit, String... keys) {
        for (String k : keys) UNITS.put(k, unit);
    }

    static {
        put(Unit.PERCENT, "loxy_v_lock_clock_size", "loxy_v_lock_clock_width", "loxy_charge_height",
                "loxy_back_tap_sensitivity", "loxy_icon_size", LoxyKeys.ICON_DEPTH, LoxyKeys.ICON_TILT,
                LoxyKeys.ICON_SHADE, LoxyKeys.ICON_STRENGTH, "loxy_kb_height", LoxyKeys.MOTION_SPEED,
                LoxyKeys.MOTION_BOUNCE, LoxyKeys.MOTION_HOME_SCALE, LoxyKeys.MOTION_WALL_SCALE, LoxyKeys.MOTION_CORNER,
                LoxyKeys.MOTION_BLUR_LEVEL, "loxy_sb_battery_size");
        put(Unit.DP, "loxy_edge_width");
        put(Unit.MILLISECONDS, "loxy_pba_ms", "loxy_edge_duration");
        put(Unit.HUNDREDTHS, LoxyKeys.MOTION_MOVE_DAMPING, LoxyKeys.MOTION_SCALE_DAMPING);
        put(Unit.TALL, "loxy_v_lock_clock_tall");
    }

    private LoxyUnits() {}

    /** [value] of the setting [key] with its unit, in the phone's language. */
    public static String of(String key, float value) {
        LoxyCam.Range glass = LoxyCam.isKey(key) ? LoxyCam.range(key) : null;
        if (glass != null) return of(glass, value);
        Unit unit = UNITS.get(key);
        if (unit == null) unit = Unit.NUMBER;
        switch (unit) {
            case PERCENT:
                return percent(value / 100f, 0);
            case TALL:
                return percent(value / TALL_AS_DRAWN, 0);
            case DP:
                return number(value, 0) + " dp";
            case MILLISECONDS:
                return MeasureFormat.getInstance(Locale.getDefault(), MeasureFormat.FormatWidth.SHORT)
                        .format(new Measure(Math.round(value / 10f) / 100f, MeasureUnit.SECOND));
            case HUNDREDTHS:
                return number(value / 100f, 2);
            default:
                return number(value, 0);
        }
    }

    private static String of(LoxyCam.Range glass, float value) {
        int digits = 0;
        for (int s = glass.scale; s > 1; s /= 10) digits++;
        float v = value / glass.scale;
        switch (glass.unit) {
            case "yüzde":
                return percent(v / 100f, digits);
            case "derece":
                return number(v, digits) + "°";
            case "":
                return number(v, digits);
            default:
                return number(v, digits) + " " + glass.unit;
        }
    }

    private static String percent(float share, int digits) {
        NumberFormat f = NumberFormat.getPercentInstance();
        f.setMaximumFractionDigits(digits);
        return f.format(share);
    }

    private static String number(float value, int digits) {
        NumberFormat f = NumberFormat.getInstance();
        f.setMaximumFractionDigits(digits);
        return f.format(value);
    }
}
