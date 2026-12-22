/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.quickstep.views;

import android.content.Context;
import android.os.SystemClock;

/**
 * Item 270d: whether the user picked AOSP's overview grid ("izgara") for recents on this phone. The overview states
 * ask without a context, so the application context is kept from RecentsView; the setting is read at most once a
 * second. Never throws: no context or no setting means the AOSP answer (grid only on large screens).
 */
public final class LoxyRecentsGrid {
    private static volatile Context sApp;
    private static volatile boolean sOn;
    private static volatile long sReadAt = -1;

    private LoxyRecentsGrid() {
    }

    static void init(Context c) {
        if (sApp == null && c != null) sApp = c.getApplicationContext();
    }

    public static boolean on() {
        Context c = sApp;
        if (c == null) return false;
        long now = SystemClock.uptimeMillis();
        if (sReadAt < 0 || now - sReadAt > 1000) {
            sReadAt = now;
            try {
                sOn = "izgara".equals(com.loxy.common.LoxyKeys.getString(c.getContentResolver(),
                        "loxy_recents_style", "duz"));
            } catch (RuntimeException e) {
                sOn = false;
            }
        }
        return sOn;
    }
}
