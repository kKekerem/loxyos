/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.annotation.SuppressLint;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.AbstractFloatingView;
import com.android.launcher3.CellLayout;
import com.android.launcher3.Launcher;
import com.android.launcher3.R;
import com.android.launcher3.Workspace;
import com.android.launcher3.model.data.LauncherAppWidgetInfo;
import com.android.launcher3.widget.LauncherAppWidgetHostView;
import com.android.launcher3.widget.LauncherAppWidgetProviderInfo;
import com.android.launcher3.widget.LauncherWidgetHolder;
import com.android.launcher3.widget.PendingAppWidgetHostView;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxySquircle;
import com.loxy.common.LoxySquircleDrawable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Widget mixer ("widget karıştırıcı"): combines widgets into one stacked cell.
 *
 * <p>Flow: long press a widget, release (resize frame) -> "Mix" -> tap another widget on the
 * screen. The tapped widget leaves the grid (its model row is removed but its widget id is kept)
 * and becomes a page of the first widget's {@link LoxyWidgetStack}. The stack is persisted in
 * {@code loxy_widget_stacks} preferences (host widget id -> mixed widget ids) and rebuilt when
 * the host is shown again; the ghost widget cleanup skips the mixed ids.
 */
public final class LoxyWidgetStacks {

    private static final String TAG = "LoxyWidgetStacks";
    private static final String PREFS = "loxy_widget_stacks";
    private static final String KEY_STACK = "stack_";
    private static final String KEY_ROTATE = "rotate_";

    private LoxyWidgetStacks() { }

    // ------------------------------------------------------------------------------ storage

    private static SharedPreferences prefs(Context context) {
        Context app = context.getApplicationContext();
        return (app != null ? app : context).getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @NonNull
    public static int[] stackedIds(@NonNull Context context, int hostId) {
        String raw = prefs(context).getString(KEY_STACK + hostId, "");
        if (raw == null || raw.isEmpty()) {
            return new int[0];
        }
        String[] parts = raw.split(",");
        int[] out = new int[parts.length];
        int n = 0;
        for (String p : parts) {
            try {
                out[n++] = Integer.parseInt(p.trim());
            } catch (NumberFormatException e) {
                // skip
            }
        }
        int[] trimmed = new int[n];
        System.arraycopy(out, 0, trimmed, 0, n);
        return trimmed;
    }

    private static void setStackedIds(Context context, int hostId, List<Integer> ids) {
        SharedPreferences.Editor e = prefs(context).edit();
        if (ids.isEmpty()) {
            e.remove(KEY_STACK + hostId).remove(KEY_ROTATE + hostId);
        } else {
            StringBuilder sb = new StringBuilder();
            for (int id : ids) {
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(id);
            }
            e.putString(KEY_STACK + hostId, sb.toString());
        }
        e.apply();
    }

    private static List<Integer> toList(int[] ids) {
        List<Integer> list = new ArrayList<>();
        for (int id : ids) {
            list.add(id);
        }
        return list;
    }

    public static boolean isRotate(@NonNull Context context, int hostId) {
        return prefs(context).getBoolean(KEY_ROTATE + hostId, false);
    }

    /** True if {@code widgetId} lives inside a stack (must not be deleted as a ghost). */
    public static boolean isStackedId(@NonNull Context context, int widgetId) {
        try {
            for (Map.Entry<String, ?> e : prefs(context).getAll().entrySet()) {
                if (!e.getKey().startsWith(KEY_STACK) || !(e.getValue() instanceof String)) {
                    continue;
                }
                for (String p : ((String) e.getValue()).split(",")) {
                    if (p.trim().equals(Integer.toString(widgetId))) {
                        return true;
                    }
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to read stacks", e);
        }
        return false;
    }

    /** The host widget was deleted: its mixed widgets go with it. */
    public static void onHostDeleted(@NonNull Context context,
            @Nullable LauncherWidgetHolder holder, int hostId) {
        int[] ids = stackedIds(context, hostId);
        if (ids.length == 0) {
            return;
        }
        setStackedIds(context, hostId, new ArrayList<>());
        if (holder != null) {
            for (int id : ids) {
                try {
                    holder.deleteAppWidgetId(id);
                } catch (RuntimeException e) {
                    Log.w(TAG, "Unable to delete mixed widget " + id, e);
                }
            }
        }
    }

    // ------------------------------------------------------------------------------ views

    /** Rebuilds the stack of {@code host} from the preferences (idempotent). */
    public static void restore(@NonNull LauncherAppWidgetHostView host) {
        if (host instanceof PendingAppWidgetHostView) {
            return;
        }
        int hostId = host.getAppWidgetId();
        if (hostId <= 0) {
            return;
        }
        int[] ids = stackedIds(host.getContext(), hostId);
        if (ids.length == 0) {
            return;
        }
        Launcher launcher;
        try {
            launcher = Launcher.getLauncher(host.getContext());
        } catch (RuntimeException e) {
            return; // previews
        }
        LoxyWidgetStack stack = host.getOrCreateLoxyStack();
        if (stack.pageCount() > 1) {
            return;
        }
        List<Integer> alive = new ArrayList<>();
        for (int id : ids) {
            AppWidgetHostView page = createPage(launcher, id);
            if (page != null) {
                stack.addPage(page);
                alive.add(id);
            }
        }
        if (alive.size() != ids.length) {
            setStackedIds(launcher, hostId, alive);
        }
        stack.setRotate(isRotate(launcher, hostId));
    }

    @Nullable
    private static AppWidgetHostView createPage(Launcher launcher, int widgetId) {
        try {
            AppWidgetProviderInfo info =
                    AppWidgetManager.getInstance(launcher).getAppWidgetInfo(widgetId);
            if (info == null) {
                return null;
            }
            LauncherAppWidgetProviderInfo lInfo =
                    LauncherAppWidgetProviderInfo.fromProviderInfo(launcher, info);
            return launcher.getAppWidgetHolder().createView(widgetId, lInfo);
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to create mixed widget " + widgetId, e);
            return null;
        }
    }

    /**
     * Mixes {@code other} into {@code host}: {@code other} leaves the grid and becomes a page.
     *
     * @return true on success
     */
    public static boolean mix(@NonNull Launcher launcher, @NonNull LauncherAppWidgetHostView host,
            @NonNull LauncherAppWidgetHostView other) {
        if (host == other || other instanceof PendingAppWidgetHostView
                || !(other.getTag() instanceof LauncherAppWidgetInfo otherInfo)
                || !otherInfo.isWidgetIdAllocated() || otherInfo.isCustomWidget()
                || other.getAppWidgetInfo() == null || host.getAppWidgetId() <= 0) {
            return false;
        }
        int hostId = host.getAppWidgetId();
        int otherId = otherInfo.appWidgetId;
        List<Integer> ids = toList(stackedIds(launcher, hostId));
        if (ids.contains(otherId)) {
            return false;
        }
        ids.add(otherId);
        // A stack mixed into another stack brings its pages along.
        for (int id : stackedIds(launcher, otherId)) {
            if (!ids.contains(id)) {
                ids.add(id);
            }
        }
        setStackedIds(launcher, hostId, ids);
        setStackedIds(launcher, otherId, new ArrayList<>());

        // Leave the grid without deleting the widget id.
        launcher.removeItem(other, otherInfo, false /* deleteFromDb */, "loxy widget mix");
        launcher.getModelWriter().deleteItemFromDatabase(otherInfo, "loxy widget mix");

        LoxyWidgetStack stack = host.getOrCreateLoxyStack();
        for (int id : ids) {
            boolean present = false;
            for (int i = 1; i < stack.pageCount(); i++) {
                AppWidgetHostView p = stack.getPage(i);
                if (p != null && p.getAppWidgetId() == id) {
                    present = true;
                    break;
                }
            }
            if (!present) {
                AppWidgetHostView page = createPage(launcher, id);
                if (page != null) {
                    stack.addPage(page);
                }
            }
        }
        stack.animateToPage(stack.pageCount() - 1, 0f);
        return true;
    }

    /** Removes the page on screen (or the last page) from the stack and deletes that widget. */
    public static void removeCurrent(@NonNull Launcher launcher,
            @NonNull LauncherAppWidgetHostView host) {
        LoxyWidgetStack stack = host.getLoxyStack();
        if (stack == null || stack.pageCount() < 2) {
            return;
        }
        int index = stack.currentPage() >= 1 ? stack.currentPage() : stack.pageCount() - 1;
        AppWidgetHostView page = stack.getPage(index);
        if (page == null) {
            return;
        }
        int id = page.getAppWidgetId();
        stack.removePage(page);
        List<Integer> ids = toList(stackedIds(launcher, host.getAppWidgetId()));
        ids.remove(Integer.valueOf(id));
        setStackedIds(launcher, host.getAppWidgetId(), ids);
        try {
            launcher.getAppWidgetHolder().deleteAppWidgetId(id);
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to delete widget " + id, e);
        }
        stack.animateToPage(0, 0f);
    }

    private static void toggleRotate(Launcher launcher, LauncherAppWidgetHostView host) {
        LoxyWidgetStack stack = host.getLoxyStack();
        if (stack == null) {
            return;
        }
        boolean rotate = !stack.isRotating();
        stack.setRotate(rotate);
        prefs(launcher).edit().putBoolean(KEY_ROTATE + host.getAppWidgetId(), rotate).apply();
    }

    // ------------------------------------------------------------------------------ UI

    /**
     * Adds the mixer buttons to the widget resize frame.
     *
     * @return the button bar (for touch pass-through) or null
     */
    @Nullable
    public static View addFrameButtons(@NonNull AbstractFloatingView frame,
            @NonNull LauncherAppWidgetHostView host, @NonNull Runnable closeFrame) {
        if (host instanceof PendingAppWidgetHostView || host.getAppWidgetId() <= 0
                || !(frame.getChildAt(0) instanceof FrameLayout container)) {
            return null;
        }
        Launcher launcher = Launcher.getLauncher(frame.getContext());
        Context ctx = frame.getContext();
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        fillBar(bar, launcher, host, closeFrame);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = LoxyDesign.dpi(ctx, LoxyDesign.GROUP_GAP);
        container.addView(bar, lp);
        return bar;
    }

    /** The frame's buttons: mix (and unmix, rotate for a stack), and the widget's shape. */
    private static void fillBar(LinearLayout bar, Launcher launcher,
            LauncherAppWidgetHostView host, Runnable closeFrame) {
        Context ctx = bar.getContext();
        bar.removeAllViews();
        bar.addView(makePill(ctx, R.string.loxy_widget_mix, false, v -> {
            closeFrame.run();
            startPicker(launcher, host);
        }));
        LoxyWidgetStack stack = host.getLoxyStack();
        if (stack != null && stack.pageCount() > 1) {
            bar.addView(makePill(ctx, R.string.loxy_widget_unmix, false, v -> {
                closeFrame.run();
                removeCurrent(launcher, host);
            }));
            bar.addView(makePill(ctx, R.string.loxy_widget_stack_rotate, stack.isRotating(),
                    v -> {
                        closeFrame.run();
                        toggleRotate(launcher, host);
                    }));
        }
        // Item 109: a widget that takes the system's rounded corners can take a shape.
        if (host.hasEnforcedCornerRadius()) {
            bar.addView(makePill(ctx, R.string.loxy_widget_shape, false, v ->
                    LoxyWidgetShape.showPicker(bar, host,
                            () -> fillBar(bar, launcher, host, closeFrame))));
        }
    }

    static TextView makePill(Context ctx, int textRes, boolean active,
            View.OnClickListener click) {
        TextView pill = new TextView(ctx);
        pill.setText(textRes);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, LoxyDesign.TYPE_ROW_SUMMARY);
        pill.setTypeface(LoxyLauncherStyle.drawerHeaderTypeface());
        int accent = LoxyDesign.accent(ctx);
        pill.setTextColor(active ? LoxyDesign.card(ctx) : accent);
        int height = LoxyDesign.dpi(ctx, 36f);
        int pad = LoxyDesign.dpi(ctx, LoxyDesign.CARD_PADDING);
        pill.setPadding(pad, 0, pad, 0);
        pill.setGravity(Gravity.CENTER);
        pill.setBackground(new LoxySquircleDrawable(active ? accent : LoxyDesign.card(ctx),
                height / 2f));
        pill.setOnClickListener(click);
        LoxyPress.attach(pill);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, height);
        lp.setMarginStart(LoxyDesign.dpi(ctx, 4f));
        lp.setMarginEnd(LoxyDesign.dpi(ctx, 4f));
        pill.setLayoutParams(lp);
        return pill;
    }

    /** Shows the target picker: the next tap on another widget mixes it into {@code host}. */
    public static void startPicker(@NonNull Launcher launcher,
            @NonNull LauncherAppWidgetHostView host) {
        AbstractFloatingView.closeAllOpenViews(launcher, false);
        Picker picker = new Picker(launcher, host);
        launcher.getDragLayer().addView(picker, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        picker.open();
        Toast.makeText(launcher, R.string.loxy_widget_mix_pick, Toast.LENGTH_SHORT).show();
    }

    /** Full screen, transparent picker that outlines the candidate widgets. */
    @SuppressLint("ViewConstructor")
    private static final class Picker extends AbstractFloatingView {
        private final Launcher mLauncher;
        private final LauncherAppWidgetHostView mHost;
        private final Paint mOutline = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect mTmp = new Rect();
        private final RectF mTmpF = new RectF();
        private final float mRadius;

        Picker(Launcher launcher, LauncherAppWidgetHostView host) {
            super(launcher, null);
            mLauncher = launcher;
            mHost = host;
            setWillNotDraw(false);
            mOutline.setStyle(Paint.Style.STROKE);
            mOutline.setStrokeWidth(LoxyDesign.dp(launcher, LoxyLauncherStyle.MIXER_PICK_STROKE_DP));
            mOutline.setColor(LoxyLauncherStyle.mixerPickColor(launcher));
            mRadius = LoxyDesign.dp(launcher, LoxyDesign.RADIUS_L);
        }

        void open() {
            mIsOpen = true;
            invalidate();
        }

        @Override
        protected void handleClose(boolean animate) {
            mIsOpen = false;
            if (getParent() instanceof ViewGroup parent) {
                parent.removeView(this);
            }
        }

        @Override
        protected boolean isOfType(int type) {
            return (type & TYPE_LOXY_MIX) != 0;
        }

        @Override
        public boolean onControllerInterceptTouchEvent(MotionEvent ev) {
            // Every touch belongs to the picker while it is open.
            return true;
        }

        @Override
        public boolean onControllerTouchEvent(MotionEvent ev) {
            if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                LauncherAppWidgetHostView target = findWidgetAt(ev.getX(), ev.getY());
                close(false);
                if (target != null && target != mHost) {
                    mix(mLauncher, mHost, target);
                }
            } else if (ev.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                close(false);
            }
            return true;
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            return onControllerTouchEvent(ev);
        }

        @Nullable
        private LauncherAppWidgetHostView findWidgetAt(float x, float y) {
            Workspace<?> workspace = mLauncher.getWorkspace();
            for (int i = 0; i < workspace.getChildCount(); i++) {
                if (!(workspace.getChildAt(i) instanceof CellLayout cl)) {
                    continue;
                }
                ViewGroup items = cl.getShortcutsAndWidgets();
                for (int j = 0; j < items.getChildCount(); j++) {
                    View child = items.getChildAt(j);
                    if (child instanceof LauncherAppWidgetHostView w && w.isShown()) {
                        mLauncher.getDragLayer().getDescendantRectRelativeToSelf(w, mTmp);
                        if (mTmp.contains((int) x, (int) y)) {
                            return w;
                        }
                    }
                }
            }
            return null;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            Workspace<?> workspace = mLauncher.getWorkspace();
            CellLayout cl = workspace.getScreenWithId(
                    workspace.getScreenIdForPageIndex(workspace.getCurrentPage()));
            if (cl == null) {
                return;
            }
            ViewGroup items = cl.getShortcutsAndWidgets();
            for (int j = 0; j < items.getChildCount(); j++) {
                View child = items.getChildAt(j);
                if (child instanceof LauncherAppWidgetHostView w && w != mHost
                        && !(w instanceof PendingAppWidgetHostView)) {
                    mLauncher.getDragLayer().getDescendantRectRelativeToSelf(w, mTmp);
                    mTmpF.set(mTmp);
                    canvas.drawPath(LoxySquircle.rect(mTmpF, mRadius, LoxySquircle.N_CARD),
                            mOutline);
                }
            }
        }
    }
}
