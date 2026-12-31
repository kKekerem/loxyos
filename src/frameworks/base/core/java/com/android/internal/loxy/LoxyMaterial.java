/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemProperties;
import android.provider.Settings;
import android.util.Log;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewRootImpl;
import android.view.WindowManager;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Loxy's material, part of every {@link View} (Loxy OS, 15 Dec 2026; user: "bir buton var is glass true açınca
 * cisime cam nesnesi eklenecek. ama cam açık kapalı olsun fark etmez cismin kenarında jilet kadar ince, eğik bükük
 * olmayan düz bir şerit olacak yarı şeffafımsı en azından belli eden. ona ışık vuracak sol üstten" — "bunu
 * sistemsel olarak yapacaksın").
 *
 * <p>Two things, both drawn by the system for any view that asks:
 * <ul>
 *   <li><b>The glass</b> ({@link View#setLoxyGlass}): the view's backdrop — what is already drawn behind it in its
 *       window this frame, by HWUI's own {@code BackdropFilterDrawable} — is softened a little and bent by a lens at
 *       its rim, with a faint tint, then the view draws over it. Real content, every frame; no pictures, no tricks
 *       in the apps.</li>
 *   <li><b>The edge strip</b> ({@link View#setLoxyEdge}, always on with the glass): a razor-thin, flat (no bevel,
 *       no curve shading), semi-transparent strip exactly along the view's outline, lit from the top left: brightest
 *       where the edge faces the light, still visible elsewhere.</li>
 * </ul>
 * The shape is the view's outline. A view without one gets a continuous-corner shape (a capsule when it is small),
 * never a square. The numbers come from Loxy UI (Settings.Secure {@code loxy_cam_*}) and follow it live.
 *
 * @hide
 */
public final class LoxyMaterial {
    private static final String TAG = "LoxyMaterial";

    /** Prefix of the system settings written by Loxy UI (Ayarlar → Loxy UI → Malzemeler → Sıvı cam). */
    public static final String KEY_PREFIX = "loxy_cam_";

    /*
     * The three kinds of glass (user, 15 Dec: "camın 3 türü olsun"): clear where nothing is hard to read, light blur
     * almost everywhere, heavy blur where text would be hard to read. Each kind's blur and tint, and which kind every
     * place uses, are set one by one in Loxy UI.
     */
    /** Not glass. */
    public static final int KIND_NONE = 0;
    /** Clear: no blur (only the lens and a faint tint). */
    public static final int KIND_CLEAR = 1;
    /** Light blur: the default almost everywhere. */
    public static final int KIND_LIGHT = 2;
    /** Heavy blur: for places where text over the glass would be hard to read. */
    public static final int KIND_HEAVY = 3;

    /** Setting keys of the kinds, as Loxy UI writes them (index = kind). */
    public static final String[] KIND_KEYS = {"", "seffaf", "hafif", "yogun"};

    /**
     * Every place glass is used (LOXY_SIVI_CAM_YERLERI.md) with its default kind. Loxy UI lists these and stores the
     * user's choice as {@code loxy_cam_yer_<place>} (0 off, 1 clear, 2 light, 3 heavy).
     */
    public static final String[] PLACES = {
            "kilit_saat", "kilit_dugme", "medya_kontrol", "tutamak",
            "dock", "klasor", "sekme_cubugu", "arama", "dugme", "ses_paneli", "denetim_merkezi", "widget",
            "bildirim", "menu", "popover", "alt_sayfa", "uyari", "klavye", "simge"};
    private static final int[] PLACE_DEFAULTS = {
            KIND_HEAVY, KIND_CLEAR, KIND_CLEAR, KIND_CLEAR,
            KIND_LIGHT, KIND_LIGHT, KIND_LIGHT, KIND_LIGHT, KIND_LIGHT, KIND_HEAVY, KIND_HEAVY, KIND_LIGHT,
            KIND_HEAVY, KIND_HEAVY, KIND_HEAVY, KIND_HEAVY, KIND_HEAVY, KIND_HEAVY, KIND_LIGHT};

    /** The kind a place uses when the user has not chosen one. */
    public static int defaultKind(String place) {
        for (int i = 0; i < PLACES.length; i++) {
            if (PLACES[i].equals(place)) return PLACE_DEFAULTS[i];
        }
        return KIND_LIGHT;
    }

    /**
     * 356.3: places that lie straight on what is behind their window. Nothing of the window itself is ever drawn
     * under them, so when SurfaceFlinger makes their glass there is nothing left for a second one in the window.
     * Only in the system's own two windows: an app's part of the same name may well lie on that app's content.
     * Kill switch, also for measuring one against the other: setprop persist.loxy.cam.tek false → both passes.
     */
    private boolean nothingBehind() {
        if (mPlace == null || !SystemProperties.getBoolean("persist.loxy.cam.tek", true)) return false;
        String pkg = mView.getContext().getPackageName();
        if (!"com.android.systemui".equals(pkg) && !"com.android.launcher3".equals(pkg)) return false;
        switch (mPlace) {
            case "dock":
            case "widget":
            case "simge":
            case "denetim_merkezi":
            case "ses_paneli":
            case "kilit_saat":
            case "kilit_dugme":
            case "medya_kontrol":
            case "bildirim":
                return true;
            default:
                return false;
        }
    }

    // ------------------------------------------------------------------ shaders

    /** The glass body: applied to the backdrop snapshot (device pixels, origin at the view's top left). */
    private static final String GLASS = ""
            + "uniform shader backdrop;\n"
            + "uniform float2 uOrigin;\n"
            + "uniform float2 uSize;\n"
            + "uniform float uRadius;\n"
            + "uniform float uN;\n"
            + "uniform float uBezel;\n"
            + "uniform float uRefract;\n"
            + "uniform float uDisperse;\n"
            + "uniform float uMag;\n"
            + "uniform float uSat;\n"
            + "uniform float uLift;\n"
            + "uniform half4 uTint;\n"
            + "uniform float uRead;\n"
            // 1 when SurfaceFlinger draws the glass over other windows: here only this window's own content is
            // bent, its transparency kept (the layer underneath shows through), no second tint
            + "uniform float uKeep;\n"
            // rounded box; super-ellipse corners when uN > 2 (continuous corner), circular when uN == 2
            + "float sdShape(float2 p, float2 b, float r) {\n"
            + "  float2 q = abs(p) - b + r;\n"
            + "  if (uN > 2.01 && q.x > 0.0 && q.y > 0.0) {\n"
            + "    float2 m = q / max(r, 1e-3);\n"
            + "    float l = pow(pow(m.x, uN) + pow(m.y, uN), 1.0 / uN);\n"
            + "    return (l - 1.0) * r + min(max(q.x, q.y), 0.0);\n"
            + "  }\n"
            + "  return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n"
            + "}\n"
            // 318.10: text stands on the heavy kind. m > 0: nothing behind it gets lighter than m (white text), m < 0:
            // nothing gets darker than 1 + m (dark text); what is already so stays nearly as it is
            + "half3 legible(half3 c, float m) {\n"
            + "  if (m == 0.0) return c;\n"
            + "  float l = dot(c, half3(0.2126, 0.7152, 0.0722));\n"
            + "  if (m > 0.0) return c * half(m * (1.0 - exp(-l / m)) / max(l, 0.002));\n"
            + "  float dark = 1.0 - l;\n"
            + "  return 1.0 - (1.0 - c) * half(m * (exp(dark / m) - 1.0) / max(dark, 0.002));\n"
            + "}\n"
            + "half3 sat(half3 c, float s) {\n"
            + "  half l = dot(c, half3(0.2126, 0.7152, 0.0722));\n"
            + "  return mix(half3(l), c, half(s));\n"
            + "}\n"
            + "half4 main(float2 xy) {\n"
            + "  float2 hb = uSize * 0.5;\n"
            + "  float2 p = xy - uOrigin - hb;\n"
            + "  float r = min(uRadius, min(hb.x, hb.y));\n"
            + "  float d = sdShape(p, hb, r);\n"
            // outside the shape: unchanged (the outline clip cuts it away)
            + "  if (d > 0.5) return backdrop.eval(xy);\n"
            + "  float e = 0.75;\n"
            + "  float2 g = float2(sdShape(p + float2(e, 0.0), hb, r) - sdShape(p - float2(e, 0.0), hb, r),\n"
            + "                    sdShape(p + float2(0.0, e), hb, r) - sdShape(p - float2(0.0, e), hb, r));\n"
            + "  float2 n = g / max(length(g), 1e-4);\n"
            // the lens: flat in the middle, a quarter-circle bezel at the rim bends what is behind inwards
            + "  float t = clamp(1.0 + d / max(uBezel, 1.0), 0.0, 1.0);\n"
            + "  float u = min(t, 0.985);\n"
            + "  float prof = clamp(u / sqrt(1.0 - u * u) / 3.2, 0.0, 1.0);\n"
            + "  float2 off = -n * prof * uRefract - p * uMag * (1.0 - 0.4 * t);\n"
            + "  half4 mid = backdrop.eval(xy + off);\n"
            + "  half3 col;\n"
            + "  if (uDisperse > 0.001) {\n"
            + "    float2 sp = n * prof * uRefract * 0.2 * uDisperse;\n"
            + "    col = half3(backdrop.eval(xy + off - sp).r, mid.g, backdrop.eval(xy + off + sp).b);\n"
            + "  } else {\n"
            + "    col = mid.rgb;\n"
            + "  }\n"
            + "  if (uKeep > 0.5) {\n"
            + "    half a = mid.a;\n"
            + "    if (a < 0.002) return half4(0.0);\n"
            + "    half3 u = clamp(col / a, 0.0, 1.0);\n"
            + "    u = clamp(sat(u, uSat) + half(uLift), 0.0, 1.0);\n"
            + "    return half4(u * a, a);\n"
            + "  }\n"
            + "  col = sat(col, uSat);\n"
            + "  col = clamp(col + half(uLift), 0.0, 1.0);\n"
            + "  col = legible(mix(col, uTint.rgb, uTint.a), uRead);\n"
            + "  return half4(col, 1.0);\n"
            + "}\n";

    /**
     * The glass over OTHER windows, run by SurfaceFlinger on a layer under this window (post-process "behind"):
     * [backdrop] is what lies behind, blurred by the layer's background blur; [sharp] is the same unblurred, kept
     * outside the shape. Layer-local pixels. Uniforms are packed in declaration order ({@link #boxFloats}).
     *
     * 382: one layer holds up to three rounded boxes, the first on top: a notification and the edges of the ones piled
     * behind it. A box's top and bottom corners may differ. The razor-thin edge strip is drawn here when the window does
     * not draw it itself (uEdge.x > 0).
     */
    private static final String GLASS_SF = ""
            + "uniform shader backdrop;\n"
            + "uniform shader sharp;\n"
            // centre x, y; half width, half height
            + "uniform float4 uBox0;\n"
            + "uniform float4 uBox1;\n"
            + "uniform float4 uBox2;\n"
            // the top corners' reach and exponent, the bottom corners' (see corner())
            + "uniform float4 uCor0;\n"
            + "uniform float4 uCor1;\n"
            + "uniform float4 uCor2;\n"
            // the opacity of each; how many there are
            + "uniform float4 uOp;\n"
            + "uniform float uBezel;\n"
            + "uniform float uRefract;\n"
            + "uniform float uDisperse;\n"
            + "uniform float uMag;\n"
            + "uniform float uSat;\n"
            + "uniform float uLift;\n"
            + "uniform float uTintR;\n"
            + "uniform float uTintG;\n"
            + "uniform float uTintB;\n"
            + "uniform float uTintA;\n"
            + "uniform float uRead;\n"
            + "uniform float uClear;\n"
            // the strip: width in px, the light's gain on its side and on the other, the plain shift
            + "uniform float4 uEdge;\n"
            + "uniform float2 uLight;\n"
            + "uniform float uAlpha;\n"
            + "float sdShape(float2 p, float2 b, float2 c) {\n"
            + "  float2 q = abs(p) - b + c.x;\n"
            + "  if (c.y > 2.01 && q.x > 0.0 && q.y > 0.0) {\n"
            + "    float2 m = q / max(c.x, 1e-3);\n"
            + "    return (pow(pow(m.x, c.y) + pow(m.y, c.y), 1.0 / c.y) - 1.0) * c.x;\n"
            + "  }\n"
            + "  return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - c.x;\n"
            + "}\n"
            // 318.10: text stands on the heavy kind. m > 0: nothing behind it gets lighter than m (white text), m < 0:
            // nothing gets darker than 1 + m (dark text); what is already so stays nearly as it is
            + "half3 legible(half3 c, float m) {\n"
            + "  if (m == 0.0) return c;\n"
            + "  float l = dot(c, half3(0.2126, 0.7152, 0.0722));\n"
            + "  if (m > 0.0) return c * half(m * (1.0 - exp(-l / m)) / max(l, 0.002));\n"
            + "  float dark = 1.0 - l;\n"
            + "  return 1.0 - (1.0 - c) * half(m * (exp(dark / m) - 1.0) / max(dark, 0.002));\n"
            + "}\n"
            + "half3 sat(half3 c, float s) {\n"
            + "  half l = dot(c, half3(0.2126, 0.7152, 0.0722));\n"
            + "  return mix(half3(l), c, half(s));\n"
            + "}\n"
            + "half3 look(float2 q) {\n"
            + "  return uClear > 0.5 ? sharp.eval(q).rgb : backdrop.eval(q).rgb;\n"
            + "}\n"
            + "half4 main(float2 xy) {\n"
            + "  float2 p = xy - uBox0.xy;\n"
            + "  float2 b = uBox0.zw;\n"
            + "  float2 c = p.y < 0.0 ? uCor0.xy : uCor0.zw;\n"
            + "  float d = sdShape(p, b, c);\n"
            + "  float a = uOp.x;\n"
            + "  if (d > 0.5 && uOp.w > 1.5) {\n"
            + "    p = xy - uBox1.xy;\n"
            + "    b = uBox1.zw;\n"
            + "    c = p.y < 0.0 ? uCor1.xy : uCor1.zw;\n"
            + "    d = sdShape(p, b, c);\n"
            + "    a = uOp.y;\n"
            + "    if (d > 0.5 && uOp.w > 2.5) {\n"
            + "      p = xy - uBox2.xy;\n"
            + "      b = uBox2.zw;\n"
            + "      c = p.y < 0.0 ? uCor2.xy : uCor2.zw;\n"
            + "      d = sdShape(p, b, c);\n"
            + "      a = uOp.z;\n"
            + "    }\n"
            + "  }\n"
            + "  half4 outside = sharp.eval(xy);\n"
            + "  if (d > 1.0 || a <= 0.0) return outside;\n"
            + "  half3 col;\n"
            + "  float2 n = float2(0.0);\n"
            + "  float s = d;\n"
            // past the rim nothing is bent: most of a large glass, and one reading of the backdrop is enough there
            + "  if (d < -uBezel) {\n"
            + "    col = look(xy - p * uMag);\n"
            + "  } else {\n"
            + "    float e = 0.75;\n"
            + "    float2 g = float2(sdShape(p + float2(e, 0.0), b, c) - sdShape(p - float2(e, 0.0), b, c),\n"
            + "                      sdShape(p + float2(0.0, e), b, c) - sdShape(p - float2(0.0, e), b, c));\n"
            + "    float len = max(length(g), 1e-4);\n"
            + "    n = g / len;\n"
            // a continuous corner's field is a little flat: the distance in pixels
            + "    s = d / clamp(len / (2.0 * e), 0.5, 1.0);\n"
            + "    float t = clamp(1.0 + d / max(uBezel, 1.0), 0.0, 1.0);\n"
            + "    float u = min(t, 0.985);\n"
            + "    float prof = clamp(u / sqrt(1.0 - u * u) / 3.2, 0.0, 1.0);\n"
            + "    float2 off = -n * prof * uRefract - p * uMag * (1.0 - 0.4 * t);\n"
            + "    if (uDisperse > 0.001) {\n"
            + "      float2 sp = n * prof * uRefract * 0.2 * uDisperse;\n"
            + "      col = half3(look(xy + off - sp).r, look(xy + off).g, look(xy + off + sp).b);\n"
            + "    } else {\n"
            + "      col = look(xy + off);\n"
            + "    }\n"
            + "  }\n"
            + "  col = sat(col, uSat);\n"
            + "  col = clamp(col + half(uLift), 0.0, 1.0);\n"
            + "  col = legible(mix(col, half3(uTintR, uTintG, uTintB), half(uTintA)), uRead);\n"
            + "  float band = uEdge.x > 0.0 ? clamp(uEdge.x + 0.5 + s, 0.0, 1.0) : 0.0;\n"
            + "  if (band > 0.001) {\n"
            + "    float facing = max(0.0, dot(n, -uLight));\n"
            + "    float away = max(0.0, dot(n, uLight));\n"
            + "    half h = half(clamp(uEdge.y * pow(facing, 1.6) + uEdge.z * pow(away, 1.6), 0.0, 1.0));\n"
            + "    half l = dot(col, half3(0.2126, 0.7152, 0.0722));\n"
            + "    half sh = half(uEdge.w);\n"
            + "    half3 o;\n"
            + "    if (l > 0.62) { o = col * (1.0 - sh * (1.0 - 0.6 * h)); }\n"
            + "    else { o = col + (1.0 - col) * min(sh + h, 1.0); }\n"
            + "    col = mix(col, o, half(band));\n"
            + "  }\n"
            + "  half cov = half(clamp(0.5 - s, 0.0, 1.0) * a * uAlpha);\n"
            + "  return mix(outside, half4(col, 1.0), cov);\n"
            + "}\n";

    /** How far a continuous corner reaches along the edge, in circular radii (Apple's curve, {@link #shapePath}). */
    private static final float REACH = 1.52866483f;
    /** The exponent that gives such a corner the same point at 45 degrees as a circular one of that radius. */
    private static final float CONTINUOUS = 3.259f;

    /**
     * 382: the corner the lens draws for a corner of [radius] where [room] is free along the edge: how far it reaches and
     * its exponent. With room enough it is the continuous curve of {@link #shapePath}, with none a circular arc (the end
     * of a capsule), smoothly in between. (It used to get the radius with the exponent 4: that corner stood up to a fifth
     * of the radius outside the edge strip and looked square.)
     */
    private static void corner(float radius, float room, float[] out, int at) {
        float r = Math.max(0f, Math.min(radius, room));
        float reach = Math.min(r * REACH, room);
        out[at] = reach;
        out[at + 1] = r <= 0f ? 2f
                : (float) Math.max(2.0, Math.log(0.5) / Math.log(1.0 - 0.292893 * r / Math.max(reach, 1e-3f)));
    }

    /** The SurfaceFlinger handles of GLASS_SF and GLASS_SF_MASK as this process knows them (null: not asked, or none). */
    private static final IBinder[] sSfShader = new IBinder[2];
    private static final boolean[] sSfTried = new boolean[2];

    private static IBinder sfShader() {
        return sfHandle(false);
    }

    /**
     * 335: the lens SurfaceFlinger lays under a window. Registering a shader there needs READ_FRAME_BUFFER, which only
     * the system holds: the window manager does it once for the whole phone and gives every process the handle. (Each
     * process used to register its own: in an ordinary app that failed, and its glass menus and alerts had nothing
     * behind them.)
     */
    private static IBinder sfHandle(boolean freeShape) {
        final int i = freeShape ? 1 : 0;
        synchronized (sSfShader) {
            if (!sSfTried[i]) {
                try {
                    android.view.IWindowManager wm = android.view.WindowManagerGlobal.getWindowManagerService();
                    if (wm == null) return null;
                    sSfShader[i] = wm.loxyGlassShader(freeShape);
                } catch (android.os.RemoteException | RuntimeException e) {
                    Log.w(TAG, "glass over other windows", e);
                }
                sSfTried[i] = true;
            }
            return sSfShader[i];
        }
    }

    private static final IBinder[] sRegistered = new IBinder[2];

    /** The system process: registers the lens with SurfaceFlinger, once (WindowManagerService.loxyGlassShader). */
    public static IBinder registerGlass(boolean freeShape) {
        final int i = freeShape ? 1 : 0;
        synchronized (sRegistered) {
            if (sRegistered[i] == null) {
                sRegistered[i] = freeShape ? SurfaceControl.registerShader("loxy_glass_mask", GLASS_SF_MASK)
                        : SurfaceControl.registerShader("loxy_glass", GLASS_SF);
                if (sRegistered[i] == null) Log.w(TAG, "SurfaceFlinger did not take the glass lens");
            }
            return sRegistered[i];
        }
    }

    /** 335: whether a see-through window can have glass at all; without it a window keeps the box it was drawn with. */
    static boolean overWindows() {
        return SystemProperties.getBoolean("persist.loxy.cam.sf", true) && sfShader() != null;
    }

    /**
     * 259: the glass over OTHER windows in a FREE shape (the lock clock's numerals; any outline path that is not a
     * rounded box). [shape] is this layer's own buffer, one pixel per layer pixel: r the coverage, g the signed distance
     * to the edge (0.5 on it, 1 at uBezel inside, 0 at uBezel outside). The same lens as GLASS_SF, read from the mask;
     * the razor-thin edge strip lit from the top left and a faint shadow away from the light are drawn here too.
     */
    private static final String GLASS_SF_MASK = ""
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
            + "uniform float uRead;\n"
            + "uniform float uClear;\n"
            + "uniform float uLightX;\n"
            + "uniform float uLightY;\n"
            + "uniform float uEdgeW;\n"
            + "uniform float uEdgeGain;\n"
            + "uniform float uEdgeBack;\n"
            + "uniform float uEdgeShift;\n"
            + "uniform float uShadow;\n"
            + "uniform float uAlpha;\n"
            // 318.10: text stands on the heavy kind. m > 0: nothing behind it gets lighter than m (white text), m < 0:
            // nothing gets darker than 1 + m (dark text); what is already so stays nearly as it is
            + "half3 legible(half3 c, float m) {\n"
            + "  if (m == 0.0) return c;\n"
            + "  float l = dot(c, half3(0.2126, 0.7152, 0.0722));\n"
            + "  if (m > 0.0) return c * half(m * (1.0 - exp(-l / m)) / max(l, 0.002));\n"
            + "  float dark = 1.0 - l;\n"
            + "  return 1.0 - (1.0 - c) * half(m * (exp(dark / m) - 1.0) / max(dark, 0.002));\n"
            + "}\n"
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
            + "  float2 g = float2(sdAt(xy + float2(uDp, 0.0)) - sdAt(xy - float2(uDp, 0.0)),\n"
            + "                    sdAt(xy + float2(0.0, uDp)) - sdAt(xy - float2(0.0, uDp)));\n"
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
            + "  col = legible(mix(col, half3(uTintR, uTintG, uTintB), half(uTintA)), uRead);\n"
            + "  float facing = max(0.0, dot(n, -L));\n"
            + "  float away = max(0.0, dot(n, L));\n"
            + "  float band = clamp(uEdgeW + 0.5 - sd, 0.0, 1.0);\n"
            + "  if (band > 0.001) {\n"
            + "    half h = half(clamp(uEdgeGain * pow(facing, 1.6) + uEdgeBack * pow(away, 1.6), 0.0, 1.0));\n"
            + "    half l = dot(col, half3(0.2126, 0.7152, 0.0722));\n"
            + "    half s = half(uEdgeShift);\n"
            + "    half3 o;\n"
            + "    if (l > 0.62) { o = col * (1.0 - s * (1.0 - 0.6 * h)); }\n"
            + "    else { o = col + (1.0 - col) * min(s + h, 1.0); }\n"
            + "    col = mix(col, o, half(band));\n"
            + "  }\n"
            + "  half a = half(clamp(cover, 0.0, 1.0) * uAlpha);\n"
            + "  return mix(outside, half4(col, 1.0), a);\n"
            + "}\n";

    private static IBinder sfMaskShader() {
        return sfHandle(true);
    }

    /** 259: the shadow of a free-shaped glass. 0 since item 268 (user, 16 Dec: "gölge efekti felan yok"). */
    private static final float FREE_SHADOW = 0f;

    /** One worker for the masks of free-shaped glass (their distance field is not built on the UI thread). */
    private static java.util.concurrent.ExecutorService sMaskExec;

    private static synchronized java.util.concurrent.ExecutorService maskExec() {
        if (sMaskExec == null) {
            sMaskExec = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "LoxyGlassMask");
                t.setDaemon(true);
                return t;
            });
        }
        return sMaskExec;
    }

    /**
     * The edge strip's light: the outline's outward normal against a light from the top left. Gives only how much
     * light falls on each point of the edge (in red); the colour comes from {@link #EDGE_BLEND}.
     */
    private static final String EDGE = ""
            + "uniform float2 uSize;\n"
            + "uniform float uRadius;\n"
            + "uniform float2 uLight;\n"
            + "uniform float uGain;\n"
            + "uniform float uBack;\n"
            + "half4 main(float2 xy) {\n"
            + "  float2 hb = uSize * 0.5;\n"
            + "  float2 p = xy - hb;\n"
            + "  float r = min(uRadius, min(hb.x, hb.y));\n"
            + "  float2 q = abs(p) - (hb - r);\n"
            + "  float2 n;\n"
            + "  if (q.x > 0.0 && q.y > 0.0) { n = normalize(q); }\n"
            + "  else if (q.x > q.y) { n = float2(1.0, 0.0); }\n"
            + "  else { n = float2(0.0, 1.0); }\n"
            + "  n *= float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);\n"
            + "  float2 l = normalize(uLight);\n"
            + "  float facing = max(0.0, dot(n, -l));\n"
            + "  float back = max(0.0, dot(n, l));\n"
            + "  half h = half(clamp(uGain * pow(facing, 1.6) + uBack * pow(back, 1.6), 0.0, 1.0));\n"
            + "  return half4(h, h, h, 1.0);\n"
            + "}\n";

    /**
     * The edge strip's colour (user, 15 Dec: "kendini belli edecek ama kalınlıkla değil renkle. beyazsa beyazın çok
     * az değişik tonu"): a slightly shifted tone of whatever is under the strip — a touch deeper on a light surface,
     * a touch lighter on a dark one, so white gets an off-white edge and blue a lighter blue. The light from the top
     * left lifts it where it falls. Reads the destination (a runtime blender).
     */
    private static final String EDGE_BLEND = ""
            + "uniform float uShift;\n"
            + "half4 main(half4 src, half4 dst) {\n"
            + "  half a = dst.a;\n"
            + "  half3 c = a > 0.002 ? dst.rgb / a : half3(0.5);\n"
            + "  half l = dot(c, half3(0.2126, 0.7152, 0.0722));\n"
            + "  half h = src.r;\n"
            + "  half s = half(uShift);\n"
            + "  half3 o;\n"
            // light surfaces: a little deeper, less so where the light falls
            + "  if (l > 0.62) { o = c * (1.0 - s * (1.0 - 0.6 * h)); }\n"
            // dark surfaces: a little lighter, much lighter where the light falls
            + "  else { o = c + (1.0 - c) * min(s + h, 1.0); }\n"
            + "  half oa = max(a, 0.35);\n"
            + "  return half4(o * oa, oa);\n"
            + "}\n";

    // ------------------------------------------------------------------ the numbers (Loxy UI)

    /**
     * The values of Loxy UI → Malzemeler → Sıvı cam. Defaults (item 268, user 16 Dec: "sadece jilet kadar ince bi
     * çerçeve var kenarda. onun üstünden ışık vuruyo ve o ışık sadece ama sadece o çerçevede kalıyo gölge efekti
     * felan yok. az sade ol"): the light lives only in the razor-thin strip; no shadow, no lift, no bevel shading, no
     * tint on clear glass. The liquid bending at the edge stays (19:19: "liquid glass değil ki düz blur, düzelt").
     * The knobs stay in Loxy UI.
     */
    static final class Params {
        float bezelDp = 16f;
        float refractDp = 16f;
        /** Blur (dp) and tint (%) of each kind (index = kind; 0 unused). */
        // user, 15 Dec: the light kind 25 % less blurred than 1.5 dp
        final float[] kindBlurDp = {0f, 0f, 1.125f, 10f};
        final float[] kindTintPct = {0f, 0f, 2f, 10f};
        /** The user's kind per place (absent: the place's default). */
        final java.util.HashMap<String, Integer> places = new java.util.HashMap<>();
        float dispersion = 0.3f;
        float saturation = 1.15f;
        float magnify = 0f;
        float lift = 0f;
        float lightDeg = 45f;
        float edgeGain = 1f;
        float edgeWidthDp = 0.5f;
        /** The strip's tone shift from what is under it (0.07 = 7 %). */
        float edgeShift = 0.07f;
        /** A weaker light from the bottom right (user's choice D, 15 Dec: light from the top left + a counter light). */
        float edgeBack = 0.5f;

        int kindFor(String place) {
            Integer k = places.get(place);
            return k != null ? Math.max(KIND_NONE, Math.min(KIND_HEAVY, k)) : defaultKind(place);
        }
    }

    private static volatile Params sParams;
    private static boolean sObserving;
    private static final Set<LoxyMaterial> sLive = Collections.newSetFromMap(new WeakHashMap<>());

    /** Values under a finger in Loxy UI ({@link #trial}), by the key without its prefix. */
    private static final java.util.HashMap<String, String> sTrial = new java.util.HashMap<>();

    /**
     * Item 337: a knob of Loxy UI that a finger is moving. The glass of this process shows [value] at once; the setting is
     * stored, for everybody, when the finger lets go. Keys that are not the glass's are ignored. Main thread.
     */
    public static void trial(Context c, String key, int value) {
        if (key == null || !key.startsWith(KEY_PREFIX)) return;
        Params before = params(c);
        String v = String.valueOf(value);
        if (v.equals(sTrial.put(key.substring(KEY_PREFIX.length()), v)) || before == null) return;
        reload(c.getApplicationContext() != null ? c.getApplicationContext() : c);
    }

    /** The user's numbers again, and every live glass of this process with them. */
    private static void reload(Context app) {
        sParams = load(app);
        ArrayList<LoxyMaterial> live;
        synchronized (sLive) {
            live = new ArrayList<>(sLive);
        }
        for (LoxyMaterial m : live) m.refresh();
    }

    private static float read(ContentResolver cr, String key, float def, float scale) {
        try {
            String s = sTrial.get(key);
            if (s == null) s = Settings.Secure.getString(cr, KEY_PREFIX + key);
            if (s == null || s.isEmpty()) return def;
            return Float.parseFloat(s.trim()) / scale;
        } catch (RuntimeException e) {
            return def;
        }
    }

    private static Params load(Context c) {
        Params p = new Params();
        ContentResolver cr = c.getContentResolver();
        if (cr == null) return p;
        p.bezelDp = read(cr, "kalinlik", p.bezelDp, 1f);
        p.refractDp = read(cr, "kirilma", p.refractDp, 1f);
        // blur in tenths of a dp (15 = 1.5 dp); "bulaniklik" is the older single knob = the light kind
        float oldLight = read(cr, "bulaniklik", p.kindBlurDp[KIND_LIGHT], 10f);
        float oldTint = read(cr, "ton", p.kindTintPct[KIND_LIGHT], 1f);
        for (int k = KIND_CLEAR; k <= KIND_HEAVY; k++) {
            float defBlur = k == KIND_LIGHT ? oldLight : p.kindBlurDp[k];
            float defTint = k == KIND_LIGHT ? oldTint : p.kindTintPct[k];
            p.kindBlurDp[k] = read(cr, "bulaniklik_" + KIND_KEYS[k], defBlur, 10f);
            p.kindTintPct[k] = read(cr, "ton_" + KIND_KEYS[k], defTint, 1f);
        }
        for (String place : PLACES) {
            float k = read(cr, "yer_" + place, -1f, 1f);
            if (k >= 0f) p.places.put(place, (int) k);
        }
        p.dispersion = read(cr, "ayrisma", p.dispersion, 100f);
        p.saturation = read(cr, "doygunluk", p.saturation, 100f);
        p.magnify = read(cr, "buyutme", p.magnify, 1000f);
        p.lift = read(cr, "aydinlik", p.lift, 1000f);
        p.lightDeg = read(cr, "isik", p.lightDeg, 1f);
        p.edgeGain = read(cr, "serit", p.edgeGain, 100f);
        p.edgeWidthDp = read(cr, "serit_eni", p.edgeWidthDp, 100f);
        p.edgeShift = read(cr, "serit_ton", p.edgeShift, 100f);
        p.edgeBack = read(cr, "serit_karsi", p.edgeBack, 100f);
        return p;
    }

    static Params params(Context c) {
        Params p = sParams;
        if (p != null) return p;
        synchronized (LoxyMaterial.class) {
            if (sParams == null) {
                Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
                sParams = load(app);
                observe(app);
            }
            return sParams;
        }
    }

    /** Follows Loxy UI: a changed knob rebuilds every live material of this process. */
    private static void observe(Context app) {
        if (sObserving || Looper.getMainLooper() == null) return;
        sObserving = true;
        try {
            ContentObserver o = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean self) {
                    sTrial.clear();
                    reload(app);
                }
            };
            ArrayList<String> keys = new ArrayList<>(java.util.Arrays.asList("kalinlik", "kirilma",
                    "bulaniklik", "ayrisma", "doygunluk", "buyutme", "aydinlik", "ton", "isik", "serit",
                    "serit_eni", "serit_ton", "serit_karsi"));
            for (int k = KIND_CLEAR; k <= KIND_HEAVY; k++) {
                keys.add("bulaniklik_" + KIND_KEYS[k]);
                keys.add("ton_" + KIND_KEYS[k]);
            }
            for (String place : PLACES) keys.add("yer_" + place);
            for (String k : keys) {
                app.getContentResolver().registerContentObserver(
                        Settings.Secure.getUriFor(KEY_PREFIX + k), false, o);
            }
        } catch (RuntimeException e) {
            // no settings access in this process: the defaults stay
            Log.w(TAG, "Loxy UI glass settings not followed here: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ per view

    private final View mView;
    /** Glass now (the resolved kind is not KIND_NONE). */
    private boolean mGlass;
    /** The kind asked for directly (setKind), or KIND_NONE. */
    private int mKind;
    /** The place asked for (setPlace): its kind comes from Loxy UI. Null when a kind was asked for directly. */
    private String mPlace;
    /** The kind in use now. */
    private int mEffKind;
    private boolean mEdge;
    private boolean mOwnShape;
    private ViewOutlineProvider mPrevProvider;
    private boolean mPrevClip;
    private boolean mClipOwned;
    private boolean mEffectSet;
    /** What the effect was last built from: rebuilt only when one of these changes. */
    private Params mBuiltParams;
    private float mBuiltW = -1f;
    private float mBuiltH;
    private float mBuiltR;
    private boolean mBuiltDark;
    private int mBuiltKind;
    /** 258: the colour inside the glass (Apple's glassProminent); 0 = the neutral glass. */
    private int mTintColor;
    private int mBuiltTint;
    /**
     * 259: the outline is a free shape (a path that is not convex: the lock clock's numerals), not a rounded box.
     * Over other windows its glass then takes the shape from a mask (mMaskBuf) built off the UI thread.
     */
    private boolean mFree;
    private boolean mMaskDirty = true;
    /** The newest mask asked for; an older one arriving late is dropped. */
    private int mMaskAsked;
    /** Bumped when a new mask is in use (the lens numbers are rebuilt with it). */
    private int mMaskGen;
    private int mBuiltMaskGen;
    private HardwareBuffer mMaskBuf;
    private float mMaskBezel = 1f;
    /** 332: the shape is made of stamps ({@link #setStamps}); the outline says nothing. */
    private boolean mStamped;
    /** 382: the shape is the boxes of {@link #setBoxes}; the outline says nothing. */
    private boolean mBoxed;
    private int mBoxCount;
    private final float[] mBoxes = new float[MAX_BOXES * BOX_FLOATS];
    private float mBoxTop;
    private float mBoxBottom;
    private boolean mBoxDark;
    private boolean mDirty = true;

    private final Outline mOutline = new Outline();
    private final Path mPath = new Path();
    private final Path mLocal = new Path();
    private final RectF mRect = new RectF();
    private float mRadius;
    private boolean mContinuous;
    private int mW;
    private int mH;

    private RuntimeShader mGlassShader;
    private RuntimeShader mEdgeShader;
    private android.graphics.RuntimeXfermode mEdgeBlend;
    private boolean mNoBlend;
    private Paint mEdgePaint;

    /** The view's own render node (its position on screen each frame, for the layer over other windows). */
    private final RenderNode mNode;
    /** The glass over other windows (a SurfaceFlinger layer under this window), when there is any. */
    private Sf mSf;
    private int mSfBlur;
    private float mSfCorner;
    private byte[] mSfUniforms;
    private float mSfAlpha = 1f;
    private final RectF mSfShape = new RectF();
    /** The window shows what is behind it: in-window glass then keeps its transparency, never paints it over. */
    private boolean mSeeThrough;

    public LoxyMaterial(View v, RenderNode node) {
        mView = v;
        mNode = node;
    }

    /** View: attached to a window. */
    public void onAttached() {
        syncSf();
    }

    /** View: leaving its window. */
    public void onDetached() {
        if (mSf != null) mSf.detach();
    }

    public boolean isGlass() {
        return mGlass;
    }

    public boolean isEdge() {
        return mEdge || mGlass;
    }

    /** The kind in use now (KIND_NONE when not glass). */
    public int getKind() {
        return mEffKind;
    }

    /** The place this view was given, or null. */
    public String getPlace() {
        return mPlace;
    }

    /** Glass on (the light kind) or off. The edge strip comes with it. */
    public void setGlass(boolean on) {
        setKind(on ? KIND_LIGHT : KIND_NONE);
    }

    /** One of KIND_NONE, KIND_CLEAR, KIND_LIGHT, KIND_HEAVY, chosen by the caller. */
    public void setKind(int kind) {
        mPlace = null;
        mKind = Math.max(KIND_NONE, Math.min(KIND_HEAVY, kind));
        resolve();
    }

    /** 258: the colour inside the glass (Apple's glassProminent); 0 takes it out (neutral glass). */
    public void setTint(int color) {
        if (color == mTintColor) return;
        mTintColor = color;
        if (mGlass) {
            update();
            mView.invalidate();
        }
    }

    /** What a glass that is read itself (numerals) stands on: nothing said, a dark picture, a light one. */
    public static final int GROUND_NONE = 0;
    public static final int GROUND_DARK = 1;
    public static final int GROUND_LIGHT = 2;
    private int mGround = GROUND_NONE;
    /** The approved glass's own tint (Loxy Galeri: 8 %), which such a glass has on top of its kind's. */
    private static final float READ_TINT = 0.08f;
    /** 318.10: the lightest (dark theme) and darkest (light theme) a heavy glass gets, so that its text is read. */
    private static final float LEGIBLE_DARK = 0.44f;
    private static final float LEGIBLE_LIGHT = 0.66f;

    private static float legible(boolean dark) {
        return dark ? LEGIBLE_DARK : LEGIBLE_LIGHT - 1f;
    }

    /** 315.3: how much of the colour behind the heavy kind lets through when it is read itself. */
    private static final float READ_SATURATION = 0.7f;

    /**
     * 315 (the lock clock): a glass that is read itself. It is the same glass in the same three kinds; only its
     * neutral tint follows what it stands on instead of the theme (white on a dark picture, black on a light one).
     */
    public void setGround(int ground) {
        if (ground == mGround) return;
        mGround = ground;
        if (mGlass) {
            mBuiltW = -1f;
            update();
            mView.invalidate();
        }
    }

    /** Glass whose kind the user chooses for this place in Loxy UI (one of {@link #PLACES}); null takes it off. */
    public void setPlace(String place) {
        mPlace = place;
        mKind = KIND_NONE;
        resolve();
    }

    /** Works out the kind in use and brings everything in line with it. */
    private void resolve() {
        int k = mPlace != null ? params(mView.getContext()).kindFor(mPlace) : mKind;
        boolean on = k != KIND_NONE;
        boolean changed = k != mEffKind;
        mEffKind = k;
        if (on != mGlass) {
            mGlass = on;
            apply();
        }
        if (changed) {
            mBuiltW = -1f;
            mDirty = true;
            if (mGlass) update();
            mView.invalidate();
        }
    }

    /** The edge strip alone (an object that is not glass still shows its edge). */
    public void setEdge(boolean on) {
        if (on == mEdge) return;
        mEdge = on;
        apply();
        mView.invalidate();
    }

    /** View: the size changed. */
    public void onSizeChanged() {
        mDirty = true;
        if (!isEdge()) return;
        checkShape();
        if (mGlass) update();
    }

    /** View: the outline was rebuilt. */
    public void onOutlineChanged() {
        if (mBoxed) return;
        mDirty = true;
        if (!isEdge()) return;
        checkShape();
        if (mGlass) update();
    }

    /** Rebuilds from the current numbers (Loxy UI changed, or the theme). */
    void refresh() {
        Runnable r = () -> {
            mDirty = true;
            mBuiltW = -1f;
            if (mPlace != null) resolve();
            if (mGlass) update();
            mView.invalidate();
        };
        if (Looper.myLooper() == Looper.getMainLooper()) r.run();
        else mView.post(r);
    }

    /** Brings shape, clip, effect and registration in line with mGlass / mEdge. */
    private void apply() {
        boolean any = mGlass || mEdge;
        synchronized (sLive) {
            if (any) sLive.add(this);
            else sLive.remove(this);
        }
        if (any) {
            checkShape();
        } else if (mOwnShape) {
            mOwnShape = false;
            mView.setOutlineProvider(mPrevProvider);
        }
        clip();
        if (!mGlass && mEffectSet) {
            mView.setBackdropRenderEffect(null);
            mEffectSet = false;
            mBuiltW = -1f;
        }
        if (!mGlass && mStamped && mPieces != null) {
            // their pictures are as large as the view
            mPieces.end();
            mPieces = null;
        }
        syncSf();
        mDirty = true;
    }

    /**
     * Glass in a see-through window (the home screen over the wallpaper, a panel over apps) also needs what lies
     * behind the window: a SurfaceFlinger layer under it does that part. Opaque windows need none.
     */
    private void syncSf() {
        // kill switch: setprop persist.loxy.cam.sf false → glass only inside its own window, as before
        mSeeThrough = mView.isAttachedToWindow() && seeThroughWindow();
        boolean want = mGlass && mSeeThrough && overWindows();
        if (want) {
            if (mSf == null) mSf = new Sf();
            if (!mSf.attached()) {
                mSf.attach();
                mBuiltW = -1f;
                if (mGlass) update();
            }
        } else if (mSf != null && mSf.attached()) {
            mSf.detach();
            mBuiltW = -1f;
            if (mGlass) update();
        }
    }

    private boolean seeThroughWindow() {
        android.view.ViewGroup.LayoutParams lp = mView.getRootView().getLayoutParams();
        if (!(lp instanceof WindowManager.LayoutParams)) return false;
        WindowManager.LayoutParams w = (WindowManager.LayoutParams) lp;
        return (w.flags & WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) != 0
                || PixelFormat.formatHasAlpha(w.format);
    }

    /**
     * Glass is cut to its shape; so is a view whose own shape was square (its square background must not show).
     * The view's own clip setting comes back when neither holds.
     */
    private void clip() {
        // stamps: nothing is drawn in the view itself, so there is nothing to cut
        boolean want = (mGlass && !mStamped && !mBoxed) || mOwnShape;
        if (want && !mClipOwned) {
            mPrevClip = mView.getClipToOutline();
            mClipOwned = true;
            mView.setClipToOutline(true);
        } else if (!want && mClipOwned) {
            mClipOwned = false;
            mView.setClipToOutline(mPrevClip);
        }
    }

    /**
     * Never a square: a laid-out view whose outline is empty or a plain rectangle gets the continuous-corner shape
     * (a capsule when small). Views not laid out yet are decided at their first size.
     */
    private void checkShape() {
        if (mOwnShape || mStamped || mBoxed) return;
        if (mView.getWidth() <= 0 || mView.getHeight() <= 0) return;
        ViewOutlineProvider prov = mView.getOutlineProvider();
        boolean square = true;
        if (prov != null) {
            mOutline.setEmpty();
            prov.getOutline(mView, mOutline);
            if (mOutline.mMode == Outline.MODE_PATH) {
                square = false;
            } else if (mOutline.mMode == Outline.MODE_ROUND_RECT) {
                square = mOutline.mRadius < 0.5f;
            }
        }
        if (square) {
            mPrevProvider = prov;
            mOwnShape = true;
            mView.setOutlineProvider(SHAPE);
            clip();
        }
    }

    /** The shape of this view now, from its outline (into mPath, mRect, mRadius, mContinuous). */
    private boolean measure() {
        int w = mView.getWidth();
        int h = mView.getHeight();
        if (w <= 0 || h <= 0) return false;
        if (!mDirty && w == mW && h == mH) return true;
        mW = w;
        mH = h;
        mDirty = false;
        if (mStamped) {
            mFree = true;
            mMaskDirty = false;
            mRadius = 0f;
            mContinuous = false;
            mRect.set(0, 0, w, h);
            return true;
        }
        if (mBoxed) {
            // the first box that is seen gives the rim its size
            mFree = false;
            mContinuous = false;
            mRadius = 0f;
            mRect.setEmpty();
            for (int i = 0; i < mBoxCount && mRect.isEmpty(); i++) {
                final int at = i * BOX_FLOATS;
                if (mBoxes[at + 6] > 0f) mRect.set(mBoxes[at], mBoxes[at + 1], mBoxes[at + 2], mBoxes[at + 3]);
            }
            return !mRect.isEmpty();
        }
        mOutline.setEmpty();
        mOutline.setAlpha(1f);
        ViewOutlineProvider prov = mView.getOutlineProvider();
        if (prov != null) prov.getOutline(mView, mOutline);
        mPath.reset();
        float d = mView.getResources().getDisplayMetrics().density;
        mFree = false;
        if (mOutline.mMode == Outline.MODE_ROUND_RECT) {
            mRect.set(mOutline.mRect);
            mRadius = Math.max(0f, mOutline.mRadius);
            // 16 Dec (Anayasa Madde 19: G2 corners, a plain circular arc is forbidden): a rounded-rect outline gets
            // the continuous corner of the same radius. It lies inside the circular one (touching at 45 degrees),
            // so the view's clip never cuts it. Capsules and circles, and radii a continuous corner cannot reach
            // (more than half / 1.528: it would poke outside the clip), keep their round ends.
            float half = Math.min(mRect.width(), mRect.height()) / 2f;
            mContinuous = mRadius >= 0.5f && mRadius <= half / 1.52866483f;
            if (mContinuous) {
                shapePath(mPath, mRect, mRadius);
            } else {
                mPath.addRoundRect(mRect, mRadius, mRadius, Path.Direction.CW);
            }
        } else if (mOutline.mMode == Outline.MODE_PATH && mOutline.mPath != null) {
            mPath.set(mOutline.mPath);
            mPath.computeBounds(mRect, true);
            // 259: a path that is not convex (several contours, holes: numerals, letters) is a free shape
            @SuppressWarnings("deprecation")
            boolean free = !mPath.isConvex();
            mFree = free;
            if (free) {
                mRadius = 0f;
                mContinuous = false;
                mMaskDirty = true;
                return !mRect.isEmpty();
            }
            // a drawn shape: the lens gets the corner it was drawn with
            mRadius = cornerOf(mPath, mRect);
            mContinuous = mRadius < Math.min(mRect.width(), mRect.height()) / 2f - 1f;
        } else {
            mRect.set(0, 0, w, h);
            mRadius = defaultRadius(w, h, d);
            mContinuous = mRadius < Math.min(w, h) / 2f - 0.5f;
            shapePath(mPath, mRect, mRadius);
        }
        return !mRect.isEmpty();
    }

    /** The radius of a circular corner that comes as near to the box's top left corner as this path does. */
    private static float cornerOf(Path path, RectF box) {
        final float[] p = path.approximate(0.5f);
        float near = Float.MAX_VALUE;
        for (int i = 0; i + 2 < p.length; i += 3) near = Math.min(near, p[i + 1] - box.left + p[i + 2] - box.top);
        // the flat pieces between two points lie a little inside the curve
        return Math.max(0f, Math.min(Math.min(box.width(), box.height()) / 2f, near / 0.585786f));
    }

    /** Builds and sets the backdrop effect for the current shape and numbers. */
    private void update() {
        if (!mGlass) return;
        if (!measure()) return;
        Context c = mView.getContext();
        Params p = params(c);
        float d = mView.getResources().getDisplayMetrics().density;
        boolean dark = (c.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int kind = Math.max(KIND_CLEAR, mEffKind);
        if (mEffectSet && p == mBuiltParams && dark == mBuiltDark && kind == mBuiltKind && mBuiltW == mRect.width()
                && mBuiltH == mRect.height() && mBuiltR == mRadius && mBuiltTint == mTintColor
                && !(mFree && mMaskDirty) && mBuiltMaskGen == mMaskGen) {
            return;
        }
        try {
            if (mGlassShader == null) mGlassShader = new RuntimeShader(GLASS);
            RuntimeShader s = mGlassShader;
            float half = Math.min(mRect.width(), mRect.height()) / 2f;
            final float reach = mContinuous ? Math.min(half, mRadius * REACH) : mRadius;
            // the rim fits the object: never more than 80 % of its half size, the bend shrinks with it
            float bez = Math.min(p.bezelDp * d, half * 0.8f);
            float k = p.bezelDp > 0f ? bez / (p.bezelDp * d) : 1f;
            s.setFloatUniform("uOrigin", mRect.left, mRect.top);
            s.setFloatUniform("uSize", mRect.width(), mRect.height());
            s.setFloatUniform("uRadius", reach);
            s.setFloatUniform("uN", mContinuous ? CONTINUOUS : 2f);
            s.setFloatUniform("uBezel", bez);
            s.setFloatUniform("uRefract", p.refractDp * d * Math.max(0.55f, k));
            s.setFloatUniform("uDisperse", half < 30f * d ? p.dispersion * 0.4f : p.dispersion);
            s.setFloatUniform("uMag", p.magnify);
            s.setFloatUniform("uLift", p.lift);
            float ta = Math.max(0f, Math.min(1f, p.kindTintPct[kind] / 100f));
            float saturation = p.saturation;
            boolean whiteTint = !dark;
            if (mGround != GROUND_NONE) {
                ta = Math.min(1f, ta + READ_TINT);
                whiteTint = mGround == GROUND_DARK;
                if (kind == KIND_HEAVY) saturation = Math.min(saturation, READ_SATURATION);
            } else if (whiteTint) {
                ta = Math.min(1f, ta * 1.4f);
            }
            s.setFloatUniform("uSat", saturation);
            // 258: a coloured glass carries its colour inside (strong enough to read as the button's colour, the
            // backdrop still bends through it), the same in both themes
            boolean tinted = android.graphics.Color.alpha(mTintColor) > 0;
            float cr = android.graphics.Color.red(mTintColor) / 255f;
            float cg = android.graphics.Color.green(mTintColor) / 255f;
            float cb = android.graphics.Color.blue(mTintColor) / 255f;
            float cA = Math.max(ta, 0.72f * android.graphics.Color.alpha(mTintColor) / 255f);
            if (tinted) s.setFloatUniform("uTint", cr, cg, cb, cA);
            else if (whiteTint) s.setFloatUniform("uTint", 1f, 1f, 1f, ta);
            else s.setFloatUniform("uTint", 0f, 0f, 0f, ta);
            float read = kind == KIND_HEAVY && !tinted && mGround == GROUND_NONE ? legible(dark) : 0f;
            s.setFloatUniform("uRead", read);
            boolean sf = mSf != null && mSf.attached();
            // in a see-through window the in-window part never paints over what is behind (even past the layer bound)
            s.setFloatUniform("uKeep", sf || mSeeThrough ? 1f : 0f);
            if (sf) {
                // the same lens over what lies behind the window, by SurfaceFlinger
                float tr = whiteTint ? 1f : 0f;
                float tA = ta;
                float tg = tr;
                float tb = tr;
                if (tinted) {
                    tr = cr;
                    tg = cg;
                    tb = cb;
                    tA = cA;
                }
                mSfBlur = Math.round(p.kindBlurDp[kind] * d);
                if (mFree) {
                    // 259: a free shape: the mask layer (its distance field is built off the UI thread)
                    if (mMaskDirty) askMask(p, d);
                    mSfCorner = 0f;
                    // the whole view: the shadow reaches past the shape
                    mSfShape.set(0, 0, mW, mH);
                    double la = Math.toRadians(p.lightDeg);
                    float kb = p.bezelDp > 0f ? mMaskBezel / (p.bezelDp * d) : 1f;
                    mSfUniforms = floats(d, mMaskBezel,
                            p.refractDp * d * Math.max(0.55f, Math.min(1f, kb)),
                            mMaskBezel < 30f * d ? p.dispersion * 0.4f : p.dispersion, saturation, p.lift,
                            tr, tg, tb, tA, read, kind == KIND_CLEAR ? 1f : 0f, (float) Math.cos(la), (float) Math.sin(la),
                            Math.max(1f, p.edgeWidthDp * d), 0.45f * p.edgeGain, 0.45f * p.edgeBack, p.edgeShift,
                            FREE_SHADOW, mSfAlpha);
                    if (mStamped || mMaskBuf != null) mSf.push(true);
                } else {
                // a circular corner inside the continuous one (the shader draws the exact shape, this only bounds the blur)
                mSfCorner = mBoxed ? 0f : mContinuous ? mRadius * 0.9f : mRadius;
                final float[] shape = new float[SHAPE_FLOATS];
                if (mBoxed) {
                    boxFloats(shape);
                } else {
                    mSfShape.set(mRect);
                    shape[0] = mRect.centerX();
                    shape[1] = mRect.centerY();
                    shape[2] = mRect.width() / 2f;
                    shape[3] = mRect.height() / 2f;
                    shape[12] = shape[14] = reach;
                    shape[13] = shape[15] = mContinuous ? CONTINUOUS : 2f;
                    shape[24] = shape[27] = 1f;
                }
                final double la = Math.toRadians(p.lightDeg);
                // a view that is glass draws its strip itself, boxes get it from the lens
                final float strip = mBoxed && p.edgeWidthDp > 0f ? Math.max(1f, p.edgeWidthDp * d) : 0f;
                mSfUniforms = floats(shape, bez, p.refractDp * d * Math.max(0.55f, k),
                        half < 30f * d ? p.dispersion * 0.4f : p.dispersion, p.magnify, saturation, p.lift,
                        tr, tg, tb, tA, read, kind == KIND_CLEAR ? 1f : 0f, strip, 0.45f * p.edgeGain,
                        0.45f * p.edgeBack, p.edgeShift, (float) Math.cos(la), (float) Math.sin(la), mSfAlpha);
                mSf.push(!mBoxed);
                }
            }
            // stamps lie behind the whole content of their window: only SurfaceFlinger's part shows
            // 356.3: nor does a glass that has none of its own window behind it need the second pass. It bent an empty
            // picture on every frame (a snapshot of the window, a flush and a blur for each of them).
            boolean outside = mStamped || mBoxed || (sf && nothingBehind());
            RenderEffect e = outside ? null : RenderEffect.createRuntimeShaderEffect(s, "backdrop");
            float blur = p.kindBlurDp[kind] * d;
            if (e != null && blur >= 0.5f) {
                e = RenderEffect.createChainEffect(e,
                        RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP));
            }
            mView.setBackdropRenderEffect(e);
            mEffectSet = true;
            mBuiltParams = p;
            mBuiltDark = dark;
            mBoxDark = dark;
            mBuiltKind = kind;
            mBuiltTint = mTintColor;
            mBuiltMaskGen = mMaskGen;
            mBuiltW = mRect.width();
            mBuiltH = mRect.height();
            mBuiltR = mRadius;
        } catch (RuntimeException ex) {
            // no runtime shaders here (very old GPU paths): the edge strip alone
            Log.w(TAG, "glass unavailable: " + ex.getMessage());
            if (mEffectSet) {
                mView.setBackdropRenderEffect(null);
                mEffectSet = false;
            }
        }
    }

    /**
     * 259: asks for the mask of the current free shape (coverage + signed distance) off the UI thread; it is put in
     * use, and the lens numbers rebuilt, when it arrives (an older answer is dropped).
     */
    private void askMask(Params p, float d) {
        mMaskDirty = false;
        final int ask = ++mMaskAsked;
        final int w = mW;
        final int h = mH;
        if (w <= 0 || h <= 0 || (long) w * h > 6_000_000L) return;
        final Path shape = new Path(mPath);
        final float bezelMax = Math.max(1f, p.bezelDp * d);
        maskExec().execute(() -> {
            final float[] bez = new float[1];
            final HardwareBuffer buf = makeMask(shape, w, h, bezelMax, bez);
            mView.post(() -> {
                if (ask != mMaskAsked || buf == null) {
                    if (buf != null) buf.close();
                    return;
                }
                HardwareBuffer old = mMaskBuf;
                mMaskBuf = buf;
                mMaskBezel = bez[0];
                mMaskGen++;
                if (old != null) old.close();
                if (mGlass) update();
                mView.invalidate();
            });
        });
    }

    private static final float FAR = 1e20f;
    // the worker's arrays (one worker thread: never shared)
    private static float[] sIn;
    private static float[] sOut;
    private static int[] sPx;
    private static double[] sF;
    private static double[] sD;
    private static int[] sV;
    private static double[] sZ;

    /**
     * The mask of [shape] at w x h: r the coverage, g the signed distance to the edge (exact Euclidean, Felzenszwalb;
     * sub-pixel on the anti-aliased rim) mapped as 0.5 + d / (2 bezel). The rim is never deeper than 85 % of the
     * deepest inside point (a thin stroke is not all rim). Worker thread.
     */
    private static HardwareBuffer makeMask(Path shape, int w, int h, float bezelMax, float[] bezOut) {
        try {
            Bitmap hw = maskBitmap(shape, 0, 0, w, h, bezelMax, 0f, bezOut);
            if (hw == null) return null;
            HardwareBuffer buf = hw.getHardwareBuffer();
            hw.recycle();
            return buf;
        } catch (RuntimeException | OutOfMemoryError e) {
            Log.w(TAG, "glass mask unavailable: " + e);
            return null;
        }
    }

    /**
     * The mask of the [w] x [h] window of [shape] whose top left corner is ([x0], [y0]), as a hardware bitmap.
     * [bezelFixed] > 0: this rim depth (px) instead of one found from the shape (pieces of one shape share it).
     */
    private static Bitmap maskBitmap(Path shape, int x0, int y0, int w, int h, float bezelMax, float bezelFixed,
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

    /** Squared Euclidean distance transform of [g] (0 = feature) in place: columns, then rows. */
    private static void edt(float[] g, int w, int h) {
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

    /** One line of the transform (Felzenszwalb and Huttenlocher, lower envelope of parabolas). */
    private static void edt1(double[] f, double[] d, int n) {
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

    // ------------------------------------------------------------------ 308: a free shape in moving pieces

    /** Numbers per piece in {@link #setPieces}: centre x, y; move x, y; scale around the centre; opacity. */
    public static final int PIECE_FLOATS = 6;

    private Pieces mPieces;

    /**
     * 308 (the lock clock's rolling numerals): over other windows the free shape is made of [paths] for this frame,
     * each one at its place at rest, then moved, scaled and faded by its {@link #PIECE_FLOATS} numbers in [state].
     * Each piece's distance field is built once, off the UI thread; the GPU puts them together for every frame, so
     * a moving numeral is bent, lit and edged as the same glass. The same array means the same pieces. Null ends it:
     * the last picture stays until the outline's own mask is there.
     *
     * @return whether the glass shows the pieces now (false while they are being built, or without such glass)
     */
    public boolean setPieces(Path[] paths, float[] state) {
        if (paths == null) {
            if (mPieces != null) mPieces.end();
            mPieces = null;
            return false;
        }
        if (mStamped || !mGlass || !mFree || mMaskBuf == null || mSf == null || !mSf.attached()) return false;
        if (mPieces == null || mPieces.mPaths != paths || mPieces.mPw != mW || mPieces.mPh != mH) {
            if (mPieces != null) mPieces.end();
            mPieces = new Pieces(paths, mW, mH, mMaskBezel);
        }
        return mPieces.show(null, state);
    }

    // ------------------------------------------------------------------ 382: rounded boxes inside one view

    /** Numbers per box in {@link #setBoxes}: left, top, right, bottom; top and bottom corner radius; opacity. */
    public static final int BOX_FLOATS = 7;
    public static final int MAX_BOXES = 3;
    /** The first uniforms of GLASS_SF: three boxes, their corners, their opacities and number. */
    private static final int SHAPE_FLOATS = 28;

    /**
     * 382 (a notification and the ones piled behind it): over other windows this glass is up to {@link #MAX_BOXES}
     * rounded boxes in the view's own pixels, the first on top; of a later one only what the ones before it leave is
     * seen, and a box of opacity 0 only covers. One layer, one lens, one edge strip for all of them; the view draws
     * nothing of the glass itself and its outline is not used. To be called while the view draws: the change is on the
     * screen with that very frame. Rows between [clipTop] and [clipBottom] are shown; clipBottom &lt;= clipTop: the boxes
     * may reach past the view (a card that grows into its app). Null: the outline is the shape again.
     *
     * @return whether the glass is there (the caller draws a solid body when it is not)
     */
    public boolean setBoxes(float[] boxes, int count, float clipTop, float clipBottom) {
        final boolean on = boxes != null;
        if (on != mBoxed) {
            mBoxed = on;
            mBoxCount = 0;
            mDirty = true;
            mBuiltW = -1f;
            if (on && mOwnShape) {
                mOwnShape = false;
                mView.setOutlineProvider(mPrevProvider);
            }
            if (isEdge()) {
                checkShape();
                clip();
                if (!on && mGlass) update();
            }
        }
        if (!on || !mGlass) return false;
        if (mSf == null || !mSf.attached()) syncSf();
        if (mSf == null || !mSf.attached()) return false;
        final int n = Math.max(0, Math.min(MAX_BOXES, count));
        final boolean dark = (mView.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        boolean same = n == mBoxCount && clipTop == mBoxTop && clipBottom == mBoxBottom && dark == mBoxDark
                && mBuiltW >= 0f;
        for (int i = 0; same && i < n * BOX_FLOATS; i++) same = boxes[i] == mBoxes[i];
        if (same) return true;
        System.arraycopy(boxes, 0, mBoxes, 0, n * BOX_FLOATS);
        mBoxCount = n;
        mBoxTop = clipTop;
        mBoxBottom = clipBottom;
        mBoxDark = dark;
        mDirty = true;
        mBuiltW = -1f;
        if (measure()) update();
        else mSf.empty();
        return true;
    }

    /** The boxes as the lens takes them, and what of the layer they need ([mSfShape]). */
    private void boxFloats(float[] out) {
        final RectF all = new RectF();
        for (int i = 0; i < mBoxCount; i++) {
            final int at = i * BOX_FLOATS;
            final float l = mBoxes[at];
            final float t = mBoxes[at + 1];
            final float r = mBoxes[at + 2];
            final float b = mBoxes[at + 3];
            out[i * 4] = (l + r) / 2f;
            out[i * 4 + 1] = (t + b) / 2f;
            out[i * 4 + 2] = Math.max(0f, r - l) / 2f;
            out[i * 4 + 3] = Math.max(0f, b - t) / 2f;
            final float room = Math.min(out[i * 4 + 2], out[i * 4 + 3]);
            corner(mBoxes[at + 4], room, out, 12 + i * 4);
            corner(mBoxes[at + 5], room, out, 14 + i * 4);
            out[24 + i] = mBoxes[at + 6];
            if (mBoxes[at + 6] > 0f && r > l && b > t) all.union(l, t, r, b);
        }
        out[27] = mBoxCount;
        final boolean loose = mBoxBottom <= mBoxTop;
        if (!loose && !all.isEmpty() && !all.intersect(all.left, mBoxTop, all.right, mBoxBottom)) all.setEmpty();
        mSf.shape(all, loose);
    }

    /** One stamp's distance field, shared by every glass of the process that uses the same path object. */
    private static final class Stamp {
        Bitmap mask;
        int x;
        int y;
        float bezel;
        /** It could not be built: nobody waits for it. */
        boolean failed;
    }

    /** By path object (a path has no equality of its own). Guarded by itself. */
    private static final java.util.WeakHashMap<Path, Stamp> sStamps = new java.util.WeakHashMap<>();

    /**
     * 332 (the home screen's clear icons and folders): over other windows this glass is made of copies of a few
     * shapes, as one layer however many there are. Copy i is [stamps][[which][i]], drawn round its origin and put in
     * place by its {@link #PIECE_FLOATS} numbers in [state] (scale centre, move, scale, opacity). The outline of the
     * view is not used and the view itself draws nothing. The distance field of a stamp is built once per path
     * object, off the UI thread; the GPU puts the copies together when a number changes. Null: the outline is the
     * shape again. When false is returned the view is redrawn once the stamps are ready.
     *
     * @return whether the glass shows these copies now
     */
    public boolean setStamps(Path[] stamps, int[] which, float[] state) {
        final boolean on = stamps != null;
        if (on != mStamped) {
            mStamped = on;
            mFree = on;
            mDirty = true;
            mBuiltW = -1f;
            if (mPieces != null) mPieces.end();
            mPieces = null;
            if (on && mOwnShape) {
                mOwnShape = false;
                mView.setOutlineProvider(mPrevProvider);
            }
            if (isEdge()) {
                checkShape();
                clip();
            }
            if (mGlass) update();
            mView.invalidate();
        }
        if (!on || !mGlass || mW <= 0 || mH <= 0 || mSf == null || !mSf.attached()) return false;
        if (mPieces == null || mPieces.mPaths != stamps || mPieces.mPw != mW || mPieces.mPh != mH) {
            final Pieces made = stampPieces(stamps);
            // one more shape is on its way: the last picture stays until it is there
            if (made == null) return mPieces != null && mPieces.mShown != null;
            if (mPieces != null) mPieces.end();
            mPieces = made;
        }
        return mPieces.show(which, state);
    }

    /** The stamps of [paths] as pieces; null while one of them is still being built (the view is redrawn then). */
    private Pieces stampPieces(Path[] paths) {
        final Bitmap[] masks = new Bitmap[paths.length];
        final int[] x = new int[paths.length];
        final int[] y = new int[paths.length];
        float bezel = 0f;
        final ArrayList<Path> missing = new ArrayList<>();
        boolean waiting = false;
        synchronized (sStamps) {
            for (int i = 0; i < paths.length; i++) {
                final Stamp s = sStamps.get(paths[i]);
                if (s == null) {
                    // asked for from now on
                    sStamps.put(paths[i], new Stamp());
                    missing.add(paths[i]);
                } else if (s.mask != null) {
                    masks[i] = s.mask;
                    x[i] = s.x;
                    y[i] = s.y;
                    bezel = Math.max(bezel, s.bezel);
                } else if (!s.failed) {
                    waiting = true;
                }
            }
        }
        if (!missing.isEmpty()) {
            final Params p = params(mView.getContext());
            final float max = Math.max(1f, p.bezelDp * mView.getResources().getDisplayMetrics().density);
            maskExec().execute(() -> {
                for (Path path : missing) buildStamp(path, max);
                // every glass that waited for them looks again on its next frame
                final ArrayList<LoxyMaterial> live;
                synchronized (sLive) {
                    live = new ArrayList<>(sLive);
                }
                for (LoxyMaterial m : live) {
                    if (m.mStamped) m.mView.postInvalidate();
                }
            });
            return null;
        }
        if (waiting || bezel <= 0f) return null;
        if (bezel != mMaskBezel) {
            mMaskBezel = bezel;
            mMaskGen++;
            update();
        }
        return new Pieces(paths, masks, x, y, mW, mH);
    }

    /** Worker thread. A stamp that cannot be built stays without a mask: its copies are not glass. */
    private static void buildStamp(Path path, float bezelMax) {
        final Stamp s;
        synchronized (sStamps) {
            s = sStamps.get(path);
        }
        if (s == null) return;
        try {
            final RectF b = new RectF();
            path.computeBounds(b, true);
            if (b.isEmpty()) throw new IllegalArgumentException("empty");
            final int margin = (int) Math.ceil(bezelMax * 0.6f) + 4;
            final int x = (int) Math.floor(b.left) - margin;
            final int y = (int) Math.floor(b.top) - margin;
            final float[] bezel = new float[1];
            // every stamp has the same rim depth: they are one glass
            final float fixed = Math.min(bezelMax, Math.min(b.width(), b.height()) * 0.5f * 0.85f);
            final Bitmap mask = maskBitmap(path, x, y, (int) Math.ceil(b.right) + margin - x,
                    (int) Math.ceil(b.bottom) + margin - y, bezelMax, Math.max(1.5f, fixed), bezel);
            synchronized (sStamps) {
                s.x = x;
                s.y = y;
                s.bezel = bezel[0];
                s.mask = mask;
                s.failed = mask == null;
            }
        } catch (RuntimeException | OutOfMemoryError e) {
            Log.w(TAG, "glass stamp unavailable: " + e);
            synchronized (sStamps) {
                s.failed = true;
            }
        }
    }

    private final class Pieces {
        private static final int BUFFERS = 3;
        final Path[] mPaths;
        final int mPw;
        final int mPh;
        private final Bitmap[] mMasks;
        private final int[] mX;
        private final int[] mY;
        private volatile boolean mReady;
        private volatile boolean mEnded;
        private float[] mShown;
        private int[] mShownWhich;
        private final HardwareBuffer[] mBufs = new HardwareBuffer[BUFFERS];
        private final android.graphics.HardwareBufferRenderer[] mRenderers =
                new android.graphics.HardwareBufferRenderer[BUFFERS];
        private final java.util.concurrent.atomic.AtomicIntegerArray mBusy =
                new java.util.concurrent.atomic.AtomicIntegerArray(BUFFERS);
        private final RenderNode mPieceNode = new RenderNode("LoxyGlassPieces");
        private final Paint mPiecePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final android.graphics.ColorMatrix mCm = new android.graphics.ColorMatrix();

        /** 332: stamps whose distance fields are there already. */
        Pieces(Path[] paths, Bitmap[] masks, int[] x, int[] y, int w, int h) {
            mPaths = paths;
            mPw = w;
            mPh = h;
            mMasks = masks;
            mX = x;
            mY = y;
            mPiecePaint.setBlendMode(android.graphics.BlendMode.LIGHTEN);
            mReady = true;
        }

        /** The layer that showed the last picture is gone: the next frame sends it again. */
        void again() {
            mShown = null;
            mShownWhich = null;
            for (int i = 0; i < BUFFERS; i++) mBusy.set(i, 0);
        }

        Pieces(Path[] paths, int w, int h, float bezel) {
            mPaths = paths;
            mPw = w;
            mPh = h;
            mMasks = new Bitmap[paths.length];
            mX = new int[paths.length];
            mY = new int[paths.length];
            mPiecePaint.setBlendMode(android.graphics.BlendMode.LIGHTEN);
            final Path[] copy = new Path[paths.length];
            for (int i = 0; i < copy.length; i++) copy[i] = new Path(paths[i]);
            maskExec().execute(() -> {
                try {
                    final RectF b = new RectF();
                    final int margin = (int) Math.ceil(bezel * 0.6f) + 4;
                    final float[] unused = new float[1];
                    for (int i = 0; i < copy.length && !mEnded; i++) {
                        copy[i].computeBounds(b, true);
                        if (b.isEmpty()) continue;
                        mX[i] = (int) Math.floor(b.left) - margin;
                        mY[i] = (int) Math.floor(b.top) - margin;
                        mMasks[i] = maskBitmap(copy[i], mX[i], mY[i], (int) Math.ceil(b.right) + margin - mX[i],
                                (int) Math.ceil(b.bottom) + margin - mY[i], bezel, bezel, unused);
                    }
                    mReady = !mEnded;
                } catch (RuntimeException | OutOfMemoryError e) {
                    Log.w(TAG, "glass pieces unavailable: " + e);
                }
            });
        }

        /** Piece i is path i, or, with [which], path [which][i]. */
        boolean show(int[] which, float[] state) {
            if (!mReady) return false;
            if (java.util.Arrays.equals(mShown, state) && java.util.Arrays.equals(mShownWhich, which)) return true;
            int k = -1;
            for (int i = 0; i < BUFFERS && k < 0; i++) {
                if (mBusy.get(i) == 0) k = i;
            }
            // every picture is still on its way to the screen: this frame keeps the last one, the next one tries again
            if (k < 0) {
                mView.postInvalidateOnAnimation();
                return true;
            }
            try {
                if (mBufs[k] == null) {
                    mBufs[k] = HardwareBuffer.create(mPw, mPh, HardwareBuffer.RGBA_8888, 1,
                            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT);
                    mRenderers[k] = new android.graphics.HardwareBufferRenderer(mBufs[k]);
                    mRenderers[k].setContentRoot(mPieceNode);
                }
                record(which, state);
                mShown = state.clone();
                mShownWhich = which == null ? null : which.clone();
                final int slot = k;
                final HardwareBuffer buf = mBufs[k];
                mBusy.set(slot, 1);
                mRenderers[k].obtainRenderRequest().draw(Runnable::run, result -> {
                    final Sf sf = mSf;
                    if (mEnded || sf == null || result.getStatus()
                            != android.graphics.HardwareBufferRenderer.RenderResult.SUCCESS
                            || !sf.showPieces(buf, result.getFence(), released -> {
                                released.await(java.time.Duration.ofMillis(100));
                                released.close();
                                mBusy.set(slot, 0);
                            })) {
                        mBusy.set(slot, 0);
                    }
                });
                return true;
            } catch (RuntimeException | OutOfMemoryError e) {
                Log.w(TAG, "glass pieces unavailable: " + e);
                mReady = false;
                return false;
            }
        }

        /** The union of the pieces: the larger coverage and the larger inside distance of each pixel. */
        private void record(int[] which, float[] state) {
            mPieceNode.setPosition(0, 0, mPw, mPh);
            final android.graphics.RecordingCanvas c = mPieceNode.beginRecording(mPw, mPh);
            try {
                c.drawColor(0xFF000000, android.graphics.BlendMode.SRC);
                final int count = which == null ? mMasks.length : which.length;
                for (int i = 0; i < count; i++) {
                    final int m = which == null ? i : which[i];
                    final int o = i * PIECE_FLOATS;
                    final float scale = state[o + 4];
                    final float alpha = state[o + 5];
                    if (mMasks[m] == null || alpha <= 0.002f || scale <= 0.01f) continue;
                    if (scale == 1f && alpha == 1f) {
                        mPiecePaint.setColorFilter(null);
                    } else {
                        // a smaller numeral has smaller distances; its coverage carries the fade
                        mCm.set(new float[] {
                                alpha, 0, 0, 0, 0,
                                0, scale, 0, 0, 127.5f * (1f - scale),
                                0, 0, 0, 0, 0,
                                0, 0, 0, 1, 0});
                        mPiecePaint.setColorFilter(new android.graphics.ColorMatrixColorFilter(mCm));
                    }
                    final int save = c.save();
                    c.translate(state[o + 2], state[o + 3]);
                    c.scale(scale, scale, state[o], state[o + 1]);
                    c.drawBitmap(mMasks[m], mX[m], mY[m], mPiecePaint);
                    c.restoreToCount(save);
                }
            } finally {
                mPieceNode.endRecording();
            }
        }

        void end() {
            mEnded = true;
            for (int i = 0; i < BUFFERS; i++) {
                if (mRenderers[i] != null) mRenderers[i].close();
                if (mBufs[i] != null) mBufs[i].close();
            }
        }
    }

    /**
     * The layer over other windows fades with the view and its parents. Run when the view draws and before every
     * frame of its window (259: a parent's alpha alone - a lock screen transition - never redraws the view).
     */
    void syncSfAlpha() {
        if (mSf == null || !mSf.attached() || mSfUniforms == null) return;
        float a = mView.getAlpha();
        for (android.view.ViewParent q = mView.getParent(); q instanceof View; q = q.getParent()) {
            a *= ((View) q).getAlpha();
        }
        if (Math.abs(a - mSfAlpha) > 0.004f) {
            mSfAlpha = a;
            // the fade is the last float of the lens numbers
            ByteBuffer.wrap(mSfUniforms).order(ByteOrder.nativeOrder()).putFloat(mSfUniforms.length - 4, a);
            mSf.setFaded(a <= 0.004f);
            mSf.push(!mBoxed);
        }
    }

    /** View.draw, last: the edge strip along the outline. */
    public void drawEdge(Canvas canvas) {
        if (!isEdge()) return;
        if (mBoxed || (mStamped && measure())) {
            // the strip of every copy is drawn with its glass
            syncSfAlpha();
            return;
        }
        if (!measure()) return;
        Context c = mView.getContext();
        Params p = params(c);
        if (p.edgeWidthDp <= 0f) return;
        float d = mView.getResources().getDisplayMetrics().density;
        boolean dark = (c.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        float sw = Math.max(1f, p.edgeWidthDp * d);
        // the theme turned (dark ↔ light): the glass tint follows on the next frame
        if (mGlass && mEffectSet && dark != mBuiltDark) mView.post(this::update);
        // the layer over other windows fades with the view and its parents
        if (mSf != null && mSf.attached()) {
            syncSfAlpha();
            // 259: a free-shaped glass over other windows gets its strip from the mask layer (exact normals)
            if (mFree && mGlass) return;
        }
        if (mEdgePaint == null) {
            mEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            mEdgePaint.setStyle(Paint.Style.STROKE);
        }
        if (mNoBlend) {
            mEdgePaint.setXfermode(null);
            mEdgePaint.setShader(null);
            mEdgePaint.setColor(dark ? 0x30FFFFFF : 0x1C000000);
        } else try {
            if (mEdgeShader == null) mEdgeShader = new RuntimeShader(EDGE);
            RuntimeShader s = mEdgeShader;
            s.setFloatUniform("uSize", mRect.width(), mRect.height());
            s.setFloatUniform("uRadius", mRadius);
            double a = Math.toRadians(p.lightDeg);
            s.setFloatUniform("uLight", (float) Math.cos(a), (float) Math.sin(a));
            s.setFloatUniform("uGain", 0.45f * p.edgeGain);
            s.setFloatUniform("uBack", 0.45f * p.edgeBack);
            mEdgePaint.setShader(s);
            if (mEdgeBlend == null) mEdgeBlend = new android.graphics.RuntimeXfermode(EDGE_BLEND);
            mEdgeBlend.setFloatUniform("uShift", p.edgeShift);
            mEdgePaint.setXfermode(mEdgeBlend);
        } catch (RuntimeException ex) {
            // no runtime blending here: a faint fixed tone instead
            Log.w(TAG, "edge colour unavailable: " + ex.getMessage());
            mNoBlend = true;
            mEdgePaint.setXfermode(null);
            mEdgePaint.setShader(null);
            mEdgePaint.setColor(dark ? 0x30FFFFFF : 0x1C000000);
        }
        // a stroke twice as wide, clipped to the shape: exactly [sw] of it lies inside, along the edge
        mEdgePaint.setStrokeWidth(sw * 2f);
        int save = canvas.save();
        // View.draw runs scrolled; the outline is in the view's unscrolled coordinates
        canvas.translate(mView.getScrollX(), mView.getScrollY());
        canvas.clipPath(mPath);
        // the shader works in the shape's own box
        canvas.translate(mRect.left, mRect.top);
        mLocal.set(mPath);
        mLocal.offset(-mRect.left, -mRect.top);
        canvas.drawPath(mLocal, mEdgePaint);
        canvas.restoreToCount(save);
    }

    // ------------------------------------------------------------------ surfaces that draw their own shape

    /**
     * The same material for surfaces that draw their own shape and blur (AOSP notification cards with SurfaceFlinger
     * blur regions, panels with several radii): blur, tint and the edge strip of the kind chosen for a place in
     * Settings → Loxy UI → Malzemeler → Sıvı cam. One setting, one place: these never keep values of their own.
     */
    public static final class Surface {
        private Paint mPaint;
        private RuntimeShader mShader;
        private android.graphics.RuntimeXfermode mBlend;
        private boolean mNoBlend;
        private final Path mLocal = new Path();
        private static final float VEIL_DARK = 0.42f;
        private static final float VEIL_LIGHT = 0.46f;

        /** Whether [place] is glass at all (kind ≠ none). */
        public static boolean isGlass(Context c, String place) {
            return params(c).kindFor(place) != KIND_NONE;
        }

        /** Blur radius (px) of [place]'s kind; 0 = clear glass or no glass. */
        public static int blurPx(Context c, String place) {
            Params p = params(c);
            int k = p.kindFor(place);
            if (k == KIND_NONE) return 0;
            return Math.round(p.kindBlurDp[k] * c.getResources().getDisplayMetrics().density);
        }

        /** Tint laid over the blurred backdrop for [place] (dark: a black veil, light: a white one). */
        public static int tint(Context c, String place) {
            Params p = params(c);
            int k = p.kindFor(place);
            if (k == KIND_NONE) return 0;
            float a = Math.max(0f, Math.min(1f, p.kindTintPct[k] / 100f));
            boolean dark = (c.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            a = Math.min(1f, dark ? a : a * 1.4f);
            // 318.10: a plain veil cannot look at what is behind, so the heavy kind takes the veil its text needs over
            // the opposite ground (a white picture in the dark theme, a black one in the light theme)
            if (k == KIND_HEAVY) a = Math.max(a, dark ? VEIL_DARK : VEIL_LIGHT);
            int al = Math.round(a * 255f);
            return (al << 24) | (dark ? 0x000000 : 0xFFFFFF);
        }

        /**
         * The edge strip along [shape] (in canvas coordinates; [bounds] its box, [radius] its corner): razor thin,
         * flat, lit from the top left, shown by colour (a shade of what lies under it), never by width.
         */
        public void drawEdge(Canvas canvas, Context c, Path shape, RectF bounds, float radius, int alpha) {
            Params p = params(c);
            if (p.edgeWidthDp <= 0f || bounds.isEmpty()) return;
            float sw = Math.max(1f, p.edgeWidthDp * c.getResources().getDisplayMetrics().density);
            boolean dark = (c.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            if (mPaint == null) {
                mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                mPaint.setStyle(Paint.Style.STROKE);
            }
            if (!mNoBlend) {
                try {
                    if (mShader == null) mShader = new RuntimeShader(EDGE);
                    mShader.setFloatUniform("uSize", bounds.width(), bounds.height());
                    mShader.setFloatUniform("uRadius", radius);
                    double a = Math.toRadians(p.lightDeg);
                    mShader.setFloatUniform("uLight", (float) Math.cos(a), (float) Math.sin(a));
                    mShader.setFloatUniform("uGain", 0.45f * p.edgeGain);
                    mShader.setFloatUniform("uBack", 0.45f * p.edgeBack);
                    mPaint.setShader(mShader);
                    if (mBlend == null) mBlend = new android.graphics.RuntimeXfermode(EDGE_BLEND);
                    mBlend.setFloatUniform("uShift", p.edgeShift);
                    mPaint.setXfermode(mBlend);
                } catch (RuntimeException ex) {
                    mNoBlend = true;
                }
            }
            if (mNoBlend) {
                mPaint.setXfermode(null);
                mPaint.setShader(null);
                mPaint.setColor(dark ? 0x30FFFFFF : 0x1C000000);
            }
            mPaint.setAlpha(alpha);
            mPaint.setStrokeWidth(sw * 2f);
            int save = canvas.save();
            canvas.clipPath(shape);
            canvas.translate(bounds.left, bounds.top);
            mLocal.set(shape);
            mLocal.offset(-bounds.left, -bounds.top);
            canvas.drawPath(mLocal, mPaint);
            canvas.restoreToCount(save);
        }
    }

    // ------------------------------------------------------------------ a small moving piece of glass (317.20)

    /**
     * 317.20: a piece of THE system glass that a control moves over its own drawing: the held knob of a switch or a
     * slider, the travelling piece of a segmented control. The same body ({@link #GLASS}) and the same edge strip as
     * every glass view, of the kind chosen for the place; what it bends is what the control draws under it. Nothing
     * is painted on it: no rim gradient, no shine, no shadow.
     */
    public static final class Lens {
        /** Draws what lies under the glass, in the control's own coordinates. */
        public interface Behind {
            void draw(Canvas canvas);
        }

        /** The place whose kind the knobs use (Loxy UI: "tutamak"). */
        public static final String PLACE = "tutamak";

        private final Surface mStrip = new Surface();
        private final android.graphics.RenderNode mNode = new android.graphics.RenderNode("loxy lens");
        private final Path mPath = new Path();
        private RuntimeShader mShader;
        private boolean mNoShader;

        /**
         * The glass over {@code box} (corners {@code radius}). {@code amount}: 0 = as if it were not there, 1 = the
         * whole lens; {@code magnify}: how much larger things look through it. The caller has not drawn there yet.
         */
        public void draw(Canvas canvas, Context c, RectF box, float radius, float amount, float magnify,
                Behind behind) {
            draw(canvas, c, box, radius, amount, magnify, Math.max(KIND_CLEAR, params(c).kindFor(PLACE)), behind);
        }

        /** The same of a given kind: a loupe (334) is there to be read through, so it is always the clear one. */
        public void draw(Canvas canvas, Context c, RectF box, float radius, float amount, float magnify, int kind,
                Behind behind) {
            float t = Math.max(0f, Math.min(1f, amount));
            if (box.isEmpty() || t <= 0f) return;
            Params p = params(c);
            float d = c.getResources().getDisplayMetrics().density;
            mPath.rewind();
            mPath.addRoundRect(box, radius, radius, Path.Direction.CW);
            int save = canvas.save();
            canvas.clipPath(mPath);
            if (mNoShader || !canvas.isHardwareAccelerated() || !bend(canvas, p, box, radius, t, magnify, kind, d,
                    behind)) {
                // a picture of the view taken in software: what is under the glass, unbent
                behind.draw(canvas);
                canvas.restoreToCount(save);
                return;
            }
            canvas.restoreToCount(save);
            mStrip.drawEdge(canvas, c, mPath, box, radius, Math.round(255f * t));
        }

        private boolean bend(Canvas canvas, Params p, RectF box, float radius, float t, float magnify, int kind,
                float d, Behind behind) {
            // a pixel of air on each side: the picture under the glass ends outside its edge
            int l = (int) Math.floor(box.left) - 2;
            int tp = (int) Math.floor(box.top) - 2;
            int w = (int) Math.ceil(box.right) + 2 - l;
            int h = (int) Math.ceil(box.bottom) + 2 - tp;
            try {
                if (mShader == null) mShader = new RuntimeShader(GLASS);
                float half = Math.min(box.width(), box.height()) / 2f;
                float bez = Math.min(p.bezelDp * d, half * 0.8f);
                float k = p.bezelDp > 0f ? bez / (p.bezelDp * d) : 1f;
                RuntimeShader s = mShader;
                s.setFloatUniform("uOrigin", box.left - l, box.top - tp);
                s.setFloatUniform("uSize", box.width(), box.height());
                s.setFloatUniform("uRadius", radius);
                s.setFloatUniform("uN", 2f);
                s.setFloatUniform("uBezel", bez);
                s.setFloatUniform("uRefract", p.refractDp * d * Math.max(0.55f, k) * t);
                s.setFloatUniform("uDisperse", p.dispersion * 0.4f * t);
                s.setFloatUniform("uMag", (p.magnify + 1f - 1f / (1f + magnify)) * t);
                s.setFloatUniform("uSat", 1f + (p.saturation - 1f) * t);
                s.setFloatUniform("uLift", p.lift * t);
                s.setFloatUniform("uTint", 0f, 0f, 0f, 0f);
                s.setFloatUniform("uRead", 0f);
                // the control's own surroundings stay as see-through as they are
                s.setFloatUniform("uKeep", 1f);
                RenderEffect e = RenderEffect.createRuntimeShaderEffect(s, "backdrop");
                float blur = p.kindBlurDp[kind] * d * t;
                if (blur >= 0.5f) {
                    e = RenderEffect.createChainEffect(e,
                            RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL));
                }
                mNode.setPosition(l, tp, l + w, tp + h);
                mNode.setRenderEffect(e);
            } catch (RuntimeException ex) {
                Log.w(TAG, "lens unavailable: " + ex.getMessage());
                mNoShader = true;
                return false;
            }
            android.graphics.RecordingCanvas rc = mNode.beginRecording(w, h);
            try {
                rc.translate(-l, -tp);
                behind.draw(rc);
            } finally {
                mNode.endRecording();
            }
            canvas.drawRenderNode(mNode);
            return true;
        }
    }

    // ------------------------------------------------------------------ a stock button or bar made glass (318)

    /**
     * 318: a stock view becomes THE system glass of [place]: its own fill goes, its shape stays (corners of
     * [radiusPx], a capsule when that is more than half of it, [inset] inside the view or null). [ripple]: the
     * colour of the press, 0 = none. False, and nothing changed, when the place is off in Loxy UI.
     */
    public static boolean dress(View v, String place, float radiusPx, android.graphics.Rect inset, int ripple) {
        if (!Surface.isGlass(v.getContext(), place)) {
            if (v.isLoxyGlass()) v.setLoxyGlassPlace(null);
            return false;
        }
        final int l = inset != null ? inset.left : 0;
        final int t = inset != null ? inset.top : 0;
        final int r = inset != null ? inset.right : 0;
        final int b = inset != null ? inset.bottom : 0;
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline o) {
                final int w = view.getWidth() - l - r;
                final int h = view.getHeight() - t - b;
                if (w < 1 || h < 1) {
                    o.setRoundRect(0, 0, 1, 1, 0.5f);
                    o.setAlpha(0f);
                    return;
                }
                o.setRoundRect(l, t, l + w, t + h, Math.min(radiusPx, Math.min(w, h) / 2f));
            }
        });
        // the outline clips it
        v.setBackground(ripple == 0 ? null : new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ripple), null,
                new android.graphics.drawable.ColorDrawable(0xFFFFFFFF)));
        v.setLoxyGlassPlace(place);
        return true;
    }

    // ------------------------------------------------------------------ the blur behind a whole window (215e-3)

    /** Original alpha of popup backgrounds this class emptied for the glass (restored when the place goes off). */
    private static final WeakHashMap<android.graphics.drawable.Drawable, Integer> sPopupAlpha = new WeakHashMap<>();

    /**
     * 215e-6k (16 Dec): a PopupWindow of the system's own list menus (spinners, overflow and popup menus,
     * autocomplete: the content holds the framework's drop-down list) is THE system glass of the "menu" place when it
     * is on in Loxy UI, as Apple's menus are glass. Other PopupWindows (an app's own designs) are left alone. Its background drawable keeps its shape (the outline the glass takes) but
     * draws nothing, and the window becomes translucent so the glass layer under it shows. Popups with a transparent
     * background (the floating text toolbar draws its own) are left alone. Never throws into PopupWindow.
     */
    public static void popupGlass(View bgView, android.graphics.drawable.Drawable bg, View content,
            WindowManager.LayoutParams p) {
        if (bgView == null || bg == null || content == null || bgView == content || !ours(bgView.getContext())) return;
        try {
            Integer prev = sPopupAlpha.get(bg);
            if (prev == null && bg.getOpacity() == PixelFormat.TRANSPARENT) return;
            // A list menu (225, 16 Dec: an app's own too, Apple's menus are glass in every app). An app's list keeps
            // the look its app designed when its box is the opposite of the theme (its text colours were picked for
            // that box); any other PopupWindow (an app's own design) is left alone.
            int list = listKind(content, 2);
            String place = list > 0 ? "menu" : null;
            if (place != null && list == 2 && prev == null && !polarityMatches(bgView.getContext(), bg, null)) {
                place = null;
            }
            if (place == null || !Surface.isGlass(bgView.getContext(), place) || !overWindows()) {
                if (prev != null) {
                    bg.setAlpha(prev);
                    sPopupAlpha.remove(bg);
                }
                if (place != null) line(bgView, bg);
                return;
            }
            if (prev == null) {
                bg.mutate();
                sPopupAlpha.put(bg, bg.getAlpha());
            }
            bg.setAlpha(0);
            bgView.setLoxyGlassPlace(place);
            if (p != null) p.format = PixelFormat.TRANSLUCENT;
        } catch (RuntimeException e) {
            Log.w(TAG, "popup glass", e);
        }
    }

    /**
     * 396 (24 Dec, "the glass makes trouble in WhatsApp"): whether the app in this process is a part of the system. Only
     * there menus, sheets and dialogs become the system's glass: their colours, corners and inner layers are known and
     * looked at. An app somebody else designed keeps its windows exactly as it drew them (its lists and headers have
     * grounds of their own that stood as patches on the glass, and its text was picked for its own box), as on iOS,
     * where an app gets the new glass only when its maker builds it with the system's parts.
     */
    static boolean ours(android.content.Context c) {
        Boolean known = sOurs;
        if (known != null) return known;
        final android.content.pm.ApplicationInfo a = c == null ? null : c.getApplicationInfo();
        if (a == null) return false;
        final String name = a.packageName;
        known = a.isSignedWithPlatformKey() || (a.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                && name != null && (name.startsWith("com.loxy.") || name.startsWith("com.android."));
        sOurs = known;
        return known;
    }

    private static volatile Boolean sOurs;

    /** 1: the content holds the framework's own list, 2: another (an app's) AbsListView, 0: no list. */
    static int listKind(View v, int depth) {
        if (v instanceof android.widget.AbsListView) {
            String n = v.getClass().getName();
            return n.startsWith("android.widget.") || n.startsWith("com.android.internal.") ? 1 : 2;
        }
        if (depth <= 0 || !(v instanceof android.view.ViewGroup)) return 0;
        android.view.ViewGroup g = (android.view.ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            int k = listKind(g.getChildAt(i), depth - 1);
            if (k > 0) return k;
        }
        return 0;
    }

    /**
     * 225: true when [bg]'s own box has the theme's polarity (a light box in light mode, a dark one in dark mode),
     * so the text an app put on it reads on the glass the same way. Sampled at the box's centre; [size] is the
     * window's size for a drawable not laid out yet (null: a large square). False when it cannot be told.
     */
    private static boolean polarityMatches(android.content.Context c, android.graphics.drawable.Drawable bg,
            android.graphics.Rect size) {
        android.graphics.Bitmap bm = null;
        try {
            android.graphics.Rect b = new android.graphics.Rect(bg.getBounds());
            if (b.isEmpty()) {
                if (size != null && !size.isEmpty()) b.set(size); else b.set(0, 0, 800, 800);
                bg.setBounds(b);
            }
            bm = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(bm);
            cv.translate(2 - b.exactCenterX(), 2 - b.exactCenterY());
            bg.draw(cv);
            int px = bm.getPixel(2, 2);
            if (android.graphics.Color.alpha(px) < 160) return false;
            float lum = (0.2126f * android.graphics.Color.red(px) + 0.7152f * android.graphics.Color.green(px)
                    + 0.0722f * android.graphics.Color.blue(px)) / 255f;
            boolean dark = (c.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            return dark ? lum < 0.4f : lum > 0.6f;
        } catch (RuntimeException e) {
            return false;
        } finally {
            if (bm != null) bm.recycle();
        }
    }

    /**
     * 225c (16 Dec): an app's Material bottom sheet (BottomSheetDialog / BottomSheetDialogFragment) is THE system
     * glass of the "alt_sayfa" place when it is on in Loxy UI, as Apple's sheets are glass in every app. Such a sheet
     * lives in a full-screen dialog window (not floating, so {@link #dialogGlass} does not see it); the sheet is the
     * view with the Material library's id design_bottom_sheet in the app's own resources. It keeps its shape (the
     * outline of its own background, rounded top, following the drag) but its fill draws nothing; only when that fill
     * has the theme's polarity ({@link #polarityMatches}), otherwise the app's sheet stays as drawn. Dialog windows
     * only (TYPE_APPLICATION; an activity's own window is never looked at). Called by DecorView after its first
     * layout. Never throws into DecorView.
     */
    public static void sheetGlass(View decor, android.view.Window window) {
        if (decor == null || window == null || window.isFloating() || !ours(decor.getContext())) return;
        try {
            WindowManager.LayoutParams a = window.getAttributes();
            if (a == null || a.type != WindowManager.LayoutParams.TYPE_APPLICATION) return;
            android.content.Context c = decor.getContext();
            int id = c.getResources().getIdentifier("design_bottom_sheet", "id", c.getPackageName());
            if (id == 0) return;
            View sheet = decor.findViewById(id);
            if (sheet == null || sheet.getWidth() <= 0 || sheet.getHeight() <= 0) return;
            android.graphics.drawable.Drawable bg = sheet.getBackground();
            if (bg == null || bg.getOpacity() == PixelFormat.TRANSPARENT) return;
            if (!Surface.isGlass(c, "alt_sayfa") || !overWindows()) {
                line(sheet, bg);
                return;
            }
            if (!polarityMatches(c, bg, null)) return;
            bg.mutate();
            sPopupAlpha.put(bg, bg.getAlpha());
            bg.setAlpha(0);
            sheet.setLoxyGlassPlace("alt_sayfa");
        } catch (RuntimeException e) {
            Log.w(TAG, "sheet glass", e);
        }
    }

    /** 352: a solid menu, sheet or dialog has the razor-thin line on its edge too; a box with square corners stays as is. */
    private static void line(View v, android.graphics.drawable.Drawable bg) {
        if (v.isLoxyGlass() || v.isLoxyEdge()) return;
        final Outline o = new Outline();
        if (bg.getBounds().isEmpty()) bg.setBounds(0, 0, v.getWidth(), v.getHeight());
        bg.getOutline(o);
        if (o.mMode == Outline.MODE_ROUND_RECT && o.mRadius > 0f) v.setLoxyEdge(true);
    }

    /**
     * 225 (16 Dec): an app's floating dialog (AlertDialog, AppCompat, Material Components ...) is THE system glass of
     * the "uyari" place when it is on in Loxy UI, as Apple's alerts are glass in every app. Its window background keeps
     * its shape (the outline the glass takes; corners under 12 dp take the system's 24 dp and the content is clipped
     * to them: nothing square) but draws nothing. Only when the dialog's own box has the theme's polarity
     * ({@link #polarityMatches}); otherwise, and for a box that is not a rounded rectangle, the dialog stays as its
     * app drew it. Called by DecorView after its first layout. Never throws into DecorView.
     */
    public static void dialogGlass(View decor, android.view.Window window) {
        if (decor == null || window == null || !window.isFloating() || !ours(decor.getContext())) return;
        try {
            WindowManager.LayoutParams a = window.getAttributes();
            // 384: a system window (mobile data, "isn't responding" ...) when it is an alert; SystemUI's own dialogs
            // have dressed their card by now
            if (a == null || decor.isLoxyGlass() || (a.type < WindowManager.LayoutParams.FIRST_APPLICATION_WINDOW
                    || a.type > WindowManager.LayoutParams.LAST_APPLICATION_WINDOW) && !LoxyAlert.isAlert(decor)) {
                return;
            }
            android.graphics.drawable.Drawable bg = decor.getBackground();
            if (bg == null || bg.getOpacity() == PixelFormat.TRANSPARENT) return;
            android.content.Context c = decor.getContext();
            if (!Surface.isGlass(c, "uyari") || !overWindows()) {
                line(decor, bg);
                return;
            }
            if (bg.getBounds().isEmpty()) bg.setBounds(0, 0, decor.getWidth(), decor.getHeight());
            Outline o = new Outline();
            bg.getOutline(o);
            if (o.mMode != Outline.MODE_ROUND_RECT || o.mRect == null || o.mRect.isEmpty()) return;
            if (!polarityMatches(c, bg, null)) return;
            bg.mutate();
            sPopupAlpha.put(bg, bg.getAlpha());
            bg.setAlpha(0);
            final float min = 24f * c.getResources().getDisplayMetrics().density;
            if (o.mRadius < min / 2f) {
                decor.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View v, Outline out) {
                        android.graphics.drawable.Drawable b = v.getBackground();
                        if (b != null) b.getOutline(out);
                        if (out.mMode == Outline.MODE_ROUND_RECT && out.mRect != null) {
                            out.setRoundRect(out.mRect, Math.max(out.mRadius, min));
                        }
                        // no window shadow under the glass (as with the emptied background's own outline)
                        out.setAlpha(0f);
                    }
                });
                decor.setClipToOutline(true);
            }
            decor.setLoxyGlassPlace("uyari");
        } catch (RuntimeException e) {
            Log.w(TAG, "dialog glass", e);
        }
    }

    /**
     * Blurs what lies behind the window holding [v] with a bufferless layer that is the window's LOWEST child
     * (z = -2): the window's system-glass layers (z = -1) come after it and show the blurred scene through their
     * lens instead of being frosted by the window's own blur, which is what FLAG_BLUR_BEHIND / a background blur
     * on the window surface does to everything under the window's content. [radiusPx] 0 takes it away. Works
     * before the window exists (it waits for attach) and follows surface changes until the window goes.
     */
    public static void setWindowBlur(View v, int radiusPx) {
        if (v == null) return;
        ViewRootImpl root = v.getViewRootImpl();
        if (root == null) {
            if (radiusPx <= 0) return;
            v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View x) {
                    x.removeOnAttachStateChangeListener(this);
                    setWindowBlur(x, radiusPx);
                }

                @Override
                public void onViewDetachedFromWindow(View x) {
                }
            });
            return;
        }
        WindowBlur b;
        synchronized (sWindowBlur) {
            b = sWindowBlur.get(root);
            if (b == null) {
                if (radiusPx <= 0) return;
                b = new WindowBlur(root);
                sWindowBlur.put(root, b);
            }
        }
        b.set(radiusPx);
    }

    private static final java.util.WeakHashMap<ViewRootImpl, WindowBlur> sWindowBlur =
            new java.util.WeakHashMap<>();

    /**
     * The window's lowest-child blur layer for callers that set its radius themselves each frame (SystemUI's
     * BlurUtils, synced with the window's frames): created and shown on first use, kept in the window's size;
     * null while the window has no surface or when persist.loxy.blur.alt is false (then blur the window as before).
     */
    public static SurfaceControl windowBlurLayer(View v) {
        if (v == null || !SystemProperties.getBoolean("persist.loxy.blur.alt", true)) return null;
        ViewRootImpl root = v.getViewRootImpl();
        if (root == null) return null;
        WindowBlur b;
        synchronized (sWindowBlur) {
            b = sWindowBlur.get(root);
            if (b == null) {
                b = new WindowBlur(root);
                sWindowBlur.put(root, b);
            }
        }
        return b.layer();
    }

    private static final class WindowBlur implements ViewRootImpl.SurfaceChangedCallback {
        private final java.lang.ref.WeakReference<ViewRootImpl> mRoot;
        private final Object mLock = new Object();
        private SurfaceControl mSc;
        private int mRadius;
        /** The radius is set by the caller (windowBlurLayer), frame by frame. */
        private boolean mExternal;
        private int mCropW;
        private int mCropH;

        WindowBlur(ViewRootImpl root) {
            mRoot = new java.lang.ref.WeakReference<>(root);
            root.addSurfaceChangedCallback(this);
        }

        void set(int radiusPx) {
            ViewRootImpl root = mRoot.get();
            if (root == null) return;
            SurfaceControl.Transaction t = new SurfaceControl.Transaction();
            synchronized (mLock) {
                mRadius = Math.max(0, radiusPx);
                apply(t, root);
            }
            root.applyTransactionOnDraw(t);
            View rv = root.getView();
            if (rv != null) rv.invalidate();
        }

        /** The layer for a caller that sets the radius itself; its crop follows the window's size. */
        SurfaceControl layer() {
            ViewRootImpl root = mRoot.get();
            if (root == null) return null;
            synchronized (mLock) {
                mExternal = true;
                View rv = root.getView();
                int w = rv != null ? rv.getWidth() : 0;
                int h = rv != null ? rv.getHeight() : 0;
                if (mSc == null || !mSc.isValid() || w != mCropW || h != mCropH) {
                    if (mSc != null && !mSc.isValid()) mSc = null;
                    SurfaceControl.Transaction t = new SurfaceControl.Transaction();
                    apply(t, root);
                    t.apply();
                }
                return mSc != null && mSc.isValid() ? mSc : null;
            }
        }

        /** Caller holds mLock. */
        private void apply(SurfaceControl.Transaction t, ViewRootImpl root) {
            SurfaceControl parent = root.getSurfaceControl();
            if (parent == null || !parent.isValid()) return;
            if (mSc == null) {
                if (mRadius <= 0 && !mExternal) return;
                mSc = new SurfaceControl.Builder()
                        .setName("LoxyWindowBlur")
                        .setEffectLayer()
                        .setParent(parent)
                        .setCallsite("LoxyMaterial.setWindowBlur")
                        .build();
            } else {
                t.reparent(mSc, parent);
            }
            // under every glass of the window (Sf.level)
            t.setLayer(mSc, -4);
            View rv = root.getView();
            if (rv != null && rv.getWidth() > 0 && rv.getHeight() > 0) {
                t.setWindowCrop(mSc, rv.getWidth(), rv.getHeight());
                mCropW = rv.getWidth();
                mCropH = rv.getHeight();
            }
            if (mExternal) {
                // the caller sets the radius with the window's frames
                t.show(mSc);
                return;
            }
            t.setBackgroundBlurRadius(mSc, mRadius);
            if (mRadius > 0) {
                t.show(mSc);
            } else {
                t.hide(mSc);
            }
        }

        @Override
        public void surfaceCreated(SurfaceControl.Transaction t) {
            ViewRootImpl root = mRoot.get();
            if (root == null) return;
            synchronized (mLock) {
                apply(t, root);
            }
        }

        @Override
        public void surfaceReplaced(SurfaceControl.Transaction t) {
            surfaceCreated(t);
        }

        @Override
        public void surfaceDestroyed() {
            synchronized (mLock) {
                if (mSc != null) {
                    new SurfaceControl.Transaction().remove(mSc).apply();
                    mSc = null;
                }
            }
        }
    }

    // ------------------------------------------------------------------ the glass over other windows

    /** Floats in declaration order, as SurfaceFlinger hands them to GLASS_SF. */
    private static byte[] floats(float... v) {
        return floats(new float[0], v);
    }

    private static byte[] floats(float[] first, float... v) {
        ByteBuffer b = ByteBuffer.allocate((first.length + v.length) * 4).order(ByteOrder.nativeOrder());
        for (float f : first) b.putFloat(f);
        for (float f : v) b.putFloat(f);
        return b.array();
    }

    /**
     * A bufferless SurfaceFlinger layer just under this view's window, exactly where the view is drawn this
     * frame (RenderThread reports the position, as for SurfaceView, and the change rides on the window's own
     * frame). It blurs what lies behind the window and bends it with the Loxy lens (GLASS_SF); the window,
     * see-through around the glass view, shows it.
     */
    /** SurfaceFlinger glass layers per window: at most SF_SINIR (a safety bound; the rest stays in-window glass). */
    private static final java.util.WeakHashMap<ViewRootImpl, int[]> sSfSayisi = new java.util.WeakHashMap<>();
    // 382: every notification is one; consecutive ones share one picture of the ground and its blur (356.1)
    private static final int SF_SINIR = 32;

    private final class Sf implements RenderNode.PositionUpdateListener,
            ViewRootImpl.SurfaceChangedCallback {
        private final Object mLock = new Object();
        private final SurfaceControl.Transaction mRt = new SurfaceControl.Transaction();
        private final android.graphics.Rect mCrop = new android.graphics.Rect();
        /** What the parents left of the node when it was last placed; empty while the node is not drawn. */
        private final android.graphics.Rect mClip = new android.graphics.Rect();
        /** 382: boxes that may reach past their view. */
        private boolean mLoose;
        private ViewRootImpl mRoot;
        private SurfaceControl mSc;
        /** 259: this layer carries a free shape's mask buffer (else a bufferless effect layer). */
        private boolean mFreeLayer;
        private HardwareBuffer mSentBuf;
        /** 360: nothing of it is left to see: the layer is off, so that nothing blurs a ground for it. */
        private boolean mFaded;
        /** Its last place on the screen left something of it in sight. */
        private boolean mInSight;
        /** 259: the window's frames, for the fade of the parents (syncSfAlpha). */
        private android.view.ViewTreeObserver mVto;
        private final android.view.ViewTreeObserver.OnPreDrawListener mFade = () -> {
            syncSfAlpha();
            return true;
        };

        boolean attached() {
            return mRoot != null;
        }

        void attach() {
            if (mRoot != null) return;
            ViewRootImpl root = mView.getViewRootImpl();
            if (root == null) return;
            int[] sayi = sSfSayisi.computeIfAbsent(root, r -> new int[1]);
            if (sayi[0] >= SF_SINIR) return;
            sayi[0]++;
            mRoot = root;
            root.addSurfaceChangedCallback(this);
            mNode.addPositionUpdateListener(this);
            mVto = mView.getViewTreeObserver();
            mVto.addOnPreDrawListener(mFade);
            SurfaceControl parent = root.getSurfaceControl();
            if (parent != null && parent.isValid()) {
                SurfaceControl.Transaction t = new SurfaceControl.Transaction();
                create(t, parent);
                root.applyTransactionOnDraw(t);
            }
            mView.invalidate();
        }

        void detach() {
            ViewRootImpl root = mRoot;
            if (root == null) return;
            mNode.removePositionUpdateListener(this);
            root.removeSurfaceChangedCallback(this);
            if (mVto != null && mVto.isAlive()) mVto.removeOnPreDrawListener(mFade);
            mVto = null;
            int[] sayi = sSfSayisi.get(root);
            if (sayi != null && sayi[0] > 0) sayi[0]--;
            SurfaceControl.Transaction t = new SurfaceControl.Transaction();
            synchronized (mLock) {
                if (mSc != null) {
                    t.remove(mSc);
                    mSc = null;
                }
                mRoot = null;
            }
            t.apply();
        }

        private void create(SurfaceControl.Transaction t, SurfaceControl parent) {
            synchronized (mLock) {
                if (mSc == null) {
                    mFreeLayer = mFree;
                    mSentBuf = null;
                    SurfaceControl.Builder b = new SurfaceControl.Builder()
                            .setName(mFreeLayer ? "LoxyGlassShape" : "LoxyGlass")
                            .setParent(parent)
                            .setHidden(true)
                            .setCallsite("LoxyMaterial");
                    // 259: a free shape's layer holds its mask (read by the effect, never drawn itself)
                    if (mFreeLayer) b.setFormat(PixelFormat.TRANSLUCENT);
                    else b.setEffectLayer();
                    mSc = b.build();
                    if (mPieces != null) {
                        mPieces.again();
                        mView.postInvalidate();
                    }
                } else {
                    t.reparent(mSc, parent);
                }
                // under the window's own content: the window shows through around the glass view
                t.setLayer(mSc, level());
                params(t);
            }
        }

        /** 382: what of the layer the boxes need; empty: nothing. */
        void shape(RectF shape, boolean loose) {
            synchronized (mLock) {
                if (shape.isEmpty()) mSfShape.set(0f, 0f, -1f, -1f);
                else mSfShape.set(shape);
                mLoose = loose;
            }
        }

        /** 382: no box is seen in this frame. */
        void empty() {
            shape(new RectF(), false);
            push(false);
        }

        /** The part of the layer to show: the glass's own shape, of what the parents leave visible (caller holds mLock). */
        private void cut() {
            if (mClip.isEmpty()) {
                mInSight = false;
                return;
            }
            final int l = (int) Math.floor(mSfShape.left);
            final int t = (int) Math.floor(mSfShape.top);
            final int r = (int) Math.ceil(mSfShape.right);
            final int b = (int) Math.ceil(mSfShape.bottom);
            if (mBoxed && (r <= l || b <= t)) {
                mInSight = false;
            } else if (mLoose) {
                mCrop.set(l, t, r, b);
                mInSight = true;
            } else {
                mCrop.set(mClip);
                mInSight = mSfShape.isEmpty() || mCrop.intersect(l, t, r, b);
            }
        }

        void setFaded(boolean faded) {
            synchronized (mLock) {
                mFaded = faded;
            }
        }

        /**
         * 332: which glass of a window lies on which: the dock at the bottom, the icons and folders on it, then all
         * that opens over the home screen (an open folder must not have the icons' glass shine through it).
         */
        private int level() {
            return mStamped ? -2 : "dock".equals(mPlace) ? -3 : -1;
        }

        /** Blur, corners, fade and the lens (caller holds mLock). */
        private void params(SurfaceControl.Transaction t) {
            if (mSc == null || mSfUniforms == null) return;
            if (mFreeLayer) {
                // stamps: their pictures come through showPieces
                HardwareBuffer buf = mStamped ? null : mMaskBuf;
                IBinder sh = sfMaskShader();
                if (sh == null || (buf == null && !mStamped)) return;
                if (buf != null && mSentBuf != buf) {
                    t.setBuffer(mSc, buf);
                    mSentBuf = buf;
                }
                t.setBackgroundBlurRadius(mSc, mSfBlur);
                t.setCornerRadius(mSc, 0f);
                t.setPostProcess(mSc, sh, mSfUniforms, SurfaceControl.Transaction.SAMPLE_BEHIND);
                return;
            }
            t.setBackgroundBlurRadius(mSc, mSfBlur);
            t.setCornerRadius(mSc, mSfCorner);
            t.setPostProcess(mSc, sfShader(), mSfUniforms, SurfaceControl.Transaction.SAMPLE_BEHIND);
        }

        /** 308: this frame's picture of the moving pieces (render thread). False: no layer takes it. */
        boolean showPieces(HardwareBuffer buf, android.hardware.SyncFence ready,
                java.util.function.Consumer<android.hardware.SyncFence> released) {
            synchronized (mLock) {
                if (mSc == null || !mFreeLayer || !mSc.isValid()) return false;
                try (SurfaceControl.Transaction t = new SurfaceControl.Transaction()) {
                    t.setBuffer(mSc, buf, ready, released);
                    t.apply();
                }
                return true;
            }
        }

        /**
         * New numbers (UI thread): they arrive with the next frame of the window. [redraw]: ask for that frame; not
         * needed while the view is being drawn, or before a frame that is on its way.
         */
        void push(boolean redraw) {
            ViewRootImpl root = mRoot;
            if (root == null) return;
            // 259: the shape turned free (or back): a layer of the other sort
            boolean remake;
            synchronized (mLock) {
                remake = mSc != null && mFreeLayer != mFree;
            }
            if (remake) {
                detach();
                attach();
                return;
            }
            SurfaceControl.Transaction t = new SurfaceControl.Transaction();
            synchronized (mLock) {
                if (mSc == null) return;
                params(t);
                // a place that did not change is not told again (positionChanged)
                if (mBoxed) {
                    cut();
                    if (mInSight) t.setCrop(mSc, mCrop);
                }
                if (mFaded || (mBoxed && !mInSight)) t.hide(mSc);
                else if (mInSight) t.show(mSc);
            }
            root.applyTransactionOnDraw(t);
            if (redraw) mView.invalidate();
        }

        @Override
        public void surfaceCreated(SurfaceControl.Transaction t) {
            ViewRootImpl root = mRoot;
            if (root != null && root.getSurfaceControl().isValid()) create(t, root.getSurfaceControl());
        }

        @Override
        public void surfaceReplaced(SurfaceControl.Transaction t) {
            surfaceCreated(t);
        }

        @Override
        public void surfaceDestroyed() {
            synchronized (mLock) {
                if (mSc != null) {
                    new SurfaceControl.Transaction().remove(mSc).apply();
                    mSc = null;
                }
            }
        }

        @Override
        public void positionChanged(long frame, int left, int top, int right, int bottom) {
            positionChanged(frame, left, top, right, bottom, 0, 0, right - left, bottom - top,
                    right - left, bottom - top, true);
        }

        @Override
        public void positionChanged(long frame, int left, int top, int right, int bottom, int clipLeft,
                int clipTop, int clipRight, int clipBottom, int nodeWidth, int nodeHeight,
                boolean shouldDisableClip) {
            ViewRootImpl root;
            synchronized (mLock) {
                root = mRoot;
                if (mSc == null || root == null || nodeWidth <= 0 || nodeHeight <= 0) return;
                // the node's size on screen against its own size: the scale of an animation
                float sx = (right - left) / (float) nodeWidth;
                float sy = (bottom - top) / (float) nodeHeight;
                mRt.setPosition(mSc, left, top);
                mRt.setMatrix(mSc, sx, 0f, 0f, sy);
                // only the glass's own shape, and only what the parents leave visible
                if (shouldDisableClip) mClip.set(0, 0, nodeWidth, nodeHeight);
                else mClip.set(clipLeft, clipTop, clipRight, clipBottom);
                cut();
                if (mInSight) mRt.setCrop(mSc, mCrop);
                if (mInSight && !mFaded) mRt.show(mSc);
                else mRt.hide(mSc);
            }
            root.mergeWithNextTransaction(mRt, frame);
        }

        @Override
        public void positionLost(long frame) {
            ViewRootImpl root;
            synchronized (mLock) {
                root = mRoot;
                mInSight = false;
                mClip.setEmpty();
                if (mSc == null || root == null) return;
                mRt.hide(mSc);
            }
            root.mergeWithNextTransaction(mRt, frame);
        }
    }

    // ------------------------------------------------------------------ shapes

    /** Small objects are capsules (Apple's buttons and bars); larger ones take a 24 dp continuous corner. */
    static float defaultRadius(int w, int h, float d) {
        float half = Math.min(w, h) / 2f;
        return Math.min(w, h) <= 64f * d ? half : Math.min(half, 24f * d);
    }

    /** The shape for a view that had none: a capsule or a continuous-corner rectangle. */
    private static final ViewOutlineProvider SHAPE = new ViewOutlineProvider() {
        @Override
        public void getOutline(View v, Outline o) {
            int w = v.getWidth();
            int h = v.getHeight();
            if (w <= 0 || h <= 0) {
                o.setEmpty();
                return;
            }
            float d = v.getResources().getDisplayMetrics().density;
            float r = defaultRadius(w, h, d);
            if (r >= Math.min(w, h) / 2f - 0.5f) {
                o.setRoundRect(0, 0, w, h, r);
            } else {
                Path p = new Path();
                shapePath(p, new RectF(0, 0, w, h), r);
                o.setPath(p);
            }
        }
    };

    /**
     * A rectangle with continuous corners (the curvature grows smoothly from the straight edge: no circular arc).
     * [r] is the corner's size as a circular radius would be given; the curve starts 1.528 r from the corner. A
     * radius of half the short side gives a capsule (true half circles, as Apple's capsules).
     */
    public static void shapePath(Path out, RectF b, float r) {
        float w = b.width();
        float h = b.height();
        float half = Math.min(w, h) / 2f;
        if (r >= half - 0.5f) {
            out.addRoundRect(b, half, half, Path.Direction.CW);
            return;
        }
        float k = 1.52866483f;
        r = Math.min(r, half / k);
        // the top-right corner relative to its corner point, travelling along the top edge then down the right
        float[] c = {
                -1.08849323f, 0f, -0.86840689f, 0f, -0.63149399f, 0.07491100f,
                -0.37282392f, 0.16905899f, -0.16905899f, 0.37282392f, -0.07491100f, 0.63149399f,
                0f, 0.86840689f, 0f, 1.08849323f, 0f, k};
        float[][] corners = {{b.right, b.top}, {b.right, b.bottom}, {b.left, b.bottom}, {b.left, b.top}};
        out.moveTo(b.left + k * r, b.top);
        for (int i = 0; i < 4; i++) {
            float cx = corners[i][0];
            float cy = corners[i][1];
            // the start of this corner on the incoming edge
            float[] s = rot(-k, 0f, i);
            out.lineTo(cx + s[0] * r, cy + s[1] * r);
            for (int j = 0; j < 18; j += 6) {
                float[] p1 = rot(c[j], c[j + 1], i);
                float[] p2 = rot(c[j + 2], c[j + 3], i);
                float[] p3 = rot(c[j + 4], c[j + 5], i);
                out.cubicTo(cx + p1[0] * r, cy + p1[1] * r, cx + p2[0] * r, cy + p2[1] * r,
                        cx + p3[0] * r, cy + p3[1] * r);
            }
        }
        out.close();
    }

    /** (dx, dy) of the top-right corner turned [n] quarter turns clockwise: (dx, dy) → (-dy, dx). */
    private static float[] rot(float dx, float dy, int n) {
        for (int i = 0; i < n; i++) {
            float t = dx;
            dx = -dy;
            dy = t;
        }
        return new float[] {dx, dy};
    }
}
