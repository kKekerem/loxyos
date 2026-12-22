/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.common;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

import java.nio.ByteBuffer;

/**
 * The system glass of a free shape for pictures of the lock screen (the editor, the gallery), where the wallpaper is
 * in the same picture and no window lies behind. The shader and the mask are the system's own: written from
 * LoxyMaterial.java by Loxy-HQ/tools/cizim/cam_maske_uret.py. Do not edit; run it again after a change there.
 */
public final class LoxyGlassShape {
    /** The system's default numbers (LoxyMaterial.Params), in dp / shares. */
    private static final float BEZEL = 16f;
    private static final float REFRACT = 16f;
    private static final float DISPERSION = 0.3f * 0.4f;
    private static final float SATURATION = 1.15f;
    private static final float EDGE_GAIN = 0.45f;
    private static final float EDGE_BACK = 0.225f;
    private static final float EDGE_SHIFT = 0.07f;
    /** The mask is made at this share of the canvas pixels. */
    private static final float MASK_SCALE = 0.5f;

    private RuntimeShader mShader;
    private Bitmap mMask;
    private String mKey = "";
    private float mLeft;
    private float mTop;
    private final float[] mBezel = new float[1];
    private final Paint mPaint = new Paint();
    private final Matrix mM = new Matrix();

    /**
     * Draws {@code shape} as glass over {@code behind} (what is behind it, in canvas space). {@code key} changes when
     * the shape does. {@code light} 0..1 and {@code ink}: the light inside. False: this canvas cannot show it.
     */
    public boolean draw(Canvas c, Path shape, String key, Shader behind, float density, float light, int ink) {
        return draw(c, shape, key, behind, null, density, light, ink);
    }

    /** The same, frosted: only {@code frost} (the softened picture) shows inside the shape; null = clear glass. */
    public boolean draw(Canvas c, Path shape, String key, Shader behind, Shader frost, float density, float light,
            int ink) {
        if (!c.isHardwareAccelerated()) return false;
        if (mMask == null || !key.equals(mKey)) {
            final RectF b = new RectF();
            shape.computeBounds(b, true);
            if (b.isEmpty()) return false;
            final float pad = 4f * density;
            mLeft = b.left - pad;
            mTop = b.top - pad;
            mM.setTranslate(-mLeft, -mTop);
            mM.postScale(MASK_SCALE, MASK_SCALE);
            final Path small = new Path();
            shape.transform(mM, small);
            mMask = maskBitmap(small, 0, 0, (int) Math.ceil((b.width() + 2 * pad) * MASK_SCALE),
                    (int) Math.ceil((b.height() + 2 * pad) * MASK_SCALE), BEZEL * density * MASK_SCALE, 0f, mBezel);
            mKey = key;
        }
        if (mMask == null) return false;
        if (mShader == null) mShader = new RuntimeShader(GLASS_SF_MASK);
        final BitmapShader mask = new BitmapShader(mMask, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        mask.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        mM.setScale(1f / MASK_SCALE, 1f / MASK_SCALE);
        mM.postTranslate(mLeft, mTop);
        mask.setLocalMatrix(mM);
        final float bezel = mBezel[0] / MASK_SCALE;
        final RuntimeShader s = mShader;
        s.setInputShader("backdrop", frost != null ? frost : behind);
        s.setInputShader("sharp", behind);
        s.setInputShader("shape", mask);
        s.setFloatUniform("uDp", density);
        s.setFloatUniform("uBezel", bezel);
        s.setFloatUniform("uRefract", REFRACT * density
                * Math.max(0.55f, Math.min(1f, bezel / (BEZEL * density))) * (frost != null ? 2f : 1f));
        s.setFloatUniform("uDisperse", DISPERSION);
        s.setFloatUniform("uSat", SATURATION);
        s.setFloatUniform("uLift", 0f);
        s.setFloatUniform("uTintR", 1f);
        s.setFloatUniform("uTintG", 1f);
        s.setFloatUniform("uTintB", 1f);
        s.setFloatUniform("uTintA", 0f);
        s.setFloatUniform("uClear", frost != null ? 0f : 1f);
        s.setFloatUniform("uLightX", 0.7071f);
        s.setFloatUniform("uLightY", 0.7071f);
        s.setFloatUniform("uEdgeW", Math.max(1f, (frost != null ? 0.7f : 0.5f) * density));
        s.setFloatUniform("uEdgeGain", EDGE_GAIN);
        s.setFloatUniform("uEdgeBack", EDGE_BACK);
        s.setFloatUniform("uEdgeShift", EDGE_SHIFT);
        s.setFloatUniform("uShadow", 0f);
        s.setFloatUniform("uBody", light);
        s.setFloatUniform("uLitR", Color.red(ink) / 255f);
        s.setFloatUniform("uLitG", Color.green(ink) / 255f);
        s.setFloatUniform("uLitB", Color.blue(ink) / 255f);
        s.setFloatUniform("uAlpha", 1f);
        mPaint.setShader(s);
        c.drawRect(mLeft, mTop, mLeft + mMask.getWidth() / MASK_SCALE, mTop + mMask.getHeight() / MASK_SCALE, mPaint);
        return true;
    }

    static final String GLASS_SF_MASK = ""
            + "uniform shader backdrop;\n"
            + "uniform shader sharp;\n"
            + "uniform shader shape;\n"
            + "uniform float uDp;\n"
            + "uniform float uBezel;\n"
            + "uniform float uRefract;\n"
            + "uniform float uDisperse;\n"
            + "uniform float uSat;\n"
            + "uniform float uLift;\n"
            + "uniform float uTintR;\n"
            + "uniform float uTintG;\n"
            + "uniform float uTintB;\n"
            + "uniform float uTintA;\n"
            + "uniform float uClear;\n"
            + "uniform float uLightX;\n"
            + "uniform float uLightY;\n"
            + "uniform float uEdgeW;\n"
            + "uniform float uEdgeGain;\n"
            + "uniform float uEdgeBack;\n"
            + "uniform float uEdgeShift;\n"
            + "uniform float uShadow;\n"
            + "uniform float uBody;\n"
            + "uniform float uLitR;\n"
            + "uniform float uLitG;\n"
            + "uniform float uLitB;\n"
            + "uniform float uAlpha;\n"
            + "half3 sat(half3 c, float s) {\n"
            + "  half l = dot(c, half3(0.2126, 0.7152, 0.0722));\n"
            + "  return mix(half3(l), c, half(s));\n"
            + "}\n"
            + "half3 look(float2 q) {\n"
            + "  return uClear > 0.5 ? sharp.eval(q).rgb : backdrop.eval(q).rgb;\n"
            + "}\n"
            + "float sdAt(float2 q) {\n"
            + "  return (float(shape.eval(q).g) - 0.5) * 2.0 * uBezel;\n"
            + "}\n"
            + "half4 main(float2 xy) {\n"
            + "  half4 outside = sharp.eval(xy);\n"
            + "  half4 m = shape.eval(xy);\n"
            + "  float cover = float(m.r);\n"
            + "  float2 L = float2(uLightX, uLightY);\n"
            + "  if (cover < 0.004) {\n"
            + "    if (uShadow <= 0.0) return outside;\n"
            + "    float sh = smoothstep(0.42, 0.62, float(shape.eval(xy - L * 3.0 * uDp).g));\n"
            + "    float sa = clamp(sh * uShadow * uAlpha, 0.0, 1.0);\n"
            + "    return half4(outside.rgb * half(1.0 - sa), outside.a);\n"
            + "  }\n"
            + "  float sd = (float(m.g) - 0.5) * 2.0 * uBezel;\n"
            + "  float2 g = float2(sdAt(xy + float2(1.0, 0.0)) - sdAt(xy - float2(1.0, 0.0)),\n"
            + "                    sdAt(xy + float2(0.0, 1.0)) - sdAt(xy - float2(0.0, 1.0)));\n"
            + "  float2 n = -g / max(length(g), 1e-4);\n"
            + "  float t = clamp(1.0 - sd / max(uBezel, 1.0), 0.0, 1.0);\n"
            + "  float u = min(t, 0.985);\n"
            + "  float prof = clamp(u / sqrt(1.0 - u * u) / 3.2, 0.0, 1.0);\n"
            + "  float2 off = -n * prof * uRefract;\n"
            + "  half3 col;\n"
            + "  if (uDisperse > 0.001) {\n"
            + "    float2 sp = n * prof * uRefract * 0.2 * uDisperse;\n"
            + "    col = half3(look(xy + off - sp).r, look(xy + off).g, look(xy + off + sp).b);\n"
            + "  } else {\n"
            + "    col = look(xy + off);\n"
            + "  }\n"
            + "  col = sat(col, uSat);\n"
            + "  col = clamp(col + half(uLift), 0.0, 1.0);\n"
            // 310, 315: frosted glass lit from inside in the wallpaper's own colour: over a dark picture the light is
            // added to the soft colour behind, over a light one the glass is a deep one
            + "  if (uBody > 0.001) {\n"
            + "    half3 lamp = half3(uLitR, uLitG, uLitB);\n"
            + "    half tone = dot(lamp, half3(0.2126, 0.7152, 0.0722));\n"
            + "    half k = half(uBody);\n"
            + "    col = clamp(sat(col, 1.0 + 0.9 * uBody), 0.0, 1.0);\n"
            + "    if (tone > 0.5) {\n"
            + "      half3 seen = clamp(col * (1.0 + 0.7 * k), 0.0, 1.0);\n"
            + "      col = 1.0 - (1.0 - lamp * 0.58 * k) * (1.0 - seen);\n"
            + "    } else {\n"
            + "      col = col * mix(half3(1.0), lamp, 0.72 * k);\n"
            + "    }\n"
            + "  }\n"
            + "  col = mix(col, half3(uTintR, uTintG, uTintB), half(uTintA));\n"
            + "  float facing = max(0.0, dot(n, -L));\n"
            + "  float away = max(0.0, dot(n, L));\n"
            + "  float band = clamp(uEdgeW + 0.5 - sd, 0.0, 1.0);\n"
            + "  if (band > 0.001) {\n"
            + "    half h = half(clamp(uEdgeGain * pow(facing, 1.6) + uEdgeBack * pow(away, 1.6), 0.0, 1.0));\n"
            + "    half l = dot(col, half3(0.2126, 0.7152, 0.0722));\n"
            + "    half s = half(uEdgeShift);\n"
            + "    half3 o;\n"
            // the light of a lit glass is in its strip, whatever is behind
            + "    if (uBody > 0.001) { o = col + (1.0 - col) * clamp(s + h * (1.0 + uBody), 0.0, 0.96); }\n"
            + "    else if (l > 0.62) { o = col * (1.0 - s * (1.0 - 0.6 * h)); }\n"
            + "    else { o = col + (1.0 - col) * min(s + h, 1.0); }\n"
            + "    col = mix(col, o, half(band));\n"
            + "  }\n"
            + "  half a = half(clamp(cover, 0.0, 1.0) * uAlpha);\n"
            + "  return mix(outside, half4(col, 1.0), a);\n"
            + "}\n";

    static final float FAR = 1e20f;
    // the worker's arrays (one worker thread: never shared)
    static float[] sIn;
    static float[] sOut;
    static int[] sPx;
    static double[] sF;
    static double[] sD;
    static int[] sV;
    static double[] sZ;

    static Bitmap maskBitmap(Path shape, int x0, int y0, int w, int h, float bezelMax, float bezelFixed,
            float[] bezOut) {
        Bitmap cov = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
        Canvas cc = new Canvas(cov);
        cc.translate(-x0, -y0);
        cc.drawPath(shape, new Paint(Paint.ANTI_ALIAS_FLAG));
        int stride = cov.getRowBytes();
        byte[] a = new byte[stride * h];
        cov.copyPixelsToBuffer(ByteBuffer.wrap(a));
        cov.recycle();
        int n = w * h;
        if (sIn == null || sIn.length < n) {
            sIn = new float[n];
            sOut = new float[n];
            sPx = new int[n];
        }
        int m = Math.max(w, h);
        if (sF == null || sF.length < m) {
            sF = new double[m];
            sD = new double[m];
            sV = new int[m];
            sZ = new double[m + 1];
        }
        float[] in = sIn;
        float[] out = sOut;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                boolean inside = (a[y * stride + x] & 0xFF) >= 128;
                in[y * w + x] = inside ? FAR : 0f;
                out[y * w + x] = inside ? 0f : FAR;
            }
        }
        edt(in, w, h);
        edt(out, w, h);
        float depth = 0f;
        for (int i = 0; i < n; i++) {
            int v = a[(i / w) * stride + (i % w)] & 0xFF;
            float sd;
            if (v > 0 && v < 255) {
                sd = v / 255f - 0.5f;
            } else if (v >= 128) {
                sd = (float) Math.sqrt(in[i]) - 0.5f;
            } else {
                sd = 0.5f - (float) Math.sqrt(out[i]);
            }
            in[i] = sd;
            if (sd > depth) depth = sd;
        }
        float bez = bezelFixed > 0f ? bezelFixed : Math.max(1.5f, Math.min(bezelMax, depth * 0.85f));
        bezOut[0] = bez;
        int[] px = sPx;
        for (int i = 0; i < n; i++) {
            int v = a[(i / w) * stride + (i % w)] & 0xFF;
            float g = 0.5f + in[i] / (2f * bez);
            int gi = Math.round(Math.max(0f, Math.min(1f, g)) * 255f);
            px[i] = 0xFF000000 | (v << 16) | (gi << 8);
        }
        Bitmap mask = Bitmap.createBitmap(px, 0, w, w, h, Bitmap.Config.ARGB_8888);
        Bitmap hw = mask.copy(Bitmap.Config.HARDWARE, false);
        mask.recycle();
        return hw;
    }

    static void edt(float[] g, int w, int h) {
        double[] f = sF;
        double[] d = sD;
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) f[y] = g[y * w + x];
            edt1(f, d, h);
            for (int y = 0; y < h; y++) g[y * w + x] = (float) d[y];
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) f[x] = g[y * w + x];
            edt1(f, d, w);
            for (int x = 0; x < w; x++) g[y * w + x] = (float) d[x];
        }
    }

    static void edt1(double[] f, double[] d, int n) {
        int[] v = sV;
        double[] z = sZ;
        int k = 0;
        v[0] = 0;
        z[0] = -Double.MAX_VALUE;
        z[1] = Double.MAX_VALUE;
        for (int q = 1; q < n; q++) {
            double s = ((f[q] + (double) q * q) - (f[v[k]] + (double) v[k] * v[k])) / (2.0 * q - 2.0 * v[k]);
            while (s <= z[k]) {
                k--;
                s = ((f[q] + (double) q * q) - (f[v[k]] + (double) v[k] * v[k])) / (2.0 * q - 2.0 * v[k]);
            }
            k++;
            v[k] = q;
            z[k] = s;
            z[k + 1] = Double.MAX_VALUE;
        }
        k = 0;
        for (int q = 0; q < n; q++) {
            while (z[k + 1] < q) k++;
            double dq = q - v[k];
            d[q] = dq * dq + f[v[k]];
        }
    }
}
