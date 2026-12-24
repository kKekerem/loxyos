/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxyMaterial;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Process wide, read-only view of the Loxy launcher settings written by the Loxy UI pages in
 * Settings ({@link LoxyKeys}). Values are cached and refreshed through a ContentObserver so they
 * can be read cheaply from any thread (model thread, icon thread, UI thread).
 *
 * <p>Every getter falls back to the AOSP behaviour when a key is missing or malformed, so a broken
 * or absent value can never break the launcher.
 */
public final class LoxyLauncherSettings {

    private static final String TAG = "LoxyLauncher";

    public static final String LABELS_SHOW = "show";
    public static final String LABELS_HIDE = "hide";
    public static final String LABELS_SINGLE = "single";

    public static final String FOLDER_NORMAL = "normal";
    public static final String FOLDER_LARGE2 = "large2";
    public static final String FOLDER_LARGE3 = "large3";

    public static final String RECOLOR_OFF = "off";
    public static final String RECOLOR_MONO = "mono";
    public static final String RECOLOR_DUOTONE = "duotone";
    public static final String RECOLOR_GLASS = "glass";

    public static final String UNLOCK_ZOOM = "zoom";
    public static final String UNLOCK_SLIDE = "slide";

    public static final String FP_PRESSURE_RIPPLE = "pressure_ripple";

    public static final String DOCK_FLOAT = "float";
    public static final String DOCK_EDGE = "edge";
    public static final String DOCK_NONE = "none";

    public static final String DRAWER_VERTICAL = "vertical";
    public static final String DRAWER_PAGED = "paged";
    public static final String DRAWER_ALPHA = "alpha";

    public static final String RECENTS_STACK = "stack";
    public static final String RECENTS_CAROUSEL = "carousel";

    /** Gesture handle styles (loxy_nav_pill). */
    public static final String NAV_PILL_WIDE = "wide";
    public static final String NAV_PILL_AOSP = "aosp";
    public static final String NAV_PILL_THIN = "thin";
    public static final String NAV_PILL_LONG = "long";
    public static final String NAV_PILL_HIDDEN = "hidden";

    /** 3-button glyph sets (loxy_nav_buttons). */
    public static final String NAV_BUTTONS_AOSP = "aosp";
    public static final String NAV_BUTTONS_LOXY = "loxy";
    public static final String NAV_BUTTONS_DOTS = "dots";
    public static final String NAV_BUTTONS_LINES = "lines";

    /** Icons a little larger than stock by default (user decision 10 Nov; the UI scale is 90 %). */
    public static final int ICON_SIZE_DEFAULT = 112;
    /** Item 347: how much larger the icons without names are, and the share of their column they may take. */
    private static final float BIG_ICONS = 1.16f;
    private static final float BIG_SHARE = 0.84f;
    public static final int ICON_SIZE_MIN = 70;
    public static final int ICON_SIZE_MAX = 130;

    /** Material keys of the three launcher surfaces plus the global glass parameters. */
    private static final String[] MATERIAL_KEYS = {
            LoxyKeys.MATERIAL_PREFIX + LoxyMaterial.DOCK,
            LoxyKeys.MATERIAL_PREFIX + LoxyMaterial.DRAWER,
            LoxyKeys.MATERIAL_PREFIX + LoxyMaterial.FOLDER,
            LoxyKeys.MATERIAL_PREFIX + LoxyMaterial.NAVBAR,
            LoxyKeys.GLASS_BLUR_RADIUS,
            LoxyKeys.GLASS_TINT_ALPHA,
            LoxyKeys.TRANSLUCENT_ALPHA,
            LoxyKeys.GLASS_LIQUID,
            LoxyKeys.QUALITY_TIER,
    };

    /** Every key observed by the launcher. */
    private static final String[] OBSERVED_KEYS = {
            LoxyKeys.HIDDEN_APPS,
            LoxyKeys.ICON_LABELS,
            LoxyKeys.ICON_BIG,
            LoxyKeys.ICON_SIZE,
            LoxyKeys.HOME_GRID,
            LoxyKeys.FOLDER_STYLE,
            LoxyKeys.HOME_SEARCH,
            LoxyKeys.ICON_RECOLOR,
            LoxyKeys.ICON_PACK,
            LoxyKeys.UNLOCK_ANIM,
            LoxyKeys.FP_ANIM,
            LoxyKeys.MOTION_APP_OPEN,
            LoxyKeys.MOTION_APP_CLOSE,
            LoxyKeys.MOTION_SPEED,
            LoxyKeys.MOTION_BOUNCE,
            LoxyKeys.DOCK_STYLE,
            LoxyKeys.DRAWER_BUTTON,
            LoxyKeys.DRAWER_LAYOUT,
            LoxyKeys.ICON_ANIM,
            LoxyKeys.RECENTS_STYLE,
            LoxyKeys.NAV_PILL,
            LoxyKeys.NAV_BUTTONS,
            LoxyKeys.ACCENT_COLOR,
            LoxyKeys.THEME_MODE,
            LoxyKeys.EXTRA_DARK_ACTIVE,
            LoxyKeys.HOME_LOCK,
    };

    /** Listener notified on the main thread after a value was refreshed. */
    public interface Listener {
        /**
         * @param key the {@link LoxyKeys} key that changed. Material changes are reported with
         *            the key that actually changed (for example {@code loxy_material_dock}).
         */
        void onLoxySettingChanged(@NonNull String key);
    }

    private static volatile LoxyLauncherSettings sInstance;

    /** Returns the process wide instance, creating it on first use. */
    @NonNull
    public static LoxyLauncherSettings get(@NonNull Context context) {
        LoxyLauncherSettings s = sInstance;
        if (s == null) {
            synchronized (LoxyLauncherSettings.class) {
                s = sInstance;
                if (s == null) {
                    Context app = context.getApplicationContext();
                    s = new LoxyLauncherSettings(app != null ? app : context);
                    sInstance = s;
                }
            }
        }
        return s;
    }

    /** Returns the instance if it was already created, without creating it. */
    @Nullable
    public static LoxyLauncherSettings peek() {
        return sInstance;
    }

    private final Context mContext;
    private final ContentResolver mResolver;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Listener> mListeners = new CopyOnWriteArrayList<>();
    private final Map<String, Surface> mMaterialCache = new HashMap<>();

    private volatile Set<String> mHiddenApps = Collections.emptySet();
    private volatile String mIconLabels = LABELS_SHOW;
    private volatile int mIconSizePct = ICON_SIZE_DEFAULT;
    private volatile boolean mIconBig;
    /** User decision 22 Oct (One UI home photo): 4 columns, 5 rows by default. */
    public static final String HOME_GRID_DEFAULT = "4x5";

    private volatile String mHomeGrid = HOME_GRID_DEFAULT;
    private volatile String mFolderStyle = FOLDER_NORMAL;
    private volatile boolean mHomeSearch = false;
    private volatile String mIconRecolor = RECOLOR_OFF;
    // User decision 23 Oct: no icon pack by default, the apps' own icons on One UI squircles.
    private volatile String mIconPack = "";
    private volatile String mUnlockAnim = UNLOCK_ZOOM;
    private volatile String mFpAnim = FP_PRESSURE_RIPPLE;
    // User decision 22 Oct (One UI home photo): no dock background, no drawer button by default.
    private volatile String mDockStyle = DOCK_NONE;
    private volatile boolean mDrawerButton = false;
    private volatile String mDrawerLayout = DRAWER_VERTICAL;
    private volatile boolean mIconAnim = true;
    private volatile String mRecentsStyle = RECENTS_STACK;
    private volatile String mNavPill = NAV_PILL_WIDE;
    private volatile String mNavButtons = NAV_BUTTONS_AOSP;
    private volatile boolean mHomeLock = false;

    private final ContentObserver mObserver;

    private LoxyLauncherSettings(Context context) {
        mContext = context;
        mResolver = context.getContentResolver();
        for (String key : OBSERVED_KEYS) {
            reload(key);
        }
        mObserver = new ContentObserver(mMainHandler) {
            @Override
            public void onChange(boolean selfChange, @Nullable Uri uri) {
                String key = uri == null ? null : uri.getLastPathSegment();
                if (key == null) {
                    return;
                }
                reload(key);
                for (Listener l : mListeners) {
                    try {
                        l.onLoxySettingChanged(key);
                    } catch (RuntimeException e) {
                        Log.e(TAG, "Listener failed for " + key, e);
                    }
                }
            }
        };
        try {
            // Each key once: a key registered twice would be reported twice.
            Set<String> keys = new java.util.LinkedHashSet<>();
            Collections.addAll(keys, OBSERVED_KEYS);
            Collections.addAll(keys, MATERIAL_KEYS);
            // the system glass (one setting, one place): dock / folder follow their place's kind
            Collections.addAll(keys, LoxyMaterial.CAM_KEYS);
            Collections.addAll(keys, LoxyIconStyle.KEYS);
            for (String key : keys) {
                mResolver.registerContentObserver(LoxyKeys.uri(key), false, mObserver);
            }
        } catch (RuntimeException e) {
            // Never let a settings problem break the launcher, values stay at their defaults.
            Log.e(TAG, "Unable to observe Loxy settings", e);
        }
    }

    public void addListener(@NonNull Listener listener) {
        mListeners.addIfAbsent(listener);
    }

    public void removeListener(@NonNull Listener listener) {
        mListeners.remove(listener);
    }

    private void reload(String key) {
        try {
            switch (key) {
                case LoxyKeys.HIDDEN_APPS:
                    mHiddenApps = parsePackages(
                            LoxyKeys.getString(mResolver, LoxyKeys.HIDDEN_APPS, ""));
                    break;
                case LoxyKeys.ICON_LABELS:
                    mIconLabels = oneOf(LoxyKeys.getString(mResolver, key, LABELS_SHOW),
                            LABELS_SHOW, LABELS_SHOW, LABELS_HIDE, LABELS_SINGLE);
                    break;
                case LoxyKeys.ICON_BIG:
                    mIconBig = LoxyKeys.getBool(mResolver, key, false);
                    break;
                case LoxyKeys.ICON_SIZE:
                    mIconSizePct = clamp(LoxyKeys.getInt(mResolver, key, ICON_SIZE_DEFAULT),
                            ICON_SIZE_MIN, ICON_SIZE_MAX);
                    break;
                case LoxyKeys.HOME_GRID:
                    mHomeGrid = LoxyKeys.getString(mResolver, key, HOME_GRID_DEFAULT).trim();
                    break;
                case LoxyKeys.FOLDER_STYLE:
                    mFolderStyle = oneOf(LoxyKeys.getString(mResolver, key, FOLDER_NORMAL),
                            FOLDER_NORMAL, FOLDER_NORMAL, FOLDER_LARGE2, FOLDER_LARGE3);
                    break;
                case LoxyKeys.HOME_SEARCH:
                    mHomeSearch = LoxyKeys.getBool(mResolver, key, false);
                    break;
                case LoxyKeys.ICON_RECOLOR:
                    mIconRecolor = oneOf(LoxyKeys.getString(mResolver, key, RECOLOR_OFF),
                            RECOLOR_OFF, RECOLOR_OFF, RECOLOR_MONO, RECOLOR_DUOTONE,
                            RECOLOR_GLASS);
                    break;
                case LoxyKeys.ICON_PACK:
                    mIconPack = LoxyKeys.getString(mResolver, key, "").trim();
                    break;
                case LoxyKeys.UNLOCK_ANIM:
                    mUnlockAnim = oneOf(LoxyKeys.getString(mResolver, key, UNLOCK_ZOOM),
                            UNLOCK_ZOOM, UNLOCK_ZOOM, UNLOCK_SLIDE);
                    break;
                case LoxyKeys.FP_ANIM:
                    mFpAnim = LoxyKeys.getString(mResolver, key, FP_PRESSURE_RIPPLE);
                    break;
                case LoxyKeys.DOCK_STYLE:
                    mDockStyle = oneOf(LoxyKeys.getString(mResolver, key, DOCK_NONE),
                            DOCK_NONE, DOCK_FLOAT, DOCK_EDGE, DOCK_NONE);
                    break;
                case LoxyKeys.DRAWER_BUTTON:
                    mDrawerButton = LoxyKeys.getBool(mResolver, key, false);
                    break;
                case LoxyKeys.DRAWER_LAYOUT:
                    mDrawerLayout = oneOf(LoxyKeys.getString(mResolver, key, DRAWER_VERTICAL),
                            DRAWER_VERTICAL, DRAWER_VERTICAL, DRAWER_PAGED, DRAWER_ALPHA);
                    break;
                case LoxyKeys.ICON_ANIM:
                    mIconAnim = LoxyKeys.getBool(mResolver, key, true);
                    break;
                case LoxyKeys.RECENTS_STYLE:
                    mRecentsStyle = oneOf(LoxyKeys.getString(mResolver, key, RECENTS_STACK),
                            RECENTS_STACK, RECENTS_STACK, RECENTS_CAROUSEL);
                    break;
                case LoxyKeys.NAV_PILL:
                    mNavPill = oneOf(LoxyKeys.getString(mResolver, key, NAV_PILL_WIDE),
                            NAV_PILL_WIDE, NAV_PILL_WIDE, NAV_PILL_AOSP, NAV_PILL_THIN, NAV_PILL_LONG,
                            NAV_PILL_HIDDEN);
                    break;
                case LoxyKeys.NAV_BUTTONS:
                    mNavButtons = oneOf(LoxyKeys.getString(mResolver, key, NAV_BUTTONS_AOSP),
                            NAV_BUTTONS_AOSP, NAV_BUTTONS_AOSP, NAV_BUTTONS_LOXY,
                            NAV_BUTTONS_DOTS, NAV_BUTTONS_LINES);
                    break;
                case LoxyKeys.HOME_LOCK:
                    mHomeLock = LoxyKeys.getBool(mResolver, key, false);
                    break;
                default:
                    if (isMaterialKey(key)) {
                        synchronized (mMaterialCache) {
                            mMaterialCache.clear();
                        }
                    }
                    break;
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to read " + key, e);
        }
    }

    private static boolean isMaterialKey(String key) {
        if (key.startsWith(LoxyMaterial.CAM_PREFIX)) {
            return true;
        }
        for (String k : MATERIAL_KEYS) {
            if (k.equals(key)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------------- hidden apps

    /** True if the package was hidden by the user in Loxy UI. */
    public boolean isHiddenPackage(@Nullable String packageName) {
        return packageName != null && mHiddenApps.contains(packageName);
    }

    // ------------------------------------------------------------------------- icons & labels

    /** One of {@link #LABELS_SHOW}, {@link #LABELS_HIDE}, {@link #LABELS_SINGLE}. */
    @NonNull
    public String getIconLabels() {
        return mIconLabels;
    }

    public boolean hideWorkspaceLabels() {
        return mIconBig || LABELS_HIDE.equals(mIconLabels);
    }

    public boolean forceSingleLineLabels() {
        return LABELS_SINGLE.equals(mIconLabels);
    }

    /** Icon size multiplier, 0.7 .. 1.3, 1 = AOSP. */
    public float getIconScale() {
        return mIconSizePct / 100f;
    }

    /**
     * The same for the home screen, where the icons may be the large ones without names (item 347).
     *
     * @param iconDp an icon at 100 %
     * @param columnDp the width a column of the grid has
     */
    public float getHomeIconScale(float iconDp, float columnDp) {
        final float s = getIconScale();
        return mIconBig ? Math.max(s, Math.min(s * BIG_ICONS, columnDp * BIG_SHARE / iconDp)) : s;
    }

    /**
     * Requested home grid as {columns, rows} (default {@link #HOME_GRID_DEFAULT}), or null for
     * a malformed value (the AOSP / user selected grid is kept).
     */
    @Nullable
    public int[] getHomeGrid() {
        String grid = mHomeGrid;
        if (TextUtils.isEmpty(grid)) {
            return null;
        }
        int x = grid.toLowerCase(Locale.ROOT).indexOf('x');
        if (x <= 0 || x >= grid.length() - 1) {
            return null;
        }
        try {
            int cols = Integer.parseInt(grid.substring(0, x).trim());
            int rows = Integer.parseInt(grid.substring(x + 1).trim());
            if (cols < 2 || rows < 2 || cols > 10 || rows > 12) {
                return null;
            }
            return new int[] {cols, rows};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @NonNull
    public String getFolderStyle() {
        return mFolderStyle;
    }

    /** True when tapping a folder preview item should launch that app directly. */
    public boolean isLargeFolderStyle() {
        return !FOLDER_NORMAL.equals(mFolderStyle);
    }

    /** Whether the home screen search bar (hotseat QSB) is shown. Default true (AOSP). */
    public boolean isHomeSearchEnabled() {
        return mHomeSearch;
    }

    /** Static variant usable where no context is at hand; defaults to AOSP behaviour. */
    public static boolean isHomeSearchEnabledOrDefault() {
        LoxyLauncherSettings s = sInstance;
        return s == null || s.mHomeSearch;
    }

    @NonNull
    public String getIconRecolor() {
        return mIconRecolor;
    }

    public boolean isIconRecolorActive() {
        return !RECOLOR_OFF.equals(mIconRecolor);
    }

    /** Static variant usable from views; false (AOSP) until the settings were loaded. */
    public static boolean isIconRecolorActiveOrDefault() {
        LoxyLauncherSettings s = sInstance;
        return s != null && s.isIconRecolorActive();
    }

    /** Icon pack package name or "" when the default icons are used. */
    @NonNull
    public String getIconPack() {
        return mIconPack;
    }

    // ------------------------------------------------------------------------- motion

    @NonNull
    public String getUnlockAnim() {
        return mUnlockAnim;
    }

    public boolean isPressureRippleEnabled() {
        return FP_PRESSURE_RIPPLE.equals(mFpAnim);
    }

    // ------------------------------------------------------------------------- home & drawer

    /** One of {@link #DOCK_FLOAT} (default), {@link #DOCK_EDGE}, {@link #DOCK_NONE}. */
    @NonNull
    public String getDockStyle() {
        return mDockStyle;
    }

    /** True when the dock shows the app drawer button. Default true. */
    public boolean isDrawerButtonEnabled() {
        return mDrawerButton;
    }

    /** One of {@link #DRAWER_VERTICAL} (AOSP, default), {@link #DRAWER_PAGED}, ALPHA. */
    @NonNull
    public String getDrawerLayout() {
        return mDrawerLayout;
    }

    public boolean isDrawerPaged() {
        return DRAWER_PAGED.equals(mDrawerLayout);
    }

    public boolean isDrawerAlphabetic() {
        return DRAWER_ALPHA.equals(mDrawerLayout);
    }

    /** Static variant usable from the apps list; vertical (AOSP) until loaded. */
    @NonNull
    public static String drawerLayoutOrDefault() {
        LoxyLauncherSettings s = sInstance;
        return s == null ? DRAWER_VERTICAL : s.mDrawerLayout;
    }

    /** Animated icons (live clock / calendar, tap bounce). Default true. */
    public boolean isIconAnimEnabled() {
        return mIconAnim;
    }

    public static boolean isIconAnimEnabledOrDefault() {
        LoxyLauncherSettings s = sInstance;
        return s == null || s.mIconAnim;
    }

    /** One of {@link #RECENTS_STACK} (default), {@link #RECENTS_CAROUSEL} (AOSP). */
    @NonNull
    public String getRecentsStyle() {
        return mRecentsStyle;
    }

    public static boolean isRecentsStackOrDefault() {
        LoxyLauncherSettings s = sInstance;
        return s == null || RECENTS_STACK.equals(s.mRecentsStyle);
    }

    /**
     * loxy_home_lock: when true the workspace and hotseat layout is locked (no drag, drop,
     * remove or resize). Default false.
     */
    public boolean isHomeLocked() {
        return mHomeLock;
    }

    // ------------------------------------------------------------------------- navigation bar

    /**
     * Gesture handle style: {@link #NAV_PILL_WIDE} (default, iPhone proportions),
     * {@link #NAV_PILL_AOSP}, {@link #NAV_PILL_THIN}, {@link #NAV_PILL_LONG} or {@link #NAV_PILL_HIDDEN}.
     */
    @NonNull
    public String getNavPill() {
        return mNavPill;
    }

    /**
     * 3-button glyph set: {@link #NAV_BUTTONS_AOSP} (default), {@link #NAV_BUTTONS_LOXY},
     * {@link #NAV_BUTTONS_DOTS} or {@link #NAV_BUTTONS_LINES}.
     */
    @NonNull
    public String getNavButtons() {
        return mNavButtons;
    }

    @NonNull
    public ContentResolver getContentResolver() {
        return mResolver;
    }

    // ------------------------------------------------------------------------- materials

    /** Resolved material of a surface ({@link LoxyMaterial#DOCK}, DRAWER, FOLDER...). */
    @NonNull
    public Surface getMaterial(@NonNull String surface) {
        synchronized (mMaterialCache) {
            Surface cached = mMaterialCache.get(surface);
            if (cached != null) {
                return cached;
            }
            Surface resolved;
            try {
                resolved = Surface.from(LoxyMaterial.resolve(mResolver, surface,
                        mContext.getResources().getDisplayMetrics().density));
            } catch (RuntimeException e) {
                Log.e(TAG, "Unable to resolve material " + surface, e);
                return Surface.OPAQUE;
            }
            mMaterialCache.put(surface, resolved);
            return resolved;
        }
    }

    /** True when the surface uses the AOSP (opaque) look. */
    public boolean isOpaque(@NonNull String surface) {
        return getMaterial(surface).isOpaque();
    }

    /**
     * Applies the surface material alpha to an AOSP background colour. OPAQUE keeps the colour
     * unchanged so the default stays identical to AOSP.
     */
    public int applyMaterialAlpha(@NonNull String surface, int color) {
        Surface spec = getMaterial(surface);
        if (spec.isOpaque()) {
            return color;
        }
        int alpha = Math.round(Color.alpha(color) * (spec.fillAlpha / 255f));
        // Item 25 (15 Dec): the see-through drawer kept the wallpaper-derived Material You hue and only lost
        // alpha, so a purple-blue wallpaper made it blue. The veil over the blur is neutral (graphite on dark,
        // frost on light), never the wallpaper hue. Item 45 (user, 11 Nov 18:00): the app drawer gets a very faint
        // ~5 % wash of the accent, as the shade does (SystemUI LoxyMaterials.ACCENT_WASH).
        int neutral = neutralVeil(color);
        if (LoxyMaterial.DRAWER.equals(surface)) {
            neutral = androidx.core.graphics.ColorUtils.blendARGB(neutral,
                    com.loxy.common.LoxyDesign.accent(mContext) | 0xFF000000, ACCENT_WASH);
        }
        return (neutral & 0x00FFFFFF) | (clamp(alpha, 0, 255) << 24);
    }

    /** Item 45: share of the accent in the drawer veil (the same as the shade's). */
    private static final float ACCENT_WASH = 0.05f;

    /** Graphite for a dark AOSP colour, frost for a light one (black in Ekstra koyu). */
    private int neutralVeil(int aospColor) {
        boolean dark = androidx.core.graphics.ColorUtils.calculateLuminance(aospColor | 0xFF000000) < 0.5;
        if (!dark) return 0xFFF2F2F7;
        return LoxyKeys.getBool(mResolver, LoxyKeys.EXTRA_DARK_ACTIVE, false) ? 0xFF000000
                : com.loxy.common.LoxyColors.TILE_DARK;
    }

    /**
     * Wallpaper depth for the all apps drawer. GLASS keeps (and guarantees) the AOSP wallpaper
     * blur, TRANSLUCENT / TRANSPARENT drop the blur, OPAQUE keeps AOSP.
     */
    public float adjustDrawerDepth(float aospDepth) {
        Surface spec = getMaterial(LoxyMaterial.DRAWER);
        switch (spec.material) {
            case LoxyMaterial.GLASS:
                // Blur reaches its maximum at depth 0.3 (BaseDepthControllerImpl).
                return aospDepth <= 0f ? aospDepth : Math.max(aospDepth, 0.3f);
            case LoxyMaterial.TRANSLUCENT:
            case LoxyMaterial.TRANSPARENT:
                return 0f;
            default:
                return aospDepth;
        }
    }

    /** True when the drawer is see-through, so the hotseat should not show through it. */
    public static boolean isDrawerSeeThroughOrDefault() {
        LoxyLauncherSettings s = sInstance;
        return s != null && !s.isOpaque(LoxyMaterial.DRAWER);
    }

    /** Surface tint used for glass / translucent Loxy surfaces (compact dark UI). */
    public static int surfaceTint(@NonNull Context context) {
        boolean night = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        // neutral1 carries a little of the wallpaper hue (blue on a blue wallpaper): plain graphite / frost
        return night ? com.loxy.common.LoxyColors.CELL_DARK : 0xFFF2F2F7;
    }

    // ------------------------------------------------------------------------- helpers

    private static Set<String> parsePackages(String raw) {
        if (TextUtils.isEmpty(raw)) {
            return Collections.emptySet();
        }
        Set<String> out = new HashSet<>();
        for (String p : raw.split(",")) {
            String pkg = p.trim();
            if (!pkg.isEmpty()) {
                out.add(pkg);
            }
        }
        return Collections.unmodifiableSet(out);
    }

    private static String oneOf(String value, String def, String... allowed) {
        if (value == null) {
            return def;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        for (String a : allowed) {
            if (a.equals(v)) {
                return a;
            }
        }
        return def;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    /**
     * Immutable copy of {@link LoxyMaterial.Spec}. LoxyMaterial.Spec has a package private
     * constructor, this mirror lets the launcher keep a safe OPAQUE fallback.
     */
    public static final class Surface {
        /** AOSP look, used whenever the material cannot be resolved. */
        public static final Surface OPAQUE = new Surface(LoxyMaterial.OPAQUE, 255, 0, false);

        /** One of {@link LoxyMaterial#OPAQUE}, TRANSLUCENT, TRANSPARENT, GLASS. */
        public final int material;
        /** Fill alpha 0..255. */
        public final int fillAlpha;
        /** Backdrop blur radius in px, 0 = none. */
        public final int blurRadiusPx;
        /** True when a specular edge should be drawn. */
        public final boolean liquid;

        Surface(int material, int fillAlpha, int blurRadiusPx, boolean liquid) {
            this.material = material;
            this.fillAlpha = fillAlpha;
            this.blurRadiusPx = blurRadiusPx;
            this.liquid = liquid;
        }

        static Surface from(@NonNull LoxyMaterial.Spec spec) {
            return new Surface(spec.material, spec.fillAlpha, spec.blurRadiusPx, spec.liquid);
        }

        public boolean needsBlur() {
            return blurRadiusPx > 0;
        }

        public boolean isOpaque() {
            return material == LoxyMaterial.OPAQUE;
        }

        public boolean isGlass() {
            return material == LoxyMaterial.GLASS;
        }
    }
}
