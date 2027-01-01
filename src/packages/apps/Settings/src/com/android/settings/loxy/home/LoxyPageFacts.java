/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.home;

import static android.Manifest.permission.ACCESS_COARSE_LOCATION;
import static android.Manifest.permission.ACCESS_FINE_LOCATION;

import android.app.ActivityManager;
import android.app.usage.StorageStatsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.icu.text.TimeZoneNames;
import android.icu.util.LocaleData;
import android.icu.util.ULocale;
import android.location.LocationManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.permission.PermissionControllerManager;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;

import androidx.annotation.Nullable;
import androidx.core.text.util.LocalePreferences;

import com.android.internal.os.PowerProfile;
import com.android.settingslib.emergencynumber.EmergencyNumberUtils;
import com.android.settingslib.utils.ThreadUtils;

import java.io.IOException;
import java.text.NumberFormat;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * What the head of a page tells about the telephone (item 417.3): only what the telephone itself knows right now. What
 * it does not know is left out, never filled in. Slow answers are found out aside and kept until the next visit.
 */
final class LoxyPageFacts {
    private static final String TAG = "LoxyPageFacts";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int DAYS = 7;

    /** One answer: a large number with words under it, or some values side by side, and a chart if there is one. */
    static final class Fact {
        @Nullable String number;
        @Nullable String unit;
        @Nullable String words;
        @Nullable String[] values;
        @Nullable String[] names;
        @Nullable float[] bars;
        @Nullable String[] days;
        @Nullable String chartWords;

        static Fact number(String number, @Nullable String unit, String words) {
            Fact f = new Fact();
            f.number = number;
            f.unit = unit;
            f.words = words;
            return f;
        }

        /** [valueAndName]: value, name, value, name...; a value the telephone does not know is left out. */
        @Nullable
        static Fact values(String... valueAndName) {
            List<String> v = new ArrayList<>();
            List<String> n = new ArrayList<>();
            for (int i = 0; i < valueAndName.length; i += 2) {
                if (TextUtils.isEmpty(valueAndName[i])) continue;
                v.add(valueAndName[i]);
                n.add(valueAndName[i + 1]);
            }
            if (v.isEmpty()) return null;
            Fact f = new Fact();
            f.values = v.toArray(new String[0]);
            f.names = n.toArray(new String[0]);
            return f;
        }
    }

    private static final class Known {
        @Nullable Fact fact;
        long at = Long.MIN_VALUE / 2;
        boolean asking;
    }

    private static final Map<String, Known> KNOWN = new HashMap<>();

    private LoxyPageFacts() {}

    /** What is known of [name] now; when that is old, it is asked for anew and [changed] is called with the answer there. */
    @Nullable
    static Fact get(Context context, String name, Runnable changed) {
        Context c = context.getApplicationContext();
        switch (name) {
            case "saat": return clock(c);
            case "android": return Fact.number(Build.VERSION.RELEASE_OR_CODENAME, null, "Android sürümü");
            case "sicaklik": return temperature();
            case "uzunluk": return length();
            case "rakam": return Fact.number(NumberFormat.getInstance(Locale.getDefault(Locale.Category.FORMAT)).format(1234.5), null,
                    "Sayılar böyle yazılır");
            case "bellek": return memory(c);
            default:
        }
        Known k = KNOWN.computeIfAbsent(name, n -> new Known());
        long now = android.os.SystemClock.elapsedRealtime();
        if (!k.asking && now - k.at > 30_000) {
            k.asking = true;
            ThreadUtils.postOnBackgroundThread(() -> {
                try {
                    if (name.equals("konum")) {
                        location(c, k, changed);
                    } else {
                        answer(k, slow(c, name), changed);
                    }
                } catch (RuntimeException e) {
                    Log.w(TAG, name, e);
                    answer(k, null, changed);
                }
            });
        }
        return k.fact;
    }

    private static void answer(Known k, @Nullable Fact f, Runnable changed) {
        MAIN.post(() -> {
            k.fact = f;
            k.at = android.os.SystemClock.elapsedRealtime();
            k.asking = false;
            changed.run();
        });
    }

    @Nullable
    private static Fact slow(Context c, String name) {
        switch (name) {
            case "bildirim": return notifications(c);
            case "acil": {
                String n = new EmergencyNumberUtils(c).getPoliceNumber();
                return TextUtils.isEmpty(n) ? null : Fact.number(n, null, "Güç tuşuna beş kez hızlı basınca aranır");
            }
            case "@pil": return battery(c);
            case "@telefon": return phone(c);
            case "@cozunurluk": return screen(c);
            default: return null;
        }
    }

    // ------------------------------------------------------------------ the answers

    private static Fact clock(Context c) {
        Date now = new Date();
        Locale l = Locale.getDefault();
        String time = DateFormat.getTimeFormat(c).format(now);
        String mark = null;
        if (!DateFormat.is24HourFormat(c)) {
            time = DateFormat.format("h:mm", now).toString();
            mark = DateFormat.format("a", now).toString();
        }
        String day = DateFormat.format(DateFormat.getBestDateTimePattern(l, "dMMMMyyyyEEEE"), now).toString();
        String city = TimeZoneNames.getInstance(ULocale.forLocale(l)).getExemplarLocationName(TimeZone.getDefault().getID());
        return Fact.number(time, mark, TextUtils.isEmpty(city) ? day : day + ", " + city);
    }

    private static Fact temperature() {
        boolean f = LocalePreferences.TemperatureUnit.FAHRENHEIT.equals(LocalePreferences.getTemperatureUnit());
        return Fact.number(f ? "70" : "21", f ? "°F" : "°C", "Hava ve pil sıcaklığı böyle yazılır");
    }

    private static Fact length() {
        boolean metric = LocaleData.getMeasurementSystem(ULocale.forLocale(Locale.getDefault())) == LocaleData.MeasurementSystem.SI;
        return Fact.number(metric ? "5" : "3", metric ? "km" : "mil", "Yol ve ağırlık böyle yazılır");
    }

    private static Fact memory(Context c) {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        c.getSystemService(ActivityManager.class).getMemoryInfo(m);
        return Fact.number(one((m.totalMem - m.availMem) / (float) (1L << 30)), "GB",
                one(m.totalMem / (float) (1L << 30)) + " GB'ın içinde kullanılan");
    }

    private static String one(float v) {
        NumberFormat f = NumberFormat.getInstance(Locale.getDefault(Locale.Category.FORMAT));
        f.setMaximumFractionDigits(1);
        return f.format(v);
    }

    /** What interrupted today and on the six days before. */
    @Nullable
    private static Fact notifications(Context c) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zone);
        long from = today.minusDays(DAYS - 1).atStartOfDay(zone).toInstant().toEpochMilli();
        UsageEvents events = c.getSystemService(UsageStatsManager.class).queryEvents(from, System.currentTimeMillis());
        if (events == null) return null;
        float[] n = new float[DAYS];
        float all = 0;
        UsageEvents.Event e = new UsageEvents.Event();
        while (events.getNextEvent(e)) {
            if (e.getEventType() != UsageEvents.Event.NOTIFICATION_INTERRUPTION) continue;
            long ago = today.toEpochDay() - Instant.ofEpochMilli(e.getTimeStamp()).atZone(zone).toLocalDate().toEpochDay();
            if (ago < 0 || ago >= DAYS) continue;
            n[DAYS - 1 - (int) ago]++;
            all++;
        }
        if (all == 0) return null;
        int now = (int) n[DAYS - 1];
        int before = (int) n[DAYS - 2];
        Fact f = Fact.number(Integer.toString(now), "bildirim", before == 0 ? "Bugün geldi" : "Bugün geldi, dün " + before + " gelmişti");
        f.bars = n;
        f.days = new String[DAYS];
        int most = 0;
        for (int i = 0; i < DAYS; i++) {
            DayOfWeek d = today.minusDays(DAYS - 1 - i).getDayOfWeek();
            f.days[i] = d.getDisplayName(TextStyle.SHORT, Locale.getDefault());
            if (n[i] > n[most]) most = i;
        }
        f.chartWords = most == DAYS - 1 ? "En çok bugün geldi"
                : "En çok " + today.minusDays(DAYS - 1 - most).getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.getDefault())
                        .toLowerCase(Locale.getDefault()) + " geldi";
        return f;
    }

    private static void location(Context c, Known k, Runnable changed) {
        if (!c.getSystemService(LocationManager.class).isLocationEnabled()) {
            answer(k, null, changed);
            return;
        }
        c.getSystemService(PermissionControllerManager.class).countPermissionApps(
                List.of(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION), PermissionControllerManager.COUNT_ONLY_WHEN_GRANTED,
                n -> answer(k, n < 0 ? null : Fact.number(Integer.toString(n), "uygulama", "Konumunu görebiliyor"), changed), null);
    }

    @Nullable
    private static Fact battery(Context c) {
        double mah = new PowerProfile(c).getBatteryCapacity();
        Intent now = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_EXPORTED);
        int cycles = now == null ? -1 : now.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1);
        int warmth = now == null ? 0 : now.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        boolean f = LocalePreferences.TemperatureUnit.FAHRENHEIT.equals(LocalePreferences.getTemperatureUnit());
        return Fact.values(mah > 100 ? Math.round(mah) + " mAh" : null, "Kapasite",
                cycles > 0 ? Integer.toString(cycles) : null, "Dolup boşalma",
                warmth > 0 ? one(f ? warmth * .18f + 32 : warmth / 10f) + (f ? " °F" : " °C") : null, "Sıcaklık");
    }

    @Nullable
    private static Fact screen(Context c) {
        Display d = c.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        if (d == null) return null;
        Display.Mode m = d.getMode();
        DisplayMetrics real = new DisplayMetrics();
        d.getRealMetrics(real);
        return Fact.values(m.getPhysicalWidth() + " × " + m.getPhysicalHeight(), "Şu anki",
                real.xdpi > 1 ? Math.round(real.xdpi) + " ppi" : null, "Keskinlik");
    }

    @Nullable
    private static Fact phone(Context c) {
        String chip = Build.UNKNOWN.equals(Build.SOC_MODEL) ? null : Build.SOC_MODEL;
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        c.getSystemService(ActivityManager.class).getMemoryInfo(m);
        String space = null;
        try {
            space = Math.round(c.getSystemService(StorageStatsManager.class).getTotalBytes(StorageManager.UUID_DEFAULT) / 1e9) + " GB";
        } catch (IOException e) {
            Log.w(TAG, "size of the storage", e);
        }
        return Fact.values(chip, "İşlemci", Math.round(m.advertisedMem / (double) (1L << 30)) + " GB", "Bellek", space, "Depolama");
    }
}
