/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.PathParser;

import com.loxy.common.LoxyDesign;

import java.util.HashMap;
import java.util.Map;

/**
 * Built-in Loxy system icon set (loxy_icon_pack = "loxy"): adaptive icons whose background is
 * a subtle gradient on the LTD card surface and whose foreground is a crisp rounded line glyph
 * in the accent colour with a soft inner glow.
 */
public final class LoxySystemIcons {

    private static final String TAG = "LoxySystemIcons";

    /** Value of loxy_icon_pack that selects this set. */
    public static final String PACK_ID = "loxy";

    /** Glyph stroke on the 24 unit grid. */
    private static final float STROKE = 1.65f;
    /** Share of the adaptive layer covered by the 24 unit glyph box. */
    private static final float GLYPH_SCALE = 0.42f;

    private static final String SETTINGS =
            "M12 8.6a3.4 3.4 0 1 0 0 6.8a3.4 3.4 0 1 0 0-6.8z"
            + "M10.6 3.5h2.8l0.5 2.3l1.6 0.9l2.2-0.8l1.4 2.4l-1.7 1.6v1.8l1.7 1.6l-1.4 2.4"
            + "l-2.2-0.8l-1.6 0.9l-0.5 2.3h-2.8l-0.5-2.3l-1.6-0.9l-2.2 0.8l-1.4-2.4l1.7-1.6"
            + "v-1.8l-1.7-1.6l1.4-2.4l2.2 0.8l1.6-0.9z";
    private static final String PHONE =
            "M5 4.5C5 3.7 5.7 3 6.5 3h2.1c0.5 0 0.9 0.3 1 0.8l0.7 3.2c0.1 0.5-0.1 1-0.5 1.3"
            + "l-1.5 1.1c1.1 2.4 3.9 5.2 6.3 6.3l1.1-1.5c0.3-0.4 0.8-0.6 1.3-0.5l3.2 0.7"
            + "c0.5 0.1 0.8 0.5 0.8 1v2.1c0 0.8-0.7 1.5-1.5 1.5C11.5 19 5 12.5 5 4.5z";
    private static final String CAMERA =
            "M5.5 6.5h2.8l1.4-2h4.6l1.4 2h2.8c1.1 0 2 0.9 2 2v9c0 1.1-0.9 2-2 2h-13"
            + "c-1.1 0-2-0.9-2-2v-9c0-1.1 0.9-2 2-2z"
            + "M12 9.4a3.6 3.6 0 1 0 0 7.2a3.6 3.6 0 1 0 0-7.2z";
    private static final String MESSAGES =
            "M6.5 4h11c1.7 0 3 1.3 3 3v6c0 1.7-1.3 3-3 3H11.5L7.5 19.5V16h-1"
            + "c-1.7 0-3-1.3-3-3V7c0-1.7 1.3-3 3-3z"
            + "M7.8 8.6h8.4M7.8 11.6h5.4";
    private static final String CONTACTS =
            "M12 5a3.5 3.5 0 1 0 0 7a3.5 3.5 0 1 0 0-7z"
            + "M5 19.5c0-3.3 3.1-5.5 7-5.5s7 2.2 7 5.5";
    private static final String CLOCK =
            "M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 1 0 0-17z"
            + "M12 7.5V12l3.2 2";
    private static final String CALENDAR =
            "M6.5 5.5h11c1.4 0 2.5 1.1 2.5 2.5v9.5c0 1.4-1.1 2.5-2.5 2.5h-11"
            + "C5.1 20 4 18.9 4 17.5V8c0-1.4 1.1-2.5 2.5-2.5z"
            + "M4 10h16M8 3.5V7M16 3.5V7M8.5 13.5h2M13.5 13.5h2M8.5 16.5h2";
    private static final String FILES =
            "M3.5 7c0-1.1 0.9-2 2-2h4l2 2h7c1.1 0 2 0.9 2 2v8c0 1.1-0.9 2-2 2h-13"
            + "c-1.1 0-2-0.9-2-2z";
    private static final String GALLERY =
            "M6 4.5h12c1.4 0 2.5 1.1 2.5 2.5v10c0 1.4-1.1 2.5-2.5 2.5H6"
            + "c-1.4 0-2.5-1.1-2.5-2.5V7c0-1.4 1.1-2.5 2.5-2.5z"
            + "M6.5 16.5l3.5-4l2.5 2.5l2.5-3l3 4.5"
            + "M8.5 7a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3z";
    private static final String BROWSER =
            "M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 1 0 0-17z"
            + "M12 3.5c-2.3 2.3-3.6 5.3-3.6 8.5s1.3 6.2 3.6 8.5"
            + "M12 3.5c2.3 2.3 3.6 5.3 3.6 8.5s-1.3 6.2-3.6 8.5"
            + "M3.5 12h17M5 7.8h14M5 16.2h14";
    private static final String STORE =
            "M6.5 8h11c0.6 0 1 1 1 1l-0.8 9.2c-0.1 1-0.9 1.8-2 1.8H8.3"
            + "c-1 0-1.9-0.8-2-1.8L5.5 9c0-0.6 0.4-1 1-1z"
            + "M9 8V7c0-1.7 1.3-3 3-3s3 1.3 3 3v1";
    private static final String CALCULATOR =
            "M6 3.5h12c1.1 0 2 0.9 2 2v13c0 1.1-0.9 2-2 2H6c-1.1 0-2-0.9-2-2v-13c0-1.1 0.9-2 2-2z"
            + "M7.5 7h9v3h-9z"
            + "M8 13.5h1.5M11.25 13.5h1.5M14.5 13.5h1.5"
            + "M8 17h1.5M11.25 17h1.5M14.5 17h1.5";
    private static final String MUSIC =
            "M9 17.5V6.5l10-2v11"
            + "M6.5 15a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5z"
            + "M16.5 13a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5z";
    private static final String RECORDER =
            "M12 4a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V7a3 3 0 0 1 3-3z"
            + "M6 11v1a6 6 0 0 0 12 0v-1M12 18v3M8.5 21h7";
    private static final String SIM_TOOLKIT =
            "M7 3.5h6.5L18.5 8.5V19c0 1.1-0.9 2-2 2h-9c-1.1 0-2-0.9-2-2V5.5c0-1.1 0.9-2 2-2z"
            + "M8.5 11.5h7v6h-7zM12 11.5v6M8.5 14.5h7";
    private static final String EMAIL =
            "M4.5 6h15c1.1 0 2 0.9 2 2v8c0 1.1-0.9 2-2 2h-15c-1.1 0-2-0.9-2-2V8c0-1.1 0.9-2 2-2z"
            + "M3 7l9 6l9-6";
    private static final String SEARCH =
            "M10.5 4a6.5 6.5 0 1 0 0 13a6.5 6.5 0 1 0 0-13z"
            + "M15.2 15.2L20 20";
    private static final String DOWNLOADS =
            "M12 4v11M7.5 11L12 15.5L16.5 11"
            + "M5 19.5h14";
    private static final String DEV_TOOLS =
            "M8 8L4 12l4 4M16 8l4 4l-4 4M13.5 6l-3 12";

    private static final Map<String, String> GLYPHS = new HashMap<>();

    static {
        put(SETTINGS, "com.android.settings");
        put(PHONE, "com.android.dialer", "com.google.android.dialer");
        put(CAMERA, "com.android.camera2", "com.android.camera",
                "com.google.android.GoogleCamera");
        put(MESSAGES, "com.android.messaging", "com.google.android.apps.messaging");
        put(CONTACTS, "com.android.contacts", "com.google.android.contacts");
        put(CLOCK, "com.android.deskclock", "com.google.android.deskclock");
        put(CALENDAR, "com.android.calendar", "com.google.android.calendar",
                "com.loxy.calendar");
        put(FILES, "com.android.documentsui", "com.google.android.documentsui",
                "com.google.android.apps.nbu.files");
        put(GALLERY, "com.android.gallery3d", "com.google.android.apps.photos");
        put(BROWSER, "com.android.browser", "com.android.chrome", "org.chromium.chrome",
                "org.chromium.webview_shell");
        put(STORE, "com.android.vending");
        put(CALCULATOR, "com.android.calculator2", "com.google.android.calculator");
        put(MUSIC, "com.android.music", "com.google.android.music", "com.loxy.music");
        put(RECORDER, "com.android.soundrecorder");
        put(SIM_TOOLKIT, "com.android.stk");
        put(EMAIL, "com.android.email", "com.google.android.gm");
        put(SEARCH, "com.android.quicksearchbox", "com.google.android.googlequicksearchbox");
        put(DOWNLOADS, "com.android.providers.downloads.ui");
        put(DEV_TOOLS, "com.android.development", "com.android.terminal");
    }

    private static void put(String glyph, String... packages) {
        for (String p : packages) {
            GLYPHS.put(p, glyph);
        }
    }

    private LoxySystemIcons() { }

    /** Part of the icon theme code so cached icons follow accent / light-dark changes. */
    @NonNull
    public static String stateCode(@NonNull Context context) {
        return "v3-" + Integer.toHexString(LoxyDesign.accent(context))
                + "-" + LoxyDesign.theme(context);
    }

    /** The Loxy icon for {@code packageName}, or null when the set has none. */
    @Nullable
    public static Drawable getIcon(@NonNull Context context, @NonNull String packageName) {
        String data = GLYPHS.get(packageName);
        if (data == null) {
            return null;
        }
        try {
            Path glyph = PathParser.createPathFromPathData(data);
            if (glyph == null) {
                return null;
            }
            int accent = LoxyDesign.accent(context);
            int card = LoxyDesign.card(context);
            int topBg = LoxyDesign.tint(card, accent, 0.14f);
            Drawable background = new GradientBgDrawable(topBg, card);
            Drawable foreground = new GlyphDrawable(glyph, accent);
            Drawable monochrome = new GlyphDrawable(glyph, 0xFFFFFFFF);
            return new AdaptiveIconDrawable(background, foreground, monochrome);
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to build icon for " + packageName, e);
            return null;
        }
    }

    private static final class GradientBgDrawable extends Drawable {
        private final int mTop;
        private final int mBottom;
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        GradientBgDrawable(int top, int bottom) {
            mTop = top;
            mBottom = bottom;
        }

        @Override
        protected void onBoundsChange(@NonNull Rect b) {
            super.onBoundsChange(b);
            mPaint.setShader(new LinearGradient(
                    b.left, b.top, b.right, b.bottom, mTop, mBottom, Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            canvas.drawRect(getBounds(), mPaint);
        }

        @Override
        public void setAlpha(int alpha) {
            mPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
            mPaint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.OPAQUE;
        }
    }

    /** Draws a 24 unit line glyph centred in the adaptive layer. */
    private static final class GlyphDrawable extends Drawable {
        private final Path mGlyph;
        private final Path mScaled = new Path();
        private final Matrix mMatrix = new Matrix();
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        GlyphDrawable(Path glyph, int color) {
            mGlyph = glyph;
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeCap(Paint.Cap.ROUND);
            mPaint.setStrokeJoin(Paint.Join.ROUND);
            mPaint.setColor(color);
        }

        @Override
        protected void onBoundsChange(@NonNull Rect bounds) {
            super.onBoundsChange(bounds);
            float size = Math.min(bounds.width(), bounds.height()) * GLYPH_SCALE;
            float unit = size / 24f;
            mMatrix.setScale(unit, unit);
            mMatrix.postTranslate(bounds.exactCenterX() - size / 2f,
                    bounds.exactCenterY() - size / 2f);
            mGlyph.transform(mMatrix, mScaled);
            mPaint.setStrokeWidth(STROKE * unit);
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            canvas.drawPath(mScaled, mPaint);
        }

        @Override
        public void setAlpha(int alpha) {
            mPaint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
            mPaint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
