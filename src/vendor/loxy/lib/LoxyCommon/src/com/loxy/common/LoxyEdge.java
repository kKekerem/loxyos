/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.common;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.provider.Settings;

/**
 * Item 349.3: the edge every solid object has: a razor-thin line of the object's own tone with the light of the top left
 * on it. The same line, light and numbers as the edge of the system's glass (LoxyMaterial in the framework), so a card and
 * a glass button beside it are cut from the same thing. Never wide, no bevel, no glow; all the light stays in the line.
 *
 * <p>{@link #draw} for what draws itself, {@link Card} as the background of a view. Glass has this edge already.
 */
public final class LoxyEdge {
    private static final float LIGHT = 0.45f;
    /** Lighter than this the line is a deeper tone of the object, darker than this a lighter one. */
    private static final float LIGHT_GROUND = 0.78f;
    /**
     * How many times {@code shift} the line of a light object is deeper: a white card lies on a page hardly darker than
     * itself, where the glass's own shift would be the page's colour and the line could not be seen.
     */
    private static final float LIGHT_DEPTH = 2.2f;

    private static float sWidth = 0.5f;
    private static float sGain = 1f;
    private static float sBack = 0.5f;
    private static float sShift = 0.07f;

    private static final String LINE = ""
            + "uniform float4 uBox;\n"
            + "uniform float uRadius;\n"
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
            + "  float d = dot(n, float2(-0.70710678));\n"
            + "  float h = clamp(uGain * pow(max(0.0, d), 1.6) + uBack * pow(max(0.0, -d), 1.6), 0.0, 1.0);\n"
            + "  float3 c = uGround.rgb;\n"
            + "  float3 o = dot(c, float3(0.2126, 0.7152, 0.0722)) > 0.78 ? c * (1.0 - 2.2 * uShift * (1.0 - h))\n"
            + "      : c + (1.0 - c) * min(uShift + h, 1.0);\n"
            + "  return half4(half3(o * uGround.a), half(uGround.a));\n"
            + "}\n";

    /** What one thread draws with: pictures are also made off the main thread. */
    private static final class Pen {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF box = new RectF();
        final RectF row = new RectF();
        final Path middle = new Path();
        RuntimeShader line;
        boolean noShader;

        Pen() {
            paint.setStyle(Paint.Style.STROKE);
        }
    }

    private static final ThreadLocal<Pen> PEN = ThreadLocal.withInitial(Pen::new);

    private LoxyEdge() { }

    /** Takes the line's numbers from Loxy UI (the glass page: one setting for glass and for solid objects). */
    public static void follow(Context context) {
        ContentResolver cr = context.getContentResolver();
        sGain = read(cr, "loxy_cam_serit", 1f);
        sWidth = read(cr, "loxy_cam_serit_eni", 0.5f);
        sShift = read(cr, "loxy_cam_serit_ton", 0.07f);
        sBack = read(cr, "loxy_cam_serit_karsi", 0.5f);
    }

    private static float read(ContentResolver cr, String key, float def) {
        try {
            int v = Settings.Secure.getInt(cr, key, Integer.MIN_VALUE);
            return v == Integer.MIN_VALUE ? def : v / 100f;
        } catch (RuntimeException e) {
            return def;
        }
    }

    /**
     * The line inside the edge of a rounded box.
     *
     * @param ground the object's colour (its alpha counts too)
     * @param unit pixels of one dp where the object is drawn
     */
    public static void draw(Canvas c, RectF box, float radius, int ground, float alpha, float unit) {
        float w = sWidth * unit;
        float a = alpha * Color.alpha(ground) / 255f;
        if (w <= 0f || a <= 0.004f || box.width() < 2f || box.height() < 2f) return;
        // never thinner than a pixel; a small drawing of the object gets a fainter line instead
        float px = Math.max(1f, w);
        Pen pen = PEN.get();
        prepare(pen, c, box, radius, ground, a * Math.min(1f, w / px));
        pen.paint.setStrokeWidth(px);
        pen.box.set(box);
        pen.box.inset(px / 2f, px / 2f);
        float r = Math.max(0f, Math.min(radius, Math.min(box.width(), box.height()) / 2f) - px / 2f);
        c.drawRoundRect(pen.box, r, r, pen.paint);
        pen.paint.setShader(null);
    }

    /** How far inside the object's outline the middle of the line runs. */
    public static float inset(float unit) {
        return Math.max(1f, sWidth * unit) / 2f;
    }

    /**
     * The same for an object with another outline: {@code middle} is that outline {@link #inset} smaller on each side;
     * {@code box} and {@code radius} are the object's own and tell where its light falls.
     */
    public static void draw(Canvas c, Path middle, RectF box, float radius, int ground, float alpha, float unit) {
        float w = sWidth * unit;
        float a = alpha * Color.alpha(ground) / 255f;
        if (w <= 0f || a <= 0.004f || box.width() < 2f || box.height() < 2f) return;
        float px = Math.max(1f, w);
        Pen pen = PEN.get();
        prepare(pen, c, box, radius, ground, a * Math.min(1f, w / px));
        pen.paint.setStrokeWidth(px);
        c.drawPath(middle, pen.paint);
        pen.paint.setShader(null);
    }

    /**
     * The line of one row of a card made of rows: the card's own edge only, nothing between its rows.
     *
     * @param first the row has the card's upper corners
     * @param last the row has the card's lower corners
     */
    public static void row(Canvas c, RectF row, float radius, boolean first, boolean last, int ground, float alpha,
            float unit) {
        Pen pen = PEN.get();
        float over = radius * 2f + unit;
        pen.row.set(row.left, first ? row.top : row.top - over, row.right, last ? row.bottom : row.bottom + over);
        float in = inset(unit);
        pen.box.set(pen.row);
        pen.box.inset(in, in);
        pen.middle.rewind();
        LoxySquircle.addRect(pen.middle, pen.box, Math.max(0f, Math.min(radius, pen.box.height() / 2f) - in),
                LoxySquircle.N_CARD);
        boolean cut = !first || !last;
        int save = cut ? c.save() : 0;
        if (cut) c.clipRect(row);
        draw(c, pen.middle, pen.row, radius, ground, alpha, unit);
        if (cut) c.restoreToCount(save);
    }

    /** A filled object with its line: what {@link LoxySquircle#draw} draws, finished. */
    public static void body(Canvas c, RectF r, float radius, Paint fill, float unit) {
        LoxySquircle.draw(c, r, radius, fill);
        row(c, r, radius, true, true, fill.getColor() | 0xFF000000, fill.getAlpha() / 255f, unit);
    }

    private static void prepare(Pen pen, Canvas c, RectF box, float radius, int ground, float alpha) {
        pen.paint.setAlpha(255);
        if (c.isHardwareAccelerated() && !pen.noShader) {
            try {
                if (pen.line == null) pen.line = new RuntimeShader(LINE);
                pen.line.setFloatUniform("uBox", box.left, box.top, box.width(), box.height());
                pen.line.setFloatUniform("uRadius", radius);
                pen.line.setFloatUniform("uGain", LIGHT * sGain);
                pen.line.setFloatUniform("uBack", LIGHT * sBack);
                pen.line.setFloatUniform("uShift", sShift);
                pen.line.setFloatUniform("uGround", Color.red(ground) / 255f, Color.green(ground) / 255f,
                        Color.blue(ground) / 255f, alpha);
                pen.paint.setShader(pen.line);
                return;
            } catch (RuntimeException e) {
                pen.noShader = true;
            }
        }
        pen.paint.setShader(light(box, ground, alpha));
    }

    /** The same light as a gradient along the diagonal of {@code box}: for pictures made in software and for curved lines. */
    public static Shader light(RectF box, int ground, float alpha) {
        float side = (float) Math.pow(0.70710678, 1.6);
        int near = tone(ground, LIGHT * sGain, alpha);
        int side1 = tone(ground, LIGHT * sGain * side, alpha);
        int none = tone(ground, 0f, alpha);
        int side2 = tone(ground, LIGHT * sBack * side, alpha);
        float d = Math.min(box.width(), box.height());
        return new LinearGradient(box.left, box.top, box.left + d, box.top + d,
                new int[] {near, side1, none, side2}, new float[] {0f, 0.3f, 0.75f, 1f}, Shader.TileMode.CLAMP);
    }

    /** The object's tone where {@code light} (0..1) falls on its edge. */
    public static int tone(int ground, float light, float alpha) {
        float l = (0.2126f * Color.red(ground) + 0.7152f * Color.green(ground) + 0.0722f * Color.blue(ground)) / 255f;
        return Color.argb(Math.round(255f * Math.max(0f, Math.min(1f, alpha))), channel(Color.red(ground), l, light),
                channel(Color.green(ground), l, light), channel(Color.blue(ground), l, light));
    }

    private static int channel(int value, float ground, float light) {
        float c = value / 255f;
        float o = ground > LIGHT_GROUND ? c * (1f - LIGHT_DEPTH * sShift * (1f - light))
                : c + (1f - c) * Math.min(sShift + light, 1f);
        return Math.round(255f * Math.max(0f, Math.min(1f, o)));
    }

    /** A solid object as a view's background: its body, its line and its outline. */
    public static final class Card extends Drawable {
        private final Paint mBody = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mBox = new RectF();
        private final float mUnit;
        private float mRadius;
        private int mColor;
        private int mAlpha = 255;

        /** @param radiusDp the corner, negative = half the short side */
        public Card(Context context, int color, float radiusDp) {
            mUnit = context.getResources().getDisplayMetrics().density;
            mRadius = radiusDp;
            mColor = color;
            follow(context);
        }

        public void setColor(int color) {
            if (color == mColor) return;
            mColor = color;
            invalidateSelf();
        }

        public int getColor() {
            return mColor;
        }

        public void setRadius(float dp) {
            if (dp == mRadius) return;
            mRadius = dp;
            invalidateSelf();
        }

        private float radius() {
            float half = Math.min(getBounds().width(), getBounds().height()) / 2f;
            return mRadius < 0f ? half : Math.min(half, mRadius * mUnit);
        }

        @Override
        public void draw(Canvas c) {
            mBox.set(getBounds());
            if (mBox.isEmpty()) return;
            float r = radius();
            mBody.setColor(mColor);
            mBody.setAlpha(Color.alpha(mColor) * mAlpha / 255);
            body(c, mBox, r, mBody, mUnit);
        }

        @Override
        public void getOutline(Outline outline) {
            Rect b = getBounds();
            outline.setRoundRect(b, radius());
            outline.setAlpha(Color.alpha(mColor) == 255 ? mAlpha / 255f : 0f);
        }

        @Override
        public void setAlpha(int alpha) {
            mAlpha = alpha;
            invalidateSelf();
        }

        @Override
        public int getAlpha() {
            return mAlpha;
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            mBody.setColorFilter(filter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
