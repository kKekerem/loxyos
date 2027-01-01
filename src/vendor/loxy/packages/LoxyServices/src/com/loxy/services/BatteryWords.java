/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.services;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.Icon;
import android.hardware.display.BrightnessInfo;
import android.hardware.display.DisplayManager;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.PowerManager;
import android.text.format.DateFormat;
import android.view.Display;

import java.time.Duration;
import java.time.LocalTime;
import java.util.Date;

/**
 * Two things worth saying about the battery, each once:
 * <ul>
 * <li>in the evening, that it will be empty before the alarm of the next morning (item 403.127). When it ends is the
 * system's own estimate from how the phone is used; without one nothing is said;</li>
 * <li>at five per cent, that the screen is bright, with a button that lowers it (item 403.131).</li>
 * </ul>
 */
final class BatteryWords {
    private static final String CHANNEL = "battery_words";
    private static final String ACTION_DIM = "com.loxy.services.action.BATTERY_DIM";
    private static final int ALARM = 0x403127;
    private static final int BRIGHT = 0x403131;

    private static final int EVENING = 20;
    private static final int LATE = 3;
    /** An alarm farther away is not the one of tomorrow morning. */
    private static final long NEXT_MORNING_MS = 16 * 3_600_000L;
    /** An estimate this close to the alarm says nothing. */
    private static final long CLOSE_MS = 30 * 60_000L;
    private static final int LAST = 5;
    /** From here on a screen is bright, as the display counts it: 0 to 1, in light and not as the eye sees it. */
    private static final float SCREEN_BRIGHT = 0.2f;
    private static final float DIMMER = 0.35f;

    private final Context mContext;
    private final Handler mHandler;
    private final NotificationManager mNotices;
    private int mLevel = -1;
    private long mSaidFor;
    private boolean mSaidBright;

    BatteryWords(Context context, Handler worker) {
        mContext = context;
        mHandler = worker;
        mNotices = context.getSystemService(NotificationManager.class);
    }

    void start() {
        mNotices.createNotificationChannel(new NotificationChannel(CHANNEL, mContext.getString(R.string.battery_channel),
                NotificationManager.IMPORTANCE_DEFAULT));
        mContext.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                changed(intent);
            }
        }, new IntentFilter(Intent.ACTION_BATTERY_CHANGED), null, mHandler);
        mContext.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                dim();
            }
        }, new IntentFilter(ACTION_DIM), null, mHandler, Context.RECEIVER_NOT_EXPORTED);
    }

    private void changed(Intent i) {
        int scale = Math.max(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale;
        if (i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0) {
            if (mLevel != -1) {
                mNotices.cancel(ALARM);
                mNotices.cancel(BRIGHT);
            }
            mLevel = -1;
            mSaidFor = 0L;
            mSaidBright = false;
            return;
        }
        if (level == mLevel) return;
        mLevel = level;
        beforeTheAlarm();
        if (level <= LAST) bright();
    }

    private void beforeTheAlarm() {
        int hour = LocalTime.now().getHour();
        if (hour < EVENING && hour >= LATE) return;
        AlarmManager.AlarmClockInfo alarm = mContext.getSystemService(AlarmManager.class).getNextAlarmClock();
        if (alarm == null || alarm.getTriggerTime() == mSaidFor) return;
        long now = System.currentTimeMillis();
        long rings = alarm.getTriggerTime();
        if (rings - now > NEXT_MORNING_MS) return;
        Duration left = mContext.getSystemService(PowerManager.class).getBatteryDischargePrediction();
        if (left == null) return;
        long empty = now + left.toMillis();
        if (empty > rings - CLOSE_MS) return;
        mSaidFor = rings;
        java.text.DateFormat time = DateFormat.getTimeFormat(mContext);
        say(ALARM, mContext.getString(R.string.battery_alarm_title),
                mContext.getString(R.string.battery_alarm_text, time.format(new Date(rings)), time.format(new Date(empty))), null);
    }

    private void bright() {
        if (mSaidBright || brightness() < SCREEN_BRIGHT) return;
        mSaidBright = true;
        PendingIntent dim = PendingIntent.getBroadcast(mContext, 0,
                new Intent(ACTION_DIM).setPackage(mContext.getPackageName()),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        say(BRIGHT, mContext.getString(R.string.battery_bright_title), mContext.getString(R.string.battery_bright_text),
                new Notification.Action.Builder(null, mContext.getString(R.string.battery_bright_do), dim).build());
    }

    private void say(int id, String title, String text, Notification.Action action) {
        Notification.Builder b = new Notification.Builder(mContext, CHANNEL)
                .setSmallIcon(Icon.createWithResource("android", com.android.internal.R.drawable.ic_battery))
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true);
        if (action != null) b.addAction(action);
        mNotices.notify(id, b.build());
    }

    private float brightness() {
        Display d = mContext.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        BrightnessInfo i = d == null ? null : d.getBrightnessInfo();
        return i == null ? 0f : i.brightness;
    }

    private void dim() {
        mNotices.cancel(BRIGHT);
        float now = brightness();
        if (now <= 0f) return;
        mContext.getSystemService(DisplayManager.class).setBrightness(Display.DEFAULT_DISPLAY, now * DIMMER);
    }
}
