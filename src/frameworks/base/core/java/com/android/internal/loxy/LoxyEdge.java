/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.annotation.ColorInt;
import android.app.ActivityThread;
import android.app.Application;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemProperties;
import android.view.View;

/**
 * Items 349.3 / 352 (user, 23 Dec 2026: "her parçanın kenarına ince bir jilet çizgi ve ışık"): the line every solid part
 * has on its edge, as the glass has. It is razor thin, a slightly shifted tone of the part itself (deeper on a light
 * part, lighter on a dark one), with the light of the top left falling on it; no rim, bevel, glow or shadow. Width,
 * light and tone are the ones of Loxy UI's glass page: one setting for glass and for solid parts.
 *
 * <p>Two ways in:
 * <ul>
 *   <li>{@link #draw}: a control that paints itself (switch, slider, marks, segments) draws the line on what it painted,
 *       whose colour it knows.</li>
 *   <li>{@link #auto}: the rounded, filled background of any view in a system app (cards, buttons, fields, chips) gets
 *       it by itself, so that no system app is left with bare stock shapes. Views that have the line already are left
 *       alone. {@code persist.loxy.kenar=aosp} turns this off.</li>
 * </ul>
 * The same line for apps that build against the SDK is com.loxy.common.LoxyEdge.
 * @hide
 */
public final class LoxyEdge {

    private static final float LIGHT = 0.45f;
    /** Lighter than this the line is a deeper tone of the part, darker than this a lighter one. */
    private static final float LIGHT_GROUND = 0.78f;
    /**
     * How many times {@code shift} the line of a light part is deeper: a white card lies on a page hardly darker than
     * itself, where the glass's own shift would be the page's colour and the line could not be seen.
     */
    private static final float LIGHT_DEPTH = 2.2f;

    private static final String LINE = ""
            + "uniform float4 uBox;\n"
            + "uniform float uRadius;\n"
            + "uniform float2 uLight;\n"
            + "uniform float uGain;\n"
            + "uniform float uBack;\n"
            + "uniform float uShift;\n"
            + "uniform float4 uGround;\n"
            + "half4 main(float2 xy) {\n"
            + "  float2 hb = uBox.zw * 0.5;\n"
            + "  float2 p = xy - uBox.xy - hb;\n"
            + "  float r = min(uRadius, min(hb.x, hb.y));\n"
            + "  float2 q = abs(p) - (hb - r);\n"
            + "  float2 n = q.x > 0.0 && q.y > 0.0 ? normalize(q)\n"
            + "      : q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0);\n"
            + "  n *= float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);\n"
            + "  float d = -dot(n, uLight);\n"
            + "  float h = clamp(uGain * pow(max(0.0, d), 1.6) + uBack * pow(max(0.0, -d), 1.6), 0.0, 1.0);\n"
            + "  float3 c = uGround.rgb;\n"
            + "  float3 o = dot(c, float3(0.2126, 0.7152, 0.0722)) > 0.78 ? c * (1.0 - 2.2 * uShift * (1.0 - h))\n"
            + "      : c + (1.0 - c) * min(uShift + h, 1.0);\n"
            + "  return half4(half3(o * uGround.a), half(uGround.a));\n"
            + "}\n";

    /** What one thread draws with. */
    private static final class Pen {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF box = new RectF();
        final RectF shape = new RectF();
        final Path path = new Path();
        final Outline outline = new Outline();
        final LoxyMaterial.Surface blend = new LoxyMaterial.Surface();
        RuntimeShader line;
        boolean noShader;

        Pen() {
            paint.setStyle(Paint.Style.STROKE);
        }
    }

    private static final ThreadLocal<Pen> PEN = ThreadLocal.withInitial(Pen::new);

    private LoxyEdge() { }

    // ------------------------------------------------------------------ on what a control painted

    /**
     * The line inside the edge of a rounded box.
     *
     * @param ground the part's colour (its alpha counts too)
     * @param alpha how much of the part is there (0..1)
     */
    public static void draw(Canvas c, Context context, RectF box, float radius, @ColorInt int ground, float alpha) {
        final LoxyMaterial.Params p = LoxyMaterial.params(context);
        final float w = p.edgeWidthDp * context.getResources().getDisplayMetrics().density;
        final float a = alpha * Color.alpha(ground) / 255f;
        if (w <= 0f || a <= 0.004f || box.width() < 2f || box.height() < 2f) return;
        // never thinner than a pixel; on a coarse screen the line gets fainter instead
        final float px = Math.max(1f, w);
        final Pen pen = PEN.get();
        shade(pen, c, p, box, radius, ground, a * Math.min(1f, w / px));
        pen.paint.setStrokeWidth(px);
        pen.box.set(box);
        pen.box.inset(px / 2f, px / 2f);
        final float r = Math.max(0f, Math.min(radius, Math.min(box.width(), box.height()) / 2f) - px / 2f);
        c.drawRoundRect(pen.box, r, r, pen.paint);
        pen.paint.setShader(null);
    }

    private static void shade(Pen pen, Canvas c, LoxyMaterial.Params p, RectF box, float radius, int ground,
            float alpha) {
        final float gain = LIGHT * p.edgeGain;
        final float back = LIGHT * p.edgeBack;
        if (c.isHardwareAccelerated() && !pen.noShader) {
            try {
                if (pen.line == null) pen.line = new RuntimeShader(LINE);
                final RuntimeShader s = pen.line;
                final double turn = Math.toRadians(p.lightDeg);
                s.setFloatUniform("uBox", box.left, box.top, box.width(), box.height());
                s.setFloatUniform("uRadius", radius);
                s.setFloatUniform("uLight", (float) Math.cos(turn), (float) Math.sin(turn));
                s.setFloatUniform("uGain", gain);
                s.setFloatUniform("uBack", back);
                s.setFloatUniform("uShift", p.edgeShift);
                s.setFloatUniform("uGround", Color.red(ground) / 255f, Color.green(ground) / 255f,
                        Color.blue(ground) / 255f, alpha);
                pen.paint.setShader(s);
                return;
            } catch (RuntimeException e) {
                pen.noShader = true;
            }
        }
        // a picture made in software: the same light along the diagonal of the box
        final float side = 0.574f;
        final float d = Math.min(box.width(), box.height());
        pen.paint.setShader(new LinearGradient(box.left, box.top, box.left + d, box.top + d,
                new int[] {tone(ground, gain, p.edgeShift, alpha), tone(ground, gain * side, p.edgeShift, alpha),
                        tone(ground, 0f, p.edgeShift, alpha), tone(ground, back * side, p.edgeShift, alpha)},
                new float[] {0f, 0.3f, 0.75f, 1f}, Shader.TileMode.CLAMP));
    }

    private static int tone(int ground, float light, float shift, float alpha) {
        final float l = (0.2126f * Color.red(ground) + 0.7152f * Color.green(ground) + 0.0722f * Color.blue(ground))
                / 255f;
        return Color.argb(Math.round(255f * Math.max(0f, Math.min(1f, alpha))),
                channel(Color.red(ground), l, light, shift), channel(Color.green(ground), l, light, shift),
                channel(Color.blue(ground), l, light, shift));
    }

    private static int channel(int value, float ground, float light, float shift) {
        final float c = value / 255f;
        final float o = ground > LIGHT_GROUND ? c * (1f - LIGHT_DEPTH * shift * (1f - light))
                : c + (1f - c) * Math.min(shift + light, 1f);
        return Math.round(255f * Math.max(0f, Math.min(1f, o)));
    }

    // ------------------------------------------------------------------ on every filled background of a system app

    /** A part is at least this large on its short side: dots, bars and dividers are not parts. */
    private static final float LEAST_DP = 24f;

    private static final int UNKNOWN = 0;
    private static final int ON = 1;
    private static final int OFF = 2;
    private static int sAuto;

    /**
     * Whether the backgrounds of this process get the line. The home screen and the system's own surfaces place it
     * themselves (their layers move, clip and turn to glass), and other people's apps keep their own look.
     */
    private static boolean auto() {
        if (sAuto != UNKNOWN) return sAuto == ON;
        final Application app = ActivityThread.currentApplication();
        // the process is not an app yet: ask again
        if (app == null) return false;
        final ApplicationInfo info = app.getApplicationInfo();
        final String name = info.packageName;
        final boolean on = info.isSystemApp() && !"com.android.systemui".equals(name) && !"android".equals(name)
                && !"com.android.launcher3".equals(name)
                && !"aosp".equals(SystemProperties.get("persist.loxy.kenar", ""));
        sAuto = on ? ON : OFF;
        return on;
    }

    /**
     * View.drawBackground, last: the line on [background] when it is a filled, rounded shape. A part that brings its own
     * line (Loxy's drawables, {@link View#setLoxyEdge}, glass) is left alone; so are rows of one card, which must not get
     * lines between them, and shapes as large as the window.
     */
    public static void auto(View v, Drawable background, Canvas canvas) {
        if (sAuto == OFF || !auto() || v.isLoxyEdge() || background.getAlpha() < 250) return;
        final float d = v.getResources().getDisplayMetrics().density;
        final int w = v.getWidth();
        final int h = v.getHeight();
        if (Math.min(w, h) < LEAST_DP * d) return;
        if (background.getClass().getName().startsWith("com.loxy.")
                || background.getClass().getName().contains(".loxy.")) {
            return;
        }
        final Pen pen = PEN.get();
        final Outline o = pen.outline;
        o.setEmpty();
        o.setAlpha(1f);
        background.getOutline(o);
        // see-through shapes (a ripple's mask, a highlight) report less than 1; a path is a row with corners of its own
        if (o.mMode != Outline.MODE_ROUND_RECT || o.getAlpha() < 0.98f || o.mRadius < 4f * d) return;
        if (Math.min(o.mRect.width(), o.mRect.height()) < LEAST_DP * d) return;
        // a whole screen is a ground, not a part
        final android.util.DisplayMetrics m = v.getResources().getDisplayMetrics();
        if (o.mRect.width() >= m.widthPixels && o.mRect.height() >= m.heightPixels * 0.7f) return;
        pen.shape.set(o.mRect);
        pen.path.rewind();
        pen.path.addRoundRect(pen.shape, o.mRadius, o.mRadius, Path.Direction.CW);
        pen.blend.drawEdge(canvas, v.getContext(), pen.path, pen.shape, o.mRadius, 255);
    }
}
