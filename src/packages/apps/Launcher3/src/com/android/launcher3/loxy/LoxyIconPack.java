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
import android.graphics.drawable.Drawable;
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
 * Minimal icon pack support (loxy_icon_pack). Reads the de-facto standard
 * {@code appfilter.xml} (res/xml or assets) of the pack:
 * {@code <item component="ComponentInfo{pkg/cls}" drawable="name"/>}.
 * Missing entries fall back to the app's own icon.
 */
public final class LoxyIconPack {

    private static final String TAG = "LoxyIconPack";

    private static final Object LOCK = new Object();
    private static LoxyIconPack sLoaded;

    private final String mPackageName;
    private final Resources mResources;
    /** flattened component -> drawable resource id */
    private final Map<String, Integer> mComponents = new HashMap<>();
    /** package -> drawable resource id (first entry of that package) */
    private final Map<String, Integer> mPackages = new HashMap<>();

    private LoxyIconPack(String packageName, Resources resources) {
        mPackageName = packageName;
        mResources = resources;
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
        LoxyIconPack pack;
        synchronized (LOCK) {
            if (sLoaded == null || !packName.equals(sLoaded.mPackageName)) {
                sLoaded = load(context, packName);
            }
            pack = sLoaded;
        }
        return pack == null ? null : pack.lookup(info, appInfo, density);
    }

    @Nullable
    private Drawable lookup(PackageItemInfo info, ApplicationInfo appInfo, int density) {
        Integer resId = null;
        if (info != appInfo && info.name != null) {
            resId = mComponents.get(new ComponentName(info.packageName, info.name)
                    .flattenToString());
        }
        if (resId == null) {
            resId = mPackages.get(appInfo.packageName);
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

    @Nullable
    private static LoxyIconPack load(Context context, String packName) {
        Resources res;
        try {
            res = context.getPackageManager().getResourcesForApplication(packName);
        } catch (PackageManager.NameNotFoundException e) {
            Log.w(TAG, "Icon pack not installed: " + packName);
            return new LoxyIconPack(packName, null);
        }
        LoxyIconPack pack = new LoxyIconPack(packName, res);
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
        return pack;
    }

    private void parse(XmlPullParser parser, Resources res, String packName) throws Exception {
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
            ComponentName cn = parseComponent(component);
            if (cn == null) {
                continue;
            }
            int id = res.getIdentifier(drawable, "drawable", packName);
            if (id == 0) {
                id = res.getIdentifier(drawable, "mipmap", packName);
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

    /** Clears the parsed pack, the next lookup reloads it. */
    public static void invalidate() {
        synchronized (LOCK) {
            sLoaded = null;
        }
    }
}
