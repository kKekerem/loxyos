/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.home;

import android.app.Activity;
import android.os.SystemProperties;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.ActionMenuView;
import androidx.appcompat.widget.Toolbar;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;
import com.android.settings.widget.SettingsMainSwitchPreference;
import com.android.settingslib.widget.MainSwitchBar;
import com.android.settingslib.widget.MainSwitchPreference;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.appbar.CollapsingToolbarLayout;

/**
 * The main switch of a page at the end of its big title, as the pages are drawn (item 417.3.5). It goes along into
 * the small bar when the page is scrolled, so the page can be switched off from anywhere on it.
 *
 * <p>It is Android's own switch: the bar of the activity moves here as it is, and a main switch among the rows is
 * bound here instead of in the list. Their controllers, their limits by an administrator and their listeners see no
 * difference.
 */
public final class LoxyTitleSwitch extends FrameLayout implements AppBarLayout.OnOffsetChangedListener {
    /** Where the words of the rows begin and end. */
    private static final float SIDE = 38f;
    /** From the lower edge up to the middle of the big title. */
    private static final float MIDDLE = 38f;
    private static final float HEIGHT = 48f;
    private static final float GAP = 14f;

    private final CollapsingToolbarLayout title;
    private final int usualEnd;
    @Nullable private final Toolbar bar;
    private final int usualBarEnd;
    @Nullable private Preference main;
    @Nullable private PreferenceViewHolder holder;

    private LoxyTitleSwitch(CollapsingToolbarLayout title) {
        super(title.getContext());
        this.title = title;
        usualEnd = title.getExpandedTitleMarginEnd();
        View b = title.findViewById(com.android.settingslib.collapsingtoolbar.R.id.support_action_bar);
        bar = b instanceof Toolbar ? (Toolbar) b : null;
        usualBarEnd = bar == null ? 0 : bar.getTitleMarginEnd();
        setClipChildren(false);
        CollapsingToolbarLayout.LayoutParams box =
                new CollapsingToolbarLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(HEIGHT));
        box.gravity = Gravity.BOTTOM | Gravity.END;
        box.setMarginEnd(dp(SIDE));
        box.bottomMargin = dp(MIDDLE - HEIGHT / 2f);
        // after the bar: what is under the bar disappears behind its ground when the page is scrolled
        title.addView(this, box);
    }

    /** The place beside the title of [a]; null where the page has no big title (first start). */
    @Nullable
    private static LoxyTitleSwitch at(@Nullable Activity a) {
        if (a == null || "aosp".equals(SystemProperties.get("persist.loxy.pages"))) return null;
        View t = a.findViewById(com.android.settingslib.collapsingtoolbar.R.id.collapsing_toolbar);
        if (!(t instanceof CollapsingToolbarLayout)) return null;
        CollapsingToolbarLayout title = (CollapsingToolbarLayout) t;
        for (int i = 0; i < title.getChildCount(); i++) {
            if (title.getChildAt(i) instanceof LoxyTitleSwitch) return (LoxyTitleSwitch) title.getChildAt(i);
        }
        return new LoxyTitleSwitch(title);
    }

    /** The bar that stands over the content of [a]; pages such as Konum and Bluetooth switch with it. */
    public static void take(Activity a, @Nullable MainSwitchBar own) {
        LoxyTitleSwitch place = own == null ? null : at(a);
        if (place == null) return;
        if (own.getParent() instanceof ViewGroup) ((ViewGroup) own.getParent()).removeView(own);
        own.setTranslationZ(0f);
        place.addView(own, place.inside());
        own.setBesideTitle();
    }

    /** [page] is on show: its main switch, if it has one among its rows, comes up here. */
    public static void attach(PreferenceFragmentCompat page) {
        PreferenceScreen screen = page.getPreferenceScreen();
        // one half of a page with tabs has its switch to itself
        if (screen == null || page.getParentFragment() != null) return;
        if (!LoxyPagePlan.planned(screen) && only(screen) == null) return;
        LoxyTitleSwitch place = at(page.getActivity());
        if (place != null) LoxyPagePlan.title(screen, place);
    }

    /** [page] goes away. */
    public static void detach(PreferenceFragmentCompat page) {
        LoxyTitleSwitch place = LoxyPagePlan.title(page.getPreferenceScreen(), null);
        if (place != null) place.clear();
    }

    static boolean isMain(@Nullable Preference p) {
        return p instanceof MainSwitchPreference || p instanceof SettingsMainSwitchPreference;
    }

    /** The main switch straight on [screen]; null without one, or with several. */
    @Nullable
    private static Preference only(PreferenceScreen screen) {
        Preference found = null;
        for (int i = 0; i < screen.getPreferenceCount(); i++) {
            Preference p = screen.getPreference(i);
            if (!isMain(p)) continue;
            if (found != null) return null;
            found = p;
        }
        return found;
    }

    /**
     * Takes the main switch of [screen] out of the list, into [aside], and shows it here. [known]: the one that was
     * taken out before. Returns the one that is shown now.
     */
    @Nullable
    Preference look(PreferenceScreen screen, PreferenceGroup aside, @Nullable Preference known) {
        Preference now = only(screen);
        if (known != null && known.getParent() == aside) {
            if (now == null) {
                now = known;
            } else {
                // the page made itself a new one
                aside.removePreference(known);
            }
        }
        if (now != main) {
            clear();
            main = now;
        }
        if (main == null) return null;
        if (main.getParent() != aside) LoxyPagePlan.move(main, aside, aside.getPreferenceCount());
        bind();
        return main;
    }

    /** Something about [p] has changed. */
    void changed(Preference p) {
        if (p == main) bind();
    }

    private void bind() {
        Preference p = main;
        if (p == null) return;
        if (holder == null) {
            View row = LayoutInflater.from(p.getContext()).inflate(p.getLayoutResource(), this, false);
            row.setPadding(0, 0, 0, 0);
            row.setSaveFromParentEnabled(false);
            holder = PreferenceViewHolder.createInstanceForTests(row);
            addView(row, inside());
        }
        View row = holder.itemView;
        p.onBindViewHolder(holder);
        MainSwitchBar own = row.findViewById(R.id.main_switch_bar);
        if (own == null) {
            own = row.findViewById(com.android.settingslib.widget.mainswitch.R.id.settingslib_main_switch_bar);
        }
        if (own != null) {
            own.setBesideTitle();
            // in the list the row is what the keys and the reader stop at; here it is the switch
            own.setFocusable(p.isSelectable());
            own.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }
        row.setFocusable(false);
        row.setClickable(false);
        row.setBackground(null);
        row.setVisibility(p.isVisible() ? VISIBLE : GONE);
    }

    private void clear() {
        if (holder != null) removeView(holder.itemView);
        holder = null;
        main = null;
    }

    private LayoutParams inside() {
        return new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.END | Gravity.CENTER_VERTICAL);
    }

    // ------------------------------------------------------------------ beside the title

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        // the title keeps clear of the switch, in both of its sizes; not in the middle of a layout
        if (w != oldW) post(this::room);
    }

    private void room() {
        int w = getWidth();
        title.setExpandedTitleMarginEnd(w == 0 ? usualEnd : dp(SIDE) + w + dp(GAP));
        if (bar != null) bar.setTitleMarginEnd(w == 0 ? usualBarEnd : dp(SIDE) + w);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (title.getParent() instanceof AppBarLayout) {
            ((AppBarLayout) title.getParent()).addOnOffsetChangedListener(this);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (title.getParent() instanceof AppBarLayout) {
            ((AppBarLayout) title.getParent()).removeOnOffsetChangedListener(this);
        }
        super.onDetachedFromWindow();
    }

    /** From the middle of the big title to the middle of the small bar, and before the buttons standing in it. */
    @Override
    public void onOffsetChanged(AppBarLayout all, int offset) {
        int range = all.getTotalScrollRange();
        float small = range == 0 ? 0f : Math.min(1f, -offset / (float) range);
        int buttons = 0;
        for (int i = 0; bar != null && i < bar.getChildCount(); i++) {
            View v = bar.getChildAt(i);
            boolean there = v instanceof ActionMenuView
                    || v.getId() == com.android.settingslib.collapsingtoolbar.R.id.toolbar_buttons_container;
            if (there && v.getVisibility() == VISIBLE) buttons += v.getWidth();
        }
        float way = Math.max(0f, buttons - dp(SIDE) + dp(GAP)) * small;
        setTranslationX(buttons == 0 ? 0f : getLayoutDirection() == LAYOUT_DIRECTION_RTL ? way : -way);
        setTranslationY(bar == null ? 0f : (dp(MIDDLE) - bar.getHeight() / 2f) * small);
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
