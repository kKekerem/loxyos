/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.app.Notification;
import android.content.Context;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.TextUtils;

/**
 * 403.15: apps whose notifications make no sound for an hour ("1 saat sustur" on the page of a long-pressed
 * notification). They still come and wait in the list; calls, alarms and whatever may fill the screen are not held back.
 * SystemUI writes it, the notification service (sound, vibration) and SystemUI (the card from the notch) keep to it.
 *
 * @hide
 */
public final class LoxyQuiet {
    public static final long HOUR_MS = 60 * 60 * 1000L;

    /** Of the system user, for all users: {@code package/user/until;…}, until = wall clock, ms. */
    private static final String KEY = "loxy_quiet_apps";

    private LoxyQuiet() {
    }

    /** Until when the app is quiet; 0 = it is not. */
    public static long until(Context context, String pkg, int user) {
        final String all = read(context);
        if (TextUtils.isEmpty(all)) return 0;
        final String mine = pkg + '/' + user + '/';
        final long now = System.currentTimeMillis();
        for (String one : all.split(";")) {
            if (one.startsWith(mine)) return still(one, now);
        }
        return 0;
    }

    /** @param until 0 = it may be heard again */
    public static void set(Context context, String pkg, int user, long until) {
        final String mine = pkg + '/' + user + '/';
        final long now = System.currentTimeMillis();
        final StringBuilder all = new StringBuilder();
        final String old = read(context);
        if (!TextUtils.isEmpty(old)) {
            for (String one : old.split(";")) {
                if (!one.startsWith(mine) && still(one, now) != 0) all.append(one).append(';');
            }
        }
        if (until > now) all.append(mine).append(until).append(';');
        Settings.Secure.putStringForUser(context.getContentResolver(), KEY, all.toString(), UserHandle.USER_SYSTEM);
    }

    /** Whether this notification comes without a sound now. */
    public static boolean mutes(Context context, String pkg, int user, Notification n) {
        if (n == null || n.fullScreenIntent != null
                || Notification.CATEGORY_CALL.equals(n.category)
                || Notification.CATEGORY_ALARM.equals(n.category)
                || n.isStyle(Notification.CallStyle.class)) {
            return false;
        }
        return until(context, pkg, user) != 0;
    }

    private static String read(Context context) {
        return Settings.Secure.getStringForUser(context.getContentResolver(), KEY, UserHandle.USER_SYSTEM);
    }

    /** The end of [one], 0 when it is over (or further away than an hour: the clock was put back). */
    private static long still(String one, long now) {
        try {
            final long until = Long.parseLong(one.substring(one.lastIndexOf('/') + 1));
            return until > now && until - now <= HOUR_MS ? until : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
