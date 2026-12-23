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

    private LoxyWidgetInk() {}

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
}
