/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.LauncherSettings;
import com.android.launcher3.icons.BitmapInfo;
import com.android.launcher3.icons.FastBitmapDrawableDelegate.DelegateFactory;
import com.android.launcher3.icons.IconThemeController;
import com.android.launcher3.model.data.ItemInfo;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyGlassShader;
import com.loxy.common.LoxySpringValue;
import com.loxy.drawing.icon.LiveIconPainter;


/**
 * Loxy animated icons (loxy_icon_anim, default on):
 * <ul>
 *   <li>the clock apps' icon shows the time, the calendar apps' the day ({@link LoxyLiveIconFactory})</li>
 *   <li>a short spring bounce when an icon is tapped (LTD press 0.97, bouncy release)</li>
 * </ul>
 * The face is the icon's own drawable ({@link #live}), on the plate every other icon of the look has: it is the same
 * icon on the home screen, in the app list, in a folder, under the finger and in the opening app.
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
     * {@code bitmap} as {@code item} shows it: with the live face when the item has one, else as it is.
     * {@code themed}: the icon look is on for this icon.
     */
    @NonNull
    public static BitmapInfo live(@NonNull Context context, @NonNull ItemInfo item, @NonNull BitmapInfo bitmap,
            boolean themed, @Nullable IconThemeController theme) {
        int kind = bitmap.isLowRes() ? KIND_NONE : kindOf(item);
        if (kind == KIND_NONE) return bitmap;
        String pkg = item.getTargetPackage();
        DelegateFactory plate = null;
        if (themed && theme instanceof LoxyGlassIconThemeController glass) {
            try {
                plate = glass.livePlate(pkg, LiveIconPainter.Companion.own(kind == KIND_CLOCK,
                        LoxyIconStyle.isNight(context), 0).getPlate(), bitmap.icon.getWidth());
            } catch (RuntimeException | OutOfMemoryError e) {
                android.util.Log.w("LoxyLiveIcons", "No plate, the face brings its own", e);
            }
        }
        return LoxyLiveIconFactory.live(bitmap, context, kind, pkg, plate);
    }

    /** The colours of the live face in the icon look that is on ({@code plated}: the look draws the plate). */
    @NonNull
    static LiveIconPainter.Look look(@NonNull Context context, int kind, @Nullable String pkg, boolean plated,
            int clearInk) {
        int accent = LoxyDesign.accent(context);
        LiveIconPainter.Look own = LiveIconPainter.Companion.own(kind == KIND_CLOCK,
                LoxyIconStyle.isNight(context), accent);
        if (!plated) return own;
        LoxyIconStyle style = LoxyIconStyle.read(context.getContentResolver());
        LoxyIconStyle.Resolved r = style.resolve(context);
        LoxyGlassShader.Params p = r.style.params;
        if (p.isClearMode()) {
            // the glass shows through the hands
            return new LiveIconPainter.Look(0, clearInk, 0, LiveIconPainter.FLAT, 0);
        }
        if (p.flat()) {
            int[] c = pkg == null ? null : style.appColors(context).get(pkg);
            if (c != null) r = r.withColors(c[0], c[1]);
            int detail = Color.alpha(r.detail) != 0 ? r.detail | 0xFF000000 : 0;
            return new LiveIconPainter.Look(r.bg | 0xFF000000, r.glyph | 0xFF000000, detail,
                    LiveIconPainter.FLAT, detail);
        }
        if (LoxyGlassShader.MODE_DARK.equals(p.mode)) {
            return new LiveIconPainter.Look(r.bg | 0xFF000000, 0xFFF6F6F8, accent, LiveIconPainter.OWN, 0);
        }
        return own;
    }

    private static volatile int sGeneration;
    private static volatile long sTouchedAt;

    /** Changes when the live faces have to read their colours again. */
    static int generation() {
        return sGeneration;
    }

    private static int sDotGeneration = -1;
    private static int sDot;

    /** Item 366: the notification dot in the light end of the icons' shades; {@code own} in every other look. */
    public static int dotColor(@NonNull Context context, int own) {
        if (sDotGeneration != sGeneration) {
            sDotGeneration = sGeneration;
            LoxyIconStyle style = LoxyIconStyle.read(context.getContentResolver());
            sDot = LoxyGlassShader.MODE_TONES.equals(style.mode()) ? style.resolve(context).glyph : 0;
        }
        return sDot != 0 ? sDot : own;
    }

    /** When an icon was last touched (uptime): the second hand springs for a while after that. */
    static long touchedAt() {
        return sTouchedAt;
    }

    /** The icon look, the accent or the wallpaper's colours changed. */
    public static void invalidateColors() {
        sGeneration++;
    }

    // ------------------------------------------------------------------------------ tap bounce

    /** Windows in flight over the home screen (one may start before the last has ended), and when the last one started. */
    private static volatile int sFlights;
    private static volatile long sFlightAt;

    /** No flight is longer; if an end ever gets lost, the clock runs again. */
    private static final long LONGEST_FLIGHT_MS = 4000L;

    /** While a window opens or closes, the home screen behind it is one picture: nothing on it moves by itself. */
    public static void setStill(boolean still) {
        sFlights = Math.max(0, sFlights + (still ? 1 : -1));
        if (still) sFlightAt = android.os.SystemClock.uptimeMillis();
    }

    static boolean isStill() {
        return sFlights > 0 && android.os.SystemClock.uptimeMillis() - sFlightAt < LONGEST_FLIGHT_MS;
    }

    /** Per view tap feedback; create one per icon view. */
    public static final class TapBounce {
        @Nullable private LoxySpringValue mSpring;
        private final Rect mTmp = new Rect();
        /** As large as the icon is when no finger is on it: more than 1 while its menu is open. */
        private float mRest = 1f;

        /** 338: the icon is held up at [scale] (its menu is open), or goes back to its size. */
        public void hold(@NonNull View view, @NonNull java.util.function.Consumer<Rect> iconBounds, float scale) {
            if (mRest == scale) return;
            mRest = scale;
            pivot(view, iconBounds);
            spring(view).setSpring(scale > 1f ? LoxyLauncherStyle.LIFT_SPRING : LoxyLauncherStyle.RELEASE_SPRING);
            spring(view).animateTo(scale);
        }

        private void pivot(View view, java.util.function.Consumer<Rect> iconBounds) {
            iconBounds.accept(mTmp);
            if (!mTmp.isEmpty()) {
                view.setPivotX(mTmp.exactCenterX());
                view.setPivotY(mTmp.exactCenterY());
            }
        }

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
                    sTouchedAt = android.os.SystemClock.uptimeMillis();
                    pivot(view, iconBounds);
                    spring(view).setSpring(LoxyLauncherStyle.PRESS_SPRING);
                    spring(view).animateTo(ICON_PRESS_SCALE);
                    break;
                case MotionEvent.ACTION_UP:
                    spring(view).setSpring(TAP_RELEASE_SPRING);
                    spring(view).animateTo(mRest);
                    break;
                case MotionEvent.ACTION_CANCEL:
                    spring(view).setSpring(LoxyLauncherStyle.RELEASE_SPRING);
                    spring(view).animateTo(mRest);
                    break;
                default:
                    break;
            }
        }

        /** Puts the view back to rest (recycled / detached views). */
        public void reset(@NonNull View view) {
            mRest = 1f;
            if (mSpring != null) {
                mSpring.snapTo(1f);
            }
        }

        private LoxySpringValue spring(View view) {
            if (mSpring == null) {
                mSpring = new LoxySpringValue(1f, LoxyLauncherStyle.PRESS_SPRING,
                        (value, velocity, settled) -> {
                            // the tapped icon is inside the window that flies; its spring must not redraw the page behind
                            float s = isStill() ? 1f : value;
                            view.setScaleX(s);
                            view.setScaleY(s);
                        });
            }
            return mSpring;
        }
    }
}
