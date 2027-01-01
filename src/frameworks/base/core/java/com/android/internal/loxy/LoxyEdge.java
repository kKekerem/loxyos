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
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemProperties;
import android.view.View;

/**
 * Items 349.3, 352 and 419: the line every solid part has on its edge, as the glass has. One hairline, as wide as whole
 * pixels are, at the very outside; light falls on it from above, so it is bright along the top and half transparent where
 * no light comes ({@link LoxyLine}). No rim, bevel, glow or shadow, nothing that runs inwards. Width, light and tone stand
 * in the glass file ({@link LoxyCam#solid}): one place for glass and for solid parts.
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

    /** What one thread draws with. */
    private static final class Pen {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF box = new RectF();
        final RectF shape = new RectF();
        final Outline outline = new Outline();
        final Matrix place = new Matrix();
        /** The line's light on a dark part and on a light one, and the line they were made for. */
        final Shader[] light = new Shader[2];
        LoxyCam.Line of;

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
     * @param ground the part's colour as the eye sees it
     * @param alpha how much of the part is there (0..1)
     */
    public static void draw(Canvas c, Context context, RectF box, float radius, @ColorInt int ground, float alpha) {
        // a see-through part has its whole edge; only one that is hardly there has hardly a line
        draw(c, context, box, radius, LoxyMaterial.cam(context).dark(ground), alpha * Math.min(1f, Color.alpha(ground) / 64f));
    }

    private static void draw(Canvas c, Context context, RectF box, float radius, boolean dark, float alpha) {
        final LoxyCam.Line line = LoxyMaterial.cam(context).solid();
        if (line.width <= 0f || alpha <= 0.004f || box.width() < 2f || box.height() < 2f) return;
        final float px = line.px(context.getResources().getDisplayMetrics().density);
        final float r = Math.max(0f, Math.min(radius, Math.min(box.width(), box.height()) / 2f));
        final Pen pen = PEN.get();
        if (pen.of != line) {
            pen.of = line;
            pen.light[0] = pen.light[1] = null;
        }
        final int i = dark ? 0 : 1;
        if (pen.light[i] == null) pen.light[i] = LoxyLine.light(line, dark);
        pen.place.setScale(1f, Math.max(px, r));
        pen.place.postTranslate(0f, box.top);
        pen.light[i].setLocalMatrix(pen.place);
        pen.paint.setShader(pen.light[i]);
        pen.paint.setAlpha(Math.round(255f * Math.min(1f, alpha)));
        pen.paint.setStrokeWidth(px);
        pen.box.set(box);
        pen.box.inset(px / 2f, px / 2f);
        c.drawRoundRect(pen.box, Math.max(0f, r - px / 2f), Math.max(0f, r - px / 2f), pen.paint);
    }

    /**
     * The line of something that is drawn as a thick stroke and has its own colour laid over the middle: where the line
     * shows, {@code ground} with the line on it, from {@code top} over {@code height} down.
     */
    static Shader light(Context context, float top, float height, @ColorInt int ground) {
        final LoxyCam cam = LoxyMaterial.cam(context);
        return LoxyLine.light(cam.solid(), cam.dark(ground), ground, top, height);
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
        // what colour a stock background has is not asked of it: its theme says whether it is a light part or a dark one
        draw(canvas, v.getContext(), pen.shape, o.mRadius, v.getResources().getConfiguration().isNightModeActive(), 1f);
    }
}
