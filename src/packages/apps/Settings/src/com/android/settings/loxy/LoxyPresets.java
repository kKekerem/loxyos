/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.ContentResolver;
import android.provider.Settings;

import com.loxy.common.LoxyCam;
import com.loxy.common.LoxyDefaults;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxyMaterial;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Set;

/** "Loxy varsayılanlarına dön": every choice of Loxy UI as on a new phone. */
final class LoxyPresets {
    /** Not a choice: what the system notes for itself, and what the user made. */
    private static final Set<String> KEPT = Set.of(LoxyKeys.FIRST_BOOT_DONE, LoxyKeys.SOLAR_LEVEL,
            LoxyKeys.EXTRA_DARK_ACTIVE, LoxyKeys.QUALITY_TIER, LoxyKeys.ISLAND_VISIBLE,
            LoxyKeys.SAVED_THEMES, LoxyKeys.CLOCK_STYLE, LoxyKeys.HOME_CLOCK_AT, LoxyKeys.ISLAND_ROOM,
            // a look goes back to its defaults, the protections stay
            LoxyKeys.SECURE_POWER, LoxyKeys.SECURE_NETWORK, LoxyKeys.SECURE_PIN, LoxyKeys.SECURE_RESTART);

    private LoxyPresets() {}

    static void resetAll(ContentResolver cr) {
        for (Field f : LoxyKeys.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != String.class) continue;
            try {
                String key = (String) f.get(null);
                if (key == null || !key.startsWith("loxy_") || key.endsWith("_") || KEPT.contains(key)) continue;
                Settings.Secure.putString(cr, key, null);
            } catch (IllegalAccessException ignored) {
                // public field, not reachable
            }
        }
        for (String s : LoxyMaterial.SURFACES) {
            Settings.Secure.putString(cr, LoxyKeys.MATERIAL_PREFIX + s, null);
        }
        // all glass as the phone was made (item 421)
        LoxyCam.reset(cr);
        LoxyDefaults.write(cr);
        LoxySecureDataStore store = new LoxySecureDataStore(cr);
        store.putString(LoxySecureDataStore.V_SHAPE, LoxyDefaults.SHAPE);
        store.putString(LoxySecureDataStore.V_FONT, LoxyDefaults.FONT);
        store.putString(LoxySecureDataStore.V_CLOCK_FACE, LoxyDefaults.CLOCK);
    }
}
