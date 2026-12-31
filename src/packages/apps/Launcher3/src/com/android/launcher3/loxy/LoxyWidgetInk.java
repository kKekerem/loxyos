/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RuntimeColorFilter;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.loxy.common.LoxyGlassShader;
import com.loxy.common.LoxyIconTones;

/**
 * Item 287: what a widget shows, in the one colour of the icons around it. With the clear and the tinted icons a
 * widget's own ground is taken off and its body is the system's glass; the text and the pictures a widget made for its
 * own ground (black on white, say) would be lost on it. Everything that differs from that ground becomes ink here, as
 * strong as it differs: the same reading as {@link com.loxy.common.LoxyIconGlyph} gives an app's icon.
 */
public final class LoxyWidgetInk {
    private static final String INK = ""
            + "uniform half3 ground;\n"
            + "uniform float far;\n"
            + "uniform half3 ink;\n"
            + "half4 main(half4 c) {\n"
            + "  if (c.a < 0.004) return half4(0);\n"
            + "  float3 d = float3(c.rgb / c.a) - float3(ground);\n"
            + "  float t = clamp((sqrt(dot(d * d, float3(0.30, 0.55, 0.15))) / far - 0.03) / 0.62, 0.0, 1.0);\n"
            + "  float a = float(c.a) * t * (2.0 - t);\n"
            + "  return half4(float4(float3(ink) * a, a));\n"
            + "}\n";

    /**
     * Item 366: the same reading as {@link LoxyIconTones} gives an icon, for a picture that changes on every frame: the
     * ground is known, the rest finds its shade by how far and which way it lies from it.
     */
    private static final String TONES = ""
            + "uniform half3 ground;\n"
            + "uniform float way;\n"        // 1: light drawing, -1: dark drawing, 0: both stand out
            + "uniform float far;\n"
            + "uniform float picture;\n"    // 1: no ground, light and dark stay what they are
            + "uniform float own;\n"
            + "uniform half3 s0;\n"
            + "uniform half3 s1;\n"
            + "uniform half3 s2;\n"
            + "uniform half3 s3;\n"
            + "uniform half3 s4;\n"
            + "const float P = " + LoxyIconTones.PLATE / 255f + ";\n"
            + "float light(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }\n"
            + "half4 main(half4 c) {\n"
            + "  if (c.a < 0.004) return half4(0);\n"
            + "  float3 o = clamp(float3(c.rgb / c.a), 0.0, 1.0);\n"
            + "  float3 d = o - float3(ground);\n"
            + "  float dl = light(d);\n"
            + "  float apart = sqrt(max(0.0, dot(d * d, float3(0.30, 0.55, 0.15))));\n"
            + "  float v = way == 0.0 ? apart : way * dl + 0.55 * sqrt(max(0.0, apart * apart - dl * dl));\n"
            + "  float t = v > 0.0 ? P + (1.0 - P) * pow(min(1.0, v / far), 0.80) : max(0.03, P + 0.75 * v);\n"
            + "  t = mix(t, 0.10 + 0.88 * light(o), picture);\n"
            + "  float u = clamp((t - P) / (1.0 - P), 0.0, 1.0) * 3.0;\n"
            + "  float3 m = mix(float3(s0), float3(s1), clamp(t / P, 0.0, 1.0));\n"
            + "  m = mix(m, float3(s2), clamp(u, 0.0, 1.0));\n"
            + "  m = mix(m, float3(s3), clamp(u - 1.0, 0.0, 1.0));\n"
            + "  m = mix(m, float3(s4), clamp(u - 2.0, 0.0, 1.0));\n"
            + "  m = clamp(mix(m, light(m) + (o - light(o)), own), 0.0, 1.0);\n"
            + "  return half4(float4(m * float(c.a), float(c.a)));\n"
            + "}\n";

    private LoxyWidgetInk() {}

    /**
     * Shows [content], its ground with it, in the shades of [plate].
     *
     * @param ground what the content stands on; 0: nothing of its own, or a picture from edge to edge
     */
    public static void setTones(@NonNull View content, int plate, float strength, int ground) {
        final float p = LoxyIconTones.PLATE / 255f;
        final boolean light = ground == 0 || LoxyIconTones.lightInk(plate);
        shades(content, new int[] {LoxyIconTones.at(plate, 0f, light), plate,
                LoxyIconTones.at(plate, p + (1f - p) / 3f, light),
                LoxyIconTones.at(plate, p + (1f - p) * 2f / 3f, light), LoxyIconTones.at(plate, 1f, light)},
                strength, ground);
    }

    /**
     * Item 396: a widget that paints its own ground inside itself (a picture, a card) in the icons' two colours: its
     * light and dark stay what they are, from the plate's colour over the drawing's to a lighter one of the same. In
     * one ink everything opaque came out as a single slab of colour.
     */
    public static void setTint(@NonNull View content, int plate, int glyph, int ground) {
        shades(content, new int[] {mix(plate, 0xFF000000, 0.5f), plate, mix(plate, glyph, 0.55f), glyph,
                mix(glyph, 0xFFFFFFFF, 0.45f)}, 1f, ground);
    }

    private static int mix(int a, int b, float q) {
        return Color.rgb(Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * q),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * q),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * q));
    }

    private static void shades(View content, int[] five, float strength, int ground) {
        final RuntimeColorFilter f = new RuntimeColorFilter(TONES);
        final float r = Color.red(ground) / 255f, g = Color.green(ground) / 255f, b = Color.blue(ground) / 255f;
        final float gl = 0.2126f * r + 0.7152f * g + 0.0722f * b;
        final float most = Math.max(r, Math.max(g, b)), least = Math.min(r, Math.min(g, b));
        // on a strong colour of middle brightness either black or white text is usual
        final float way = most - least > 0.35f && gl > 0.35f && gl < 0.80f ? 0f : gl > 0.55f ? -1f : 1f;
        f.setFloatUniform("ground", r, g, b);
        f.setFloatUniform("way", way);
        f.setFloatUniform("far", Math.max(0.24f, 0.88f * (way == 0f ? 0.55f : way < 0f ? gl : 1f - gl)));
        f.setFloatUniform("picture", ground == 0 ? 1f : 0f);
        f.setFloatUniform("own", 1f - Math.max(0f, Math.min(1f, strength)));
        for (int i = 0; i < 5; i++) shade(f, "s" + i, five[i]);
        final Paint paint = new Paint();
        paint.setColorFilter(f);
        content.setLayerType(View.LAYER_TYPE_HARDWARE, paint);
    }

    private static void shade(RuntimeColorFilter f, String name, int c) {
        f.setFloatUniform(name, Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f);
    }

    /** The icon look when it is the colour filter (item 366), else null. */
    @Nullable
    public static LoxyIconStyle.Resolved tones(@NonNull Context context, @Nullable String mode) {
        if (!LoxyGlassShader.MODE_TONES.equals(mode)) return null;
        return LoxyIconStyle.read(context.getContentResolver()).resolve(context);
    }

    /** The ink of the icon look [mode] and the tint of the glass under it; null when widgets keep their own colours. */
    @Nullable
    public static int[] of(@NonNull Context context, @Nullable String mode) {
        if (LoxyGlassShader.MODE_CLEAR_LIGHT.equals(mode) || LoxyGlassShader.MODE_CLEAR_DARK.equals(mode)) {
            return new int[] {LoxyIconStyle.read(context.getContentResolver()).resolve(context).clearInk, 0};
        }
        if (!LoxyGlassShader.MODE_TINTED.equals(mode)) return null;
        final LoxyIconStyle.Resolved r = LoxyIconStyle.read(context.getContentResolver()).resolve(context);
        // the plate of the icons, as the tint of the glass
        return new int[] {r.glyph | 0xFF000000, (r.bg & 0xFFFFFF) | 0xB3000000};
    }

    /**
     * Shows [content] in [ink].
     *
     * @param ground the colour the content was drawn for, 0 when it had none (then it was made for a wallpaper: light)
     */
    public static void set(@NonNull View content, int ink, int ground) {
        final RuntimeColorFilter f = new RuntimeColorFilter(INK);
        final float r = Color.red(ground) / 255f, g = Color.green(ground) / 255f, b = Color.blue(ground) / 255f;
        final float fr = Math.max(r, 1f - r), fg = Math.max(g, 1f - g), fb = Math.max(b, 1f - b);
        f.setFloatUniform("ground", r, g, b);
        f.setFloatUniform("far", (float) Math.sqrt(0.30f * fr * fr + 0.55f * fg * fg + 0.15f * fb * fb));
        f.setFloatUniform("ink", Color.red(ink) / 255f, Color.green(ink) / 255f, Color.blue(ink) / 255f);
        final Paint p = new Paint();
        p.setColorFilter(f);
        content.setLayerType(View.LAYER_TYPE_HARDWARE, p);
    }

    /** The colour of a widget's ground: the middle of its picture; 0 when it lets the wallpaper through. */
    public static int groundOf(@Nullable Drawable d, int width, int height) {
        if (d == null || width < 1 || height < 1) return 0;
        final int w = 12, h = 12;
        final Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        final Rect was = d.copyBounds();
        try {
            final Canvas c = new Canvas(b);
            c.scale(w / (float) width, h / (float) height);
            d.setBounds(0, 0, width, height);
            d.draw(c);
        } catch (RuntimeException e) {
            return 0; // a picture that only the GPU can draw
        } finally {
            d.setBounds(was);
        }
        return middle(b);
    }

    /** The colour in the middle of [b] on the average; 0 when most of it lets through. */
    private static int middle(Bitmap b) {
        final int w = b.getWidth(), h = b.getHeight();
        final int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        b.recycle();
        float a = 0f, r = 0f, g = 0f, bl = 0f;
        int n = 0;
        for (int y = 2; y < h - 2; y++) {
            for (int x = 2; x < w - 2; x++) {
                final int p = px[y * w + x];
                final float pa = Color.alpha(p) / 255f;
                a += pa;
                r += pa * Color.red(p);
                g += pa * Color.green(p);
                bl += pa * Color.blue(p);
                n++;
            }
        }
        if (a / n < 0.35f) return 0;
        return Color.rgb(Math.round(r / a), Math.round(g / a), Math.round(bl / a));
    }

    /**
     * Item 396: whether what a widget shows covers it even without the ground we know of ([ground] is left out): then
     * there is nothing for the glass to show through and one ink would make it a slab.
     *
     * @return the colour it stands on (its most common one), 0 when it lets the wallpaper through
     */
    public static int inside(@NonNull View content, @Nullable View ground) {
        final int width = content.getWidth(), height = content.getHeight();
        if (width < 1 || height < 1) return 0;
        final int n = 24;
        final Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        final Drawable own = ground == null ? null : ground.getBackground();
        final android.widget.ImageView image = own == null && ground instanceof android.widget.ImageView
                ? (android.widget.ImageView) ground : null;
        final int was = own != null ? own.getAlpha() : image != null ? image.getImageAlpha() : 255;
        try {
            if (own != null) own.setAlpha(0);
            else if (image != null) image.setImageAlpha(0);
            final Canvas c = new Canvas(b);
            c.scale(n / (float) width, n / (float) height);
            content.draw(c);
        } catch (RuntimeException e) {
            return 0; // a picture that only the GPU can draw
        } finally {
            if (own != null) own.setAlpha(was);
            else if (image != null) image.setImageAlpha(was);
        }
        final int[] px = new int[n * n];
        b.getPixels(px, 0, n, 0, 0, n, n);
        b.recycle();
        // colours in boxes of 32 steps: the box with the most points in it is what the rest stands on
        final int[] box = new int[512], r = new int[512], g = new int[512], bl = new int[512];
        int seen = 0, most = 0;
        for (int p : px) {
            if (Color.alpha(p) < 200) continue;
            seen++;
            final int k = (Color.red(p) >> 5) << 6 | (Color.green(p) >> 5) << 3 | Color.blue(p) >> 5;
            box[k]++;
            r[k] += Color.red(p);
            g[k] += Color.green(p);
            bl[k] += Color.blue(p);
            if (box[k] > box[most]) most = k;
        }
        if (seen < 0.55f * px.length) return 0;
        return Color.rgb(r[most] / box[most], g[most] / box[most], bl[most] / box[most]);
    }
}
