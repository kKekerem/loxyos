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
import android.view.ViewParent;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.android.launcher3.AbstractFloatingView;
import com.android.launcher3.BubbleTextView;
import com.android.launcher3.CellLayout;
import com.android.launcher3.Launcher;
import com.android.launcher3.R;
import com.android.launcher3.celllayout.CellLayoutLayoutParams;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.popup.SystemShortcut;
import com.android.launcher3.views.ActivityContext;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySprings;
import com.loxy.common.LoxySquircleDrawable;

/**
 * Wide (2x1) app icons on the home screen pages (user request 10 Nov): long press an app,
 * "Geniş simge" makes it two cells wide, the icon on the left and the app name beside it on a
 * squircle plate; "Normal simge" turns it back. The dock and folders always show the normal icon:
 * the span is reset on the way into the dock, folders ignore it and the loader keeps it only on
 * the home screen pages.
 */
public final class LoxyWideIcons {
    private LoxyWideIcons() {}

    public static final int WIDE_SPAN = 2;
    /** Plate behind a wide icon: a dark veil the white label reads on, over any wallpaper. */
    private static final int PLATE_COLOR = 0x47000000;
    private static final float PLATE_INSET_DP = 4f;
    private static final float PLATE_RADIUS_DP = 22f;
    private static final float PADDING_DP = 14f;
    private static final float ICON_GAP_DP = 10f;
    /** Size change pop: starts a little small and springs to full size with an overshoot. */
    private static final float POP_FROM = 0.88f;

    public static boolean isAppItem(@Nullable ItemInfo info) {
        return info != null && (info.itemType == ITEM_TYPE_APPLICATION
                || info.itemType == ITEM_TYPE_DEEP_SHORTCUT);
    }

    public static boolean isWide(@Nullable ItemInfo info) {
        return isAppItem(info) && info.container == CONTAINER_DESKTOP
                && info.spanX >= WIDE_SPAN && info.spanY == 1;
    }

    /** The span an app item loads with: wide only on the home screen pages. */
    public static int loadedSpanX(int container, int storedSpanX) {
        return container == CONTAINER_DESKTOP
                ? Math.max(1, Math.min(WIDE_SPAN, storedSpanX)) : 1;
    }

    /** Applies the wide or the normal look to an app icon view, from its item. */
    public static void refresh(View v) {
        if (!(v instanceof BubbleTextView b) || !(v.getTag() instanceof ItemInfo info)
                || !isAppItem(info)) {
            return;
        }
        boolean wide = isWide(info);
        Object tag = b.getTag(R.id.loxy_wide_state);
        if (wide == (tag != null)) return;
        if (wide) {
            b.setTag(R.id.loxy_wide_state, new Saved(b));
            float d = b.getResources().getDisplayMetrics().density;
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
        } else {
            ((Saved) tag).restore(b);
            b.setTag(R.id.loxy_wide_state, null);
        }
    }

    /**
     * A wide icon dropped into the dock becomes a normal 1x1 icon there. Returns true when
     * {@code info} was narrowed.
     */
    public static boolean narrowForDock(View cell, ItemInfo info) {
        if (!isAppItem(info) || info.spanX <= 1) return false;
        info.spanX = 1;
        info.spanY = 1;
        if (cell != null && cell.getTag() instanceof ItemInfo tagged && tagged != info) {
            tagged.spanX = 1;
            tagged.spanY = 1;
        }
        return true;
    }

    /** The "Geniş simge" / "Normal simge" long-press entry, or null where it does not apply. */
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
            super(isWide(info) ? R.drawable.ic_widget_width_decrease
                            : R.drawable.ic_widget_width_increase,
                    isWide(info) ? R.string.loxy_icon_normal : R.string.loxy_icon_wide,
                    target, info, originalView);
        }

        @Override
        public void onClick(View view) {
            AbstractFloatingView.closeAllOpenViews(mTarget);
            toggle(mItemInfo, mOriginalView);
        }
    }

    /** Makes the icon wide (room beside it, right first) or back to one cell. */
    static void toggle(ItemInfo info, View view) {
        ViewParent container = view.getParent();
        if (!(view.getLayoutParams() instanceof CellLayoutLayoutParams lp)
                || container == null || !(container.getParent() instanceof CellLayout layout)) {
            return;
        }
        Launcher launcher = Launcher.getLauncher(view.getContext());
        boolean toWide = !isWide(info);
        int x = lp.getCellX();
        int y = lp.getCellY();
        layout.markCellsAsUnoccupiedForView(view);
        if (toWide) {
            if (x + WIDE_SPAN <= layout.getCountX()
                    && layout.isRegionVacant(x, y, WIDE_SPAN, 1)) {
                // room on the right
            } else if (x - 1 >= 0 && layout.isRegionVacant(x - 1, y, WIDE_SPAN, 1)) {
                x -= 1;
            } else {
                layout.markCellsAsOccupiedForView(view);
                Toast.makeText(view.getContext(), R.string.loxy_icon_wide_no_room,
                        Toast.LENGTH_SHORT).show();
                return;
            }
        }
        int span = toWide ? WIDE_SPAN : 1;
        info.spanX = span;
        info.spanY = 1;
        lp.setCellX(x);
        lp.setTmpCellX(x);
        lp.cellHSpan = span;
        lp.cellVSpan = 1;
        layout.markCellsAsOccupiedForView(view);
        launcher.getModelWriter().modifyItemInDatabase(info, info.container, info.screenId,
                x, y, span, 1);
        refresh(view);
        view.requestLayout();
        pop(view);
    }

    /** Spring pop after a size change (no duration animators, Madde 24). */
    private static void pop(View view) {
        LoxySpringValue spring = new LoxySpringValue(POP_FROM, LoxySprings.BOUNCY,
                (val, vel, done) -> {
                    view.setScaleX(val);
                    view.setScaleY(val);
                });
        view.setScaleX(POP_FROM);
        view.setScaleY(POP_FROM);
        spring.animateTo(1f);
    }

    /** The normal look of an icon, put back when it stops being wide. */
    private static final class Saved {
        final int left;
        final int top;
        final int right;
        final int bottom;
        final int gravity;
        final int drawablePadding;
        final float textSizePx;
        final TextUtils.TruncateAt ellipsize;
        final Drawable background;

        Saved(BubbleTextView b) {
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
        }
    }
}
