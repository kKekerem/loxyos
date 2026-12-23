/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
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

    /** An icon is small: what a large button does (0.97) would not be seen on it. */
    private static final float ICON_PRESS_SCALE = 0.90f;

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
        String pkg = view.getTag() instanceof ItemInfo info ? info.getTargetPackage() : null;
        Colors c = colors(ctx, pkg);
        // The system icon shape, like every other icon (user, 11 Nov: the live icons did not
        // follow the one / two / three colour modes).
        Path mask = iconMask(Math.round(size));
        if (mask != null) {
            sPath.set(mask);
            sPath.offset(sRect.left, sRect.top);
        } else {
            LoxySquircle.addRect(sPath, sRect, size * LoxyLauncherStyle.ICON_RADIUS_RATIO,
                    LoxySquircle.N_ICON);
        }
        sFace.setStyle(Paint.Style.FILL);
        sFace.setColor(c.face);
        canvas.drawPath(sPath, sFace);

        Calendar now = Calendar.getInstance();
        if (kind == KIND_CLOCK) {
            drawClock(canvas, c, now, size);
            // Tick on the next whole second.
            long delay = 1000L - (System.currentTimeMillis() % 1000L);
            view.postInvalidateDelayed(Math.max(16L, delay));
        } else {
            drawCalendar(canvas, c, now, size);
            // Re-check the date at the next minute.
            long delay = 60_000L - (System.currentTimeMillis() % 60_000L);
            view.postInvalidateDelayed(Math.max(1000L, delay));
        }
    }

    /** Colours of a live face: plate, ink (hands, day), ticks, detail (second hand, weekday). */
    private static final class Colors {
        final int face;
        final int ink;
        final int ticks;
        final int detail;

        Colors(int face, int ink, int ticks, int detail) {
            this.face = face;
            this.ink = ink;
            this.ticks = ticks;
            this.detail = detail;
        }
    }

    /**
     * The icon mode's colours (tinted / duo / trio / pixel, with the app's own colours from the
     * İkon Stüdyosu); the Loxy card colours in the other modes.
     */
    private static Colors colors(Context ctx, @Nullable String pkg) {
        // Item 66 (16 Dec): the clock face redraws every second; reading the icon style (a dozen settings and the
        // app colour JSON) and resolving the wallpaper colours on every tick of every clock icon was steady work
        // on the home screen. The colours are cached per package until the icon theme changes
        // (invalidateColors, from ThemeManager), light / dark flips, or a minute passes (wallpaper colours).
        int night = ctx.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        long now = android.os.SystemClock.uptimeMillis();
        if (night != sColorsNight || now - sColorsStamp > COLORS_TTL_MS) {
            sColors.clear();
            sColorsNight = night;
            sColorsStamp = now;
        }
        String key = pkg != null ? pkg : "";
        Colors cached = sColors.get(key);
        if (cached != null) {
            return cached;
        }
        Colors made = computeColors(ctx, pkg);
        sColors.put(key, made);
        return made;
    }

    /** Drops the cached live-face colours (icon mode, accent, theme or wallpaper colours changed). */
    public static void invalidateColors() {
        sColors.clear();
    }

    private static final long COLORS_TTL_MS = 60_000L;
    private static final java.util.HashMap<String, Colors> sColors = new java.util.HashMap<>(); // main thread
    private static int sColorsNight = -1;
    private static long sColorsStamp;

    private static Colors computeColors(Context ctx, @Nullable String pkg) {
        LoxyIconStyle style = LoxyIconStyle.read(ctx.getContentResolver());
        if (style.params.flat()) {
            LoxyIconStyle.Resolved r = style.resolve(ctx);
            if (pkg != null) {
                int[] own = style.appColors(ctx).get(pkg);
                if (own != null) r = r.withColors(own[0], own[1]);
            }
            int ink = r.glyph | 0xFF000000;
            int detail = Color.alpha(r.detail) != 0 ? r.detail | 0xFF000000 : ink;
            return new Colors(r.bg | 0xFF000000, ink, (ink & 0x00FFFFFF) | 0x99000000, detail);
        }
        return new Colors(LoxyDesign.card(ctx), LoxyDesign.textPrimary(ctx),
                LoxyDesign.textTertiary(ctx), LoxyDesign.accent(ctx));
    }

    private static int sMaskSize;
    @Nullable private static Path sMask;

    /** The system icon mask (shape overlay) at {@code size}, cached. */
    @Nullable
    private static Path iconMask(int size) {
        if (size <= 0) return null;
        if (sMask == null || sMaskSize != size) {
            try {
                android.graphics.drawable.AdaptiveIconDrawable d =
                        new android.graphics.drawable.AdaptiveIconDrawable(
                                new android.graphics.drawable.ColorDrawable(Color.BLACK), null);
                d.setBounds(0, 0, size, size);
                sMask = new Path(d.getIconMask());
                sMaskSize = size;
            } catch (RuntimeException e) {
                return null;
            }
        }
        return sMask;
    }

    private static void drawClock(Canvas canvas, Colors c, Calendar now, float size) {
        float cx = sRect.centerX();
        float cy = sRect.centerY();
        float r = size * 0.36f;
        sLine.setStyle(Paint.Style.STROKE);
        sLine.setStrokeCap(Paint.Cap.ROUND);

        // 12 ticks, LTD line weight.
        sLine.setColor(c.ticks);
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

        sLine.setColor(c.ink);
        sLine.setStrokeWidth(size * 0.05f);
        hand(canvas, cx, cy, hourAngle, r * 0.52f);
        sLine.setStrokeWidth(size * 0.035f);
        hand(canvas, cx, cy, minuteAngle, r * 0.78f);

        int accent = c.detail;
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

    private static void drawCalendar(Canvas canvas, Colors c, Calendar now, float size) {
        float cx = sRect.centerX();
        sText.setTextAlign(Paint.Align.CENTER);

        String weekday = new SimpleDateFormat("EEE", Locale.getDefault())
                .format(now.getTime()).toUpperCase(Locale.getDefault());
        sText.setColor(c.detail);
        sText.setTypeface(Typeface.create(Typeface.create(LoxyDesign.FONT_FAMILY,
                Typeface.NORMAL), LoxyDesign.WEIGHT_TITLE, false));
        sText.setTextSize(size * 0.16f);
        canvas.drawText(weekday, cx, sRect.top + size * 0.30f, sText);

        sText.setColor(c.ink);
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
                    spring(view).animateTo(ICON_PRESS_SCALE);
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
