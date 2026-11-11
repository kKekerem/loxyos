/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import static com.android.launcher3.LauncherSettings.Favorites.CONTAINER_DESKTOP;
import static com.android.launcher3.LauncherSettings.Favorites.ITEM_TYPE_APPLICATION;
import static com.android.launcher3.LauncherSettings.Favorites.ITEM_TYPE_DEEP_SHORTCUT;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;

import androidx.annotation.Nullable;

import com.android.launcher3.AbstractFloatingView;
import com.android.launcher3.BubbleTextView;
import com.android.launcher3.Launcher;
import com.android.launcher3.R;
import com.android.launcher3.deviceprofile.WorkspaceProfile;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.popup.SystemShortcut;
import com.android.launcher3.views.ActivityContext;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySprings;
import com.loxy.common.LoxySquircleDrawable;

/**
 * Resizable app icons on the home screen pages (user requests 10-11 Nov): long press an app,
 * "Boyutlandır" puts dot handles around it like a widget ({@link LoxyIconResizeFrame}).
 * <ul>
 *   <li>1x1: the normal icon;</li>
 *   <li>2x1 .. 4x1: a wide tile, the icon on the left and the app name beside it on a squircle
 *       plate;</li>
 *   <li>2 rows high: a large icon with its name below.</li>
 * </ul>
 * The dock and folders always show the normal icon: the span is reset on the way into the dock,
 * folders ignore it and the loader keeps it only on the home screen pages.
 */
public final class LoxyWideIcons {
    private LoxyWideIcons() {}

    public static final int WIDE_SPAN = 2;
    public static final int MAX_SPAN_X = 4;
    public static final int MAX_SPAN_Y = 2;

    private static final int MODE_NORMAL = 0;
    private static final int MODE_WIDE = 1;
    private static final int MODE_LARGE = 2;

    /** Plate behind a wide icon: a dark veil the white label reads on, over any wallpaper. */
    private static final int PLATE_COLOR = 0x47000000;
    private static final float PLATE_INSET_DP = 4f;
    private static final float PLATE_RADIUS_DP = 22f;
    private static final float PADDING_DP = 14f;
    private static final float ICON_GAP_DP = 10f;
    /** Large icon: share of the free cell area its side takes. */
    private static final float LARGE_ICON_SHARE = 0.72f;
    /** Share of the tile height the icon of a wide (one row) tile takes. */
    private static final float WIDE_ICON_SHARE = 0.86f;
    /** Size change pop: starts a little small and springs to full size with an overshoot. */
    private static final float POP_FROM = 0.88f;

    public static boolean isAppItem(@Nullable ItemInfo info) {
        return info != null && (info.itemType == ITEM_TYPE_APPLICATION
                || info.itemType == ITEM_TYPE_DEEP_SHORTCUT);
    }

    /** True for an app icon on a home screen page that spans more than one cell. */
    public static boolean isResized(@Nullable ItemInfo info) {
        return isAppItem(info) && info.container == CONTAINER_DESKTOP
                && (info.spanX > 1 || info.spanY > 1);
    }

    private static int modeOf(@Nullable ItemInfo info) {
        if (!isResized(info)) return MODE_NORMAL;
        return info.spanY >= 2 ? MODE_LARGE : MODE_WIDE;
    }

    /** The horizontal span an app item loads with: more than one only on home screen pages. */
    public static int loadedSpanX(int container, int storedSpanX) {
        return container == CONTAINER_DESKTOP
                ? Math.max(1, Math.min(MAX_SPAN_X, storedSpanX)) : 1;
    }

    /** The vertical span an app item loads with. */
    public static int loadedSpanY(int container, int storedSpanY) {
        return container == CONTAINER_DESKTOP
                ? Math.max(1, Math.min(MAX_SPAN_Y, storedSpanY)) : 1;
    }

    /** Applies the look of the item's size (normal, wide tile, large icon) to its view. */
    public static void refresh(View v) {
        if (!(v instanceof BubbleTextView b) || !(v.getTag() instanceof ItemInfo info)
                || !isAppItem(info)) {
            return;
        }
        int mode = modeOf(info);
        Object tag = b.getTag(R.id.loxy_wide_state);
        Saved saved = tag instanceof Saved s ? s : null;
        if (saved != null && saved.mode == mode && saved.spanX == info.spanX
                && saved.spanY == info.spanY) {
            return;
        }
        // Back to the normal look first, then apply the new one.
        if (saved != null) {
            saved.restore(b);
            b.setTag(R.id.loxy_wide_state, null);
        }
        if (mode == MODE_NORMAL) return;
        Saved state = new Saved(b, mode, info.spanX, info.spanY);
        b.setTag(R.id.loxy_wide_state, state);
        float d = b.getResources().getDisplayMetrics().density;
        if (mode == MODE_WIDE) {
            int pad = Math.round(PADDING_DP * d);
            b.setLayoutHorizontal(true);
            b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            b.setPadding(pad, 0, pad, 0);
            b.setCompoundDrawablePadding(Math.round(ICON_GAP_DP * d));
            b.setEllipsize(TextUtils.TruncateAt.END);
            b.setTextSize(TypedValue.COMPLEX_UNIT_PX, b.getTextSize() * 1.08f);
            int inset = Math.round(PLATE_INSET_DP * d);
            Drawable plate = new LoxySquircleDrawable(PLATE_COLOR, PLATE_RADIUS_DP * d);
            b.setBackground(new InsetDrawable(plate, inset));
            // User, 11 Nov: the logo grows with the tile too, not only the label.
            int size = wideIconSize(b, info);
            if (size > 0) b.loxySetIconSize(size);
        } else {
            // Large: the same icon drawn bigger, centred above its name. The size is kept by
            // BubbleTextView itself, so later icon updates no longer shrink it back.
            int size = largeIconSize(b, info);
            if (size > 0) {
                b.loxySetIconSize(size);
                b.setGravity(Gravity.CENTER);
            }
        }
    }

    /** Icon of a one row wide tile: as tall as the tile allows, left of the name. */
    private static int wideIconSize(BubbleTextView b, ItemInfo info) {
        try {
            WorkspaceProfile wp = ActivityContext.lookupContext(b.getContext())
                    .getDeviceProfile().getWorkspaceProfile();
            float d = b.getResources().getDisplayMetrics().density;
            int h = wp.getCellHeightPx() - Math.round(2 * (PLATE_INSET_DP + 6f) * d);
            int w = info.spanX * wp.getCellWidthPx() / 2;
            return Math.max(b.getIconSize(), Math.round(Math.min(h, w) * WIDE_ICON_SHARE));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static int largeIconSize(BubbleTextView b, ItemInfo info) {
        try {
            WorkspaceProfile wp = ActivityContext.lookupContext(b.getContext())
                    .getDeviceProfile().getWorkspaceProfile();
            int w = info.spanX * wp.getCellWidthPx()
                    + (info.spanX - 1) * wp.getCellLayoutBorderSpacePx().x;
            int h = info.spanY * wp.getCellHeightPx()
                    + (info.spanY - 1) * wp.getCellLayoutBorderSpacePx().y;
            float label = b.getTextSize() * 1.6f + b.getCompoundDrawablePadding();
            return Math.round(Math.min(w, h - label) * LARGE_ICON_SHARE);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /**
     * An icon dropped into the dock becomes a normal 1x1 icon there. Returns true when
     * {@code info} was resized.
     */
    public static boolean narrowForDock(View cell, ItemInfo info) {
        if (!isAppItem(info) || (info.spanX <= 1 && info.spanY <= 1)) return false;
        info.spanX = 1;
        info.spanY = 1;
        if (cell != null && cell.getTag() instanceof ItemInfo tagged && tagged != info) {
            tagged.spanX = 1;
            tagged.spanY = 1;
        }
        return true;
    }

    /** The "Boyutlandır" long-press entry, or null where it does not apply. */
    @Nullable
    public static <T extends ActivityContext> SystemShortcut<T> shortcut(T activity,
            ItemInfo info, View originalView) {
        if (!isAppItem(info) || info.container != CONTAINER_DESKTOP
                || !(originalView instanceof BubbleTextView)
                || LoxyHomeLock.isLocked(originalView.getContext())) {
            return null;
        }
        return new ResizeShortcut<>(activity, info, originalView);
    }

    private static final class ResizeShortcut<T extends ActivityContext>
            extends SystemShortcut<T> {
        ResizeShortcut(T target, ItemInfo info, View originalView) {
            // A vector drawable: the Compose popup only takes vectors and raster assets
            // (a layered icon here crashed the launcher on every long press, 11 Nov).
            super(R.drawable.loxy_ic_resize, R.string.loxy_icon_resize, target, info,
                    originalView);
        }

        @Override
        public void onClick(View view) {
            AbstractFloatingView.closeAllOpenViews(mTarget);
            if (mOriginalView instanceof BubbleTextView b) {
                LoxyIconResizeFrame.show(Launcher.getLauncher(b.getContext()), b);
            }
        }
    }

    /** Spring pop after a size change (no duration animators, Madde 24). */
    static void pop(View view) {
        LoxySpringValue spring = new LoxySpringValue(POP_FROM, LoxySprings.BOUNCY,
                (val, vel, done) -> {
                    view.setScaleX(val);
                    view.setScaleY(val);
                });
        view.setScaleX(POP_FROM);
        view.setScaleY(POP_FROM);
        spring.animateTo(1f);
    }

    /** The normal look of an icon, put back when its size changes. */
    private static final class Saved {
        final int mode;
        final int spanX;
        final int spanY;
        final int left;
        final int top;
        final int right;
        final int bottom;
        final int gravity;
        final int drawablePadding;
        final float textSizePx;
        final TextUtils.TruncateAt ellipsize;
        final Drawable background;

        Saved(BubbleTextView b, int mode, int spanX, int spanY) {
            this.mode = mode;
            this.spanX = spanX;
            this.spanY = spanY;
            left = b.getPaddingLeft();
            top = b.getPaddingTop();
            right = b.getPaddingRight();
            bottom = b.getPaddingBottom();
            gravity = b.getGravity();
            drawablePadding = b.getCompoundDrawablePadding();
            textSizePx = b.getTextSize();
            ellipsize = b.getEllipsize();
            background = b.getBackground();
        }

        void restore(BubbleTextView b) {
            b.setLayoutHorizontal(false);
            b.setGravity(gravity);
            b.setPadding(left, top, right, bottom);
            b.setCompoundDrawablePadding(drawablePadding);
            b.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx);
            b.setEllipsize(ellipsize);
            b.setBackground(background);
            b.loxySetIconSize(0);
        }
    }
}
