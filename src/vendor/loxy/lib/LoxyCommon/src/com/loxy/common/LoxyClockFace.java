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
import android.graphics.Shader;

import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;

/**
 * The Loxy clock: one drawer for the editor's preview and the lock screen. The shapes come from {@link LoxyNumerals}
 * (ten designs, item 311) and are matt, in the wallpaper's own colour. Glass is a separate switch (item 312): with it
 * the very same shapes are the system glass. On the lock screen the host's glass view shows them; in a picture that
 * holds the wallpaper itself, {@link LoxyGlassShape} draws the same glass.
 */
public final class LoxyClockFace {

    /** The clock element's props (editor). */
    public static final class Style {
        public LoxyNumerals.Design design = LoxyNumerals.DESIGNS[0];
        /** Item 312: the numerals are glass; false = matt. */
        public boolean glass = true;
        /** 100..1000. */
        public int weight = design.weight;
        /** 25..151, 100 = the font's own. */
        public int width = design.width;
        /** 560..788: how tall the figures stand for their width; 700 = as designed. */
        public int figureHeight = TALL_AS_DESIGNED;
        /** Item 313: percent of the size that fills the element's box; larger ones may leave it, never the screen. */
        public int size = 100;
        /** 0 = the wallpaper's own. */
        public int color;
        /** Item 315.4: which of the system's three kinds of glass: 1 clear, 2 light, 3 heavy. */
        public int kind = LoxyGlassShape.HEAVY;
        /** null = the system 12/24 h setting. */
        public Boolean hour24;
        public boolean seconds;

        public static final int TALL_AS_DESIGNED = 700;
        public static final int MIN_SIZE = 40;
        public static final int MAX_SIZE = 160;

        public static Style fromProps(JSONObject p) {
            Style s = new Style();
            if (p == null) return s;
            // before item 311 a clock was one font with a "look" and a "layout"
            final String look = p.optString("look", "glass");
            final String id = p.optString("design", "");
            s.glass = p.optBoolean("cam", "glass".equals(look));
            s.design = LoxyNumerals.design(!id.isEmpty() ? id
                    : "outline".equals(look) ? LoxyNumerals.RING
                    : "stacked".equals(p.optString("layout", "line")) ? LoxyNumerals.ROWS
                    : LoxyNumerals.SOFT);
            s.weight = s.design.weight;
            s.width = s.design.width;
            if (!id.isEmpty()) {
                s.weight = clamp(p.optInt("weight", s.weight), 100, 1000);
                if (s.design.widens) s.width = clamp(p.optInt("width", s.width), 25, 151);
                s.figureHeight = clamp(p.optInt("figureHeight", TALL_AS_DESIGNED), 560, 788);
            }
            s.size = clamp(p.optInt("size", 100), MIN_SIZE, MAX_SIZE);
            s.color = p.optInt("color", 0);
            s.kind = clamp(p.optInt("glassKind", LoxyGlassShape.HEAVY), LoxyGlassShape.CLEAR, LoxyGlassShape.HEAVY);
            if (p.has("hour24")) s.hour24 = p.optBoolean("hour24");
            s.seconds = p.optBoolean("seconds", false);
            return s;
        }

        /** Puts {@code d} with the numbers it was drawn for into {@code p}. */
        public static void choose(JSONObject p, LoxyNumerals.Design d) {
            try {
                p.put("design", d.id).put("weight", d.weight).put("width", d.width)
                        .put("figureHeight", TALL_AS_DESIGNED);
            } catch (org.json.JSONException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /** What the face needs from its host. */
    public static final class Env {
        public float density = 1f;
        /** 0 awake .. 1 AOD. */
        public float doze;
        /** The system 24 h setting (used when the style does not say). */
        public boolean system24 = true;
        /** The colour of numerals nobody coloured (the wallpaper's own); 0 = from {@link #lightWallpaper}. */
        public int ink;
        /** True when the wallpaper is light (dark ink). */
        public boolean lightWallpaper;
        /** Where the drawing canvas' origin is on the screen (for sampling the wallpaper). */
        public float screenX;
        public float screenY;
        public int screenW;
        public int screenH;
        /** The wallpaper in this very picture, for {@link #GLASS_OWN}; null = none to bend. */
        public Bitmap sharpWallpaper;
        /** Its pixels to screen pixels; null = stretched over screenW x screenH. */
        public Matrix sharpToScreen;
        /**
         * Who shows glass numerals. {@link #GLASS_OWN}: this drawer (a picture with its wallpaper);
         * {@link #GLASS_SYSTEM}: the host's system glass view (nothing is drawn here); {@link #GLASS_OFF}: no glass
         * can be shown: matt numerals.
         */
        public int glassMode = GLASS_OWN;
        /**
         * Item 308: the host's rolling numerals, one per line (see {@link LoxyRollingText}); null = the time simply
         * changes. The host lays them out after layout() and asks for frames while one of them rolls.
         */
        public LoxyRollingText[] rolls;
        /** This frame's time (System.nanoTime base) for {@link #rolls}. */
        public long frameNanos;
    }

    public static final int GLASS_OWN = 0;
    public static final int GLASS_SYSTEM = 1;
    public static final int GLASS_OFF = 2;

    private final LoxyNumerals mNumerals = new LoxyNumerals();
    private final LoxyGlassShape mGlass = new LoxyGlassShape();
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final Path mGlyph = new Path();
    private final RectF mInk = new RectF();
    private final float[] mAdvances = new float[16];
    private String[] mLines = {};
    private final float[] mLineX = new float[4];
    private final float[] mLineY = new float[4];
    private String mPathKey = "";

    public int lineCount() {
        return mLines.length;
    }

    public String lineText(int i) {
        return mLines[i];
    }

    /** Left end of the line (its origin, side bearing included). */
    public float lineX(int i) {
        return mLineX[i];
    }

    public float lineBaseline(int i) {
        return mLineY[i];
    }

    /** The shapes at the size of the last layout. */
    public LoxyNumerals numerals() {
        return mNumerals;
    }

    /** The numerals' outline as the last layout put it (the host's system glass takes it). */
    public Path numeralPath() {
        return mPath;
    }

    /** What {@link #numeralPath()} holds: changes exactly when the path does. */
    public String numeralKey() {
        return mPathKey;
    }

    /** The text the clock shows at {@code now}. */
    public static String[] lines(long now, Style s, Env env) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        boolean h24 = s.hour24 != null ? s.hour24 : env.system24;
        int hour = h24 ? c.get(Calendar.HOUR_OF_DAY) : (c.get(Calendar.HOUR) == 0 ? 12
                : c.get(Calendar.HOUR));
        String hh = h24 ? String.format(Locale.ROOT, "%02d", hour) : Integer.toString(hour);
        String mm = String.format(Locale.ROOT, "%02d", c.get(Calendar.MINUTE));
        if (s.design.rows) return new String[] {hh, mm};
        String t = hh + ":" + mm;
        if (s.seconds && env.doze < 0.5f && !LoxyNumerals.PAIR.equals(s.design.id)) {
            t += ":" + String.format(Locale.ROOT, "%02d", c.get(Calendar.SECOND));
        }
        return new String[] {t};
    }

    /** Draws the clock into {@code box} (the element's cell rectangle on {@code c}). */
    public void draw(Canvas c, RectF box, long now, Style s, Env env, String align) {
        layout(box, now, s, env, align);
        paint(c, s, env);
    }

    /** Draws what the last {@link #layout} worked out. */
    public void paint(Canvas c, Style s, Env env) {
        mFill.setShader(null);
        if (env.doze >= 0.5f) {
            mFill.setColor(0xB3FFFFFF);
            c.drawPath(mPath, mFill);
            return;
        }
        final int ink = ink(s, env);
        if (s.glass && env.glassMode == GLASS_SYSTEM) return;
        if (s.glass && env.glassMode == GLASS_OWN && env.sharpWallpaper != null
                && !env.sharpWallpaper.isRecycled() && c.isHardwareAccelerated() && rolling(env)) {
            rollGlass(c, s, env);
            return;
        }
        if (s.glass && env.glassMode == GLASS_OWN && env.sharpWallpaper != null && !env.sharpWallpaper.isRecycled()
                && mGlass.draw(c, mPath, mPathKey, wallpaper(env, 0), wallpaper(env, s.kind), env.density,
                        s.kind, ground(env), glassTint(s))) {
            return;
        }
        if (rolling(env)) {
            drawRolling(c, ink, env);
            return;
        }
        mFill.setColor(ink);
        c.drawPath(mPath, mFill);
    }

    /** Works out the numerals' place and outline without drawing them. */
    public void layout(RectF box, long now, Style s, Env env, String align) {
        final boolean aod = env.doze >= 0.5f;
        final boolean step = LoxyNumerals.STEP.equals(s.design.id);
        final String[] lines = lines(now, s, env);
        mNumerals.set(s.design, aod ? Math.min(s.weight, 300) : s.weight, s.width, s.figureHeight);
        // Size: the figures fill the line's height; when a line is too wide, they shrink.
        mNumerals.setSize(100f);
        float size = 100f * (box.height() / lines.length) * 0.9f / Math.max(1f, mNumerals.figure());
        mNumerals.setSize(size);
        float widest = 1f;
        for (String l : lines) {
            outline(l, 0f, 0f, mGlyph);
            mGlyph.computeBounds(mInk, true);
            widest = Math.max(widest, mInk.width());
        }
        // the two rows of the diagonal design stand a third of a row apart
        final float shift = step ? widest * 0.34f : 0f;
        // full width still leaves the screen its margins
        final float room = env.screenW > 0 ? Math.min(box.width() * 0.98f, env.screenW * 0.86f) : box.width() * 0.98f;
        if (widest + shift > room) {
            final float k = room / (widest + shift);
            size *= k;
            widest *= k;
            mNumerals.setSize(size);
        }
        if (s.size != 100) {
            float k = s.size / 100f;
            final float wide = widest * (step ? 1.34f : 1f);
            if (env.screenW > 0) k = Math.min(k, Math.max(1f, env.screenW * 0.96f / wide));
            size *= k;
            widest *= k;
            mNumerals.setSize(size);
        }
        final float block = step ? widest * 1.34f : widest;
        final float figure = mNumerals.figure();
        final float pitch = figure * 1.13f;
        final float top = box.centerY() - (figure + pitch * (lines.length - 1)) / 2f;
        mPath.rewind();
        for (int i = 0; i < lines.length; i++) {
            final float baseline = top + pitch * i + figure / 2f - mNumerals.centre();
            outline(lines[i], 0f, baseline, mGlyph);
            // The line is placed by its ink, not its advance: unequal side bearings would put it off the middle.
            mGlyph.computeBounds(mInk, true);
            final float left;
            if ("start".equals(align)) {
                left = box.left;
            } else if ("end".equals(align)) {
                left = box.right - block;
            } else {
                left = box.centerX() - block / 2f;
            }
            final float x;
            if (step) {
                x = i == 0 ? left : left + block - mInk.width();
            } else if ("start".equals(align)) {
                x = left;
            } else if ("end".equals(align)) {
                x = box.right - mInk.width();
            } else {
                x = box.centerX() - mInk.width() / 2f;
            }
            mPath.addPath(mGlyph, x - mInk.left, 0f);
            mLineX[i] = x - mInk.left;
            mLineY[i] = baseline;
        }
        mLines = lines;
        mPathKey = String.join("|", lines) + "@" + size + "@" + box + "@" + align + "@" + mNumerals.key();
    }

    private final Path mOne = new Path();

    private void outline(String text, float x, float baseline, Path out) {
        out.rewind();
        final int n = Math.min(text.length(), mAdvances.length);
        mNumerals.widths(text, mAdvances);
        for (int i = 0; i < n; i++) {
            mNumerals.outline(text.charAt(i), n - 1 - i, x, baseline, mOne);
            out.addPath(mOne);
            x += mAdvances[i];
        }
    }

    /** Whether a line is on its way from another text. */
    private boolean rolling(Env env) {
        if (env.rolls == null) return false;
        for (int i = 0; i < mLines.length && i < env.rolls.length; i++) {
            if (env.rolls[i] != null && env.rolls[i].isRolling() && mLines[i].equals(env.rolls[i].text())) return true;
        }
        return false;
    }

    /** Item 308: matt numerals while they roll: each one by itself, faded and scaled. */
    private void drawRolling(Canvas c, int ink, Env env) {
        for (int i = 0; i < mLines.length && i < env.rolls.length; i++) {
            final float y = mLineY[i];
            env.rolls[i].pieces(mNumerals, mLineX[i], y, env.frameNanos,
                    (ch, slot, id, x, cx, cy, dx, dy, scale, alpha) -> {
                        mNumerals.outline(ch, slot, x, y, mOne);
                        mFill.setColor((ink & 0xFFFFFF) | (Math.round((ink >>> 24) * alpha) << 24));
                        c.save();
                        c.translate(dx, dy);
                        c.scale(scale, scale, cx, cy);
                        c.drawPath(mOne, mFill);
                        c.restore();
                    });
        }
    }

    private final java.util.HashMap<Integer, LoxyGlassShape> mRollGlass = new java.util.HashMap<>();

    /** Item 308 in a picture: every numeral is a glass of its own while the time rolls. */
    private void rollGlass(Canvas c, Style s, Env env) {
        for (int i = 0; i < mLines.length && i < env.rolls.length; i++) {
            final float y = mLineY[i];
            final int line = i;
            env.rolls[i].pieces(mNumerals, mLineX[i], y, env.frameNanos,
                    (ch, slot, id, x, cx, cy, dx, dy, scale, alpha) -> {
                        if (alpha <= 0.01f) return;
                        mNumerals.outline(ch, slot, x, y, mOne);
                        final Matrix move = new Matrix();
                        move.setScale(scale, scale, cx, cy);
                        move.postTranslate(dx, dy);
                        final Matrix back = new Matrix();
                        if (!move.invert(back)) return;
                        final int n = alpha < 0.999f
                                ? c.saveLayerAlpha(null, Math.round(255 * alpha)) : c.save();
                        c.concat(move);
                        // its picture ends at its outline: the numeral beside it stays
                        c.clipPath(mOne);
                        final Shader behind = moved(wallpaper(env, 0), back);
                        final Shader soft = moved(wallpaper(env, s.kind), back);
                        mRollGlass.computeIfAbsent(line * 100 + id, k -> new LoxyGlassShape())
                                .draw(c, mOne, ch + "@" + slot + "@" + x + "@" + mNumerals.key()
                                        + mNumerals.size(), behind, soft, env.density, s.kind, ground(env), glassTint(s));
                        c.restoreToCount(n);
                    });
        }
    }

    private static Shader moved(Shader s, Matrix by) {
        final Matrix local = new Matrix();
        s.getLocalMatrix(local);
        local.postConcat(by);
        s.setLocalMatrix(local);
        return s;
    }

    /** Item 315: how wide the softened picture is, by kind: three passes of FROST_REACH pixels, 1.1 and 9 dp. */
    private static final int[] FROST_WIDTH = {0, 0, 640, 128};
    private static final int FROST_REACH = 2;
    private static final java.util.List<java.util.WeakHashMap<Bitmap, Bitmap>> sFrost =
            java.util.List.of(new java.util.WeakHashMap<>(), new java.util.WeakHashMap<>());

    /** The picture as the light or the heavy kind blurs it. */
    private static synchronized Bitmap frost(Bitmap b, int kind) {
        final int width = FROST_WIDTH[kind];
        Bitmap f = sFrost.get(kind - LoxyGlassShape.LIGHT).get(b);
        if (f != null) return f;
        Bitmap s = b.getConfig() == Bitmap.Config.HARDWARE ? b.copy(Bitmap.Config.ARGB_8888, false) : b;
        while (s.getWidth() > width * 2) {
            s = Bitmap.createScaledBitmap(s, s.getWidth() / 2, Math.max(1, s.getHeight() / 2), true);
        }
        s = Bitmap.createScaledBitmap(s, width, Math.max(1, width * b.getHeight() / b.getWidth()), true);
        final int w = s.getWidth();
        final int h = s.getHeight();
        int[] a = new int[w * h];
        int[] o = new int[w * h];
        s.getPixels(a, 0, w, 0, 0, w, h);
        for (int pass = 0; pass < 6; pass++) {
            final boolean across = pass % 2 == 0;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int r = 0;
                    int g = 0;
                    int bl = 0;
                    for (int k = -FROST_REACH; k <= FROST_REACH; k++) {
                        final int p = across ? a[y * w + clamp(x + k, 0, w - 1)] : a[clamp(y + k, 0, h - 1) * w + x];
                        r += (p >> 16) & 0xFF;
                        g += (p >> 8) & 0xFF;
                        bl += p & 0xFF;
                    }
                    final int n = 2 * FROST_REACH + 1;
                    o[y * w + x] = 0xFF000000 | ((r / n) << 16) | ((g / n) << 8) | (bl / n);
                }
            }
            final int[] t = a;
            a = o;
            o = t;
        }
        f = Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888);
        sFrost.get(kind - LoxyGlassShape.LIGHT).put(b, f);
        return f;
    }

    private static Shader wallpaper(Env env, int kind) {
        final Bitmap sharp = env.sharpWallpaper;
        final Bitmap b = kind >= LoxyGlassShape.LIGHT ? frost(sharp, kind) : sharp;
        final Matrix m = new Matrix();
        if (env.sharpToScreen != null) {
            m.set(env.sharpToScreen);
            m.preScale(sharp.getWidth() / (float) b.getWidth(), sharp.getHeight() / (float) b.getHeight());
        } else {
            m.setScale(env.screenW / (float) b.getWidth(), env.screenH / (float) b.getHeight());
        }
        m.postTranslate(-env.screenX, -env.screenY);
        final BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        sh.setLocalMatrix(m);
        sh.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        return sh;
    }

    private static int ground(Env env) {
        return env.lightWallpaper ? 2 : 1;
    }

    /** A colour the user picked sits inside the glass, half strong; else the glass is neutral. */
    public static int glassTint(Style s) {
        return s.color == 0 ? 0 : (s.color & 0xFFFFFF) | 0x80000000;
    }

    /** The matt numerals' colour: the user's, else the wallpaper's own. */
    public static int ink(Style s, Env env) {
        if (s.color != 0) return s.color | 0xFF000000;
        if (env.ink != 0) return env.ink | 0xFF000000;
        return env.lightWallpaper ? 0xFF1C1C1E : Color.WHITE;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
