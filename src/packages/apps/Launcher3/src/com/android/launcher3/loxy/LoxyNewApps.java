/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.UserHandle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.LauncherSettings;
import com.android.launcher3.model.data.ItemInfo;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * Apps that were installed and not opened yet (item 403.23): a small blue dot stands beside their name until the first
 * time they are opened from here.
 */
public final class LoxyNewApps {
    private static final String STORE = "loxy_new_apps";
    private static final String KEY = "apps";

    /** Never changed, only replaced. */
    @Nullable private static volatile Set<String> sNew;

    private LoxyNewApps() {
    }

    private static String name(String app, UserHandle user) {
        return app + "#" + user.hashCode();
    }

    private static SharedPreferences store(Context context) {
        return context.getApplicationContext().getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    private static Set<String> all(Context context) {
        Set<String> s = sNew;
        if (s == null) {
            s = new HashSet<>(store(context).getStringSet(KEY, Set.of()));
            sNew = s;
        }
        return s;
    }

    private static synchronized void change(Context context, Collection<String> names, boolean add) {
        Set<String> next = new HashSet<>(all(context));
        if (!(add ? next.addAll(names) : next.removeAll(names))) return;
        sNew = next;
        store(context).edit().putStringSet(KEY, next).apply();
    }

    /** {@code apps} were installed; an update is not news. */
    public static void installed(@NonNull Context context, @NonNull Collection<String> apps, @NonNull UserHandle user) {
        Set<String> names = new HashSet<>();
        for (String a : apps) names.add(name(a, user));
        change(context, names, true);
    }

    /** {@code item} is being opened. */
    public static void opened(@NonNull Context context, @Nullable ItemInfo item) {
        ComponentName c = item == null ? null : item.getTargetComponent();
        if (c != null) change(context, Set.of(name(c.getPackageName(), item.user)), false);
    }

    /** Whether the name of {@code item} gets the dot. */
    public static boolean isNew(@NonNull Context context, @Nullable ItemInfo item) {
        if (item == null || item.itemType != LauncherSettings.Favorites.ITEM_TYPE_APPLICATION) return false;
        Set<String> s = all(context);
        if (s.isEmpty()) return false;
        ComponentName c = item.getTargetComponent();
        return c != null && s.contains(name(c.getPackageName(), item.user));
    }
}
