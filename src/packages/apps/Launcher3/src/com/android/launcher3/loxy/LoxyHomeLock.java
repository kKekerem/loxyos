/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.os.SystemClock;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.android.launcher3.R;

/**
 * Home layout lock (loxy_home_lock, Good Lock Home Up "Lock home screen layout"). While locked
 * the workspace and the hotseat accept no drag, drop, remove or resize. Every blocked attempt
 * explains itself once with a short toast; repeated attempts inside the same gesture do not
 * stack toasts.
 */
public final class LoxyHomeLock {

    /** A blocked attempt within this window does not show another toast. */
    private static final long TOAST_GAP_MS = 2500L;

    private static long sLastToastUptime = -TOAST_GAP_MS;

    private LoxyHomeLock() { }

    /** True when the home layout is locked. Never throws, false while settings are missing. */
    public static boolean isLocked(@Nullable Context context) {
        if (context == null) {
            return false;
        }
        try {
            return LoxyLauncherSettings.get(context).isHomeLocked();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Returns true (and tells the user once) when the home layout is locked, so the caller can
     * abort the drag, drop, remove or resize.
     */
    public static boolean blockIfLocked(@Nullable Context context) {
        if (!isLocked(context)) {
            return false;
        }
        long now = SystemClock.uptimeMillis();
        if (now - sLastToastUptime >= TOAST_GAP_MS) {
            sLastToastUptime = now;
            try {
                Toast.makeText(context.getApplicationContext(), R.string.loxy_home_locked,
                        Toast.LENGTH_SHORT).show();
            } catch (RuntimeException e) {
                // A toast is only a hint, the action stays blocked.
            }
        }
        return true;
    }
}
