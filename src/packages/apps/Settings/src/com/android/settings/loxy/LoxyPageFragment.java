/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

import androidx.preference.Preference;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.loxy.common.LoxyCam;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyGlassHue;
import com.loxy.common.LoxyGround;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxyMaterial;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Generic Loxy UI page. The page XML is chosen with the "loxy_page" argument
 * (set from <extra> in the parent XML). All preferences persist through
 * {@link LoxySecureDataStore}; "loxy_action_*" preferences run actions.
 *
 * <p>Structure (LOXY_TASARIM_DILI.md §8b): loxy_ui_main lists 6 categories
 * (loxy_cat_*), each category lists its pages (loxy_page_*). A page has one picture
 * at the top, which shows the choice that is being made ({@link LoxyTabs}, item 409).
 */
public class LoxyPageFragment extends SettingsPreferenceFragment
        implements LoxySecureDataStore.Listener {
    public static final String ARG_PAGE = "loxy_page";
    /** The key of a colour: the page shows only it (LoxyPicks, item 341). */
    public static final String ARG_PICK = "loxy_pick";

    private static final int REQ_BOOTANIM = 4101;
    private static final String SERVICES_PKG = "com.loxy.services";
    private static final String ACTION_IMPORT = "com.loxy.services.action.IMPORT_BOOTANIM";
    private static final String ACTION_RESET = "com.loxy.services.action.RESET_BOOTANIM";

    private static final String KEY_APPLY_CAT = "lxcat_apply";
    private static final String KEY_APPLY = "loxy_action_apply";

    private static final Map<String, Integer> PAGES = new HashMap<>();
    static {
        PAGES.put("loxy_ui_main", R.xml.loxy_ui_main);
        // Categories
        PAGES.put("loxy_cat_look", R.xml.loxy_cat_look);
        PAGES.put("loxy_cat_screens", R.xml.loxy_cat_screens);
        PAGES.put("loxy_cat_panels", R.xml.loxy_cat_panels);
        PAGES.put("loxy_cat_motion", R.xml.loxy_cat_motion);
        PAGES.put("loxy_cat_system", R.xml.loxy_cat_system);
        // Pages
        PAGES.put("loxy_page_appearance", R.xml.loxy_page_appearance);
        PAGES.put("loxy_page_materials", R.xml.loxy_page_materials);
        PAGES.put("loxy_page_glass_places", R.xml.loxy_page_glass_places); // item 337
        PAGES.put("loxy_page_glass_detail", R.xml.loxy_page_glass_detail);
        PAGES.put("loxy_page_card_hue", R.xml.loxy_page_card_hue); // item 404.3
        PAGES.put("loxy_page_glass_look", R.xml.loxy_page_glass_look); // item 415
        PAGES.put("loxy_page_ground", R.xml.loxy_page_ground);
        PAGES.put("loxy_page_display", R.xml.loxy_page_display);
        PAGES.put("loxy_page_aod", R.xml.loxy_page_aod);
        PAGES.put("loxy_page_home", R.xml.loxy_page_home);
        PAGES.put("loxy_page_icons", R.xml.loxy_page_icons);
        PAGES.put("loxy_page_notifications", R.xml.loxy_page_notifications);
        PAGES.put("loxy_page_statusbar", R.xml.loxy_page_statusbar);
        PAGES.put("loxy_page_island", R.xml.loxy_page_island);
        PAGES.put("loxy_page_volume_power", R.xml.loxy_page_volume_power);
        PAGES.put("loxy_page_motion", R.xml.loxy_page_motion);
        PAGES.put("loxy_page_boot", R.xml.loxy_page_boot);
        PAGES.put("loxy_page_wallpaper", R.xml.loxy_page_wallpaper);
        PAGES.put("loxy_page_sound", R.xml.loxy_page_sound);
        PAGES.put("loxy_page_keyboard", R.xml.loxy_page_keyboard);
        PAGES.put("loxy_page_performance", R.xml.loxy_page_performance);
        PAGES.put("loxy_page_motion_tune", R.xml.loxy_page_motion_tune);
        PAGES.put("loxy_page_navigation", R.xml.loxy_page_navigation);
        PAGES.put("loxy_page_back_tap", R.xml.loxy_page_back_tap);
        PAGES.put("loxy_page_multiwindow", R.xml.loxy_page_multiwindow);
        PAGES.put("loxy_page_log", R.xml.loxy_page_log);
        PAGES.put("loxy_page_cove", R.xml.loxy_page_cove); // item 222
    }

    /** The lines of the glass file (item 421) that say which kind the parts of the page "Cam nerede" are. */
    private static List<String> places() {
        List<String> out = new ArrayList<>();
        for (String part : LoxyCam.parts("tur")) {
            // the coat of the icons is switched on by itself; the clock's glass is chosen with the clock
            if (!"simge_kaplama".equals(part) && !"kilit_saat".equals(part)) out.add("parca." + part + ".tur");
        }
        return out;
    }

    private static final String ICON_THROUGH = "parca.simge.saydamlik";

    /** What the tab about the icons' glass holds besides ("Cam ayrıntılarını sıfırla" clears them). */
    private static final String[] ICON_GLASS_KEYS = {LoxyKeys.ICON_GLASS, LoxyKeys.ICON_DEPTH, LoxyKeys.ICON_TILT};

    /** §2.2 tuning keys ("İnce ayarı sıfırla" clears them). */
    private static final String[] MOTION_TUNE_KEYS = {
        LoxyKeys.MOTION_SPEED, LoxyKeys.MOTION_BOUNCE, LoxyKeys.MOTION_MOVE_DAMPING,
        LoxyKeys.MOTION_MOVE_STIFFNESS, LoxyKeys.MOTION_SCALE_DAMPING,
        LoxyKeys.MOTION_SCALE_STIFFNESS, LoxyKeys.MOTION_WALL_SCALE, LoxyKeys.MOTION_HOME_SCALE,
        LoxyKeys.MOTION_CORNER, LoxyKeys.MOTION_ICON_BLUR, LoxyKeys.MOTION_WALL_BLUR,
        LoxyKeys.MOTION_BLUR_LEVEL,
    };

    private LoxySecureDataStore mStore;
    /** The page was opened just now, it did not start over by itself: "Geri al" goes back to what it finds. */
    private boolean mFresh;
    /** The page's picture, tabs and choices (items 375 and 409); null on the page of a colour. */
    private LoxyTabs mTabs;

    protected String defaultPage() {
        return "loxy_ui_main";
    }

    private String currentPage() {
        Bundle args = getArguments();
        String page = args != null ? args.getString(ARG_PAGE) : null;
        if (page == null && getActivity() != null && getActivity().getIntent() != null) {
            page = getActivity().getIntent().getStringExtra(ARG_PAGE);
        }
        return page != null && PAGES.containsKey(page) ? page : defaultPage();
    }

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    protected int getPreferenceScreenResId() {
        Integer id = PAGES.get(currentPage());
        return id != null ? id : R.xml.loxy_ui_main;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        mStore = new LoxySecureDataStore(getContext().getContentResolver());
        mStore.setListener(this);
        getPreferenceManager().setPreferenceDataStore(mStore);
        // without it the list only knows that something changed, and every row jumps
        getPreferenceManager().setPreferenceComparisonCallback(
                new androidx.preference.PreferenceManager.SimplePreferenceComparisonCallback());
        super.onCreatePreferences(savedInstanceState, rootKey);
        mFresh = savedInstanceState == null;
        onScreenInflated();
        mFresh = false;
    }

    /** The colour whose page this is; null on a page of rows. */
    String pick() {
        Bundle args = getArguments();
        return args != null ? args.getString(ARG_PICK) : null;
    }

    private void openPick(Preference preference) {
        Bundle args = new Bundle();
        args.putString(ARG_PAGE, currentPage());
        args.putString(ARG_PICK, preference.getKey());
        new com.android.settings.core.SubSettingLauncher(getContext())
                .setDestination(getClass().getName())
                .setArguments(args)
                .setTitleText(preference.getTitle())
                .setSourceMetricsCategory(getMetricsCategory())
                .launch();
    }

    @Override
    public void onResume() {
        super.onResume();
        // A page above this one may have changed values: the rows re-read their stores.
        if (getPreferenceScreen() != null) {
            LoxyLockClockPick.forget();
            rereadLists(getPreferenceScreen());
            refreshColor();
            refreshTheme();
            if (mTabs != null) mTabs.refresh();
        }
    }

    /** Item 424: says which colours the phone has; while a theme gives the accent, its own rows say nothing. */
    private void refreshTheme() {
        Preference row = findPreference("lx_theme_make");
        if (row == null) return;
        com.loxy.common.LoxyColorTheme theme = com.loxy.common.LoxyColorTheme.now();
        boolean one = com.loxy.common.LoxyColorTheme.ONE.equals(theme.way());
        row.setSummary(one ? com.android.settings.R.string.loxy_theme_make_one
                : theme.on() ? com.android.settings.R.string.loxy_theme_make_parts : com.android.settings.R.string.loxy_theme_make_off);
        boolean free = !one && theme.role(null, com.loxy.common.LoxyColorTheme.ACCENT) == 0;
        show("loxy_v_accent", free);
        show("loxy_v_accent_hex", free);
    }

    private void refreshColor() {
        Preference picker = findPreference("loxy_pick");
        if (picker instanceof LoxyColorPickPreference) ((LoxyColorPickPreference) picker).refresh();
    }

    private void rereadLists(androidx.preference.PreferenceGroup group) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference p = group.getPreference(i);
            if (p instanceof androidx.preference.PreferenceGroup) {
                rereadLists((androidx.preference.PreferenceGroup) p);
            } else if (p instanceof androidx.preference.ListPreference) {
                androidx.preference.ListPreference list = (androidx.preference.ListPreference) p;
                String now = mStore.getString(p.getKey(), list.getValue());
                if (now != null && !now.equals(list.getValue())) list.setValue(now);
            } else if (p instanceof LoxyColorRolePreference) {
                ((LoxyColorRolePreference) p).reread();
            }
        }
    }

    /** Another clock design brings its own numbers with it; rows that say nothing for it go away. */
    private void rereadLockClock() {
        android.content.ContentResolver cr = getContext().getContentResolver();
        for (String key : com.loxy.drawing.pick.PickScenes.INSTANCE.related(
                com.loxy.drawing.pick.PickScenes.LOCK_CLOCK)) {
            Preference p = findPreference(key);
            if (p == null) continue;
            show(key, LoxyLockClockPick.matters(cr, key));
            if (p instanceof com.android.settingslib.widget.SliderPreference) {
                com.android.settingslib.widget.SliderPreference s = (com.android.settingslib.widget.SliderPreference) p;
                int now = LoxyLockClockPick.getInt(cr, key, s.getValue());
                if (now != s.getValue()) s.setValue(now);
            }
        }
    }

    /** Wires the page's choices and the "Uygula" row after (re)inflating the XML. */
    private void onScreenInflated() {
        if (pick() != null) {
            if (!LoxyPicks.apply(getPreferenceScreen(), pick())) finish();
        } else {
            // before the choices take their first look at the values: "Geri al" goes back to those
            LoxyUnlockPage.update(this);
            if (mTabs == null) mTabs = new LoxyTabs(getContext(), currentPage());
            Preference tabs = findPreference("loxy_tabs");
            String wanted = mFresh ? wanted() : null;
            mTabs.fill(getPreferenceScreen(), tabs instanceof LoxyTabsPreference ? (LoxyTabsPreference) tabs : null, mFresh, wanted);
            if (wanted != null && findPreference(wanted + LoxyPicks.PLACE) != null) scrollToPreference(wanted + LoxyPicks.PLACE);
        }
        LoxyGlassPage.attach(this);
        followFingers(getPreferenceScreen());
        updateApplyRow();
        updateRelevance();
        refreshTheme();
    }

    /** The key of the setting the page was opened for, from the search of Settings. */
    private String wanted() {
        Bundle args = getArguments();
        String key = args != null
                ? args.getString(com.android.settings.SettingsActivity.EXTRA_FRAGMENT_ARG_KEY) : null;
        if (key == null && getActivity() != null && getActivity().getIntent() != null) {
            key = getActivity().getIntent().getStringExtra(
                    com.android.settings.SettingsActivity.EXTRA_FRAGMENT_ARG_KEY);
        }
        return key;
    }

    /** Item 337.7: what a slider does shows in the page's picture while the finger is still on it. */
    private void followFingers(androidx.preference.PreferenceGroup group) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference p = group.getPreference(i);
            if (p instanceof androidx.preference.PreferenceGroup) {
                followFingers((androidx.preference.PreferenceGroup) p);
            } else if (p instanceof com.android.settings.loxy.ltd.LoxySliderPreference) {
                ((com.android.settings.loxy.ltd.LoxySliderPreference) p).setOnMove(this::showLive);
            }
        }
    }

    private void showLive(String key, int value) {
        if (LoxyCam.isKey(key)) {
            if (mTabs != null) mTabs.live(key, LoxyCam.fromSlider(key, value));
            return;
        }
        float scale = LoxySecureDataStore.floatScale(key);
        if (mTabs != null) mTabs.live(key, scale > 0f ? (Object) (value / scale) : (Object) value);
    }

    @Override
    public void onViewCreated(android.view.View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        // rows that come and go with a choice do it on springs, not in one frame
        if (getListView() != null) getListView().setItemAnimator(new LoxyRowSprings());
        // item 340.3: the picture stays while the rows scroll below it
        Preference color = findPreference("loxy_pick");
        android.view.View stage = color instanceof LoxyColorPickPreference ? ((LoxyColorPickPreference) color).stage()
                : mTabs != null ? mTabs.getView() : null;
        if (mTabs != null) mTabs.setList(getListView());
        if (stage != null) {
            // the fragment can get a new view while it keeps its page
            if (stage.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) stage.getParent()).removeView(stage);
            }
            setPinnedHeaderView(stage);
        }
    }

    @Override
    public void onLoxyValueChanged(String key) {
        refreshColor();
        if (mTabs != null) mTabs.changed(key);
        updateApplyRow();
        updateRelevance();
        applyComponentVariant(key);
    }

    /**
     * Rows that only change something in some states go away in the others, so no control on a
     * page is a dead switch (user decision 27 Oct).
     */
    private void updateRelevance() {
        if (mStore == null) return;
        // Icon colour roles: Pixel, tinted, duo and trio paint with them; detail is trio only.
        String mode = mStore.getString(LoxyKeys.ICON_MODE, "duo");
        boolean roles = "pixel".equals(mode) || "tinted".equals(mode) || "duo".equals(mode)
                || "trio".equals(mode);
        // Item 404.5: only see-through and one-colour icons have a light and a dark side to choose
        show(LoxyKeys.ICON_LIGHT, "clear".equals(mode) || "tinted".equals(mode));
        rereadLockClock();
        // Item 366: the shades of one colour need that colour only, how deep it is and how much of the icon's own stays
        boolean tones = "tones".equals(mode);
        show("lxcat_roles", roles || tones);
        show(LoxyKeys.ICON_COLOR_BG, roles || tones);
        show(LoxyKeys.ICON_SHADE, tones);
        show(LoxyKeys.ICON_STRENGTH, tones);
        // the large icons have no names
        show(LoxyKeys.ICON_LABELS, !"1".equals(mStore.getString(LoxyKeys.ICON_BIG, "0")));
        show(LoxyKeys.ICON_COLOR_GLYPH, roles);
        show(LoxyKeys.ICON_COLOR_DETAIL, "trio".equals(mode));
        show(LoxyKeys.KB_BG_COLOR, !"theme".equals(mStore.getString(LoxyKeys.KB_BG, "theme")));
        // Standing sliders have their own column: only lying ones are above or below the tiles.
        show(LoxyKeys.QS_SLIDER_POSITION, "horizontal".equals(mStore.getString("loxy_qs_slider_style", "vertical")));
        // How much shows through the ground of the panel and of the app drawer: glass and no glass keep their own.
        LoxyCam cam = LoxyCam.now();
        for (String surface : new String[] {LoxyMaterial.SHADE, LoxyMaterial.DRAWER}) {
            boolean solid = LoxyGround.read(cam, surface).kind == LoxyCam.NONE;
            show(LoxyGround.key(surface, LoxyGround.THROUGH), !solid);
            show(LoxyGround.key(surface, LoxyGround.THROUGH_SOLID), solid);
        }
        // Item 404.3: glass without a colour has nothing to tune, and only one source has a colour of its own.
        String hue = cam.word("renk.kaynak");
        show(LoxyCam.KEY + "renk.guc", !LoxyGlassHue.NONE.equals(hue));
        show(LoxyCam.KEY + "renk.secilen", LoxyGlassHue.FROM_OWN.equals(hue));
        show("lxcat_renk_yer", !LoxyGlassHue.NONE.equals(hue));
        // Item 421: what the file has for each theme is one row, the one whose work can be seen now
        boolean dark = LoxyDesign.theme(getContext()) != LoxyDesign.THEME_LIGHT;
        show(LoxyCam.KEY + "malzeme.canlilik", !dark);
        show(LoxyCam.KEY + "malzeme.canlilik_koyu", dark);
        show(LoxyCam.KEY + "cizgi.isiksiz", dark);
        show(LoxyCam.KEY + "cizgi.isiksiz_acik", !dark);
        show(LoxyCam.KEY + ICON_THROUGH, "clear".equals(mode));
        boolean edge = mStore.getBoolean(LoxyKeys.EDGE_LIGHT, false);
        show(LoxyKeys.EDGE_LIGHT_STYLE, edge);
        show(LoxyKeys.EDGE_LIGHT_WIDTH, edge);
        show(LoxyKeys.EDGE_LIGHT_DURATION, edge);
        show(LoxyKeys.CHARGE_ENERGY_HEIGHT, "energy".equals(mStore.getString(LoxyKeys.CHARGE_ANIM, "energy")));
        // the battery that is written out is the percentage
        show(LoxyKeys.SB_BATTERY_PERCENT, !"text".equals(mStore.getString(LoxyKeys.SB_BATTERY_STYLE, "pill")));
        // Item 404.7: from the screen straight into the AOD there is nothing in between to choose
        boolean aod = Settings.Secure.getInt(getContext().getContentResolver(), Settings.Secure.DOZE_ALWAYS_ON, 0) == 1;
        show(LoxyKeys.SCREEN_OFF_ANIM, !(aod && mStore.getBoolean(LoxyKeys.AOD_DIRECT, true)));
        // The dock's glass only shows when the dock has a background.
        enable(LoxyCam.KEY + "parca.dock.tur", !"none".equals(mStore.getString(LoxyKeys.DOCK_STYLE, "none")));
        filterResolutions();
        if (mTabs != null) mTabs.settle();
    }

    /**
     * Resolution presets at or above the panel's own width would do nothing (LoxyServices'
     * ScaleController never renders above the panel): only the real choices are offered.
     */
    private void filterResolutions() {
        Preference p = findPreference(LoxyKeys.RESOLUTION);
        if (!(p instanceof androidx.preference.ListPreference) || getContext() == null) return;
        android.view.Display d = getContext().getDisplay();
        if (d == null) return;
        android.view.Display.Mode m = d.getMode();
        int panel = Math.min(m.getPhysicalWidth(), m.getPhysicalHeight());
        androidx.preference.ListPreference list = (androidx.preference.ListPreference) p;
        CharSequence[] names = list.getEntries();
        CharSequence[] values = list.getEntryValues();
        if (names == null || values == null) return;
        java.util.List<CharSequence> keptNames = new java.util.ArrayList<>();
        java.util.List<CharSequence> keptValues = new java.util.ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            int width = resolutionWidth(String.valueOf(values[i]));
            if (width == 0 || width < panel) {
                keptNames.add(names[i]);
                keptValues.add(values[i]);
            }
        }
        list.setEntries(keptNames.toArray(new CharSequence[0]));
        list.setEntryValues(keptValues.toArray(new CharSequence[0]));
        show(LoxyKeys.RESOLUTION, keptValues.size() > 1);
    }

    private static int resolutionWidth(String value) {
        switch (value) {
            case "qhd": return 1440;
            case "fhd": return 1080;
            case "hd": return 720;
            default: return 0; // native
        }
    }

    /** Not on the page of the setting itself: that row is hidden there for good. */
    private void show(String key, boolean visible) {
        if (key.equals(pick()) || getPreferenceScreen() == null) return;
        if (mTabs != null && mTabs.show(key, visible)) return;
        LoxyPicks.show(getPreferenceScreen(), key, visible);
    }

    private void enable(String key, boolean enabled) {
        Preference p = findPreference(key);
        if (p != null) p.setEnabled(enabled);
    }

    /**
     * Component variants reach the rest of Settings right away: sliders re-bind with the new
     * style; the switch style is a theme overlay, so the activity is recreated (only once the
     * value is really stored, not while it waits for "Uygula").
     */
    private void applyComponentVariant(String key) {
        if (getActivity() == null || mStore == null) return;
        boolean commit = LoxyKeys.APPLY_MODE.equals(key);
        boolean staged = mStore.stagedValues().containsKey(key);
        if (LoxyKeys.SLIDER_STYLE.equals(key) || commit) {
            if (getListView() != null && getListView().getAdapter() != null) {
                getListView().getAdapter().notifyDataSetChanged();
            }
        }
        if ((LoxyKeys.SWITCH_STYLE.equals(key) && !staged) || commit) {
            String now = LoxyKeys.getString(getContext().getContentResolver(),
                    LoxyKeys.SWITCH_STYLE, "standart");
            if (!now.equals(mAppliedSwitchStyle)) {
                mAppliedSwitchStyle = now;
                getActivity().recreate();
            }
        }
    }

    private String mAppliedSwitchStyle;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mAppliedSwitchStyle = LoxyKeys.getString(getContext().getContentResolver(),
                LoxyKeys.SWITCH_STYLE, "standart");
    }

    /** "Uygula" only exists in button mode and is enabled while something waits. */
    private void updateApplyRow() {
        Preference cat = findPreference(KEY_APPLY_CAT);
        if (cat == null || getContext() == null) return;
        // Item 21 (11 Nov): every setting applies at once; a phone left in the old button mode
        // must not keep showing an "Uygula" row that does nothing.
        if ("button".equals(LoxyKeys.getString(getContext().getContentResolver(),
                LoxyKeys.APPLY_MODE, "instant"))) {
            android.provider.Settings.Secure.putString(getContext().getContentResolver(),
                    LoxyKeys.APPLY_MODE, "instant");
        }
        cat.setVisible(false);
        Preference apply = findPreference(KEY_APPLY);
        if (apply != null) apply.setEnabled(mStore != null && mStore.hasStaged());
    }

    @Override
    public void onDestroy() {
        // Staged values live only in this page's store; say so when they are dropped.
        if (mStore != null && mStore.hasStaged() && getActivity() != null
                && !getActivity().isChangingConfigurations()) {
            Context app = getContext().getApplicationContext();
            Toast.makeText(app, R.string.loxy_apply_discarded, Toast.LENGTH_SHORT).show();
            mStore.discardStaged();
        }
        super.onDestroy();
    }

    @Override
    public boolean onPreferenceTreeClick(Preference preference) {
        String key = preference.getKey();
        if (key != null && key.startsWith("loxy_action_")) {
            runAction(key);
            return true;
        }
        if (preference instanceof LoxyColorRolePreference && LoxyPicks.opens(preference)) {
            openPick(preference);
            return true;
        }
        try {
            return super.onPreferenceTreeClick(preference);
        } catch (RuntimeException e) {
            return true;
        }
    }

    private void runAction(String key) {
        final ContentResolver cr = getContext().getContentResolver();
        switch (key) {
            // ---- Test buttons: small things happen for real, big ones in the preview
            case "loxy_action_test_notification":
                LoxyTests.postTestNotification(getContext());
                return;
            case "loxy_action_test_sound":
                LoxyTests.playSoundTheme(getContext());
                return;
            // The system itself shows the real thing (LoxyRealTests).
            case "loxy_action_screen_off":
                LoxyRealTests.screenOff(getContext());
                return;
            case "loxy_action_show_volume":
                LoxyRealTests.showVolumePanel(getContext());
                return;
            case "loxy_action_show_fireworks":
                LoxyRealTests.showFireworks(getContext());
                return;
            case "loxy_action_show_power":
                LoxyRealTests.showPowerMenu();
                return;
            case "loxy_action_show_qs":
                LoxyRealTests.expandQuickSettings(getContext());
                return;
            case "loxy_action_test_preview":
                if (mTabs != null) mTabs.playTest();
                return;
            // ---- Apply mode = button
            case KEY_APPLY:
                if (mStore.commitStaged() > 0) {
                    toast(R.string.loxy_preset_applied);
                } else {
                    toast(R.string.loxy_apply_nothing);
                }
                updateApplyRow();
                return;
            // ---- Boot animation
            case "loxy_action_bootanim_import": {
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*")
                        .putExtra(Intent.EXTRA_MIME_TYPES,
                                new String[] {"application/zip", "video/*"});
                startActivityForResult(pick, REQ_BOOTANIM);
                return;
            }
            case "loxy_action_bootanim_reset":
                sendToServices(new Intent(ACTION_RESET));
                toast(R.string.loxy_bootanim_reset_done);
                return;
            case "loxy_action_bootanim_preview":
                LoxyBootAnimPreviewDialog.show(getContext());
                return;
            // ---- Bulk changes: write at once, then re-inflate so controls show them
            case "loxy_action_reset_all":
                new AlertDialog.Builder(getContext())
                        .setTitle(R.string.loxy_reset_all_ask)
                        .setMessage(R.string.loxy_reset_all_ask_s)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.loxy_reset_all_yes, (d, w) -> {
                            mStore.discardStaged();
                            LoxyPresets.resetAll(cr);
                            showChanged(key);
                        })
                        .show();
                return;
            case "loxy_action_materials_all_glass": {
                // every part and both grounds are the kind they were made as
                List<String> all = places();
                all.add("zemin.panel.tur");
                all.add("zemin.cekmece.tur");
                LoxyCam.reset(cr, all.toArray(new String[0]));
                break;
            }
            case "loxy_action_materials_all_opaque": {
                Map<String, String> none = new HashMap<>();
                for (String name : places()) none.put(name, LoxyCam.kindName(LoxyCam.NONE));
                for (String ground : new String[] {"zemin.panel.", "zemin.cekmece."}) {
                    none.put(ground + LoxyGround.KIND, LoxyCam.kindName(LoxyCam.NONE));
                    none.put(ground + LoxyGround.THROUGH_SOLID, null);
                }
                LoxyCam.put(cr, none);
                break;
            }
            // ---- Section resets: unset keys = the documented defaults (renderers' own)
            case "loxy_action_icon_glass_reset":
                mStore.discardStaged(ICON_GLASS_KEYS);
                for (String k : ICON_GLASS_KEYS) Settings.Secure.putString(cr, k, null);
                LoxyCam.reset(cr, ICON_THROUGH);
                break;
            case "loxy_action_cam_reset":
                // the user's glass file is taken away: all glass is as the phone was made
                LoxyCam.reset(cr);
                break;
            case "loxy_action_motion_tune_reset":
                mStore.discardStaged(MOTION_TUNE_KEYS);
                for (String k : MOTION_TUNE_KEYS) Settings.Secure.putString(cr, k, null);
                break;
            default:
                return;
        }
        showChanged(key);
    }

    /** Many settings changed at once: the page is built again with their new values. */
    private void showChanged(String key) {
        toast(R.string.loxy_preset_applied);
        getPreferenceScreen().removeAll();
        addPreferencesFromResource(getPreferenceScreenResId());
        onScreenInflated();
        onLoxyValueChanged(key);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_BOOTANIM && resultCode == Activity.RESULT_OK && data != null
                && data.getData() != null) {
            Uri uri = data.getData();
            sendToServices(new Intent(ACTION_IMPORT).setData(uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            toast(R.string.loxy_bootanim_import_started);
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    private void sendToServices(Intent intent) {
        intent.setPackage(SERVICES_PKG);
        getContext().sendBroadcast(intent);
    }

    private void toast(int res) {
        Toast.makeText(getContext(), res, Toast.LENGTH_SHORT).show();
    }
}
