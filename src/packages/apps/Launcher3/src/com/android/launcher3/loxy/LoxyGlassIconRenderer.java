/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Picture;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.graphics.ShapeDelegate;
import com.android.launcher3.icons.IconNormalizer;
import com.android.launcher3.icons.SourceHint;
import com.loxy.common.LoxyEdge;
import com.loxy.common.LoxyGlassShader;
import com.loxy.common.LoxyIconPlate;
import com.loxy.common.LoxyIconTones;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * Builds the layers of one icon for the Loxy glass renderer and bakes the static modes
 * (LOXY_SIMGE_VE_ANIMASYON_SARTNAMESI.md §1.1, §1.4).
 *
 * <p>Layers live in "content space", the square the icon shape fills (the adaptive icon view
 * port at the icon bitmap size). The background and foreground of an adaptive icon are kept
 * apart; the tinted / duo / trio / clear modes use a monochrome glyph instead of the
 * foreground: the adaptive icon's monochrome layer, else the Lawnicons glyph of the app, else
 * a silhouette generated from the icon.
 *
 * <p>Baked bitmaps use the bounds space of the launcher icons: the content square is drawn at
 * {@link #AREA} of the bitmap around its centre, exactly like
 * {@code GraphicsUtils.resizeToContentSize}, so a baked icon is drawn into the icon bounds as
 * is.
 */
public final class LoxyGlassIconRenderer {

    private static final String TAG = "LoxyGlassIcon";

    /** Share of the icon bounds covered by the content square (icon normalisation). */
    public static final float AREA = IconNormalizer.ICON_VISIBLE_AREA_FACTOR;

    private static final int MAGIC = 0x4C584731; // "LXG1"
    static final int KIND_BAKED = 1;
    static final int KIND_LAYERED = 2;

    private LoxyGlassIconRenderer() { }

    // ------------------------------------------------------------------ shape

    /** The launcher icon shape as the shader sees it. */
    public static final class ShapeSpec {
        public final int kind;
        public final float param;
        /** The shape at {@link ShapeDelegate#DEFAULT_PATH_SIZE}, for clipping and textures. */
        private final Path mPath100;
        private Bitmap mSdf;
        private int mSdfSize;

        private ShapeSpec(int kind, float param, Path path100) {
            this.kind = kind;
            this.param = param;
            mPath100 = path100;
        }

        @NonNull
        public static ShapeSpec from(@Nullable ShapeDelegate shape) {
            if (shape instanceof ShapeDelegate.Circle) {
                return new ShapeSpec(LoxyGlassShader.SHAPE_CIRCLE, 1f, shape.getPath(100f));
            }
            if (shape instanceof ShapeDelegate.RoundedSquare rounded) {
                return new ShapeSpec(LoxyGlassShader.SHAPE_ROUNDED_SQUARE,
                        rounded.getRadiusRatio(), shape.getPath(100f));
            }
            if (shape != null) {
                return new ShapeSpec(LoxyGlassShader.SHAPE_TEXTURE, 0f, shape.getPath(100f));
            }
            Path squircle = new Path();
            com.loxy.common.LoxySquircle.addRect(squircle, new RectF(0f, 0f, 100f, 100f),
                    29f, LoxyGlassShader.SQUIRCLE_N);
            return new ShapeSpec(LoxyGlassShader.SHAPE_SQUIRCLE, LoxyGlassShader.SQUIRCLE_N,
                    squircle);
        }

        /** The shape scaled to {@code size}. */
        @NonNull
        public Path pathFor(float size) {
            Path p = new Path(mPath100);
            Matrix m = new Matrix();
            m.setScale(size / 100f, size / 100f);
            p.transform(m);
            return p;
        }

        /** Sets the shape uniforms of {@code program} for content size {@code size}. */
        @TargetApi(Build.VERSION_CODES.TIRAMISU)
        public void apply(LoxyGlassShader.Program program, int size) {
            if (kind != LoxyGlassShader.SHAPE_TEXTURE) {
                program.setShape(kind, param);
                return;
            }
            Bitmap sdf = sdfFor(size);
            BitmapShader shader = new BitmapShader(sdf, Shader.TileMode.CLAMP,
                    Shader.TileMode.CLAMP);
            shader.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            program.setShapeTexture(shader, sdf.getWidth() / (float) size,
                    LoxyGlassShader.SDF_RANGE * size);
        }

        private synchronized Bitmap sdfFor(int size) {
            if (mSdf == null || mSdfSize != size) {
                mSdf = LoxyGlassShader.sdfTexture(pathFor(size), size, size);
                mSdfSize = size;
            }
            return mSdf;
        }
    }

    // ------------------------------------------------------------------ layers

    /** The separated layers of one icon, in content space. */
    public static final class Layers {
        public final int size;
        /** Background layer, null in the clear modes (the wallpaper is the plate). */
        @Nullable public final Bitmap bg;
        /** Foreground layer or coloured glyph. */
        @NonNull public final Bitmap fg;
        /** Average colour of the foreground. */
        public final int fgAverage;
        /** The colour along the icon's edge: what its hairline lies on. */
        public final int rim;

        Layers(int size, @Nullable Bitmap bg, @NonNull Bitmap fg, int fgAverage, int rim) {
            this.size = size;
            this.bg = bg;
            this.fg = fg;
            this.fgAverage = fgAverage;
            this.rim = rim;
        }

        /** Hardware copies for drawing (the software layers are released). */
        @NonNull
        Layers toHardware() {
            return new Layers(size, hw(bg), hw(fg), fgAverage, rim);
        }
    }

    @Nullable
    private static Bitmap hw(@Nullable Bitmap b) {
        if (b == null || b.getConfig() == Bitmap.Config.HARDWARE) {
            return b;
        }
        Bitmap copy = b.copy(Bitmap.Config.HARDWARE, false);
        if (copy == null) {
            return b;
        }
        b.recycle();
        return copy;
    }

    /**
     * Separates the layers of {@code icon} for the resolved style.
     *
     * @param hint source of the icon, used to find the Lawnicons glyph
     * @param dpi density of the icon pack drawables
     */
    @NonNull
    public static Layers buildLayers(@NonNull Context context, @NonNull AdaptiveIconDrawable icon,
            int size, @NonNull LoxyIconStyle.Resolved r, @NonNull ShapeSpec shape,
            @Nullable SourceHint hint, int dpi) {
        LoxyGlassShader.Params p = r.style.params;
        String mode = p.mode;
        // Force the child bounds: the layers are 1.5x the view port around it.
        icon.setBounds(0, 0, 1, 1);
        icon.setBounds(0, 0, size, size);

        Bitmap bg = null;
        if (!p.isClearMode()) {
            bg = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bg);
            if (LoxyGlassShader.MODE_DEFAULT.equals(mode)) {
                Drawable back = icon.getBackground();
                if (back != null) {
                    back.draw(c);
                }
            } else {
                // The plate only: the trio detail colour goes to the glyph shadow (below). The
                // old inner edge ring never lined up with the launcher mask and read as a broken
                // double outline (user, 11 Nov).
                Paint plate = new Paint();
                LoxyIconPlate.fill(plate, r.bg, size);
                c.drawPaint(plate);
            }
            c.setBitmap(null);
        }

        Bitmap fg = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas fc = new Canvas(fg);
        if (LoxyGlassShader.MODE_TONES.equals(mode)) {
            // Item 366: the app's whole icon in the shades of one colour, as one layer
            fc.drawColor(Color.WHITE);
            if (icon.getBackground() != null) icon.getBackground().draw(fc);
            if (icon.getForeground() != null) icon.getForeground().draw(fc);
            fc.setBitmap(null);
            final Bitmap own = fg;
            fg = LoxyIconTones.filter(own, r.bg, p.strength);
            own.recycle();
        } else if (p.usesGlyph()) {
            Bitmap alpha = glyphAlpha(context, icon, size, hint, dpi);
            Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            gp.setColor(p.isClearMode() ? Color.WHITE : r.glyph);
            fc.drawBitmap(alpha, 0f, 0f, gp);
            alpha.recycle();
        } else {
            Drawable front = icon.getForeground();
            if (front != null) {
                front.draw(fc);
            }
        }
        fc.setBitmap(null);

        // the artwork is the app's own; on the dark plate only what is too dark to be seen there gets lighter
        if (LoxyGlassShader.MODE_DARK.equals(mode)) LoxyIconPlate.lift(fg, shape.pathFor(size));
        int fgAverage = averageColor(fg);
        if (LoxyGlassShader.MODE_TRIO.equals(mode) && Color.alpha(r.detail) != 0) {
            // Trio: the glyph's copy takes the detail colour.
            fgAverage = r.detail;
        }
        return new Layers(size, bg, fg, fgAverage, LoxyIconPlate.rim(bg, fg));
    }

    /** The layers of an icon with nothing on it; {@code color} 0: the wallpaper is the plate. */
    @NonNull
    static Layers plateLayers(int size, int color) {
        Bitmap bg = null;
        if (color != 0) {
            bg = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Paint plate = new Paint();
            LoxyIconPlate.fill(plate, color, size);
            new Canvas(bg).drawPaint(plate);
        }
        return new Layers(size, bg, Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888),
                Color.TRANSPARENT, color == 0 ? Color.BLACK : color | 0xFF000000);
    }

    /** Monochrome glyph as an alpha mask: monochrome layer, Lawnicons glyph, LoxyIconGlyph. */
    @NonNull
    private static Bitmap glyphAlpha(Context context, AdaptiveIconDrawable icon, int size,
            @Nullable SourceHint hint, int dpi) {
        // Item 129: the glyph takes the size of the app's own logo.
        float extent = foregroundExtent(icon, size);
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8);
        Canvas c = new Canvas(out);
        Drawable mono = icon.getMonochrome();
        if (mono != null) {
            // Child bounds were set by buildLayers (1.5x the view port).
            mono.draw(c);
            c.setBitmap(null);
            return normalizeGlyph(out, size, extent);
        }
        Drawable packGlyph = null;
        if (hint != null && hint.getKey() != null && hint.getKey().componentName != null) {
            try {
                packGlyph = LoxyIconPack.getGlyph(context,
                        hint.getKey().componentName.getPackageName(),
                        hint.getKey().componentName.getClassName(), dpi);
            } catch (RuntimeException e) {
                Log.w(TAG, "Lawnicons glyph lookup failed", e);
            }
        }
        if (packGlyph != null) {
            int inset = size / 4;
            packGlyph.setBounds(-inset, -inset, size + inset, size + inset);
            packGlyph.draw(c);
            c.setBitmap(null);
            return normalizeGlyph(out, size, extent);
        }
        c.setBitmap(null);
        out.recycle();
        // Item 282: no layer of its own: the drawing inside the icon, the same as Settings shows
        final Bitmap flat = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        final Bitmap front = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        final Canvas fc = new Canvas(flat);
        fc.drawColor(Color.WHITE);
        if (icon.getBackground() != null) icon.getBackground().draw(fc);
        if (icon.getForeground() != null) {
            icon.getForeground().draw(fc);
            icon.getForeground().draw(new Canvas(front));
        }
        fc.setBitmap(null);
        final com.loxy.common.LoxyIconGlyph own = com.loxy.common.LoxyIconGlyph.of(flat, front);
        flat.recycle();
        front.recycle();
        return own.full ? own.mask : normalizeGlyph(own.mask, size, extent);
    }

    /**
     * Item 129: share of the plate a glyph's larger side takes when the app has no foreground
     * to measure (about Pixel's themed icons). It was 50 % for every app, a quarter to a third
     * smaller than the apps' own logos (user, 17 Nov).
     */
    private static final float GLYPH_EXTENT = 0.62f;
    /** Item 129: the glyph follows the app's own logo within these shares of the plate. */
    private static final float GLYPH_EXTENT_MIN = 0.45f;
    private static final float GLYPH_EXTENT_MAX = 0.72f;

    /**
     * Item 129: how much of the plate the original foreground's ink takes (larger side / size),
     * within {@link #GLYPH_EXTENT_MIN}..{@link #GLYPH_EXTENT_MAX}; {@link #GLYPH_EXTENT} when
     * there is no foreground ink. Child bounds were set by buildLayers.
     */
    private static float foregroundExtent(AdaptiveIconDrawable icon, int size) {
        Drawable front = icon.getForeground();
        if (front == null) return GLYPH_EXTENT;
        Bitmap a = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8);
        Canvas c = new Canvas(a);
        front.draw(c);
        c.setBitmap(null);
        android.graphics.Rect ink = inkBounds(a);
        a.recycle();
        if (ink == null) return GLYPH_EXTENT;
        float e = Math.max(ink.width(), ink.height()) / (float) size;
        return Math.max(GLYPH_EXTENT_MIN, Math.min(GLYPH_EXTENT_MAX, e));
    }

    /** Item 129: bounds of the pixels above {@link #GLYPH_ALPHA_MIN}, or null. */
    @Nullable
    private static android.graphics.Rect inkBounds(Bitmap a) {
        int w = a.getWidth();
        int h = a.getHeight();
        java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(a.getRowBytes() * h);
        a.copyPixelsToBuffer(buf);
        byte[] px = buf.array();
        int stride = a.getRowBytes();
        int minX = w, minY = h, maxX = -1, maxY = -1;
        for (int y = 0; y < h; y++) {
            int row = y * stride;
            for (int x = 0; x < w; x++) {
                if ((px[row + x] & 0xFF) > GLYPH_ALPHA_MIN) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < minX || maxY < minY) return null;
        return new android.graphics.Rect(minX, minY, maxX + 1, maxY + 1);
    }
    /** Alpha below this does not count as glyph (anti-aliasing fringes, faint shadows). */
    private static final int GLYPH_ALPHA_MIN = 24;

    /**
     * Scales and centres a glyph mask so its ink fills {@code extent} of the plate (the app's
     * own logo size, item 129), whatever padding the app's monochrome layer or the icon pack
     * used. Returns {@code a} itself when it has no ink.
     */
    @NonNull
    private static Bitmap normalizeGlyph(Bitmap a, int size, float extent) {
        int w = a.getWidth();
        int h = a.getHeight();
        java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(a.getRowBytes() * h);
        a.copyPixelsToBuffer(buf);
        byte[] px = buf.array();
        int stride = a.getRowBytes();
        int minX = w, minY = h, maxX = -1, maxY = -1;
        for (int y = 0; y < h; y++) {
            int row = y * stride;
            for (int x = 0; x < w; x++) {
                if ((px[row + x] & 0xFF) > GLYPH_ALPHA_MIN) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < minX || maxY < minY) return a;
        float bw = maxX - minX + 1;
        float bh = maxY - minY + 1;
        float scale = size * extent / Math.max(bw, bh);
        Matrix m = new Matrix();
        m.setTranslate(-(minX + bw / 2f), -(minY + bh / 2f));
        m.postScale(scale, scale);
        m.postTranslate(size / 2f, size / 2f);
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8);
        Canvas c = new Canvas(out);
        c.drawBitmap(a, m, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
        c.setBitmap(null);
        a.recycle();
        return out;
    }

    // ------------------------------------------------------------------ drawing

    /** BitmapShaders of a set of layers in content space. */
    public static final class LayerShaders {
        @Nullable final BitmapShader bg;
        final BitmapShader fg;

        @TargetApi(Build.VERSION_CODES.TIRAMISU)
        LayerShaders(@NonNull Layers l) {
            bg = l.bg == null ? null : linear(new BitmapShader(l.bg, Shader.TileMode.CLAMP,
                    Shader.TileMode.CLAMP));
            fg = linear(new BitmapShader(l.fg, Shader.TileMode.DECAL, Shader.TileMode.DECAL));
        }

        @TargetApi(Build.VERSION_CODES.TIRAMISU)
        private static BitmapShader linear(BitmapShader s) {
            s.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            return s;
        }
    }

    /**
     * Draws the icon with the AGSL program. The canvas must be in content space.
     *
     * @param pxSize one output pixel in content units
     */
    @TargetApi(Build.VERSION_CODES.TIRAMISU)
    static void drawShader(@NonNull Canvas canvas, @NonNull LoxyGlassShader.Program program,
            @NonNull Paint paint, @NonNull Layers l, @NonNull LayerShaders shaders,
            @NonNull LoxyIconStyle.Resolved r, @NonNull LoxyGlassShader.Params p,
            @NonNull ShapeSpec shape, float pxSize, float fgDx, float fgDy) {
        int size = l.size;
        program.setSize(size, pxSize);
        shape.apply(program, size);
        program.setLayers(shaders.bg, shaders.fg);
        program.setPlate(null, 0, 0f, 1f);
        program.setGlass(p, size, l.rim, unit(), fgDx, fgDy);
        paint.setShader(program.shader());
        // one pixel more on each side for the edge's own softness
        canvas.drawRect(-pxSize, -pxSize, size + pxSize, size + pxSize, paint);
        paint.setShader(null);
    }

    /** Pixels of one dp of this screen. */
    private static float unit() {
        return android.content.res.Resources.getSystem().getDisplayMetrics().density;
    }

    private static final Paint sLayerPaint =
            new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final RectF sRect = new RectF();

    /**
     * The layers as they are, cut out by the shape, and the edge: the app's own icon without the glass coat, and with it
     * where there is no RuntimeShader or the quality tier is 2 or more (then without what the coat bends). The canvas must
     * be in content space.
     *
     * @param pxSize one output pixel in content units
     */
    static void drawPlain(@NonNull Canvas canvas, @NonNull Layers l,
            @NonNull LoxyIconStyle.Resolved r, @NonNull LoxyGlassShader.Params p,
            @NonNull Path shapePath, float pxSize, float fgDx, float fgDy, int alpha) {
        if (p.flat()) {
            drawFlat(canvas, l, r, shapePath, pxSize, alpha);
            return;
        }
        synchronized (sLayerPaint) {
            int size = l.size;
            Paint paint = sLayerPaint;
            paint.setColorFilter(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.BLACK);
            paint.setAlpha(alpha);
            if (l.bg != null) {
                // a path filled with the plate has a smoother edge than a picture that is cut
                paint.setShader(new BitmapShader(l.bg, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
                canvas.drawPath(shapePath, paint);
                paint.setShader(null);
            }
            int save = canvas.save();
            canvas.clipPath(shapePath);
            sRect.set(0f, 0f, size, size);
            // only a front that moves has to be larger than its plate
            float s = fgDx != 0f || fgDy != 0f || p.coatOn() ? LoxyGlassShader.foregroundScale(p) : 1f;
            canvas.translate(fgDx, fgDy);
            canvas.scale(s, s, size / 2f, size / 2f);
            canvas.drawBitmap(l.fg, null, sRect, paint);
            canvas.restoreToCount(save);
            paint.setAlpha(255);
            drawEdge(canvas, shapePath, size, l.rim, alpha, pxSize);
        }
    }

    /** The plain plate of a clear icon away from its page's glass: a veil, never a drawing of glass. */
    private static int clearPlate(LoxyIconStyle.Resolved r, boolean dark, int ink) {
        final boolean white = ink == Color.WHITE;
        final int tone = dark ? r.clearTint : white ? Color.WHITE : Color.BLACK;
        return com.loxy.common.LoxyDesign.withAlpha(tone | 0xFF000000,
                LoxyGlassShader.clearVeil(com.loxy.common.LoxyCam.now(), dark, white));
    }

    /**
     * A clear icon: its glyph in {@code ink} and, with {@code plate}, a thin plain plate and its edge under it (in the
     * drawer, an open folder, under the finger). On a home page the plate is the system's glass
     * ({@link LoxyIconGlass}) and only the glyph is drawn. The canvas must be in content space.
     */
    static void drawClear(@NonNull Canvas canvas, @NonNull Layers l, @NonNull LoxyIconStyle.Resolved r,
            @NonNull LoxyGlassShader.Params p, @NonNull Path shapePath, boolean plate, int ink, float pxSize,
            float fgDx, float fgDy, int alpha, @Nullable android.graphics.ColorFilter filter) {
        synchronized (sLayerPaint) {
            int size = l.size;
            Paint paint = sLayerPaint;
            paint.setStyle(Paint.Style.FILL);
            paint.setColorFilter(filter);
            if (plate) {
                int fill = clearPlate(r, LoxyGlassShader.MODE_CLEAR_DARK.equals(p.mode), ink);
                paint.setColor(fill);
                paint.setAlpha(Math.round(Color.alpha(fill) * alpha / 255f));
                canvas.drawPath(shapePath, paint);
                // a see-through plate has the whole line of a solid one
                drawEdge(canvas, shapePath, size, ink == Color.WHITE ? Color.BLACK : Color.WHITE, alpha, pxSize);
            }
            sRect.set(0f, 0f, size, size);
            float s = LoxyGlassShader.foregroundScale(p);
            int save = canvas.save();
            canvas.translate(fgDx, fgDy);
            canvas.scale(s, s, size / 2f, size / 2f);
            paint.setAlpha(alpha);
            // the picture is white; an icon that is out of use keeps its own filter
            if (filter == null && ink != Color.WHITE) {
                paint.setColorFilter(new PorterDuffColorFilter(ink, PorterDuff.Mode.SRC_IN));
            }
            canvas.drawBitmap(l.fg, null, sRect, paint);
            canvas.restoreToCount(save);
            paint.setAlpha(255);
            paint.setColorFilter(null);
        }
    }

    /**
     * Flat two / three colour icons (user, 11 Nov: "the icons look like trash, you put effects
     * on top"; Samsung One UI and Pixel themed icons are flat): the plate colour fills the shape
     * ({@link LoxyIconPlate#fill}) and the glyph sits on it, crisp. No shadow, rim, frost, specular light, refraction or depth
     * scale. Trio adds its detail colour as a hard, unblurred offset copy of the glyph: a flat
     * second tone, not a shadow. The canvas must be in content space.
     */
    static void drawFlat(@NonNull Canvas canvas, @NonNull Layers l,
            @NonNull LoxyIconStyle.Resolved r, @NonNull Path shapePath, float pxSize, int alpha) {
        synchronized (sLayerPaint) {
            int size = l.size;
            Paint paint = sLayerPaint;
            paint.setColorFilter(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setAlpha(alpha);
            LoxyIconPlate.fill(paint, r.bg, size);
            canvas.drawPath(shapePath, paint);
            paint.setShader(null);
            int save = canvas.save();
            canvas.clipPath(shapePath);
            sRect.set(0f, 0f, size, size);
            if (LoxyGlassShader.MODE_TRIO.equals(r.style.params.mode)
                    && Color.alpha(r.detail) != 0) {
                float off = size * 0.03f;
                paint.setColorFilter(new PorterDuffColorFilter(r.detail | 0xFF000000,
                        PorterDuff.Mode.SRC_IN));
                paint.setAlpha(alpha);
                canvas.drawBitmap(l.fg, null, new RectF(off, off, size + off, size + off), paint);
                paint.setColorFilter(null);
            }
            paint.setAlpha(alpha);
            canvas.drawBitmap(l.fg, null, sRect, paint);
            canvas.restoreToCount(save);
            paint.setAlpha(255);
            drawEdge(canvas, shapePath, size, r.bg | 0xFF000000, alpha, pxSize);
        }
    }

    /** The hairline every part of the system has on its edge ({@link LoxyEdge}), on something with the colour {@code ground}. */
    private static void drawEdge(Canvas canvas, Path shapePath, int size, int ground, int alpha, float pxSize) {
        sRect.set(0f, 0f, size, size);
        LoxyEdge.along(canvas, shapePath, sRect, ground, alpha / 255f, unit(), pxSize);
    }

    /**
     * Bakes a static mode into a bitmap of the icon bounds (content square at {@link #AREA}).
     * Uses the AGSL program on API 33+ unless the quality tier is 2 or more.
     */
    @NonNull
    static Bitmap bake(@NonNull Layers l, @NonNull LoxyIconStyle.Resolved r,
            @NonNull ShapeSpec shape) {
        int size = l.size;
        LoxyGlassShader.Params p = r.style.params;
        Picture picture = new Picture();
        Canvas c = picture.beginRecording(size, size);
        c.scale(AREA, AREA, size / 2f, size / 2f);
        if (p.coatOn() && LoxyGlassShader.isSupported() && !p.lowTier()) {
            bakeWithShader(c, l, r, p, shape);
        } else {
            drawPlain(c, l, r, p, shape.pathFor(size), 1f / AREA, 0f, 0f, 255);
        }
        picture.endRecording();
        return Bitmap.createBitmap(picture, size, size, Bitmap.Config.HARDWARE);
    }

    @TargetApi(Build.VERSION_CODES.TIRAMISU)
    private static void bakeWithShader(Canvas c, Layers l, LoxyIconStyle.Resolved r,
            LoxyGlassShader.Params p, ShapeSpec shape) {
        LoxyGlassShader.Program program = new LoxyGlassShader.Program();
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        drawShader(c, program, paint, l, new LayerShaders(l), r, p, shape, 1f / AREA, 0f, 0f);
    }

    // ------------------------------------------------------------------ colour helpers

    /** Alpha weighted average colour (opaque) of a bitmap. */
    static int averageColor(Bitmap b) {
        Bitmap small = Bitmap.createScaledBitmap(b, 8, 8, true);
        int[] px = new int[64];
        small.getPixels(px, 0, 8, 0, 0, 8, 8);
        if (small != b) {
            small.recycle();
        }
        double r = 0;
        double g = 0;
        double bl = 0;
        double w = 0;
        for (int c : px) {
            double a = Color.alpha(c) / 255.0;
            r += Color.red(c) * a;
            g += Color.green(c) * a;
            bl += Color.blue(c) * a;
            w += a;
        }
        if (w <= 0.0001) {
            return Color.BLACK;
        }
        return Color.rgb((int) Math.round(r / w), (int) Math.round(g / w),
                (int) Math.round(bl / w));
    }

    static float luminance(int c) {
        return (0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c))
                / 255f;
    }

    static int blend(int base, int over, float amount) {
        float a = Math.max(0f, Math.min(1f, amount));
        return Color.rgb(
                Math.round(Color.red(base) + (Color.red(over) - Color.red(base)) * a),
                Math.round(Color.green(base) + (Color.green(over) - Color.green(base)) * a),
                Math.round(Color.blue(base) + (Color.blue(over) - Color.blue(base)) * a));
    }

    // ------------------------------------------------------------------ serialisation

    /** Serialised form: magic, kind, two ints of metadata, then PNG blobs. */
    @NonNull
    static byte[] pack(int kind, int meta0, int meta1, Bitmap... bitmaps) {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(MAGIC);
            out.writeInt(kind);
            out.writeInt(meta0);
            out.writeInt(meta1);
            out.writeInt(bitmaps.length);
            for (Bitmap b : bitmaps) {
                if (b == null) {
                    out.writeInt(0);
                    continue;
                }
                ByteArrayOutputStream png = new ByteArrayOutputStream();
                if (!b.compress(Bitmap.CompressFormat.PNG, 100, png)) {
                    return new byte[0];
                }
                byte[] data = png.toByteArray();
                out.writeInt(data.length);
                out.write(data);
            }
            out.flush();
            return bytes.toByteArray();
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Unable to serialise a glass icon", e);
            return new byte[0];
        }
    }

    /** Parsed form of {@link #pack}. */
    static final class Unpacked {
        int kind;
        int meta0;
        int meta1;
        Bitmap[] bitmaps;
    }

    @Nullable
    static Unpacked unpack(@Nullable byte[] data) {
        if (data == null || data.length < 20) {
            return null;
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            if (in.readInt() != MAGIC) {
                return null;
            }
            Unpacked u = new Unpacked();
            u.kind = in.readInt();
            u.meta0 = in.readInt();
            u.meta1 = in.readInt();
            int n = in.readInt();
            if (n < 0 || n > 8) {
                return null;
            }
            u.bitmaps = new Bitmap[n];
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inPreferredConfig = Bitmap.Config.HARDWARE;
            for (int i = 0; i < n; i++) {
                int len = in.readInt();
                if (len == 0) {
                    continue;
                }
                if (len < 0 || len > data.length) {
                    return null;
                }
                byte[] png = new byte[len];
                in.readFully(png);
                u.bitmaps[i] = BitmapFactory.decodeByteArray(png, 0, len, opts);
                if (u.bitmaps[i] == null) {
                    return null;
                }
            }
            return u;
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Unable to read a glass icon", e);
            return null;
        }
    }
}
