/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.LauncherSettings;
import com.android.launcher3.model.data.ItemInfo;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySquircle;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/**
 * Loxy animated icons (loxy_icon_anim, default on):
 * <ul>
 *   <li>live clock face for the clock apps (hands move, second hand ticks every second)</li>
 *   <li>live date (weekday + day of month) for the calendar apps</li>
 *   <li>a short spring bounce when an icon is tapped (LTD press 0.97, bouncy release)</li>
 * </ul>
 * The face is drawn by the icon view itself over its icon bounds (LTD squircle, card colour,
 * accent details), so no icon cache entry changes.
 */
public final class LoxyLiveIcons {

    public static final int KIND_NONE = 0;
    public static final int KIND_CLOCK = 1;
    public static final int KIND_CALENDAR = 2;

    private static final String[] CLOCK_PACKAGES = {
            "com.android.deskclock", "com.google.android.deskclock",
    };
    private static final String[] CALENDAR_PACKAGES = {
            "com.android.calendar", "com.google.android.calendar", "com.loxy.calendar",
    };

    /** Bouncy release of the tap feedback {stiffness, dampingRatio}. */
    private static final float[] TAP_RELEASE_SPRING = {700f, 0.5f};

    private static final Paint sFace = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint sLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint sText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path sPath = new Path();
    private static final RectF sRect = new RectF();

    private LoxyLiveIcons() { }

    /** Which live face (if any) the item gets. */
    public static int kindOf(@Nullable Object tag) {
        if (!(tag instanceof ItemInfo info)
                || info.itemType != LauncherSettings.Favorites.ITEM_TYPE_APPLICATION
                || !LoxyLauncherSettings.isIconAnimEnabledOrDefault()) {
            return KIND_NONE;
        }
        String pkg = info.getTargetPackage();
        if (pkg == null) {
            return KIND_NONE;
        }
        for (String p : CLOCK_PACKAGES) {
            if (p.equals(pkg)) {
                return KIND_CLOCK;
            }
        }
        for (String p : CALENDAR_PACKAGES) {
            if (p.equals(pkg)) {
                return KIND_CALENDAR;
            }
        }
        return KIND_NONE;
    }

    /**
     * Draws the live face over {@code iconBounds} (visible icon area) and schedules the next
     * redraw of {@code view}.
     */
    public static void draw(@NonNull View view, @NonNull Canvas canvas, int kind,
            @NonNull Rect iconBounds) {
        if (kind == KIND_NONE || iconBounds.isEmpty()) {
            return;
        }
        Context ctx = view.getContext();
        float size = iconBounds.width();
        sRect.set(iconBounds);
        sPath.reset();
        LoxySquircle.addRect(sPath, sRect, size * LoxyLauncherStyle.ICON_RADIUS_RATIO,
                LoxySquircle.N_ICON);
        sFace.setStyle(Paint.Style.FILL);
        sFace.setColor(LoxyDesign.card(ctx));
        canvas.drawPath(sPath, sFace);

        Calendar now = Calendar.getInstance();
        if (kind == KIND_CLOCK) {
            drawClock(canvas, ctx, now, size);
            // Tick on the next whole second.
            long delay = 1000L - (System.currentTimeMillis() % 1000L);
            view.postInvalidateDelayed(Math.max(16L, delay));
        } else {
            drawCalendar(canvas, ctx, now, size);
            // Re-check the date at the next minute.
            long delay = 60_000L - (System.currentTimeMillis() % 60_000L);
            view.postInvalidateDelayed(Math.max(1000L, delay));
        }
    }

    private static void drawClock(Canvas canvas, Context ctx, Calendar now, float size) {
        float cx = sRect.centerX();
        float cy = sRect.centerY();
        float r = size * 0.36f;
        sLine.setStyle(Paint.Style.STROKE);
        sLine.setStrokeCap(Paint.Cap.ROUND);

        // 12 ticks, LTD line weight.
        sLine.setColor(LoxyDesign.textTertiary(ctx));
        sLine.setStrokeWidth(Math.max(1f, size * 0.022f));
        for (int i = 0; i < 12; i++) {
            double a = Math.toRadians(i * 30);
            float in = i % 3 == 0 ? r * 0.80f : r * 0.88f;
            canvas.drawLine(cx + (float) Math.sin(a) * in, cy - (float) Math.cos(a) * in,
                    cx + (float) Math.sin(a) * r, cy - (float) Math.cos(a) * r, sLine);
        }

        int h = now.get(Calendar.HOUR);
        int m = now.get(Calendar.MINUTE);
        int s = now.get(Calendar.SECOND);
        float hourAngle = (h + m / 60f) * 30f;
        float minuteAngle = (m + s / 60f) * 6f;
        float secondAngle = s * 6f;

        sLine.setColor(LoxyDesign.textPrimary(ctx));
        sLine.setStrokeWidth(size * 0.05f);
        hand(canvas, cx, cy, hourAngle, r * 0.52f);
        sLine.setStrokeWidth(size * 0.035f);
        hand(canvas, cx, cy, minuteAngle, r * 0.78f);

        int accent = LoxyDesign.accent(ctx);
        sLine.setColor(accent);
        sLine.setStrokeWidth(Math.max(1f, size * 0.018f));
        hand(canvas, cx, cy, secondAngle, r * 0.86f);
        sFace.setColor(accent);
        canvas.drawCircle(cx, cy, size * 0.035f, sFace);
    }

    private static void hand(Canvas canvas, float cx, float cy, float degrees, float length) {
        double a = Math.toRadians(degrees);
        canvas.drawLine(cx, cy, cx + (float) Math.sin(a) * length,
                cy - (float) Math.cos(a) * length, sLine);
    }

    private static void drawCalendar(Canvas canvas, Context ctx, Calendar now, float size) {
        float cx = sRect.centerX();
        sText.setTextAlign(Paint.Align.CENTER);

        String weekday = new SimpleDateFormat("EEE", Locale.getDefault())
                .format(now.getTime()).toUpperCase(Locale.getDefault());
        sText.setColor(LoxyDesign.accent(ctx));
        sText.setTypeface(Typeface.create(Typeface.create(LoxyDesign.FONT_FAMILY,
                Typeface.NORMAL), LoxyDesign.WEIGHT_TITLE, false));
        sText.setTextSize(size * 0.16f);
        canvas.drawText(weekday, cx, sRect.top + size * 0.30f, sText);

        sText.setColor(LoxyDesign.textPrimary(ctx));
        sText.setTypeface(Typeface.create(Typeface.create(LoxyDesign.FONT_FAMILY,
                Typeface.NORMAL), LoxyDesign.WEIGHT_LARGE_TITLE, false));
        sText.setTextSize(size * 0.44f);
        canvas.drawText(Integer.toString(now.get(Calendar.DAY_OF_MONTH)), cx,
                sRect.top + size * 0.76f, sText);
    }

    // ------------------------------------------------------------------------------ tap bounce

    /** Per view tap feedback; create one per icon view. */
    public static final class TapBounce {
        @Nullable private LoxySpringValue mSpring;
        private final Rect mTmp = new Rect();

        /**
         * Feeds a touch event of {@code view}; {@code iconBounds} provider fills the pivot.
         * Never consumes the event.
         */
        public void onTouch(@NonNull View view, @NonNull MotionEvent ev,
                @NonNull java.util.function.Consumer<Rect> iconBounds) {
            if (!LoxyLauncherSettings.isIconAnimEnabledOrDefault()) {
                return;
            }
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    iconBounds.accept(mTmp);
                    if (!mTmp.isEmpty()) {
                        view.setPivotX(mTmp.exactCenterX());
                        view.setPivotY(mTmp.exactCenterY());
                    }
                    spring(view).setSpring(LoxyLauncherStyle.PRESS_SPRING);
                    spring(view).animateTo(LoxyLauncherStyle.PRESS_SCALE);
                    break;
                case MotionEvent.ACTION_UP:
                    spring(view).setSpring(TAP_RELEASE_SPRING);
                    spring(view).animateTo(1f);
                    break;
                case MotionEvent.ACTION_CANCEL:
                    spring(view).setSpring(LoxyLauncherStyle.RELEASE_SPRING);
                    spring(view).animateTo(1f);
                    break;
                default:
                    break;
            }
        }

        /** Puts the view back to rest (recycled / detached views). */
        public void reset(@NonNull View view) {
            if (mSpring != null) {
                mSpring.snapTo(1f);
            }
        }

        private LoxySpringValue spring(View view) {
            if (mSpring == null) {
                mSpring = new LoxySpringValue(1f, LoxyLauncherStyle.PRESS_SPRING,
                        (value, velocity, settled) -> {
                            view.setScaleX(value);
                            view.setScaleY(value);
                        });
            }
            return mSpring;
        }
    }
}
