/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * Item 414: a colour is as pure as its hue can be, never mixed with white, black or grey. What the framework's own controls
 * need of com.loxy.common.LoxyTint (LoxyCommon): the same sums in OKLCH, and the body every control has (item 419): one flat
 * colour and the hairline on its edge.
 *
 * @hide
 */
public final class LoxyTint {
    /** Below this a colour counts as grey, black or white and is left alone. */
    private static final double GREY = 0.045;

    private LoxyTint() { }

    private static double linear(int v) {
        double c = v / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static double gamma(double c) {
        return c <= 0.0031308 ? 12.92 * c : 1.055 * Math.pow(c, 1 / 2.4) - 0.055;
    }

    /** {lightness 0..1, purity (0 = grey, about 0.3 at most), hue in degrees}. */
    public static double[] lch(int color) {
        double r = linear(Color.red(color));
        double g = linear(Color.green(color));
        double b = linear(Color.blue(color));
        double l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b);
        double m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b);
        double s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b);
        double a = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s;
        double bb = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s;
        double h = Math.toDegrees(Math.atan2(bb, a));
        return new double[] {0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s, Math.hypot(a, bb),
                h < 0 ? h + 360 : h};
    }

    private static double[] rgb(double l, double c, double h) {
        double a = c * Math.cos(Math.toRadians(h));
        double b = c * Math.sin(Math.toRadians(h));
        double x = Math.pow(l + 0.3963377774 * a + 0.2158037573 * b, 3);
        double y = Math.pow(l - 0.1055613458 * a - 0.0638541728 * b, 3);
        double z = Math.pow(l - 0.0894841775 * a - 1.2914855480 * b, 3);
        return new double[] {4.0767416621 * x - 3.3077115913 * y + 0.2309699292 * z,
                -1.2684380046 * x + 2.6097574011 * y - 0.3413193965 * z,
                -0.0041960863 * x - 0.7034186147 * y + 1.7076147010 * z};
    }

    private static boolean shown(double[] v) {
        for (double c : v) if (c < -0.0005 || c > 1.0005) return false;
        return true;
    }

    /** The colour of that lightness and hue, as pure as asked or as the screen can show. */
    public static int of(double l, double c, double h) {
        l = Math.max(0, Math.min(1, l));
        double[] v = rgb(l, c, h);
        if (!shown(v)) {
            double low = 0;
            double high = c;
            for (int i = 0; i < 14; i++) {
                double mid = (low + high) / 2;
                if (shown(rgb(l, mid, h))) low = mid;
                else high = mid;
            }
            v = rgb(l, low, h);
        }
        return Color.rgb(level(v[0]), level(v[1]), level(v[2]));
    }

    private static int level(double v) {
        return (int) Math.round(255 * Math.max(0, Math.min(1, gamma(Math.max(0, v)))));
    }

    /** The ground of something the colour only stands for: deep, not greyed. */
    public static int deep(int color, boolean dark) {
        double[] v = lch(color);
        if (v[1] < GREY) return dark ? 0xFF2A2A2E : 0xFFE9E9EE;
        return dark ? of(0.30, 0.115, v[2]) : of(0.925, 0.055, v[2]);
    }

    /** What reads on a body of this colour: white unless near-black reads clearly better (LoxyColors.onColor). */
    public static int on(int ground) {
        final float l = Color.luminance(ground | 0xFF000000);
        return 1.05f / (l + 0.05f) >= 3f ? Color.WHITE : 0xFF101012;
    }

    /**
     * A control's rounded body on [c]: one flat colour, [fill]'s, and the hairline on its edge. The Stüdyo parts' body
     * (com.loxy.parca.ParcaKenar) for the framework's controls.
     */
    static void body(Canvas c, Context context, Paint fill, RectF box, float radius, float alpha) {
        final float r = Math.min(radius, Math.min(box.width(), box.height()) / 2f);
        c.drawRoundRect(box, r, r, fill);
        LoxyEdge.draw(c, context, box, r, fill.getColor(), alpha);
    }
}
