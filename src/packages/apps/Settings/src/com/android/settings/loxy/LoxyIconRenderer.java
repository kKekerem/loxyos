/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.provider.Settings;
import android.text.TextUtils;

import com.loxy.common.LoxyCam;
import com.loxy.common.LoxyColors;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyEdge;
import com.loxy.common.LoxyGlassShader;
import com.loxy.common.LoxyIconColors;
import com.loxy.common.LoxyIconPlate;
import com.loxy.common.LoxyIconTones;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySquircle;

import org.json.JSONObject;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One app icon as the launcher makes it, for the pictures of Loxy UI: the app's own artwork or its sign on a plate, cut out
 * by the icons' shape, and the line every part has on its edge ({@link LoxyEdge}). No light, no shadow and no sheen of its
 * own (item 419). The glass coat is the launcher's own program ({@link LoxyGlassShader.Program}); clear icons on real glass
 * are drawn by the picture they lie in, which asks for the sign alone.
 */
final class LoxyIconRenderer {
    /** A mode for pictures only: the icon's sign alone, in the colour that follows (ClearIcons). */
    private static final String GLYPH = "glyph:";

    /** What the user chose for the icons; {@link #read} fills it from Settings and from what is being tried. */
    static final class Params {
        String mode = LoxyGlassShader.MODE_DUO;
        /** Clear and one-colour icons: light, dark or as the theme is. */
        String light = LoxyGlassShader.LIGHT_AUTO;
        String bg = "";
        String glyph = "";
        String detail = "";
        /** Item 366, the shades of one colour: deep .. pale, own colours .. only this one. */
        float shade;
        float strength;
        boolean glass;
        float depth;
        int tier;
        String shape = "squircle";
        boolean dark;

        /** The same for the launcher's program. */
        LoxyGlassShader.Params coat(String shown) {
            LoxyGlassShader.Params p = new LoxyGlassShader.Params();
            p.mode = shown;
            p.glass = glass;
            p.depth = depth;
            p.tier = tier;
            return p;
        }
    }

    static Params read(Context ctx, Map<String, Object> staged) {
        if (staged == null) staged = Collections.emptyMap();
        ContentResolver cr = ctx.getContentResolver();
        Params p = new Params();
        p.mode = str(cr, staged, LoxyKeys.ICON_MODE, LoxyGlassShader.MODE_DUO);
        p.light = str(cr, staged, LoxyKeys.ICON_LIGHT, LoxyGlassShader.LIGHT_AUTO);
        p.bg = str(cr, staged, LoxyKeys.ICON_COLOR_BG, "");
        p.glyph = str(cr, staged, LoxyKeys.ICON_COLOR_GLYPH, "");
        p.detail = str(cr, staged, LoxyKeys.ICON_COLOR_DETAIL, "");
        p.shade = num(cr, staged, LoxyKeys.ICON_SHADE, 50) / 100f;
        p.strength = num(cr, staged, LoxyKeys.ICON_STRENGTH, 100) / 100f;
        p.glass = num(cr, staged, LoxyKeys.ICON_GLASS, 0) != 0;
        p.depth = num(cr, staged, LoxyKeys.ICON_DEPTH, 40) / 100f;
        p.tier = num(cr, staged, LoxyKeys.QUALITY_TIER, 0);
        String shapePkg = str(cr, staged, LoxySecureDataStore.V_SHAPE, "");
        if (TextUtils.isEmpty(shapePkg) || shapePkg.startsWith("loxy_v_")) {
            shapePkg = overlayShape(cr);
        }
        if (cacheMask(ctx, shapePkg)) {
            // 246b: the overlay's own mask (every shape, the new ones too) — the preview draws what the system will
            p.shape = shapePkg;
        } else {
            for (String s : new String[] {"circle", "rounded", "teardrop", "hexagon", "pebble"}) {
                if (shapePkg.endsWith("." + s)) p.shape = s;
            }
        }
        p.dark = (ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        return p;
    }

    private final Context mContext;
    private final float mDensity;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix mFit = new Matrix();
    private final RectF mFront = new RectF();
    private LoxyGlassShader.Program mCoat;

    LoxyIconRenderer(Context context) {
        mContext = context;
        mDensity = context.getResources().getDisplayMetrics().density;
    }

    /** Draws {@code icon} into {@code r}; {@code wallDark}: what it lies on is dark (the sign of a clear icon is white then). */
    void draw(Canvas c, RectF r, LoxyIconAssets.Icon icon, Params p, boolean wallDark) {
        if (icon == null || r.width() < 2) return;
        if (p.mode.startsWith(GLYPH)) {
            sign(c, icon, scaled(r, LoxyGlassShader.foregroundScale(p.coat(LoxyGlassShader.MODE_CLEAR))),
                    Color.parseColor(p.mode.substring(GLYPH.length())));
            return;
        }
        // items 140, 404.5: "Otomatik" and "Berrak" are one of two others, as the theme is
        String shown = LoxyGlassShader.settled(p.mode, p.light, p.dark);
        boolean dark = LoxyGlassShader.dark(p.light, p.dark);
        int plate = plate(p, shown, dark);
        Path shape = shapePath(r, p.shape);
        int ground;
        switch (shown) {
            case LoxyGlassShader.MODE_CLEAR_LIGHT:
            case LoxyGlassShader.MODE_CLEAR_DARK: {
                // away from real glass: a thin even veil, as in the launcher's drawer
                boolean night = LoxyGlassShader.MODE_CLEAR_DARK.equals(shown);
                int tone = night ? LoxyColors.CELL_DARK : wallDark ? Color.WHITE : Color.BLACK;
                ground = LoxyDesign.withAlpha(tone, LoxyGlassShader.clearVeil(LoxyCam.now(), night, wallDark));
                mPaint.setColor(ground);
                c.drawPath(shape, mPaint);
                sign(c, icon, scaled(r, LoxyGlassShader.foregroundScale(p.coat(shown))),
                        night || wallDark ? Color.WHITE : LoxyColors.INK);
                break;
            }
            case LoxyGlassShader.MODE_TONES:
                // the whole icon, at its own size
                picture(c, icon.toned(plate, p.strength), shape, r);
                ground = plate;
                break;
            case LoxyGlassShader.MODE_DARK:
                fill(c, shape, r, plate);
                picture(c, icon.lifted(p.shape), shape, r);
                ground = plate;
                break;
            case LoxyGlassShader.MODE_TINTED:
            case LoxyGlassShader.MODE_DUO:
            case LoxyGlassShader.MODE_TRIO:
            case LoxyGlassShader.MODE_PIXEL:
                fill(c, shape, r, plate);
                if (LoxyGlassShader.MODE_TRIO.equals(shown)) {
                    // the third colour: a copy of the sign, a little aside, as the launcher draws it
                    mFront.set(r);
                    mFront.offset(r.width() * 0.03f, r.width() * 0.03f);
                    sign(c, icon, mFront, iconColor(p.detail, LoxyIconColors.DEFAULT_DETAIL, false));
                }
                sign(c, icon, r, ink(p, shown, dark));
                ground = plate;
                break;
            default:
                if (coated(c, r, icon, p, shown)) return;
                picture(c, icon.flat, shape, r);
                ground = icon.rim();
        }
        LoxyEdge.along(c, shape, r, ground, 1f, mDensity, 1f);
    }

    /** The app's own icon under the glass coat; false where there is none or this canvas cannot draw it. */
    private boolean coated(Canvas c, RectF r, LoxyIconAssets.Icon icon, Params p, String shown) {
        LoxyGlassShader.Params coat = p.coat(shown);
        if (!coat.coatOn() || coat.lowTier() || !c.isHardwareAccelerated() || !LoxyGlassShader.isSupported()) return false;
        if (mCoat == null) mCoat = new LoxyGlassShader.Program();
        int size = icon.flat.getWidth();
        mCoat.setSize(size, size / r.width());
        Bitmap sdf = distance(p.shape, size);
        mCoat.setShapeTexture(shader(sdf), sdf.getWidth() / (float) size, LoxyGlassShader.SDF_RANGE * size);
        if (icon.back != null) mCoat.setLayers(shader(icon.back), shader(icon.fore));
        else mCoat.setLayers(shader(icon.flat), null);
        mCoat.setGlass(coat, size, icon.rim(), mDensity, 0f, 0f);
        int save = c.save();
        c.translate(r.left, r.top);
        c.scale(r.width() / size, r.height() / size);
        mPaint.setColor(Color.BLACK);
        mPaint.setShader(mCoat.shader());
        c.drawRect(0f, 0f, size, size, mPaint);
        mPaint.setShader(null);
        c.restoreToCount(save);
        return true;
    }

    private static Shader shader(Bitmap b) {
        BitmapShader s = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        s.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        return s;
    }

    /** The distance fields of the shapes, made once: "shape size". */
    private static final Map<String, Bitmap> sDistance = new HashMap<>();

    private static Bitmap distance(String shape, int size) {
        return sDistance.computeIfAbsent(shape + " " + size,
                k -> LoxyGlassShader.sdfTexture(shapePath(new RectF(0f, 0f, size, size), shape), size, size));
    }

    /** {@code r} around its middle, {@code by} times as large. Good until the next call. */
    private RectF scaled(RectF r, float by) {
        mFront.set(r);
        mFront.inset(-r.width() * (by - 1f) / 2f, -r.height() * (by - 1f) / 2f);
        return mFront;
    }

    /** A plate in one colour. */
    private void fill(Canvas c, Path shape, RectF r, int color) {
        LoxyIconPlate.fill(mPaint, color, r.height());
        mFit.setTranslate(0f, r.top);
        mPaint.getShader().setLocalMatrix(mFit);
        c.drawPath(shape, mPaint);
        mPaint.setShader(null);
    }

    /** The whole square picture {@code b} cut out by {@code shape}, its edge smooth. */
    private void picture(Canvas c, Bitmap b, Path shape, RectF r) {
        Shader s = shader(b);
        mFit.setScale(r.width() / b.getWidth(), r.height() / b.getHeight());
        mFit.postTranslate(r.left, r.top);
        s.setLocalMatrix(mFit);
        mPaint.setColor(Color.BLACK);
        mPaint.setShader(s);
        c.drawPath(shape, mPaint);
        mPaint.setShader(null);
    }

    // ------------------------------------------------------------------ the sign

    /** Item 129, as the launcher has it: the sign is as large as the app's own logo within these shares of the plate. */
    private static final float EXTENT = 0.62f;
    private static final float EXTENT_LEAST = 0.45f;
    private static final float EXTENT_MOST = 0.72f;

    private void sign(Canvas c, LoxyIconAssets.Icon icon, RectF at, int color) {
        if (icon.glyph == null) return;
        mPaint.setShader(null);
        mPaint.setColor(color);
        if (icon.fullGlyph) {
            c.drawBitmap(icon.glyph, null, at, mPaint);
            return;
        }
        Rect ink = ink(icon.glyph);
        float scale = at.width() * extent(icon) / Math.max(ink.width(), ink.height());
        float w = ink.width() * scale;
        float h = ink.height() * scale;
        RectF to = new RectF(at.centerX() - w / 2f, at.centerY() - h / 2f, at.centerX() + w / 2f, at.centerY() + h / 2f);
        boolean mask = icon.glyph.getConfig() == Bitmap.Config.ALPHA_8;
        if (!mask) mPaint.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
        c.drawBitmap(icon.glyph, ink, to, mPaint);
        mPaint.setColorFilter(null);
    }

    private static float extent(LoxyIconAssets.Icon icon) {
        if (icon.fore == null) return EXTENT;
        Rect ink = ink(icon.fore);
        int size = icon.fore.getWidth();
        if (ink.width() >= size && ink.height() >= size) return EXTENT;
        return Math.max(EXTENT_LEAST, Math.min(EXTENT_MOST, Math.max(ink.width(), ink.height()) / (float) size));
    }

    private static final WeakHashMap<Bitmap, Rect> sInk = new WeakHashMap<>();

    /** Bounds of what is drawn in {@code b} (alpha above 24), the whole bitmap when it is empty. */
    private static synchronized Rect ink(Bitmap b) {
        Rect known = sInk.get(b);
        if (known != null) return known;
        int w = b.getWidth();
        int h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        int minX = w;
        int minY = h;
        int maxX = -1;
        int maxY = -1;
        for (int i = 0; i < px.length; i++) {
            if (px[i] >>> 24 <= 24) continue;
            int x = i % w;
            int y = i / w;
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
        }
        Rect r = maxX < minX ? new Rect(0, 0, w, h) : new Rect(minX, minY, maxX + 1, maxY + 1);
        sInk.put(b, r);
        return r;
    }

    // ------------------------------------------------------------------ colours

    /** The colour under the sign of a look, 0: the app's own picture. */
    private int plate(Params p, String shown, boolean dark) {
        switch (shown) {
            case LoxyGlassShader.MODE_DARK:
                return role("neutral1_900", LoxyColors.CELL_DARK);
            case LoxyGlassShader.MODE_TONES:
                return LoxyIconTones.plate(iconColor(p.bg, LoxyIconColors.DEFAULT_BG, true), p.shade);
            case LoxyGlassShader.MODE_TINTED:
                return dark ? role("neutral1_900", LoxyColors.CELL_DARK) : role("neutral1_10", Color.WHITE);
            case LoxyGlassShader.MODE_DUO:
            case LoxyGlassShader.MODE_TRIO:
                return iconColor(p.bg, LoxyIconColors.DEFAULT_BG, true);
            case LoxyGlassShader.MODE_PIXEL:
                return resolve(p.bg, "accent2_600");
            default:
                return 0;
        }
    }

    /** The colour of the sign. */
    private int ink(Params p, String shown, boolean dark) {
        switch (shown) {
            case LoxyGlassShader.MODE_TINTED:
                return role(dark ? "accent1_200" : "accent1_600", LoxyDesign.ACCENT_DEFAULT);
            case LoxyGlassShader.MODE_PIXEL:
                return TextUtils.isEmpty(p.glyph) ? Color.WHITE : resolve(p.glyph, "accent1_100");
            default:
                return iconColor(p.glyph, LoxyIconColors.DEFAULT_GLYPH, false);
        }
    }

    /**
     * A duo / trio colour as the launcher resolves it (LoxyIconStyle): "#RRGGBB", a Monet role
     * or a wallpaper role; empty = {@code def}. {@code plate}: wallpaper roles take the plate tone.
     */
    private int iconColor(String value, String def, boolean plate) {
        String v = TextUtils.isEmpty(value) ? def : value.trim();
        if (LoxyIconColors.isWallpaperRole(v)) return LoxyIconColors.wallpaper(mContext, v, plate);
        int c = parseRole(mContext, v);
        if (c != 0) return c;
        return LoxyIconColors.isWallpaperRole(def)
                ? LoxyIconColors.wallpaper(mContext, def, plate)
                : role(def, LoxyDesign.ACCENT_DEFAULT);
    }

    /** "accent1_600" style Monet role or "#RRGGBB"; empty = {@code defRole}. */
    private int resolve(String value, String defRole) {
        int v = parseRole(mContext, value);
        return v != 0 ? v : role(defRole, LoxyColors.GRAY[0]);
    }

    private int role(String role, int fallback) {
        int v = parseRole(mContext, role);
        return v != 0 ? v : fallback;
    }

    private static final ConcurrentHashMap<String, Integer> sRoles = new ConcurrentHashMap<>();

    /** Resolves a stored colour role; 0 when empty or unknown. */
    static int parseRole(Context ctx, String value) {
        if (TextUtils.isEmpty(value)) return 0;
        if (value.startsWith("#")) {
            try {
                return Color.parseColor(value) | 0xFF000000;
            } catch (IllegalArgumentException e) {
                return 0;
            }
        }
        // looking a name up in the resources takes about a millisecond; the ids of the platform never change
        Integer id = sRoles.get(value);
        if (id == null) {
            id = ctx.getResources().getIdentifier("system_" + value, "color", "android");
            sRoles.put(value, id);
        }
        if (id == 0) return 0;
        try {
            return ctx.getColor(id);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ shape

    /** Masks of icon shape overlays (package → config_icon_mask in a 100 × 100 box; null = none), see cacheMask. */
    private static final HashMap<String, Path> sMasks = new HashMap<>();

    /**
     * 246b (16 Dec): reads and caches the icon mask of shape overlay [pkg] (its own config_icon_mask string). The
     * previews only knew five names by package suffix; the seven new shapes (Yumuşak, Organik, Kurabiye, …) fell
     * back to another shape — the preview showed something the system would not. False when [pkg] has no mask.
     */
    private static boolean cacheMask(Context ctx, String pkg) {
        if (TextUtils.isEmpty(pkg) || pkg.indexOf('.') < 0) return false;
        synchronized (sMasks) {
            if (sMasks.containsKey(pkg)) return sMasks.get(pkg) != null;
        }
        Path path = null;
        try {
            android.content.res.Resources res = ctx.getPackageManager().getResourcesForApplication(pkg);
            int id = res.getIdentifier("config_icon_mask", "string", pkg);
            if (id != 0) path = android.util.PathParser.createPathFromPathData(res.getString(id));
        } catch (Exception e) {
            path = null;
        }
        synchronized (sMasks) {
            sMasks.put(pkg, path);
        }
        return path != null;
    }

    static Path shapePath(RectF r, String shape) {
        Path mask;
        synchronized (sMasks) {
            mask = sMasks.get(shape);
        }
        if (mask != null) {
            Path m = new Path(mask);
            Matrix t = new Matrix();
            t.setScale(r.width() / 100f, r.height() / 100f);
            t.postTranslate(r.left, r.top);
            m.transform(t);
            return m;
        }
        Path p = new Path();
        float w = r.width();
        switch (shape) {
            case "circle":
                p.addOval(r, Path.Direction.CW);
                break;
            case "rounded":
                p.addRoundRect(r, w * 0.2f, w * 0.2f, Path.Direction.CW); // parca: Android'in simge maskesi
                break;
            case "teardrop": {
                float rad = w / 2f, small = w * 0.12f;
                p.addRoundRect(r, new float[] {rad, rad, rad, rad, small, small, rad, rad}, // parca: Android'in simge maskesi
                        Path.Direction.CW);
                break;
            }
            case "hexagon":
                for (int i = 0; i < 6; i++) {
                    double a = Math.toRadians(60 * i - 90);
                    float x = r.centerX() + (float) Math.cos(a) * w * 0.52f;
                    float y = r.centerY() + (float) Math.sin(a) * w * 0.52f;
                    if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
                }
                p.close();
                break;
            case "pebble":
                LoxySquircle.addRect(p, r, w / 2f, 2.6f);
                break;
            default:
                LoxySquircle.addWhole(p, r, LoxySquircle.N_APP_ICON);
        }
        return p;
    }

    // ------------------------------------------------------------------ values

    private static String overlayShape(ContentResolver cr) {
        String raw = Settings.Secure.getString(cr,
                Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES);
        try {
            return TextUtils.isEmpty(raw) ? "" : new JSONObject(raw)
                    .optString("android.theme.customization.adaptive_icon_shape", "");
        } catch (org.json.JSONException e) {
            return "";
        }
    }

    private static String str(ContentResolver cr, Map<String, Object> staged, String key,
            String def) {
        Object v = staged.get(key);
        if (v != null) return String.valueOf(v);
        if (key.startsWith("loxy_v_")) return def;
        return LoxyKeys.getString(cr, key, def);
    }

    private static int num(ContentResolver cr, Map<String, Object> staged, String key, int def) {
        Object v = staged.get(key);
        if (v instanceof Integer) return (Integer) v;
        if (v instanceof Boolean) return ((Boolean) v) ? 1 : 0;
        try {
            return LoxyKeys.getInt(cr, key, def);
        } catch (RuntimeException e) {
            return def;
        }
    }
}
