/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;

import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** An app of a list with one switch per app (Root, app lock). */
final class LoxyAppList {
    final String pkg;
    final int uid;
    final CharSequence label;
    final Drawable icon;
    final boolean locked;

    private LoxyAppList(PackageManager pm, ApplicationInfo i) {
        pkg = i.packageName;
        uid = i.uid;
        label = i.loadLabel(pm);
        icon = i.loadIcon(pm);
        locked = i.isAppLockEnabled;
    }

    /** Installed apps by name; loads every icon, so not on the main thread. */
    static List<LoxyAppList> load(Context context, long flags, Predicate<ApplicationInfo> which) {
        PackageManager pm = context.getPackageManager();
        List<LoxyAppList> out = new ArrayList<>();
        for (ApplicationInfo i : pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(flags))) {
            if (which.test(i)) out.add(new LoxyAppList(pm, i));
        }
        Collator c = Collator.getInstance();
        out.sort((a, b) -> c.compare(a.label.toString(), b.label.toString()));
        return out;
    }
}
