/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;

import com.loxy.drawing.icon.LiveIconLayers;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Real data for the icon, motion and capsule previews of Loxy UI (no fake data, §8d): the
 * launchable apps with their icon LAYERS kept apart (background, foreground, monochrome glyph).
 *
 * <p>Loaded once per process on a worker thread; views register a listener and redraw when the
 * data arrives.
 */
final class LoxyIconAssets {
    private LoxyIconAssets() {}

    /** One launchable app. Bitmaps are square and full bleed (adaptive icon extent). */
    static final class Icon {
        String pkg;
        String label;
        /** Background layer; null for a legacy (non adaptive) icon. */
        Bitmap back;
        /** Foreground layer, or the legacy icon inset on a transparent square. */
        Bitmap fore;
        /** Monochrome glyph (Android 13 themed icon layer), else the foreground's silhouette. */
        Bitmap glyph;
        boolean hasMono;
        /** The glyph is the whole picture in one colour: it covers the plate. */
        boolean fullGlyph;
        /** Back + fore merged (the icon as the app ships it). */
        Bitmap flat;
        /** Item 366: the whole icon read for the colour filter, and the look it was last painted in. */
        private com.loxy.common.LoxyIconTones.Reading reading;
        private Bitmap toned;
        private int tonedPlate;
        private float tonedStrength;

        /** The icon in the shades of {@code plate}; only another colour or strength paints it again. */
        Bitmap toned(int plate, float strength) {
            if (reading == null) reading = com.loxy.common.LoxyIconTones.read(flat);
            if (toned == null || tonedPlate != plate || tonedStrength != strength) {
                toned = reading.in(plate, strength, toned);
                tonedPlate = plate;
                tonedStrength = strength;
            }
            return toned;
        }

        private Bitmap lifted;
        private String liftedFor;
        private Integer rim;

        /** The foreground for the dark plate: what was made for a light one is lighter there, the rest as the app drew it. */
        Bitmap lifted(String shape) {
            if (lifted == null || !shape.equals(liftedFor)) {
                int n = fore.getWidth();
                lifted = fore.copy(Bitmap.Config.ARGB_8888, true);
                com.loxy.common.LoxyIconPlate.lift(lifted,
                        LoxyIconRenderer.shapePath(new android.graphics.RectF(0f, 0f, n, n), shape));
                lifted.setHasMipMap(true);
                liftedFor = shape;
            }
            return lifted;
        }

        /** The colour along the icon's edge: what its line lies on. */
        int rim() {
            if (rim == null) rim = com.loxy.common.LoxyIconPlate.rim(back, fore);
            return rim;
        }

        /** Average colour of the icon (capsule tint). */
        int color;
    }

    interface Listener {
        void onAssetsReady();
    }

    private static final int MAX_ICONS = 28;
    private static final Object LOCK = new Object();
    private static volatile List<Icon> sIcons;
    private static boolean sLoading;
    private static final List<Listener> sWaiting = new ArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** The loaded icons (empty until ready, never null). */
    static List<Icon> icons() {
        List<Icon> l = sIcons;
        return l != null ? l : Collections.emptyList();
    }

    /** Icon pack, theme and faces the loaded icons were made for. */
    private static String sState = "";

    /**
     * Starts loading (once, or again when the icon pack changed) and calls {@code l} on the
     * main thread when the data is there.
     */
    static void ensure(Context context, Listener l) {
        final String pack = currentPack(context);
        final String state = state(context, pack);
        synchronized (LOCK) {
            if (sIcons != null && state.equals(sState)) return;
            if (l != null && !sWaiting.contains(l)) sWaiting.add(l);
            if (sLoading) return;
            sLoading = true;
        }
        final Context app = context.getApplicationContext();
        final int px = Math.round(64 * app.getResources().getDisplayMetrics().density);
        new Thread(() -> {
            List<Icon> icons = load(app, px);
            applyPack(app, pack, icons, px);
            final List<Listener> notify;
            synchronized (LOCK) {
                sIcons = icons;
                sState = state;
                sLoading = false;
                notify = new ArrayList<>(sWaiting);
                sWaiting.clear();
            }
            MAIN.post(() -> {
                for (Listener x : notify) x.onAssetsReady();
            });
        }, "LoxyIconAssets").start();
    }

    static void remove(Listener l) {
        synchronized (LOCK) {
            sWaiting.remove(l);
        }
    }

    // ------------------------------------------------------------------ loading
    private static List<Icon> load(Context ctx, int px) {
        List<Icon> out = new ArrayList<>();
        final boolean live = liveFaces(ctx);
        final boolean dark = dark(ctx);
        final int accent = com.loxy.common.LoxyDesign.accent(ctx);
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
            final Collator col = Collator.getInstance(Locale.getDefault());
            List<Object[]> labelled = new ArrayList<>();
            for (ResolveInfo ri : list) {
                if (ri.activityInfo == null) continue;
                labelled.add(new Object[] {ri.loadLabel(pm).toString(), ri});
            }
            labelled.sort((a, b) -> col.compare((String) a[0], (String) b[0]));
            List<String> seen = new ArrayList<>();
            for (Object[] o : labelled) {
                if (out.size() >= MAX_ICONS) break;
                ResolveInfo ri = (ResolveInfo) o[1];
                if (seen.contains(ri.activityInfo.packageName)) continue;
                seen.add(ri.activityInfo.packageName);
                Drawable d = ri.loadIcon(pm);
                if (d == null) continue;
                Icon icon = new Icon();
                icon.pkg = ri.activityInfo.packageName;
                icon.label = (String) o[0];
                layers(icon, d, px);
                int face = live ? LiveIconLayers.kindOf(icon.pkg) : LiveIconLayers.NONE;
                if (face != LiveIconLayers.NONE) {
                    // the home screen draws these two itself, with the time and the day
                    LiveIconLayers.Layers l = LiveIconLayers.of(face, px, dark, accent);
                    icon.back = l.back;
                    icon.fore = l.fore;
                    icon.glyph = l.glyph;
                    icon.hasMono = true;
                    icon.fullGlyph = false;
                    merge(icon, px);
                }
                out.add(icon);
            }
        } catch (RuntimeException ignored) {
            // no icons: the previews draw an empty, correct scene
        }
        return out;
    }

    /** Splits an icon into its layers (see {@link Icon}). */
    static void layers(Icon icon, Drawable d, int px) {
        int ext = px / 4; // adaptive layers are 108 dp for a 72 dp mask: draw them full bleed
        if (d instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable a = (AdaptiveIconDrawable) d;
            if (a.getBackground() != null) {
                icon.back = render(a.getBackground(), px, ext);
            }
            if (a.getForeground() != null) {
                icon.fore = render(a.getForeground(), px, ext);
            }
            Drawable mono = a.getMonochrome();
            if (mono != null) {
                icon.glyph = render(mono, px, ext);
                icon.hasMono = true;
            }
        } else {
            Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
            int in = px / 7;
            d.setBounds(in, in, px - in, px - in);
            d.draw(new Canvas(b));
            icon.fore = b;
        }
        if (icon.fore == null) icon.fore = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        merge(icon, px);
    }

    /** What follows from the layers: the whole icon, its glyph when it brings none, its colour. */
    private static void merge(Icon icon, int px) {
        icon.flat = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(icon.flat);
        if (icon.back != null) {
            c.drawBitmap(icon.back, 0, 0, null);
        } else {
            c.drawColor(Color.WHITE);
        }
        c.drawBitmap(icon.fore, 0, 0, null);
        if (icon.glyph == null) {
            com.loxy.common.LoxyIconGlyph own = com.loxy.common.LoxyIconGlyph.of(icon.flat, icon.fore);
            icon.glyph = own.mask;
            icon.fullGlyph = own.full;
        }
        // drawn from a stage down to a card the size of a fingertip
        for (Bitmap b : new Bitmap[] {icon.back, icon.fore, icon.glyph}) if (b != null) b.setHasMipMap(true);
        Bitmap one = Bitmap.createScaledBitmap(icon.flat, 1, 1, true);
        icon.color = one.getPixel(0, 0) | 0xFF000000;
    }

    /** Whether the home screen's clock and calendar show the time and the day (LoxyLauncherSettings). */
    private static boolean liveFaces(Context ctx) {
        return com.loxy.common.LoxyKeys.getBool(ctx.getContentResolver(), "loxy_icon_anim", true);
    }

    private static boolean dark(Context ctx) {
        return com.loxy.common.LoxyDesign.theme(ctx) != com.loxy.common.LoxyDesign.THEME_LIGHT;
    }

    // ------------------------------------------------------------------ icon pack
    /** The state the loaded icons are for; another one loads them anew. */
    private static String state(Context ctx, String pack) {
        return pack + "|" + liveFaces(ctx) + "|" + dark(ctx) + "|" + com.loxy.common.LoxyDesign.accent(ctx);
    }

    private static String currentPack(Context ctx) {
        try {
            String p = com.loxy.common.LoxyKeys.getString(ctx.getContentResolver(),
                    com.loxy.common.LoxyKeys.ICON_PACK, "");
            // "loxy" was a set drawn by hand until 1 Jan 2027: a phone that had chosen it shows the apps' own icons
            return "loxy".equals(p) ? "" : p;
        } catch (RuntimeException e) {
            return "";
        }
    }

    /**
     * Glyphs from a standard ADW / Nova icon pack (appfilter.xml: ComponentInfo{pkg/cls} ->
     * drawable), e.g. the bundled Lawnicons. The pack glyph replaces the monochrome layer, as in
     * the launcher's glyph order (spec §1.1: monochrome layer, pack glyph, silhouette).
     */
    private static void applyPack(Context ctx, String pack, List<Icon> icons, int px) {
        if (pack.isEmpty() || icons.isEmpty()) return;
        try {
            PackageManager pm = ctx.getPackageManager();
            android.content.res.Resources res = pm.getResourcesForApplication(pack);
            int xml = res.getIdentifier("appfilter", "xml", pack);
            if (xml == 0) return;
            java.util.Map<String, String> map = new java.util.HashMap<>();
            try (android.content.res.XmlResourceParser p = res.getXml(xml)) {
                int ev;
                while ((ev = p.next()) != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                    if (ev != org.xmlpull.v1.XmlPullParser.START_TAG || !"item".equals(p.getName())) {
                        continue;
                    }
                    String comp = p.getAttributeValue(null, "component");
                    String draw = p.getAttributeValue(null, "drawable");
                    if (comp == null || draw == null) continue;
                    int a = comp.indexOf('{'), b = comp.indexOf('/');
                    if (a < 0 || b < a) continue;
                    map.putIfAbsent(comp.substring(a + 1, b), draw);
                }
            }
            for (Icon icon : icons) {
                String name = map.get(icon.pkg);
                if (name == null) continue;
                int id = res.getIdentifier(name, "drawable", pack);
                if (id == 0) continue;
                Drawable d = res.getDrawable(id, null);
                if (d == null) continue;
                Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
                int in = px / 6;
                d.setBounds(in, in, px - in, px - in);
                d.draw(new Canvas(b));
                icon.glyph = b;
                icon.hasMono = true;
                icon.fullGlyph = false;
            }
        } catch (PackageManager.NameNotFoundException | RuntimeException
                | org.xmlpull.v1.XmlPullParserException | java.io.IOException e) {
            // pack missing or unreadable: keep the apps' own glyphs
        }
    }

    private static Bitmap render(Drawable d, int px, int ext) {
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        d.setBounds(-ext, -ext, px + ext, px + ext);
        d.draw(new Canvas(b));
        return b;
    }
}
