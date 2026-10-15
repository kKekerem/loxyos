package com.android.launcher3;

import android.content.ComponentName;
import android.content.Context;

import com.android.launcher3.dagger.ApplicationContext;
import com.android.launcher3.loxy.LoxyLauncherSettings;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import javax.inject.Inject;

/**
 * Utility class to filter out components from various lists
 */
public class AppFilter {

    private final Set<ComponentName> mFilteredComponents;
    private final Set<String> mFilteredPackages;
    // Loxy: user hidden apps (Settings.Secure loxy_hidden_apps). ModelInitializer reloads the
    // model when the list changes so the filter is re-applied to all apps and search.
    private final LoxyLauncherSettings mLoxySettings;

    @Inject
    public AppFilter(@ApplicationContext Context context) {
        String[] raw = context.getResources().getStringArray(R.array.filtered_components);
        mFilteredComponents = Arrays.stream(raw)
                .filter(s -> s != null && s.contains("/"))
                .map(ComponentName::unflattenFromString)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());

        mFilteredPackages = Arrays.stream(raw)
                .filter(s -> s != null && !s.contains("/"))
                .collect(Collectors.toSet());

        mLoxySettings = LoxyLauncherSettings.get(context);
    }

    public boolean shouldShowApp(ComponentName app) {
        if (app == null) return false;
        if (mFilteredPackages.contains(app.getPackageName())) return false;
        if (mLoxySettings.isHiddenPackage(app.getPackageName())) return false;
        return !mFilteredComponents.contains(app);
    }
}
