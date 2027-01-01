/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.app.Activity;
import android.app.Application;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AnalogClock;
import android.widget.TextClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.CellLayout;
import com.android.launcher3.LauncherState;
import com.android.launcher3.Workspace;
import com.android.launcher3.uioverrides.QuickstepLauncher;
import com.android.launcher3.util.Executors;
import com.android.launcher3.widget.LauncherAppWidgetHostView;
import com.loxy.common.LoxyClockPlaces;
import com.loxy.common.LoxyKeys;

import java.util.ArrayList;
import java.util.List;

/**
 * Item 404.6: tells where the clock on the open page of the home screen stands ({@link LoxyKeys#HOME_CLOCK_AT}), each
 * time the home screen is left. While the phone unlocks, the lock screen's clock moves there; it has to know the place
 * before the home screen is drawn again. Any clock widget counts, not only Loxy's: the first text that shows hours and
 * minutes, else a dial.
 */
final class LoxyHomeClock implements Application.ActivityLifecycleCallbacks {

    private final QuickstepLauncher mLauncher;
    @Nullable private String mTold;

    LoxyHomeClock(@NonNull QuickstepLauncher launcher) {
        mLauncher = launcher;
        launcher.registerActivityLifecycleCallbacks(this);
    }

    void destroy() {
        mLauncher.unregisterActivityLifecycleCallbacks(this);
    }

    /** The home screen goes out of sight as it stands now. */
    void leave() {
        final LoxyClockPlaces.HomeClock clock = find();
        final String word = clock == null ? "" : clock.write();
        if (word.equals(mTold)) return;
        mTold = word;
        Executors.UI_HELPER_EXECUTOR.execute(() -> Settings.Secure.putString(
                mLauncher.getContentResolver(), LoxyKeys.HOME_CLOCK_AT, word));
    }

    @Nullable
    private LoxyClockPlaces.HomeClock find() {
        // what comes back after unlocking is the page itself: an open folder or the app list closes
        final Workspace<?> workspace = mLauncher.getWorkspace();
        if (workspace == null || !mLauncher.isInState(LauncherState.NORMAL)) return null;
        if (!(workspace.getPageAt(workspace.getCurrentPage()) instanceof CellLayout page)) return null;
        final ViewGroup items = page.getShortcutsAndWidgets();
        LoxyClockPlaces.HomeClock dial = null;
        float top = Float.MAX_VALUE;
        LoxyClockPlaces.HomeClock best = null;
        for (int i = 0; i < items.getChildCount(); i++) {
            if (!(items.getChildAt(i) instanceof LauncherAppWidgetHostView host)) continue;
            if (host.getVisibility() != View.VISIBLE) continue;
            final LoxyClockPlaces.HomeClock c = in(host);
            if (c == null) continue;
            if (c.picture) {
                if (dial == null) dial = c;
            } else if (c.rows.get(0).top < top) {
                // of several clocks the highest on the page
                top = c.rows.get(0).top;
                best = c;
            }
        }
        return best != null ? best : dial;
    }

    @Nullable
    private LoxyClockPlaces.HomeClock in(LauncherAppWidgetHostView host) {
        final List<TextClock> texts = new ArrayList<>();
        final List<AnalogClock> hands = new ArrayList<>();
        collect(host, texts, hands);
        final LoxyClockPlaces.HomeClock clock = new LoxyClockPlaces.HomeClock();
        TextClock hours = null;
        TextClock minutes = null;
        TextClock hidden = null;
        for (TextClock t : texts) {
            final int says = says(t);
            if (says == 0) continue;
            if (!seen(t, host)) {
                if (says == (HOURS | MINUTES)) hidden = t;
                continue;
            }
            if (says == (HOURS | MINUTES)) {
                rows(t, host, clock.rows);
                if (!clock.rows.isEmpty()) return clock;
            } else if (says == HOURS && hours == null) {
                hours = t;
            } else if (says == MINUTES && minutes == null) {
                minutes = t;
            }
        }
        if (hours != null && minutes != null) {
            rows(hours, host, clock.rows);
            rows(minutes, host, clock.rows);
            // side by side they are one row
            if (clock.rows.size() == 2
                    && Math.abs(clock.rows.get(0).centerY() - clock.rows.get(1).centerY())
                            < clock.rows.get(0).height() / 2f) {
                clock.rows.get(0).union(clock.rows.remove(1));
            }
            if (!clock.rows.isEmpty()) return clock;
        }
        clock.rows.clear();
        clock.picture = true;
        for (AnalogClock a : hands) {
            if (!seen(a, host)) continue;
            clock.rows.add(onScreen(a, new RectF(0, 0, a.getWidth(), a.getHeight()), host));
            return clock;
        }
        // a clock drawn as one picture keeps its time in a text nobody sees
        if (hidden != null) {
            clock.rows.add(onScreen(host, new RectF(0, 0, host.getWidth(), host.getHeight()), host));
            return clock;
        }
        return null;
    }

    private static void collect(View v, List<TextClock> texts, List<AnalogClock> hands) {
        if (v instanceof TextClock t) {
            texts.add(t);
        } else if (v instanceof AnalogClock a) {
            hands.add(a);
        } else if (v instanceof ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), texts, hands);
        }
    }

    private static final int HOURS = 1;
    private static final int MINUTES = 2;

    /** What [t] shows: {@link #HOURS}, {@link #MINUTES}, both, or 0 when it is no time of day (a date). */
    private static int says(TextClock t) {
        final CharSequence format = t.is24HourModeEnabled() ? t.getFormat24Hour() : t.getFormat12Hour();
        if (format == null) return 0;
        int says = 0;
        boolean quoted = false;
        for (int i = 0; i < format.length(); i++) {
            final char c = format.charAt(i);
            if (c == '\'') quoted = !quoted;
            if (quoted) continue;
            if (c == 'h' || c == 'H' || c == 'k' || c == 'K') says |= HOURS;
            else if (c == 'm') says |= MINUTES;
            else if (c == 'd' || c == 'E' || c == 'M' || c == 'y') return 0;
        }
        return says;
    }

    /** Whether [v] is seen inside its widget. */
    private static boolean seen(View v, View host) {
        View at = v;
        while (true) {
            if (at.getVisibility() != View.VISIBLE || at.getAlpha() < 0.1f) return false;
            if (at == host) break;
            if (!(at.getParent() instanceof View up)) return false;
            at = up;
        }
        return v.getWidth() > 0 && v.getHeight() > 0;
    }

    /** Adds the ink of each line of [t] that has figures. */
    private void rows(TextClock t, View host, List<RectF> out) {
        final Layout layout = t.getLayout();
        if (layout == null) return;
        final CharSequence text = layout.getText();
        final Rect ink = new Rect();
        final int base = t.getBaseline() - layout.getLineBaseline(0);
        for (int line = 0; line < layout.getLineCount(); line++) {
            int from = layout.getLineStart(line);
            int to = layout.getLineVisibleEnd(line);
            // the figures alone: a small "AM" beside them is not part of the way
            while (from < to && !Character.isDigit(text.charAt(from))) from++;
            while (to > from && !Character.isDigit(text.charAt(to - 1))) to--;
            if (to <= from) continue;
            final String figures = text.subSequence(from, to).toString();
            layout.getPaint().getTextBounds(figures, 0, figures.length(), ink);
            if (ink.isEmpty()) continue;
            final float x = t.getCompoundPaddingLeft() + layout.getPrimaryHorizontal(from) - t.getScrollX();
            final float y = base + layout.getLineBaseline(line) - t.getScrollY();
            out.add(onScreen(t, new RectF(x + ink.left, y + ink.top, x + ink.right, y + ink.bottom), host));
        }
    }

    /**
     * [r] of [v] on the screen as the page rests: only the widget's own scale counts, not where a motion of the home
     * screen has its views this moment.
     */
    private RectF onScreen(View v, RectF r, View host) {
        final View root = mLauncher.getDragLayer();
        boolean inside = true;
        View at = v;
        while (at != root) {
            if (inside && !at.getMatrix().isIdentity()) at.getMatrix().mapRect(r);
            if (at == host) inside = false;
            r.offset(at.getLeft(), at.getTop());
            if (!(at.getParent() instanceof View up)) break;
            r.offset(-up.getScrollX(), -up.getScrollY());
            at = up;
        }
        final int[] place = new int[2];
        root.getLocationOnScreen(place);
        r.offset(place[0], place[1]);
        return r;
    }

    // ------------------------------------------------------------------ when the home screen is left

    @Override
    public void onActivityStopped(@NonNull Activity activity) {
        leave();
    }

    @Override
    public void onActivityPaused(@NonNull Activity activity) {
        // the page is still laid out as the user sees it
        leave();
    }

    @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) {}
    @Override public void onActivityStarted(@NonNull Activity activity) {}
    @Override public void onActivityResumed(@NonNull Activity activity) {}
    @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle state) {}
    @Override public void onActivityDestroyed(@NonNull Activity activity) {}
}
