/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.PathParser;

import com.android.launcher3.R;
import com.android.launcher3.shapes.ShapesProvider;
import com.android.launcher3.widget.LauncherAppWidgetHostView;
import com.loxy.common.LoxyDesign;

/**
 * Widget shapes (LOXY_YAPILACAKLAR_1111.md item 109, user 13 Nov: "widget destekliyosa widgetin
 * şekli değiştirme ekleyelim material 3 şekilleri olsun").
 *
 * A widget that supports the system's rounded corners (it has the background view the launcher
 * clips) can take a Material 3 shape instead: the shapes of the launcher's icon shape library
 * ({@link ShapesProvider}: circle, square, 4 and 7 sided cookies, arch) on a square widget, the
 * pill and the arch on a wide or tall one. The shape is stored per widget id and replaces the
 * rounded rectangle the launcher clips the widget to; a shape that does not suit the widget's
 * current size (it was resized) falls back to the rounded rectangle.
 *
 * Item 391 (24 Dec, "widgetlerin şekli de ayarlansın"): Loxy UI has one shape for all widgets ({@link
 * LoxyLauncherSettings#getWidgetShape}); the one picked on a widget itself goes before it.
 */
public final class LoxyWidgetShape {
    private LoxyWidgetShape() {}

    private static final String TAG = "LoxyWidgetShape";
    private static final String PREFS = "loxy_widget_shapes";

    public static final String DEFAULT = "";
    public static final String PILL = "pill";
    /** Shapes for all widgets only: the system's corner, and a much rounder one. */
    public static final String LOXY = "loxy";
    public static final String ROUND = "round";
    /** The corner of {@link #ROUND}, as a share of the widget's short side. */
    private static final float ROUND_SHARE = 0.4f;

    /** Shapes for a square (aspect 0.8 .. 1.25) widget, in the picker's order. */
    private static final String[] SQUARE_SHAPES = {
        ShapesProvider.CIRCLE_KEY, ShapesProvider.SQUARE_KEY,
        ShapesProvider.FOUR_SIDED_COOKIE_KEY, ShapesProvider.SEVEN_SIDED_COOKIE_KEY,
        ShapesProvider.ARCH_KEY, PILL,
    };
    /** Shapes that keep their look stretched over a wide or tall widget. */
    private static final String[] LONG_SHAPES = {PILL, ShapesProvider.ARCH_KEY};

    private static SharedPreferences prefs(Context context) {
        Context app = context.getApplicationContext();
        return (app != null ? app : context).getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @NonNull
    public static String get(@NonNull Context context, int appWidgetId) {
        return prefs(context).getString(String.valueOf(appWidgetId), DEFAULT);
    }

    public static void set(@NonNull Context context, int appWidgetId, @NonNull String shape) {
        SharedPreferences.Editor e = prefs(context).edit();
        if (DEFAULT.equals(shape)) {
            e.remove(String.valueOf(appWidgetId));
        } else {
            e.putString(String.valueOf(appWidgetId), shape);
        }
        e.apply();
    }

    private static boolean isSquare(float w, float h) {
        if (w <= 0 || h <= 0) return false;
        float a = w / h;
        return a >= 0.8f && a <= 1.25f;
    }

    /** The shapes offered for a widget of this size. */
    @NonNull
    static String[] shapesFor(float w, float h) {
        return isSquare(w, h) ? SQUARE_SHAPES : LONG_SHAPES;
    }

    private static boolean contains(String[] keys, String key) {
        for (String k : keys) {
            if (k.equals(key)) return true;
        }
        return false;
    }

    @Nullable
    private static String pathData(@NonNull String shape) {
        switch (shape) {
            case ShapesProvider.CIRCLE_KEY: return ShapesProvider.CIRCLE_PATH;
            case ShapesProvider.SQUARE_KEY: return ShapesProvider.SQUARE_PATH;
            case ShapesProvider.FOUR_SIDED_COOKIE_KEY: return ShapesProvider.FOUR_SIDED_COOKIE_PATH;
            case ShapesProvider.SEVEN_SIDED_COOKIE_KEY:
                return ShapesProvider.SEVEN_SIDED_COOKIE_PATH;
            case ShapesProvider.ARCH_KEY: return ShapesProvider.ARCH_PATH;
            default: return null;
        }
    }

    /** {@code shape} filling {@code box}, or null when it cannot be built. */
    @Nullable
    static Path shapePath(@NonNull String shape, @NonNull RectF box) {
        if (PILL.equals(shape)) {
            Path p = new Path();
            float r = Math.min(box.width(), box.height()) / 2f;
            p.addRoundRect(box, r, r, Path.Direction.CW); // parca: seçilen kapsül şekli
            return p;
        }
        String data = pathData(shape);
        if (data == null) return null;
        try {
            Path p = PathParser.createPathFromPathData(data);
            Matrix m = new Matrix();
            // The library's shapes are drawn in a 100 x 100 box.
            m.setScale(box.width() / 100f, box.height() / 100f);
            m.postTranslate(box.left, box.top);
            p.transform(m);
            return p;
        } catch (RuntimeException e) {
            Log.w(TAG, "Shape " + shape + " could not be parsed", e);
            return null;
        }
    }

    /**
     * The outline the launcher clips widget {@code appWidgetId} to inside {@code rect} (the
     * widget's rounded corner rectangle), or null for the default rounded rectangle.
     */
    @Nullable
    public static Path outline(@NonNull Context context, int appWidgetId, @NonNull Rect rect) {
        if (rect.isEmpty()) return null;
        String own = appWidgetId > 0 ? get(context, appWidgetId) : DEFAULT;
        String shape = DEFAULT.equals(own) ? LoxyLauncherSettings.get(context).getWidgetShape() : own;
        if (!contains(shapesFor(rect.width(), rect.height()), shape)) return null;
        return shapePath(shape, new RectF(rect));
    }

    /** The corner of a widget that has no {@link #outline}: {@code usual}, or the rounder one of Loxy UI. */
    public static float corner(@NonNull Context context, int appWidgetId, @NonNull Rect rect, float usual) {
        if (appWidgetId > 0 && !DEFAULT.equals(get(context, appWidgetId))) return usual;
        if (!ROUND.equals(LoxyLauncherSettings.get(context).getWidgetShape())) return usual;
        return Math.max(usual, Math.min(rect.width(), rect.height()) * ROUND_SHARE);
    }

    /**
     * Turns the widget frame's button bar into the shape picker: "Varsayılan" and one button per
     * shape that suits the widget; a tap applies the shape at once (the frame stays open so the
     * widget shows it), {@code back} restores the bar.
     */
    static void showPicker(@NonNull LinearLayout bar, @NonNull LauncherAppWidgetHostView host,
            @NonNull Runnable back) {
        Context ctx = bar.getContext();
        bar.removeAllViews();
        String current = get(ctx, host.getAppWidgetId());
        int size = LoxyDesign.dpi(ctx, 36f);
        int margin = LoxyDesign.dpi(ctx, 4f);
        bar.addView(LoxyWidgetStacks.makePill(ctx, R.string.loxy_widget_shape_default,
                DEFAULT.equals(current), v -> pick(bar, host, DEFAULT, back)));
        for (String shape : shapesFor(host.getWidth(), host.getHeight())) {
            boolean on = shape.equals(current);
            ImageView b = new ImageView(ctx);
            b.setImageDrawable(new ShapeIcon(shape,
                    on ? LoxyDesign.accent(ctx) : LoxyDesign.card(ctx)));
            b.setContentDescription(shape);
            b.setOnClickListener(v -> pick(bar, host, shape, back));
            LoxyPress.attach(b);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMarginStart(margin);
            lp.setMarginEnd(margin);
            bar.addView(b, lp);
        }
        bar.addView(LoxyWidgetStacks.makePill(ctx, R.string.loxy_widget_shape_done, false,
                v -> back.run()));
    }

    private static void pick(LinearLayout bar, LauncherAppWidgetHostView host, String shape,
            Runnable back) {
        set(bar.getContext(), host.getAppWidgetId(), shape);
        host.loxyRefreshShape();
        // Redraw the picker with the new selection.
        showPicker(bar, host, back);
    }

    /** A shape button: the shape filled with the card (or, chosen, the accent) colour. */
    private static final class ShapeIcon extends Drawable {
        private final String mShape;
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mBox = new RectF();

        ShapeIcon(String shape, int color) {
            mShape = shape;
            mPaint.setColor(color);
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect b = getBounds();
            float side = Math.min(b.width(), b.height());
            if (PILL.equals(mShape)) {
                // A pill reads as one when it is wider than tall.
                mBox.set(b.exactCenterX() - side / 2f, b.exactCenterY() - side * 0.3f,
                        b.exactCenterX() + side / 2f, b.exactCenterY() + side * 0.3f);
            } else {
                mBox.set(b.exactCenterX() - side / 2f, b.exactCenterY() - side / 2f,
                        b.exactCenterX() + side / 2f, b.exactCenterY() + side / 2f);
            }
            Path p = shapePath(mShape, mBox);
            if (p != null) canvas.drawPath(p, mPaint);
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
            return PixelFormat.TRANSLUCENT;
        }
    }
}
