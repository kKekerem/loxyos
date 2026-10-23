/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageItemInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Icon pack support (loxy_icon_pack). Reads the de-facto standard ADW / Nova
 * {@code appfilter.xml} (res/xml or assets) of the pack:
 * {@code <item component="ComponentInfo{pkg/cls}" drawable="name"/>}.
 * Missing entries fall back to the app's own icon.
 *
 * <p>The bundled pack is Lawnicons ({@link #LAWNICONS}, Apache-2.0). Its drawables are adaptive
 * icons with a monochrome layer, which also makes it the glyph source of the tinted / duo / trio
 * icon modes for apps that ship no monochrome layer themselves ({@link #getGlyph}).
 *
 * <p>Entries marked {@code drawableIgnore="true"} (Lawnicons uses them for fixed-date calendar
 * and static clock faces) are skipped: those apps keep their own live icon, so no stale date or
 * time is shown.
 */
public final class LoxyIconPack {

    private static final String TAG = "LoxyIconPack";

    /** Package of the bundled Lawnicons icon pack. */
    public static final String LAWNICONS = "app.lawnchair.lawnicons";

    /** Package of the bundled Delta Icons pack, the default colored pack (user decision 23 Oct). */
    public static final String DELTA = "website.leifs.delta.foss";

    /** An installed / updated pack is noticed within this time. */
    private static final long RECHECK_MS = 3000L;

    private static final Object LOCK = new Object();
    /** Parsed packs by package name (the selected pack and the glyph pack). */
    private static final Map<String, LoxyIconPack> sLoaded = new HashMap<>();

    private final String mPackageName;
    @Nullable
    private final Resources mResources;
    /** lastUpdateTime of the pack when it was parsed, -1 when it is not installed. */
    private final long mVersionStamp;
    private long mCheckedUptime;
    /** flattened component -> drawable resource id */
    private final Map<String, Integer> mComponents = new HashMap<>();
    /** package -> drawable resource id (first entry of that package) */
    private final Map<String, Integer> mPackages = new HashMap<>();

    private LoxyIconPack(String packageName, @Nullable Resources resources, long versionStamp) {
        mPackageName = packageName;
        mResources = resources;
        mVersionStamp = versionStamp;
        mCheckedUptime = SystemClock.uptimeMillis();
    }

    /**
     * Returns the pack icon for the item, or null when no pack is selected, the pack is missing
     * or it has no icon for the item. Safe to call from any thread.
     */
    @Nullable
    public static Drawable getIcon(@NonNull Context context, @NonNull PackageItemInfo info,
            @NonNull ApplicationInfo appInfo, int density) {
        String packName = LoxyLauncherSettings.get(context).getIconPack();
        if (TextUtils.isEmpty(packName)) {
            return null;
        }
        if (LoxySystemIcons.PACK_ID.equals(packName)) {
            // Loxy built-in system icon set.
            return LoxySystemIcons.getIcon(context, appInfo.packageName);
        }
        LoxyIconPack pack = obtain(context, packName);
        String cls = info != appInfo ? info.name : null;
        return pack == null ? null : pack.lookup(appInfo.packageName, cls, density);
    }

    /**
     * Monochrome glyph of the app from the bundled Lawnicons pack (its adaptive icon's monochrome
     * layer, else its foreground), or null when Lawnicons is missing or has no icon for the app.
     * Used by the tinted / duo / trio modes when the app has no monochrome layer.
     */
    @Nullable
    public static Drawable getGlyph(@NonNull Context context, @NonNull String packageName,
            @Nullable String className, int density) {
        LoxyIconPack pack = obtain(context, LAWNICONS);
        if (pack == null) {
            return null;
        }
        Drawable d = pack.lookup(packageName, className, density);
        if (d instanceof AdaptiveIconDrawable adaptive) {
            Drawable mono = adaptive.getMonochrome();
            return mono != null ? mono : adaptive.getForeground();
        }
        return d;
    }

    /** True when the package is installed and declares an appfilter (used by settings UIs). */
    public static boolean isAvailable(@NonNull Context context, @NonNull String packName) {
        LoxyIconPack pack = obtain(context, packName);
        return pack != null && pack.mResources != null && !pack.mComponents.isEmpty();
    }

    @Nullable
    private static LoxyIconPack obtain(Context context, String packName) {
        synchronized (LOCK) {
            LoxyIconPack pack = sLoaded.get(packName);
            long now = SystemClock.uptimeMillis();
            if (pack != null && now - pack.mCheckedUptime >= RECHECK_MS) {
                // Notice a pack that was installed, updated or removed since it was parsed.
                pack.mCheckedUptime = now;
                if (versionStamp(context, packName) != pack.mVersionStamp) {
                    pack = null;
                }
            }
            if (pack == null) {
                pack = load(context, packName);
                sLoaded.put(packName, pack);
            }
            return pack;
        }
    }

    @Nullable
    private Drawable lookup(String packageName, @Nullable String className, int density) {
        if (mResources == null) {
            return null;
        }
        Integer resId = null;
        if (className != null) {
            resId = mComponents.get(new ComponentName(packageName, className).flattenToString());
        }
        if (resId == null) {
            resId = mPackages.get(packageName);
        }
        if (resId == null || resId == 0) {
            return null;
        }
        try {
            return mResources.getDrawableForDensity(resId, density, null);
        } catch (Resources.NotFoundException e) {
            return null;
        }
    }

    private static long versionStamp(Context context, String packName) {
        try {
            return context.getPackageManager().getPackageInfo(packName, 0).lastUpdateTime;
        } catch (PackageManager.NameNotFoundException e) {
            return -1L;
        }
    }

    private static LoxyIconPack load(Context context, String packName) {
        long stamp = versionStamp(context, packName);
        Resources res;
        try {
            res = context.getPackageManager().getResourcesForApplication(packName);
        } catch (PackageManager.NameNotFoundException e) {
            Log.w(TAG, "Icon pack not installed: " + packName);
            return new LoxyIconPack(packName, null, -1L);
        }
        LoxyIconPack pack = new LoxyIconPack(packName, res, stamp);
        try {
            int xmlId = res.getIdentifier("appfilter", "xml", packName);
            if (xmlId != 0) {
                try (XmlResourceParser parser = res.getXml(xmlId)) {
                    pack.parse(parser, res, packName);
                }
            } else {
                try (InputStream in = res.getAssets().open("appfilter.xml")) {
                    XmlPullParser parser = XmlPullParserFactory.newInstance().newPullParser();
                    parser.setInput(in, null);
                    pack.parse(parser, res, packName);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Unable to parse appfilter of " + packName, e);
        }
        Log.i(TAG, "Icon pack " + packName + ": " + pack.mComponents.size() + " components");
        return pack;
    }

    private void parse(XmlPullParser parser, Resources res, String packName) throws Exception {
        Map<String, Integer> ids = new HashMap<>();
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT) {
            if (type != XmlPullParser.START_TAG || !"item".equals(parser.getName())) {
                continue;
            }
            String component = parser.getAttributeValue(null, "component");
            String drawable = parser.getAttributeValue(null, "drawable");
            if (TextUtils.isEmpty(component) || TextUtils.isEmpty(drawable)) {
                continue;
            }
            if ("true".equalsIgnoreCase(parser.getAttributeValue(null, "drawableIgnore"))) {
                // Fixed-date calendar / static clock faces: keep the app's own live icon.
                continue;
            }
            ComponentName cn = parseComponent(component);
            if (cn == null) {
                continue;
            }
            Integer cached = ids.get(drawable);
            int id;
            if (cached != null) {
                id = cached;
            } else {
                id = res.getIdentifier(drawable, "drawable", packName);
                if (id == 0) {
                    id = res.getIdentifier(drawable, "mipmap", packName);
                }
                ids.put(drawable, id);
            }
            if (id == 0) {
                continue;
            }
            mComponents.put(cn.flattenToString(), id);
            if (!mPackages.containsKey(cn.getPackageName())) {
                mPackages.put(cn.getPackageName(), id);
            }
        }
    }

    /** Parses "ComponentInfo{pkg/cls}" (class may be relative, ".Main"). */
    @Nullable
    private static ComponentName parseComponent(String value) {
        int start = value.indexOf('{');
        int end = value.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        String flat = value.substring(start + 1, end).trim();
        if (flat.isEmpty() || flat.indexOf('/') <= 0) {
            return null;
        }
        return ComponentName.unflattenFromString(flat);
    }

    /** Clears the parsed packs, the next lookup reloads them. */
    public static void invalidate() {
        synchronized (LOCK) {
            sLoaded.clear();
        }
    }
}
